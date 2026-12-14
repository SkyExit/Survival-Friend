package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.commands.MenuSF;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import de.laurinhummel.survivalfriend.managers.PermissionManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalExitEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.PluginManager;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

public class SoloPortalFarm implements Listener, AutoCloseable {
    private static final int MAX_PORTAL_SCAN_BLOCKS = 529;
    private static final int[][] CARDINAL_OFFSETS = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private record Settings(Set<EntityType> mobs, long protectionMillis, int maxMobsPerPortal) { }
    private record BlockCoord(int x, int y, int z) { }

    private final SF plugin;
    private final LongSupplier clock;
    private final NamespacedKey activeKey;
    private final NamespacedKey portalKey;
    private final NamespacedKey expiresKey;
    private final Map<String, Map<UUID, Long>> portals = new HashMap<>();
    private final Map<UUID, String> mobPortals = new HashMap<>();
    private final Map<UUID, ExpiryWatch> watchers = new ConcurrentHashMap<>();
    private volatile Set<EntityType> farmMobs = Set.of();
    private volatile Settings settings;
    private volatile boolean closed;

    public SoloPortalFarm(SF plugin) {
        this(plugin, System::currentTimeMillis);
    }

    public SoloPortalFarm(SF plugin, LongSupplier clock) {
        this.plugin = plugin;
        this.clock = clock;
        this.activeKey = new NamespacedKey(plugin, "spf-active");
        this.portalKey = new NamespacedKey(plugin, "spf-portal");
        this.expiresKey = new NamespacedKey(plugin, "spf-expires");
        reload();
    }

