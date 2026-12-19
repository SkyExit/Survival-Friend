package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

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

    private record Drop(Material sapling, double chance) { }
    private record LeafBreak(UUID player, Location location, Material leaves, Drop drop) { }

    private final SF plugin;
    // Break and drop events occur on the same thread, including on Folia. Snapshot Fortune
    // before the tool takes damage (it may break during the last use).
    private final ThreadLocal<LeafBreak> breaking = new ThreadLocal<>();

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
        return new Drop(sapling, fortuneChance(rate, tree == Tree.JUNGLE, tree == Tree.MANGROVE, fortune));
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

    private boolean roll(Drop drop) {
        return ThreadLocalRandom.current().nextDouble(100) < drop.chance();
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
        if (event.isCancelled() || !event.isDropItems()) return;
        GameMode mode = event.getPlayer().getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return;
        if (Tree.fromLeaves(event.getBlock().getType()) == null) return;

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
        if (!roll(drop)) {
            event.getItems().removeIf(item -> isLeafSapling(item, leaf));
        } else if (event.getItems().stream().noneMatch(item -> isLeafSapling(item, leaf))) {
            // Bukkit allows removal from this list, but adding new drops is not supported on
            // older Spigot. Spawn on the owning region after all handlers have run.
            Location location = leaf.location();
            plugin.getTasks().later(location, () -> {
                if (!event.isCancelled() && location.getWorld().isChunkLoaded(location.getBlockX() >> 4,
                        location.getBlockZ() >> 4)) {
                    location.getWorld().dropItemNaturally(location, new ItemStack(drop.sapling()));
                }
            }, 1);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        Block block = event.getBlock();
        Drop drop = customDrop(block, 0);
        if (drop == null) return;

        // The decay event has no mutable loot list. Use Minecraft's own loot table for the
        // other drops, substitute only the tree's sapling, and restore waterlogged fluid.
        var drops = new ArrayList<>(block.getDrops());
        drops.removeIf(item -> item.getType() == drop.sapling());
        if (roll(drop)) drops.add(new ItemStack(drop.sapling()));
        Material replacement = block.getBlockData() instanceof Waterlogged water && water.isWaterlogged()
                ? Material.WATER : Material.AIR;
        event.setCancelled(true);
        Location location = block.getLocation();
        for (ItemStack item : drops) block.getWorld().dropItemNaturally(location, item);
        block.setType(replacement);
    }
}
