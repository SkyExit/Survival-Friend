package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

public final class SaplingDroprate implements Listener {
    private enum Tree {
        OAK("oak", "OAK_SAPLING", 5),
        SPRUCE("spruce", "SPRUCE_SAPLING", 5),
        BIRCH("birch", "BIRCH_SAPLING", 5),
        JUNGLE("jungle", "JUNGLE_SAPLING", 2.5),
        ACACIA("acacia", "ACACIA_SAPLING", 5),
        DARK_OAK("dark-oak", "DARK_OAK_SAPLING", 5),
        CHERRY("cherry", "CHERRY_SAPLING", 5),
        PALE_OAK("pale-oak", "PALE_OAK_SAPLING", 5),
        POPLAR("poplar", "POPLAR_SAPLING", 5),
        AZALEA("azalea", "AZALEA", 5),
        FLOWERING_AZALEA("flowering-azalea", "FLOWERING_AZALEA", 5),
        MANGROVE("mangrove", "MANGROVE_PROPAGULE", 0);

        private final String key;
        private final String sapling;
        private final double vanillaRate;

        Tree(String key, String sapling, double vanillaRate) {
            this.key = key;
            this.sapling = sapling;
            this.vanillaRate = vanillaRate;
        }

        // Resolve names at runtime so older servers can load this listener, too.
        private static Tree fromLeaves(Material material) {
            return switch (material.name()) {
                case "OAK_LEAVES" -> OAK;
                case "SPRUCE_LEAVES" -> SPRUCE;
                case "BIRCH_LEAVES" -> BIRCH;
                case "JUNGLE_LEAVES" -> JUNGLE;
                case "ACACIA_LEAVES" -> ACACIA;
                case "DARK_OAK_LEAVES" -> DARK_OAK;
                case "CHERRY_LEAVES" -> CHERRY;
                case "PALE_OAK_LEAVES" -> PALE_OAK;
                case "RED_POPLAR_LEAVES", "ORANGE_POPLAR_LEAVES", "YELLOW_POPLAR_LEAVES" -> POPLAR;
                case "AZALEA_LEAVES" -> AZALEA;
                case "FLOWERING_AZALEA_LEAVES" -> FLOWERING_AZALEA;
                case "MANGROVE_LEAVES" -> MANGROVE;
                default -> null;
            };
        }
    }

    private record Drop(Material sapling, double chance, double vanillaChance) { }
    private record LeafBreak(UUID player, Location location, Material leaves, Drop drop) { }

    private static final class LeafDecay {
        private final LeavesDecayEvent event;
        private final Drop drop;
        private final boolean keepSapling;
        private volatile boolean sawSapling;

        private LeafDecay(LeavesDecayEvent event, Drop drop) {
            this.event = event;
            this.drop = drop;
            this.keepSapling = roll(drop, true);
        }
    }

    private static final class ExplosionDrop {
        private final EntityExplodeEvent event;
        private final Drop drop;
        private final List<Location> leaves = new ArrayList<>();
        private final List<Location> plants = new ArrayList<>();
        // Vanilla combines saplings from several exploded blocks into one item stack.
        private final AtomicInteger saplings = new AtomicInteger();

        private ExplosionDrop(EntityExplodeEvent event, Drop drop) {
            this.event = event;
            this.drop = drop;
        }
    }

    private final SF plugin;
    // Break and drop events occur on the same thread, including on Folia. Snapshot Fortune
    // before the tool takes damage (it may break during the last use).
    private final ThreadLocal<LeafBreak> breaking = new ThreadLocal<>();
    private final Map<Location, LeafDecay> decaying = new ConcurrentHashMap<>();
    private final Map<Location, ExplosionDrop> exploding = new ConcurrentHashMap<>();

    public SaplingDroprate(SF plugin) { this.plugin = plugin; }

    private Drop customDrop(Block block, int fortune) {
        Tree tree = Tree.fromLeaves(block.getType());
        if (tree == null) return null;
        double rate = ConfigAccess.read(plugin, config -> {
            if (!config.getBoolean("enabled") || !config.getBoolean("sapling-droprate.enable")) {
                return tree.vanillaRate;
            }
            return config.getDouble("sapling-droprate.rates." + tree.key, tree.vanillaRate);
        });
        // Let Minecraft handle the unmodified loot table, including Fortune and datapacks.
        if (rate == tree.vanillaRate || !Boolean.TRUE.equals(block.getWorld().getGameRuleValue(ServerApi.BLOCK_DROPS))) {
            return null;
        }
        Material sapling = Material.getMaterial(tree.sapling);
        if (sapling == null) return null;
        return new Drop(sapling, fortuneChance(rate, tree == Tree.JUNGLE, tree == Tree.MANGROVE, fortune),
                fortuneChance(tree.vanillaRate, tree == Tree.JUNGLE, tree == Tree.MANGROVE, fortune));
    }