    public void start(PluginManager manager) {
        manager.registerEvents(this, plugin);
        try {
            Class<? extends org.bukkit.event.Event> addToWorld =
                    Class.forName("com.destroystokyo.paper.event.entity.EntityAddToWorldEvent")
                            .asSubclass(org.bukkit.event.Event.class);
            manager.registerEvent(addToWorld, this, EventPriority.MONITOR, (listener, event) -> {
                if (event instanceof EntityEvent entityEvent && entityEvent.getEntity() instanceof LivingEntity living) {
                    evaluateLoaded(living, true);
                }
            }, plugin, true);
        } catch (ClassNotFoundException ignored) {
            // Spigot uses EntitiesLoadEvent and EntityPortalExitEvent/EntityTeleportEvent instead.
        }
        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity living : world.getEntitiesByClass(LivingEntity.class)) {
                plugin.getTasks().execute(living, () -> evaluateLoaded(living, true));
            }
        }
    }

    public void reload() {
        settings = ConfigAccess.read(plugin, config -> {
            Set<EntityType> mobs = EnumSet.noneOf(EntityType.class);
            for (String name : config.getStringList("spf.mobs")) {
                try {
                    EntityType type = EntityType.valueOf(name.trim().toUpperCase(Locale.ROOT));
                    Class<?> entityClass = type.getEntityClass();
                    if (entityClass == null || !LivingEntity.class.isAssignableFrom(entityClass)
                            || Player.class.isAssignableFrom(entityClass) || type == EntityType.ARMOR_STAND) {
                        plugin.getLogger().warning("Ignoring non-mob spf.mobs entry: " + name);
                        continue;
                    }
                    mobs.add(type);
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("Unknown mob in spf.mobs: " + name);
                }
            }
            long protectionSeconds = Math.max(1L, config.getLong("spf.protection-seconds", 300L));
            int maxMobs = Math.max(1, config.getInt("spf.max-mobs-per-portal", 64));
            Set<EntityType> immutableMobs = Set.copyOf(mobs);
            farmMobs = immutableMobs;
            return new Settings(immutableMobs, protectionSeconds * 1000L, maxMobs);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityPortalEntry(EntityPortalEnterEvent event) {
        if (closed || !(event.getEntity() instanceof LivingEntity living)) return;

        PersistentDataContainer pdc = living.getPersistentDataContainer();
        Byte state = pdc.get(activeKey, PersistentDataType.BYTE);
        if (state != null) {
            if (state == (byte) 1) {
                evaluateLoaded(living, false);
            }
            // Do not extend expiry on repeated contact or re-protect an expired mob.
            return;
        }

        Settings current = settings;
        if (!current.mobs.contains(event.getEntityType())
                || !PermissionManager.checkEnabled(MenuSF.MenuItems.SOLO_PORTAL_FARM)) return;

        // Leave pre-existing persistence (nametags, item holders, unmarked v0.9.2 mobs) untouched.
        if (!living.getRemoveWhenFarAway()) return;

        String portalId = resolvePortalKey(event.getLocation());
        long now = clock.getAsLong();
        long expiresAt = now + current.protectionMillis;
        UUID mobId = living.getUniqueId();

        synchronized (portals) {
            Map<UUID, Long> portalMobs = portals.get(portalId);
            if (portalMobs != null) {
                pruneExpired(portalMobs, now);
                if (portalMobs.isEmpty()) {
                    portals.remove(portalId);
                    portalMobs = null;
                }
            }
            if (portalMobs != null && portalMobs.size() >= current.maxMobsPerPortal) return;
            if (portalMobs == null) {
                portalMobs = new HashMap<>();
                portals.put(portalId, portalMobs);
            }
            portalMobs.put(mobId, expiresAt);
            mobPortals.put(mobId, portalId);
        }

        // The event owns this entity on Folia. Set the flag before the portal copies it to its destination.
        pdc.set(activeKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(portalKey, PersistentDataType.STRING, portalId);
        pdc.set(expiresKey, PersistentDataType.LONG, expiresAt);
        living.setRemoveWhenFarAway(false);
        ensureWatcher(living, expiresAt, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        releaseSlot(id);
        watchers.remove(id);
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (closed) return;
        for (Entity entity : event.getEntities()) {
            if (!(entity instanceof LivingEntity living)) continue;
            plugin.getTasks().execute(living, () -> evaluateLoaded(living, true));
        }
    }

    @EventHandler
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) {
            watchers.remove(entity.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortalExit(EntityPortalExitEvent event) {
        if (!closed && event.getEntity() instanceof LivingEntity living) {
            plugin.getTasks().later(living, () -> evaluateLoaded(living, true));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityTeleport(EntityTeleportEvent event) {
        if (!closed && event.getEntity() instanceof LivingEntity living) {
            plugin.getTasks().later(living, () -> evaluateLoaded(living, true));
        }
    }

    private void evaluateLoaded(LivingEntity living, boolean replaceWatcher) {
        if (closed) return;
        PersistentDataContainer pdc = living.getPersistentDataContainer();
        Byte state = pdc.get(activeKey, PersistentDataType.BYTE);
        if (state == null || state != (byte) 1) return;

        Long expiresAt = pdc.get(expiresKey, PersistentDataType.LONG);
        String portalId = pdc.get(portalKey, PersistentDataType.STRING);
        if (expiresAt == null || portalId == null || clock.getAsLong() >= expiresAt) {
            expire(living);
            return;
        }

        UUID mobId = living.getUniqueId();
        synchronized (portals) {
            String previousPortal = mobPortals.put(mobId, portalId);
            if (previousPortal != null && !previousPortal.equals(portalId)) {
                Map<UUID, Long> oldMap = portals.get(previousPortal);
                if (oldMap != null) {
                    oldMap.remove(mobId);
                    if (oldMap.isEmpty()) portals.remove(previousPortal);
                }
            }
            portals.computeIfAbsent(portalId, ignored -> new HashMap<>()).putIfAbsent(mobId, expiresAt);
        }
        ensureWatcher(living, expiresAt, replaceWatcher);
    }

    private void expire(LivingEntity living) {
        PersistentDataContainer pdc = living.getPersistentDataContainer();
        Byte state = pdc.get(activeKey, PersistentDataType.BYTE);
        if (state == null || state != (byte) 1) return;

        pdc.set(activeKey, PersistentDataType.BYTE, (byte) 0);
        if (living.getCustomName() == null) {
            living.setRemoveWhenFarAway(true);
        }
        UUID id = living.getUniqueId();
        releaseSlot(id);
        watchers.remove(id);
    }

    private void ensureWatcher(LivingEntity living, long expiresAt, boolean replace) {
        if (closed) return;
        UUID id = living.getUniqueId();
        ExpiryWatch watch = new ExpiryWatch(living, expiresAt);
        if (replace) {
            watchers.put(id, watch);
            watch.schedule(delayTicks(expiresAt));
        } else if (watchers.putIfAbsent(id, watch) == null) {
            watch.schedule(delayTicks(expiresAt));
        }
    }

    private long delayTicks(long expiresAt) {
        long remainingMs = Math.max(0L, expiresAt - clock.getAsLong());
        return Math.max(1L, Math.min(200L, (remainingMs + 49L) / 50L));
    }

    private void releaseSlot(UUID mobId) {
        synchronized (portals) {
            String portalId = mobPortals.remove(mobId);
            if (portalId == null) return;
            Map<UUID, Long> portalMobs = portals.get(portalId);
            if (portalMobs != null) {
                portalMobs.remove(mobId);
                if (portalMobs.isEmpty()) portals.remove(portalId);
            }
        }
    }

    private void pruneExpired(Map<UUID, Long> portalMobs, long now) {
        Iterator<Map.Entry<UUID, Long>> it = portalMobs.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> entry = it.next();
            if (entry.getValue() <= now) {
                mobPortals.remove(entry.getKey());
                it.remove();
            }
        }
    }

    private String resolvePortalKey(Location location) {
        World world = location.getWorld();
        Block origin = findPortalBlock(location);
        if (origin == null) {
            return world.getUID() + ":BLOCK:" + location.getBlockX() + ":" + location.getBlockY() + ":" + location.getBlockZ();
        }
        Material portalType = origin.getType();
        int minX = origin.getX();
        int minY = origin.getY();
        int minZ = origin.getZ();
        Set<BlockCoord> visited = new HashSet<>();
        Queue<BlockCoord> queue = new ArrayDeque<>();
        BlockCoord start = new BlockCoord(minX, minY, minZ);
        visited.add(start);
        queue.add(start);

        while (!queue.isEmpty() && visited.size() < MAX_PORTAL_SCAN_BLOCKS) {
            BlockCoord current = queue.poll();
            if (current.x < minX || (current.x == minX && (current.y < minY || (current.y == minY && current.z < minZ)))) {
                minX = current.x;
                minY = current.y;
                minZ = current.z;
            }
            for (int[] offset : CARDINAL_OFFSETS) {
                int nx = current.x + offset[0];
                int ny = current.y + offset[1];
                int nz = current.z + offset[2];
                if (ny < world.getMinHeight() || ny >= world.getMaxHeight()) continue;
                BlockCoord neighbor = new BlockCoord(nx, ny, nz);
                if (visited.contains(neighbor)) continue;
                Location neighborLoc = new Location(world, nx, ny, nz);
                if (!plugin.getTasks().owns(neighborLoc)) continue;
                if (world.getBlockAt(nx, ny, nz).getType() == portalType) {
                    visited.add(neighbor);
                    queue.add(neighbor);
                }
            }
        }
        return world.getUID() + ":" + portalType.name() + ":" + minX + ":" + minY + ":" + minZ;
    }

    private Block findPortalBlock(Location location) {
        World world = location.getWorld();
        int bx = location.getBlockX();
        int by = location.getBlockY();
        int bz = location.getBlockZ();
        if (by >= world.getMinHeight() && by < world.getMaxHeight()) {
            Block direct = world.getBlockAt(bx, by, bz);
            if (isPortalMaterial(direct.getType())) return direct;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    int ny = by + dy;
                    if (ny < world.getMinHeight() || ny >= world.getMaxHeight()) continue;
                    Location candidateLoc = new Location(world, bx + dx, ny, bz + dz);
                    if (!plugin.getTasks().owns(candidateLoc)) continue;
                    Block candidate = world.getBlockAt(bx + dx, ny, bz + dz);
                    if (isPortalMaterial(candidate.getType())) return candidate;
                }
            }
        }
        return null;
    }

    private static boolean isPortalMaterial(Material type) {
        return type == Material.NETHER_PORTAL || type == Material.END_PORTAL || type == Material.END_GATEWAY;
    }

    private final class ExpiryWatch implements Runnable {
        private final LivingEntity living;
        private final UUID id;
        private final long expiresAt;

        private ExpiryWatch(LivingEntity living, long expiresAt) {
            this.living = living;
            this.id = living.getUniqueId();
            this.expiresAt = expiresAt;
        }

        private void schedule(long delayTicks) {
            plugin.getTasks().later(living, this, () -> watchers.remove(id, this), delayTicks);
        }

        @Override
        public void run() {
            if (closed || watchers.get(id) != this) return;
            if (living.isDead()) {
                releaseSlot(id);
                watchers.remove(id, this);
                return;
            }
            if (clock.getAsLong() >= expiresAt) {
                if (living.isValid()) {
                    expire(living);
                    return;
                }
                schedule(1L);
                return;
            }
            if (!living.isValid()) {
                schedule(20L);
                return;
            }
            schedule(delayTicks(expiresAt));
        }
    }

    int activeProtectedCountForPortal(Location portalLocation) {
        String portalId = resolvePortalKey(portalLocation);
        long now = clock.getAsLong();
        synchronized (portals) {
            Map<UUID, Long> portalMobs = portals.get(portalId);
            if (portalMobs == null) return 0;
            pruneExpired(portalMobs, now);
            if (portalMobs.isEmpty()) {
                portals.remove(portalId);
                return 0;
            }
            return portalMobs.size();
        }
    }

    @Override
    public void close() {
        closed = true;
        watchers.clear();
        synchronized (portals) {
            portals.clear();
            mobPortals.clear();
        }
    }
}
