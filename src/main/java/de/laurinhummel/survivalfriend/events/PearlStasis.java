package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.commands.MenuSF;
import de.laurinhummel.survivalfriend.compat.ServerPlatform;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import de.laurinhummel.survivalfriend.managers.StasisChunkTickets;
import de.laurinhummel.survivalfriend.managers.StasisStore;
import de.laurinhummel.survivalfriend.managers.StasisStore.Chamber;
import de.laurinhummel.survivalfriend.managers.StasisStore.RestingCollisions;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.BubbleColumn;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.data.type.Tripwire;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/** Persistent Folia stasis chambers, adapted from PearlStasisFix's placeholder approach. */
public final class PearlStasis implements Listener, AutoCloseable {
    private static final long LOGOUT_TICKET_TIMEOUT_TICKS = 40L;
    private static final double ITEM_HALF_WIDTH = 0.125;
    private static final double ITEM_HEIGHT = 0.25;
    private static final int[][] HORIZONTAL_OFFSETS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private record Detection(boolean bubbles, int bubbleTicks, int touchTicks, Set<Material> mediums) { }
    private record Settings(int entityRadius, int blockRadius, double height, Detection detection,
                            int maxChambersPerPlayer, int maxChunksTotal, boolean unloadOnLogout) { }
    private record ChunkPos(String world, int x, int z) { }

    private final SF plugin;
    private final BooleanSupplier foliaCheck;
    private volatile Settings settings;
    private final StasisStore store;
    private final StasisChunkTickets tickets;
    private final NamespacedKey chamberKey;
    private final Map<UUID, Chamber> chambers = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> ownerCounts = new HashMap<>();
    private final Map<ChunkPos, Integer> reservedChunks = new HashMap<>();
    private final Map<UUID, Flight> flights = new ConcurrentHashMap<>();
    private final Map<UUID, ParkedPearl> active = new ConcurrentHashMap<>();
    private final Map<UUID, Object> restoring = new HashMap<>();
    private final Set<UUID> teleporting = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Object> quitting = new ConcurrentHashMap<>();
    private volatile boolean running;
    private volatile boolean closed;
    private volatile long generation;

    public PearlStasis(SF plugin) {
        this(plugin, ServerPlatform::isFolia);
    }

    public PearlStasis(SF plugin, BooleanSupplier foliaCheck) {
        this.plugin = plugin;
        this.foliaCheck = foliaCheck;
        settings = loadSettings();
        chamberKey = new NamespacedKey(plugin, "pearl-stasis-chamber");
        store = new StasisStore(plugin);
        tickets = new StasisChunkTickets(plugin);
        synchronized (store) {
            store.load().forEach(chamber -> reserveChamberLocked(chamber, chamberChunks(chamber, settings.blockRadius)));
        }
    }

    private Settings loadSettings() {
        return ConfigAccess.read(plugin, config -> {
            String path = "pearl-stasis.";
            Set<Material> mediums = EnumSet.noneOf(Material.class);
            if (config.getBoolean(path + "detection.honey-blocks", true)) mediums.add(Material.HONEY_BLOCK);
            for (String name : config.getStringList(path + "detection.extra-blocks")) {
                Material material = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
                if (material != null && material.isBlock() && !material.isAir()) mediums.add(material);
                else plugin.getLogger().warning("Ignoring invalid pearl stasis medium: " + name);
            }
            double height = config.getDouble(path + "dummy-height", 0.87);
            Detection detection = new Detection(config.getBoolean(path + "detection.bubble-columns", true),
                    Math.max(1, config.getInt(path + "detection.min-ticks-bubble-column", 2)),
                    Math.max(1, config.getInt(path + "detection.min-ticks-touch-medium", 10)),
                    Set.copyOf(mediums));
            int entityRadius = Math.max(0, Math.min(8, config.getInt(path + "entity-ticking-radius", 0)));
            // A level 31 ticket always propagates level 32 to the next ring.
            int blockRadius = Math.max(entityRadius + 1, Math.min(9, config.getInt(path + "block-ticking-radius", 1)));
            return new Settings(entityRadius, blockRadius,
                    Double.isFinite(height) ? Math.max(0, Math.min(0.99, height)) : 0.87, detection,
                    Math.max(1, config.getInt(path + "max-chambers-per-player", 2)),
                    Math.max(1, config.getInt(path + "max-chunks-total", 180)),
                    config.getBoolean(path + "unload-on-logout", true));
        });
    }