    static double fortuneChance(double rate, boolean jungle, boolean mangrove, int fortune) {
        if (mangrove || fortune <= 0) return rate;
        double multiplier = jungle ? switch (fortune) {
            case 1 -> 10.0 / 9;
            case 2 -> 1.25;
            case 3 -> 5.0 / 3;
            default -> 4;
        } : switch (fortune) {
            case 1 -> 1.25;
            case 2 -> 5.0 / 3;
            default -> 2;
        };
        return Math.min(100, rate * multiplier);
    }

    // Keep vanilla successes when increasing the rate. Only roll for the additional
    // probability among blocks that did not already produce a sapling.
    static double adjustedChance(double rate, double vanillaRate, boolean existingDrop) {
        if (existingDrop) return rate >= vanillaRate ? 100 : 100 * rate / vanillaRate;
        return rate <= vanillaRate ? 0 : 100 * (rate - vanillaRate) / (100 - vanillaRate);
    }

    private static boolean roll(Drop drop, boolean existingDrop) {
        return ThreadLocalRandom.current().nextDouble(100)
                < adjustedChance(drop.chance(), drop.vanillaChance(), existingDrop);
    }

    private static void spawnSapling(Location location, Drop drop) {
        // Keep the drop inside its source block across Bukkit versions. The offsets
        // used by World.dropItemNaturally changed from a block corner to its center.
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Location spawn = location.clone().add(random.nextDouble(0.25, 0.75),
                random.nextDouble(0.125, 0.625), random.nextDouble(0.25, 0.75));
        location.getWorld().dropItem(spawn, new ItemStack(drop.sapling()));
    }