    private boolean isFeatureEnabled() {
        return foliaCheck.getAsBoolean() && ConfigAccess.read(plugin,
                config -> config.getBoolean("enabled") && config.getBoolean(MenuSF.MenuItems.PEARL_STASIS.getPath()));
    }

    public synchronized void refresh() {
        boolean enabled = !closed && isFeatureEnabled() && tickets.available();
        if (running == enabled) return;
        synchronized (store) {
            running = enabled;
            generation++;
            flights.clear();
        }
        if (enabled) {
            chambers.values().stream().filter(this::shouldBeActive).forEach(this::resume);
        } else {
            restoring.clear();
            for (UUID id : active.keySet()) removePlaceholder(id);
            tickets.clear();
        }
    }

    public synchronized void reload() {
        Settings previous = settings;
        Settings next = loadSettings();
        synchronized (store) {
            settings = next;
            if (previous.blockRadius != next.blockRadius) {
                reservedChunks.clear();
                for (Chamber chamber : chambers.values()) reserveChunksLocked(chamberChunks(chamber, next.blockRadius));
            }
        }
        refresh();
        if (!enabled()) return;
        for (Chamber chamber : chambers.values()) {
            if (shouldBeActive(chamber)) resume(chamber);
            else {
                restoring.remove(chamber.id);
                removePlaceholder(chamber.id);
                World world = Bukkit.getWorld(chamber.world);
                if (previous.unloadOnLogout && world != null && tickets.isHeld(chamber.id)) {
                    // Resize tickets that are still in their logout grace period.
                    tickets.acquire(chamber.id, chamber.location(world, next.height), next.entityRadius, next.blockRadius);
                } else tickets.release(chamber.id);
            }
        }
    }

    private boolean enabled() {
        return running && !closed;
    }

    private boolean shouldBeActive(Chamber chamber) {
        if (!enabled()) return false;
        if (!settings.unloadOnLogout) return true;
        return !quitting.containsKey(chamber.owner) && Bukkit.getPlayer(chamber.owner) != null;
    }