    private boolean isLeafSapling(Item item, LeafBreak leaf) {
        return item.getItemStack().getType() == leaf.drop().sapling()
                && item.getLocation().getBlockX() == leaf.location().getBlockX()
                && item.getLocation().getBlockY() == leaf.location().getBlockY()
                && item.getLocation().getBlockZ() == leaf.location().getBlockZ();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent event) {
        breaking.remove();
        if (event.isCancelled() || Tree.fromLeaves(event.getBlock().getType()) == null) return;
        // A player breaking these leaves takes precedence over a pending decay observation.
        decaying.remove(event.getBlock().getLocation());
        exploding.remove(event.getBlock().getLocation());
        if (!event.isDropItems()) return;
        GameMode mode = event.getPlayer().getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return;

        ItemStack tool = event.getPlayer().getInventory().getItemInMainHand();
        if (tool.getType() == Material.SHEARS || tool.containsEnchantment(Enchantment.SILK_TOUCH)) return;
        Drop drop = customDrop(event.getBlock(), tool.getEnchantmentLevel(ServerApi.FORTUNE));
        if (drop != null) {
            breaking.set(new LeafBreak(event.getPlayer().getUniqueId(), event.getBlock().getLocation(),
                    event.getBlock().getType(), drop));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrops(BlockDropItemEvent event) {
        LeafBreak leaf = breaking.get();
        breaking.remove();
        if (leaf == null || event.isCancelled() || !leaf.player().equals(event.getPlayer().getUniqueId())
                || !leaf.location().equals(event.getBlock().getLocation())
                || leaf.leaves() != event.getBlockState().getType()) return;

        Drop drop = leaf.drop();
        boolean existingDrop = event.getItems().stream().anyMatch(item -> isLeafSapling(item, leaf));
        if (existingDrop) {
            if (!roll(drop, true)) event.getItems().removeIf(item -> isLeafSapling(item, leaf));
        } else if (roll(drop, false)) {
            // Bukkit allows removal from this list, but adding new drops is not supported on
            // older Spigot. Spawn on the owning region after all handlers have run.
            Location location = leaf.location();
            plugin.getTasks().later(location, () -> {
                if (!event.isCancelled() && location.getWorld().isChunkLoaded(location.getBlockX() >> 4,
                        location.getBlockZ() >> 4)) {
                    spawnSapling(location, drop);
                }
            }, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        Block block = event.getBlock();
        Drop drop = customDrop(block, 0);
        if (drop == null) return;

        // Vanilla and fast-decay plugins perform the actual block removal and emit
        // their own loot after this event. Observe those drops for just this tick.
        Location location = block.getLocation();
        LeafDecay decay = new LeafDecay(event, drop);
        decaying.put(location, decay);
        plugin.getTasks().later(location, () -> finishDecay(location, decay), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTntExplosion(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed) && !(event.getEntity() instanceof ExplosiveMinecart)) return;
        double yield = Math.min(1, event.getYield());
        if (!(yield > 0)) return;

        Map<Material, ExplosionDrop> groups = new HashMap<>();
        for (Block block : event.blockList()) {
            Drop drop = customDrop(block, 0);
            if (drop == null) continue;
            Drop scaled = new Drop(drop.sapling(), drop.chance() * yield, drop.vanillaChance() * yield);
            groups.computeIfAbsent(drop.sapling(), ignored -> new ExplosionDrop(event, scaled))
                    .leaves.add(block.getLocation());
        }
        if (groups.isEmpty()) return;

        // Planted saplings can be included in the same aggregated stack. Track their
        // origins so they aren't mistaken for saplings generated by leaf loot tables.
        for (Block block : event.blockList()) {
            Material material = block.getType();
            if (material.name().startsWith("POTTED_")) material = Material.getMaterial(material.name().substring(7));
            ExplosionDrop group = groups.get(material);
            if (group != null) group.plants.add(block.getLocation());
        }
        for (ExplosionDrop group : groups.values()) {
            // With full explosion drops, each destroyed sapling plant yields one item.
            // For a reduced explosion yield the merged stack cannot identify these items.
            if (yield == 1) group.saplings.set(-group.plants.size());
            for (Location location : group.plants) {
                exploding.put(location, group);
                plugin.getTasks().later(location, () -> exploding.remove(location, group), 1);
            }
            for (Location location : group.leaves) {
                decaying.remove(location);
                exploding.put(location, group);
                plugin.getTasks().later(location, () -> finishExplosion(location, group), 1);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (decaying.isEmpty() && exploding.isEmpty()) return;
        Item item = event.getEntity();
        if (item.getThrower() != null) return;
        Location spawn = event.getLocation();
        Location location = new Location(spawn.getWorld(), spawn.getBlockX(), spawn.getBlockY(), spawn.getBlockZ());
        ExplosionDrop explosion = exploding.get(location);
        if (explosion != null && !explosion.event.isCancelled()
                && item.getItemStack().getType() == explosion.drop.sapling()) {
            adjustExplosionStack(event, explosion);
            return;
        }

        LeafDecay decay = decaying.get(location);
        if (decay == null || decay.event.isCancelled()
                || item.getItemStack().getType() != decay.drop.sapling()) return;

        // Record even a cancelled item spawn so a protection plugin cannot have its
        // decision bypassed by an additional sapling on the next tick.
        decay.sawSapling = true;
        if (!decay.keepSapling) event.setCancelled(true);
    }

    private void finishDecay(Location location, LeafDecay decay) {
        if (!decaying.remove(location, decay) || decay.event.isCancelled() || decay.sawSapling
                || !roll(decay.drop, false)) return;
        if (removed(location)) spawnSapling(location, decay.drop);
    }

    private void adjustExplosionStack(ItemSpawnEvent event, ExplosionDrop explosion) {
        ItemStack stack = event.getEntity().getItemStack();
        int amount = stack.getAmount();
        int previous = explosion.saplings.getAndAdd(amount);
        if (explosion.drop.chance() >= explosion.drop.vanillaChance()) return;
        // With partial explosion drops, keep merged plant items intact because their
        // individual origin cannot be determined from Bukkit's ItemSpawnEvent.
        if (!explosion.plants.isEmpty() && explosion.event.getYield() < 1) return;
        int kept = Math.min(amount, Math.max(0, -previous));
        for (int i = kept; i < amount; i++) {
            if (roll(explosion.drop, true)) kept++;
        }
        if (kept == 0) event.setCancelled(true);
        else if (kept < amount) {
            stack.setAmount(kept);
            event.getEntity().setItemStack(stack);
        }
    }

    private void finishExplosion(Location location, ExplosionDrop explosion) {
        if (!exploding.remove(location, explosion) || explosion.event.isCancelled() || !removed(location)) return;
        // Match every original sapling to one destroyed leaf before rolling for the
        // remaining leaves. The atomic count also supports separate Folia regions.
        if (explosion.saplings.getAndUpdate(count -> Math.max(0, count - 1)) > 0) return;
        if (roll(explosion.drop, false)) spawnSapling(location, explosion.drop);
    }

    private boolean removed(Location location) {
        if (!location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                || !Boolean.TRUE.equals(location.getWorld().getGameRuleValue(ServerApi.BLOCK_DROPS))) return false;
        Material type = location.getBlock().getType();
        return type.isAir() || type == Material.WATER || type == Material.FIRE;
    }
}