    private Set<ChunkPos> chamberChunks(Chamber chamber, int radius) {
        Set<ChunkPos> chunks = new HashSet<>();
        int centerChunkX = Location.locToBlock(chamber.x) >> 4;
        int centerChunkZ = Location.locToBlock(chamber.z) >> 4;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                chunks.add(new ChunkPos(chamber.world, centerChunkX + dx, centerChunkZ + dz));
            }
        }
        return chunks;
    }

    private void reserveChamberLocked(Chamber chamber, Set<ChunkPos> chunks) {
        chambers.put(chamber.id, chamber);
        ownerCounts.merge(chamber.owner, 1, Integer::sum);
        reserveChunksLocked(chunks);
    }

    private void reserveChunksLocked(Set<ChunkPos> chunks) {
        for (ChunkPos chunk : chunks) {
            reservedChunks.merge(chunk, 1, Integer::sum);
        }
    }

    private void unreserveChamberLocked(Chamber chamber, Set<ChunkPos> chunks) {
        chambers.remove(chamber.id, chamber);
        ownerCounts.computeIfPresent(chamber.owner, (owner, count) -> count > 1 ? count - 1 : null);
        for (ChunkPos chunk : chunks) {
            reservedChunks.computeIfPresent(chunk, (pos, count) -> count > 1 ? count - 1 : null);
        }
    }

    private boolean saveChambers() {
        synchronized (store) {
            return store.save(chambers.values());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onThrow(ProjectileLaunchEvent event) {
        if (!enabled() || !(event.getEntity() instanceof EnderPearl pearl)
                || !(pearl.getShooter() instanceof Player player)) return;
        Flight flight = new Flight(pearl, player.getUniqueId(), generation);
        if (flights.putIfAbsent(pearl.getUniqueId(), flight) == null) flight.schedule();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent event) {
        if (!enabled() || event.getHitBlock() == null) return;
        Flight flight = flights.get(event.getEntity().getUniqueId());
        if (flight != null && flight.armed && flight.detection.equals(settings.detection)
                && flight.inColumn(flight.pearl.getLocation())
                && flight.capture(flight.anchor())) event.setCancelled(true);
    }

    private final class Flight implements Runnable {
        private final EnderPearl pearl;
        private final UUID owner;
        private final UUID id;
        private final long session;
        private Detection detection;
        private int dwell, medium, fallTicks;
        private double highestY;
        private Location peak, fluid;
        private boolean armed;

        private Flight(EnderPearl pearl, UUID owner, long session) {
            this.pearl = pearl;
            this.owner = owner;
            this.id = pearl.getUniqueId();
            this.session = session;
        }

        private void schedule() {
            plugin.getTasks().later(pearl, this, () -> flights.remove(id, this), 1L);
        }

        @Override public void run() {
            if (!enabled() || generation != session || flights.get(id) != this || !pearl.isValid()) {
                flights.remove(id, this);
                return;
            }
            Location location = pearl.getLocation();
            Block block = ownedBlock(location);
            if (block == null) { schedule(); return; }
            Detection current = settings.detection;
            if (!current.equals(detection) || (armed && !inColumn(location))) {
                detection = current;
                armed = false;
                dwell = 0;
                fallTicks = 0;
                fluid = null;
            }
            if (!armed) {
                int detected = medium(block, detection);
                if (detected == 0 || medium != detected) dwell = 0;
                medium = detected;
                int required = detected == 1 ? detection.bubbleTicks : detection.touchTicks;
                if (detected != 0 && ++dwell >= required) {
                    armed = true;
                    highestY = location.getY();
                    peak = location.clone();
                    if (isFluid(block)) fluid = location.clone();
                }
            } else {
                Block ceiling = ownedBlock(location.clone().add(0, 1, 0));
                if (ceiling != null && ceiling.getType().isSolid()
                        && !(ceiling.getBlockData() instanceof TrapDoor trapDoor && trapDoor.isOpen())) {
                    capture(location);
                } else {
                    boolean submerged = isFluid(block);
                    if (submerged) fluid = location.clone();
                    if (submerged || location.getY() >= highestY - 0.02) {
                        if (location.getY() > highestY) { highestY = location.getY(); peak = location.clone(); }
                        fallTicks = 0;
                    } else if (++fallTicks >= 3) {
                        capture(anchor());
                    }
                }
            }
            if (flights.get(id) == this) schedule();
        }

        private boolean inColumn(Location location) {
            return peak.getWorld() == location.getWorld()
                    && peak.getBlockX() == location.getBlockX() && peak.getBlockZ() == location.getBlockZ();
        }

        private Location anchor() {
            Location anchor = (fluid == null ? peak : fluid).clone();
            if (fluid != null) {
                for (int i = 0; i < 64; i++) {
                    Block above = ownedBlock(anchor.clone().add(0, 1, 0));
                    if (above == null || !isFluid(above)) break;
                    anchor.add(0, 1, 0);
                }
            }
            return anchor;
        }

        private boolean capture(Location location) {
            Chamber chamber;
            String rejection = null;
            synchronized (store) {
                // Reserve quota only once the pearl has reached the point where it would be parked.
                Settings current = settings;
                if (!enabled() || generation != session || !detection.equals(current.detection)
                        || !flights.remove(id, this) || chambers.containsKey(id)) return false;
                // Bubble columns can hold a pearl against a neighboring tripwire at the block edge.
                double x = medium == 1 ? location.getX() : location.getBlockX() + 0.5;
                double z = medium == 1 ? location.getZ() : location.getBlockZ() + 0.5;
                Location anchor = new Location(location.getWorld(), x, location.getBlockY() + current.height, z);
                chamber = new Chamber(id, owner, anchor);
                if (ownerCounts.getOrDefault(owner, 0) >= current.maxChambersPerPlayer) {
                    rejection = "You can only have " + current.maxChambersPerPlayer
                            + " pearl stasis chambers. Folia has no built-in stasis support, "
                            + "so this stays a regular Folia ender pearl.";
                } else {
                    Set<ChunkPos> needed = chamberChunks(chamber, current.blockRadius);
                    int additional = 0;
                    for (ChunkPos chunk : needed) {
                        if (!reservedChunks.containsKey(chunk)) additional++;
                    }
                    if (reservedChunks.size() + additional > current.maxChunksTotal) {
                        rejection = "The server's pearl stasis chunk limit has been reached.";
                    } else {
                        reserveChamberLocked(chamber, needed);
                        if (!store.save(chambers.values())) {
                            unreserveChamberLocked(chamber, needed);
                            rejection = "Could not save your pearl stasis chamber.";
                        }
                    }
                }
            }
            if (rejection != null) {
                String message = rejection;
                Player player = Bukkit.getPlayer(owner);
                if (player != null) plugin.getTasks().execute(player, () -> player.sendMessage(ChatColor.RED + message));
                return false;
            }
            pearl.remove();
            resume(chamber);
            return true;
        }
    }

    private int medium(Block block, Detection detection) {
        if (detection.bubbles && block.getType() == Material.BUBBLE_COLUMN
                && block.getBlockData() instanceof BubbleColumn column && !column.isDrag()) return 1;
        if (detection.mediums.contains(block.getType())) return 2;
        Location location = block.getLocation();
        for (int[] offset : HORIZONTAL_OFFSETS) {
            Block adjacent = ownedBlock(location.clone().add(offset[0], 0, offset[1]));
            if (adjacent != null && detection.mediums.contains(adjacent.getType())) return 2;
        }
        return 0;
    }

    private boolean isFluid(Block block) {
        return block.getType() == Material.WATER || block.getType() == Material.BUBBLE_COLUMN;
    }

    private Block ownedBlock(Location location) {
        World world = location.getWorld();
        if (location.getY() < world.getMinHeight() || location.getY() >= world.getMaxHeight()
                || !plugin.getTasks().owns(location)) return null;
        return location.getBlock();
    }

    private synchronized void resume(Chamber chamber) {
        if (!shouldBeActive(chamber) || chambers.get(chamber.id) != chamber) return;
        World world = Bukkit.getWorld(chamber.world);
        if (world == null || chamber.y < world.getMinHeight() || chamber.y >= world.getMaxHeight()) return;
        Settings current = settings;
        Location chunkLocation = chamber.location(world, current.height);
        tickets.acquire(chamber.id, chunkLocation, current.entityRadius, current.blockRadius);
        if (active.containsKey(chamber.id) || restoring.containsKey(chamber.id)) return;
        Object attempt = new Object();
        restoring.put(chamber.id, attempt);
        plugin.getTasks().at(chunkLocation, () -> {
            synchronized (this) {
                if (restoring.get(chamber.id) != attempt || !shouldBeActive(chamber)
                        || chambers.get(chamber.id) != chamber || active.containsKey(chamber.id)) return;
                Location anchor = chamber.location(world, settings.height);
                for (Entity entity : anchor.getChunk().getEntities()) {
                    if (entity instanceof Item item && chamber.id.equals(chamberId(item))) {
                        attach(item, chamber);
                        return;
                    }
                }
                Item item = world.dropItem(placeholderLocation(anchor), new ItemStack(Material.ENDER_PEARL), dropped -> {
                    dropped.getPersistentDataContainer().set(chamberKey, PersistentDataType.STRING, chamber.id.toString());
                });
                attach(item, chamber);
            }
        }).whenComplete((ignored, error) -> {
            synchronized (this) {
                if (!restoring.remove(chamber.id, attempt) || error == null) return;
                plugin.getLogger().warning("Could not restore pearl stasis chamber " + chamber.id + ": " + error.getMessage());
                plugin.getTasks().later(chunkLocation, () -> resume(chamber), 20L);
            }
        });
    }

    private Location placeholderLocation(Location anchor) {
        BoundingBox item = new BoundingBox(anchor.getX() - ITEM_HALF_WIDTH, anchor.getY(), anchor.getZ() - ITEM_HALF_WIDTH,
                anchor.getX() + ITEM_HALF_WIDTH, anchor.getY() + ITEM_HEIGHT, anchor.getZ() + ITEM_HALF_WIDTH);
        for (int x = Location.locToBlock(item.getMinX()); x <= Location.locToBlock(item.getMaxX()); x++) {
            for (int y = Location.locToBlock(item.getMinY()); y <= Location.locToBlock(item.getMaxY()); y++) {
                for (int z = Location.locToBlock(item.getMinZ()); z <= Location.locToBlock(item.getMaxZ()); z++) {
                    Block block = ownedBlock(new Location(anchor.getWorld(), x, y, z));
                    if (block == null || block.getType() != Material.TRIPWIRE
                            || !(block.getBlockData() instanceof Tripwire wire) || !wire.isAttached() || wire.isDisarmed()) continue;
                    BoundingBox shape = block.getBoundingBox();
                    if (item.overlaps(shape)) {
                        // Raise the item's feet out of the bubble column so it stays in the wire during native rechecks.
                        return anchor.clone().add(0, Math.max(0, shape.getMinY() + 0.001 - anchor.getY()), 0);
                    }
                }
            }
        }
        return anchor;
    }

    private UUID chamberId(Entity entity) {
        if (!(entity instanceof Item)) return null;
        String value = entity.getPersistentDataContainer().get(chamberKey, PersistentDataType.STRING);
        if (value == null) return null;
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private void attach(Item item, Chamber chamber) {
        ParkedPearl parked = new ParkedPearl(item, chamber);
        ParkedPearl existing = active.putIfAbsent(chamber.id, parked);
        if (existing != null) { if (!existing.item.getUniqueId().equals(item.getUniqueId())) item.remove(); return; }
        item.setGravity(false);
        item.setVelocity(new Vector());
        item.setPickupDelay(Integer.MAX_VALUE);
        item.setUnlimitedLifetime(true);
        item.setInvulnerable(true);
        item.setSilent(true);
        item.setPersistent(true);
        if (plugin.getTasks().owns(parked.anchor)) parked.checkCollisions();
        parked.schedule();
        if (chamber.pending) trigger(chamber);
    }

    private void removePlaceholder(UUID id) {
        ParkedPearl parked = active.remove(id);
        if (parked == null) return;
        plugin.getTasks().execute(parked.item, () -> {
            ParkedPearl current = active.get(id);
            if (current == null || current.item != parked.item) parked.item.remove();
        });
    }

    private final class ParkedPearl implements Runnable {
        private final Item item;
        private final Chamber chamber;
        private final World world;
        private Location anchor;
        private Location position;
        private double height;
        private Set<Integer> previousCollisions;
        private boolean actuatorOverlapping;
        private int age;

        private ParkedPearl(Item item, Chamber chamber) {
            this.item = item;
            this.chamber = chamber;
            this.world = item.getWorld();
            updateAnchor();
            if (plugin.getTasks().owns(anchor)) position = placeholderLocation(anchor);
        }

        private void updateAnchor() {
            double next = settings.height;
            if (anchor != null && height == next) return;
            height = next;
            anchor = chamber.location(world, height);
            position = anchor;
            RestingCollisions stored = chamber.restingCollisions;
            previousCollisions = stored != null && stored.y() == anchor.getY() ? stored.blocks() : null;
            actuatorOverlapping = false;
            age = 0;
        }

        private void schedule() { plugin.getTasks().later(item, this, () -> active.remove(chamber.id, this), 1L); }

        @Override public void run() {
            if (!shouldBeActive(chamber) || active.get(chamber.id) != this) {
                if (active.remove(chamber.id, this)) item.remove();
                return;
            }
            // Folia can run an entity task while its asynchronous teleport is in transit.
            // isValid() is temporarily false then; it does not mean the chamber was consumed.
            if (!item.isValid()) { schedule(); return; }
            updateAnchor();
            if (plugin.getTasks().owns(anchor)) {
                if (age % 10 == 0) position = placeholderLocation(anchor);
                checkCollisions();
            }
            item.setVelocity(new Vector());
            if (item.getWorld() != world || item.getLocation().distanceSquared(position) > 0.0001) {
                plugin.getTasks().teleport(item, position).whenComplete((success, error) -> schedule());
                // Resume only after arrival, so the next task cannot abandon a pearl in transit.
                return;
            }
            schedule();
        }

        private void checkCollisions() {
            BoundingBox pearl = new BoundingBox(anchor.getX() - 0.2, anchor.getY() - 0.2, anchor.getZ() - 0.2,
                    anchor.getX() + 0.2, anchor.getY() + 0.8, anchor.getZ() + 0.2);
            // Check before the restored item powers tripwire and changes the actuator's state.
            boolean overlapping = overlapsActuator(anchor, pearl);
            if (overlapping && !actuatorOverlapping) trigger(chamber);
            actuatorOverlapping = overlapping;
            int minAge = previousCollisions == null ? 10 : 2;
            if (++age >= minAge && age % 2 == 0) {
                Set<Integer> collisions = collisions(anchor, pearl);
                if (previousCollisions == null) {
                    previousCollisions = collisions;
                    synchronized (store) {
                        if (active.get(chamber.id) == this && chambers.get(chamber.id) == chamber) {
                            chamber.restingCollisions = new RestingCollisions(anchor.getY(), Set.copyOf(collisions));
                            store.save(chambers.values());
                        }
                    }
                } else {
                    if (!previousCollisions.containsAll(collisions)) trigger(chamber);
                    previousCollisions = collisions;
                }
            }
        }
    }

    private boolean overlapsActuator(Location anchor, BoundingBox pearl) {
        for (int x = Location.locToBlock(pearl.getMinX()); x <= Location.locToBlock(pearl.getMaxX()); x++) {
            for (int y = Location.locToBlock(pearl.getMinY()); y <= Location.locToBlock(pearl.getMaxY()); y++) {
                for (int z = Location.locToBlock(pearl.getMinZ()); z <= Location.locToBlock(pearl.getMaxZ()); z++) {
                    Block block = ownedBlock(new Location(anchor.getWorld(), x, y, z));
                    if (block == null) continue;
                    boolean actuator = block.getType() == Material.PISTON_HEAD
                            || block.getBlockData() instanceof TrapDoor trapDoor && !trapDoor.isOpen();
                    if (actuator && block.getBoundingBox().overlaps(pearl)) return true;
                }
            }
        }
        return false;
    }

    private Set<Integer> collisions(Location anchor, BoundingBox pearl) {
        Set<Integer> collisions = new HashSet<>();
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            Block block = ownedBlock(anchor.clone().add(x, y, z));
            if (block != null && block.getType().isSolid() && block.getBoundingBox().overlaps(pearl)
                    && !(block.getBlockData() instanceof TrapDoor)) {
                collisions.add((x + 1) * 9 + (y + 1) * 3 + z + 1);
            }
        }
        return collisions;
    }

    private synchronized void trigger(Chamber chamber) {
        synchronized (store) {
            if (!enabled() || chambers.get(chamber.id) != chamber || teleporting.contains(chamber.id)) return;
            if (!chamber.pending) {
                chamber.pending = true;
                store.save(chambers.values());
            }
        }
        Player owner = Bukkit.getPlayer(chamber.owner);
        if (owner == null || quitting.containsKey(chamber.owner)) return;
        teleporting.add(chamber.id);
        plugin.getTasks().execute(owner, () -> {
            if (!enabled() || !owner.isOnline() || owner.isDead()
                    || quitting.containsKey(chamber.owner) || chambers.get(chamber.id) != chamber) {
                teleporting.remove(chamber.id);
                return;
            }
            World world = Bukkit.getWorld(chamber.world);
            if (world == null) { teleporting.remove(chamber.id); return; }
            Location destination = chamber.location(world, settings.height);
            destination.setYaw(owner.getLocation().getYaw());
            destination.setPitch(owner.getLocation().getPitch());
            plugin.getTasks().teleport(owner, destination).whenComplete((success, error) -> {
                if (Boolean.TRUE.equals(success)) consume(chamber);
                else {
                    synchronized (store) {
                        chamber.pending = false;
                        store.save(chambers.values());
                    }
                    resume(chamber);
                    plugin.getTasks().execute(owner, () -> owner.sendMessage(ChatColor.RED
                            + "The stasis teleport failed. Your pearl is still available."));
                }
                teleporting.remove(chamber.id);
            });
        }, () -> teleporting.remove(chamber.id));
    }

    private synchronized void consume(Chamber chamber) {
        synchronized (store) {
            if (chambers.get(chamber.id) != chamber) return;
            unreserveChamberLocked(chamber, chamberChunks(chamber, settings.blockRadius));
            store.save(chambers.values());
        }
        restoring.remove(chamber.id);
        removePlaceholder(chamber.id);
        tickets.release(chamber.id);
    }

    private void trigger(Entity entity) {
        UUID id = chamberId(entity);
        if (id != null) {
            Chamber chamber = chambers.get(id);
            if (chamber != null) trigger(chamber);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (chamberId(event.getRightClicked()) == null) return;
        event.setCancelled(true);
        trigger(event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (chamberId(event.getEntity()) == null) return;
        event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent) trigger(event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (chamberId(event.getItem()) == null) return;
        event.setCancelled(true);
        if (event.getEntity() instanceof Player) trigger(event.getItem());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (chamberId(event.getItem()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        if (chamberId(event.getEntity()) != null || chamberId(event.getTarget()) != null) event.setCancelled(true);
    }

    @EventHandler public synchronized void onQuit(PlayerQuitEvent event) {
        UUID owner = event.getPlayer().getUniqueId();
        Object token = new Object();
        quitting.put(owner, token);
        if (!enabled() || !settings.unloadOnLogout) return;
        for (Chamber chamber : chambers.values()) {
            if (!chamber.owner.equals(owner)) continue;
            restoring.remove(chamber.id);
            removePlaceholder(chamber.id);
            if (!tickets.isHeld(chamber.id)) continue;
            World world = Bukkit.getWorld(chamber.world);
            if (world == null) {
                tickets.release(chamber.id);
                continue;
            }
            plugin.getTasks().later(chamber.location(world, settings.height), () -> {
                synchronized (this) {
                    if (closed || quitting.get(owner) != token || shouldBeActive(chamber)) return;
                    tickets.release(chamber.id);
                }
            }, LOGOUT_TICKET_TIMEOUT_TICKS);
        }
    }

    @EventHandler public synchronized void onJoin(PlayerJoinEvent event) {
        UUID owner = event.getPlayer().getUniqueId();
        quitting.remove(owner);
        if (!enabled()) return;
        for (Chamber chamber : chambers.values()) {
            if (!chamber.owner.equals(owner)) continue;
            resume(chamber);
            if (chamber.pending) trigger(chamber);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        if (!enabled()) return;
        Player player = event.getPlayer();
        UUID owner = player.getUniqueId();
        plugin.getTasks().later(player, () -> chambers.values().stream()
                .filter(chamber -> chamber.owner.equals(owner) && chamber.pending)
                .forEach(this::trigger));
    }

    @EventHandler public void onWorldLoad(WorldLoadEvent event) {
        if (!enabled()) return;
        chambers.values().stream()
                .filter(chamber -> chamber.world.equals(event.getWorld().getName()) && shouldBeActive(chamber))
                .forEach(this::resume);
    }

    @EventHandler public void onServerLoad(ServerLoadEvent event) {
        chambers.values().forEach(this::resume);
    }

    @EventHandler public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            UUID id = chamberId(entity);
            if (id == null || !(entity instanceof Item item)) continue;
            plugin.getTasks().execute(item, () -> {
                synchronized (this) {
                    Chamber chamber = chambers.get(id);
                    if (chamber == null || !shouldBeActive(chamber)) item.remove();
                    else {
                        World world = Bukkit.getWorld(chamber.world);
                        if (world == item.getWorld()) {
                            Settings current = settings;
                            tickets.acquire(id, chamber.location(world, current.height), current.entityRadius, current.blockRadius);
                            attach(item, chamber);
                        } else item.remove();
                    }
                }
            });
        }
    }

    int reservedChunkCount() {
        synchronized (store) {
            return reservedChunks.size();
        }
    }

    int chamberCount(UUID owner) {
        synchronized (store) {
            return ownerCounts.getOrDefault(owner, 0);
        }
    }

    int activeTicketChunkCount() {
        return tickets.activeChunkCount();
    }

    boolean hasActivePlaceholder(UUID chamberId) {
        return active.containsKey(chamberId);
    }

    @Override public synchronized void close() {
        synchronized (store) {
            closed = true;
            running = false;
            generation++;
            flights.clear();
        }
        restoring.clear();
        active.clear();
        tickets.clear();
        saveChambers();
    }
}
