package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.PoweredMinecart;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class MinecartSpeed implements Listener, AutoCloseable {
    public static final double VANILLA_BASE_SPEED = 0.4D;
    public static final double DEFAULT_MULTIPLIER = 1.00D;
    public static final double MIN_MULTIPLIER = 0.01D;
    public static final double MAX_MULTIPLIER = 125.00D;
    public static final String MODE_PATH = "minecart-speed.mode";
    public static final String MULTIPLIER_PATH = "minecart-speed.multiplier";

    public enum Mode {
        OFF("off", "OFF"),
        ONLY_PLAYERS("only-players", "ONLY PLAYERS"),
        ALL("all", "ALL");

        private final String configValue;
        private final String displayName;

        Mode(String configValue, String displayName) {
            this.configValue = configValue;
            this.displayName = displayName;
        }

        public String configValue() { return configValue; }
        public String displayName() { return displayName; }

        public Mode next() {
            return switch (this) {
                case OFF -> ONLY_PLAYERS;
                case ONLY_PLAYERS -> ALL;
                case ALL -> OFF;
            };
        }

        public static Mode parseOrNull(Object raw) {
            // SnakeYAML (YAML 1.1) parses unquoted `off` as Boolean.FALSE.
            if (Boolean.FALSE.equals(raw)) return OFF;
            if (!(raw instanceof String text)) return null;
            String normalized = text.trim().toLowerCase(Locale.ROOT)
                    .replace('_', '-')
                    .replace(' ', '-');
            return switch (normalized) {
                case "off" -> OFF;
                case "only-players" -> ONLY_PLAYERS;
                case "all" -> ALL;
                default -> null;
            };
        }

        public static Mode parse(Object raw) {
            Mode parsed = parseOrNull(raw);
            return parsed == null ? OFF : parsed;
        }
    }

    private record Settings(boolean enabled, Mode mode, double multiplier) { }

    private final SF plugin;
    private final Map<UUID, Minecart> loadedMinecarts = new ConcurrentHashMap<>();
    private final Set<UUID> boostedMinecarts = ConcurrentHashMap.newKeySet();
    private volatile Settings settings;
    private volatile boolean closed;

    public MinecartSpeed(SF plugin) {
        this.plugin = plugin;
        this.settings = readSettings();
    }

    public static Mode readMode(SF plugin) {
        return ConfigAccess.read(plugin, config -> Mode.parse(config.get(MODE_PATH)));
    }

    public static double readMultiplier(SF plugin) {
        return ConfigAccess.read(plugin, config -> readMultiplierValue(config.get(MULTIPLIER_PATH)));
    }

    public static double sanitizeMultiplier(double raw, double fallback) {
        double value = Double.isFinite(raw) ? raw : fallback;
        double clamped = Math.max(MIN_MULTIPLIER, Math.min(MAX_MULTIPLIER, value));
        return Math.round(clamped * 100.0D) / 100.0D;
    }

    public static double targetMaxSpeed(double multiplier) {
        return VANILLA_BASE_SPEED * sanitizeMultiplier(multiplier, DEFAULT_MULTIPLIER);
    }

    public static double normalEffectiveMaxSpeed(boolean inWater, boolean poweredMinecart) {
        if (poweredMinecart) {
            return inWater ? VANILLA_BASE_SPEED * 0.375D : VANILLA_BASE_SPEED * 0.5D;
        }
        return inWater ? VANILLA_BASE_SPEED * 0.5D : VANILLA_BASE_SPEED;
    }

    public static Vector clampHorizontalVelocity(Vector velocity, double maxHorizontalSpeed) {
        double horiz = Math.hypot(velocity.getX(), velocity.getZ());
        if (!(horiz > maxHorizontalSpeed) || !(horiz > 0.0D)) return velocity;
        double scale = maxHorizontalSpeed / horiz;
        return new Vector(velocity.getX() * scale, velocity.getY(), velocity.getZ() * scale);
    }

    public static boolean isHazardRailShape(Rail.Shape shape) {
        return shape != Rail.Shape.NORTH_SOUTH && shape != Rail.Shape.EAST_WEST;
    }

    static int lookaheadBlocks(double targetMaxSpeed) {
        return Math.min(3, Math.max(1, (int) Math.ceil(Math.min(targetMaxSpeed, 2.0D)) + 1));
    }

    static boolean shouldBoost(
            boolean enabled,
            Mode mode,
            List<? extends Entity> currentPassengers,
            Entity added,
            Entity removed,
            Entity removedSubPassenger,
            Predicate<Entity> realPlayerCheck,
            Predicate<Entity> hasStackedPassengerCheck
    ) {
        if (!enabled || mode == Mode.OFF) return false;
        if (mode == Mode.ALL) return true;
        Entity solePassenger = null;
        int count = 0;
        for (Entity passenger : currentPassengers) {
            if (passenger == null || passenger == removed) continue;
            solePassenger = passenger;
            count++;
            if (count > 1) return false;
        }
        if (added != null && added != removed) {
            boolean alreadyCounted = false;
            for (Entity passenger : currentPassengers) {
                if (passenger == added) {
                    alreadyCounted = true;
                    break;
                }
            }
            if (!alreadyCounted) {
                solePassenger = added;
                count++;
                if (count > 1) return false;
            }
        }
        if (count != 1 || solePassenger == null) return false;
        if (!realPlayerCheck.test(solePassenger)) return false;
        return !hasStackedPassengerCheck.test(removedSubPassenger);
    }

    private static boolean hasOtherPassenger(Entity carrier, Entity ignored) {
        for (Entity sub : carrier.getPassengers()) {
            if (sub != null && sub != ignored) return true;
        }
        return false;
    }

    private static boolean isRealPlayer(Entity entity) {
        return entity instanceof Player player
                && !player.hasMetadata("NPC")
                && player.isOnline()
                && Bukkit.getPlayer(player.getUniqueId()) == player;
    }

    private static double readMultiplierValue(Object raw) {
        double value = raw instanceof Number number ? number.doubleValue() : Double.NaN;
        return sanitizeMultiplier(value, DEFAULT_MULTIPLIER);
    }

    private Settings readSettings() {
        return ConfigAccess.read(plugin, config -> new Settings(
                config.getBoolean("enabled"),
                Mode.parse(config.get(MODE_PATH)),
                readMultiplierValue(config.get(MULTIPLIER_PATH))
        ));
    }

    public void start(PluginManager manager) {
        manager.registerEvents(this, plugin);
        manager.registerEvent(ServerApi.mountEventType(), this, EventPriority.MONITOR,
                (listener, event) -> onMount(event), plugin, true);
        manager.registerEvent(ServerApi.dismountEventType(), this, EventPriority.MONITOR,
                (listener, event) -> onDismount(event), plugin, true);
        registerOptionalPaperEvent(manager, "com.destroystokyo.paper.event.entity.EntityAddToWorldEvent",
                entity -> {
                    if (entity instanceof Minecart cart) {
                        track(cart);
                        plugin.getTasks().execute(cart, () -> syncMinecart(cart), () -> untrack(cart));
                    }
                });
        registerOptionalPaperEvent(manager, "com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent",
                entity -> {
                    if (entity instanceof Minecart cart) untrack(cart);
                });
        for (World world : Bukkit.getWorlds()) {
            for (Minecart cart : world.getEntitiesByClass(Minecart.class)) {
                track(cart);
                plugin.getTasks().execute(cart, () -> syncMinecart(cart), () -> untrack(cart));
            }
        }
    }

    private void registerOptionalPaperEvent(
            PluginManager manager,
            String className,
            java.util.function.Consumer<Entity> handler
    ) {
        try {
            Class<? extends Event> type = Class.forName(className).asSubclass(Event.class);
            manager.registerEvent(type, this, EventPriority.MONITOR, (listener, event) -> {
                if (event instanceof EntityEvent entityEvent) handler.accept(entityEvent.getEntity());
            }, plugin, true);
        } catch (ClassNotFoundException ignored) {
            // Spigot relies on EntitiesLoadEvent/EntitiesUnloadEvent and Vehicle events.
        }
    }

    private void track(Minecart cart) {
        if (!closed && cart.isValid()) loadedMinecarts.put(cart.getUniqueId(), cart);
    }

    private void untrack(Minecart cart) {
        UUID id = cart.getUniqueId();
        loadedMinecarts.remove(id);
        boostedMinecarts.remove(id);
    }

    private void syncMinecart(Minecart cart) {
        syncMinecart(cart, null, null, null);
    }

    private void syncMinecart(Minecart cart, Entity added, Entity removed, Entity removedSubPassenger) {
        if (closed || !cart.isValid()) {
            untrack(cart);
            return;
        }
        if (!plugin.getTasks().owns(cart)) return;

        Settings current = this.settings;
        boolean eligible = shouldBoost(
                current.enabled(),
                current.mode(),
                cart.getPassengers(),
                added,
                removed,
                removedSubPassenger,
                MinecartSpeed::isRealPlayer,
                ignoredSub -> hasOnlyPlayerWithoutExtras(cart, added, removed, ignoredSub)
        );
        if (eligible) {
            applyBoost(cart, current.multiplier());
        } else if (boostedMinecarts.remove(cart.getUniqueId())) {
            resetAndBrake(cart);
        }
    }

    private static boolean hasOnlyPlayerWithoutExtras(
            Minecart cart,
            Entity added,
            Entity removed,
            Entity removedSubPassenger
    ) {
        Entity candidate = null;
        for (Entity passenger : cart.getPassengers()) {
            if (passenger != null && passenger != removed) {
                candidate = passenger;
                break;
            }
        }
        if (candidate == null && added != null && added != removed) candidate = added;
        return candidate != null && hasOtherPassenger(candidate, removedSubPassenger);
    }

    private void applyBoost(Minecart cart, double multiplier) {
        double target = targetMaxSpeed(multiplier);
        double effective = target;
        if (target > VANILLA_BASE_SPEED && !ServerApi.hasMinecartImprovements(cart.getWorld())
                && isApproachingHazardRail(cart, target)) {
            effective = VANILLA_BASE_SPEED;
        }
        if (cart.getMaxSpeed() != effective) {
            cart.setMaxSpeed(effective);
        }
        boostedMinecarts.add(cart.getUniqueId());
    }

    private void resetAndBrake(Minecart cart) {
        cart.setMaxSpeed(VANILLA_BASE_SPEED);
        double normalCap = normalEffectiveMaxSpeed(cart.isInWater(), cart instanceof PoweredMinecart);
        Vector current = cart.getVelocity();
        Vector clamped = clampHorizontalVelocity(current, normalCap);
        if (clamped != current) {
            cart.setVelocity(clamped);
        }
    }

    private boolean isApproachingHazardRail(Minecart cart, double targetMaxSpeed) {
        Location loc = cart.getLocation();
        World world = loc.getWorld();
        if (world == null) return false;
        int bx = loc.getBlockX();
        int by = loc.getBlockY();
        int bz = loc.getBlockZ();

        Boolean currentHazard = checkHazardRailColumn(world, bx, by, bz);
        if (Boolean.TRUE.equals(currentHazard)) return true;

        Vector velocity = cart.getVelocity();
        double vx = velocity.getX();
        double vz = velocity.getZ();
        int stepX = Math.abs(vx) > 1.0E-4D ? (vx > 0 ? 1 : -1) : 0;
        int stepZ = Math.abs(vz) > 1.0E-4D ? (vz > 0 ? 1 : -1) : 0;
        if (stepX == 0 && stepZ == 0) return false;

        // Prioritize dominant axis on straight motion while covering diagonals too.
        int primaryX = Math.abs(vx) >= Math.abs(vz) ? stepX : 0;
        int primaryZ = Math.abs(vz) > Math.abs(vx) ? stepZ : 0;
        int lookahead = lookaheadBlocks(targetMaxSpeed);
        for (int step = 1; step <= lookahead; step++) {
            int nx = bx + primaryX * step;
            int nz = bz + primaryZ * step;
            if (Boolean.TRUE.equals(checkHazardRailColumn(world, nx, by, nz))) return true;
        }
        return false;
    }

    private Boolean checkHazardRailColumn(World world, int x, int y, int z) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return null;
        Location check = new Location(world, x, y, z);
        if (!plugin.getTasks().owns(check)) return null;
        Boolean atY = inspectRailBlock(world.getBlockAt(x, y, z));
        if (atY != null) return atY;
        return inspectRailBlock(world.getBlockAt(x, y - 1, z));
    }

    private static Boolean inspectRailBlock(Block block) {
        if (block.getBlockData() instanceof Rail rail) {
            return isHazardRailShape(rail.getShape());
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleCreate(VehicleCreateEvent event) {
        if (!(event.getVehicle() instanceof Minecart cart)) return;
        track(cart);
        syncMinecart(cart);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        if (event.getVehicle() instanceof Minecart cart) untrack(cart);
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Minecart cart) {
                track(cart);
                syncMinecart(cart);
            }
        }
    }

    @EventHandler
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Minecart cart) untrack(cart);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        if (!(event.getVehicle() instanceof Minecart cart)) return;
        track(cart);
        syncMinecart(cart, event.getEntered(), null, null);
        plugin.getTasks().later(cart, () -> syncMinecart(cart));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleExit(VehicleExitEvent event) {
        if (!(event.getVehicle() instanceof Minecart cart)) return;
        syncMinecart(cart, null, event.getExited(), null);
    }

    private void onMount(Event event) {
        if (!(event instanceof EntityEvent entityEvent)) return;
        Entity rider = entityEvent.getEntity();
        Entity mount = ServerApi.mountedEntity(event);
        if (mount instanceof Minecart cart) {
            track(cart);
            syncMinecart(cart, rider, null, null);
            plugin.getTasks().later(cart, () -> syncMinecart(cart));
        } else if (mount != null && mount.getVehicle() instanceof Minecart cart) {
            track(cart);
            syncMinecart(cart);
        }
    }

    private void onDismount(Event event) {
        if (!(event instanceof EntityEvent entityEvent)) return;
        Entity rider = entityEvent.getEntity();
        Entity dismounted = ServerApi.dismountedEntity(event);
        if (dismounted instanceof Minecart cart) {
            syncMinecart(cart, null, rider, null);
        } else if (dismounted != null && dismounted.getVehicle() instanceof Minecart cart) {
            syncMinecart(cart, null, null, rider);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (event.getPlayer().getVehicle() instanceof Minecart cart) {
            syncMinecart(cart, null, event.getPlayer(), null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (event.getEntity().getVehicle() instanceof Minecart cart) {
            syncMinecart(cart, null, event.getEntity(), null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVehicleMove(VehicleMoveEvent event) {
        if (!(event.getVehicle() instanceof Minecart cart)) return;
        if (closed) return;
        Settings current = this.settings;
        if (!current.enabled() || current.mode() == Mode.OFF) {
            if (boostedMinecarts.contains(cart.getUniqueId())) syncMinecart(cart);
            return;
        }
        track(cart);
        syncMinecart(cart);
    }

    public void refresh() {
        settings = readSettings();
        loadedMinecarts.forEach((id, cart) ->
                plugin.getTasks().execute(cart, () -> {
                    if (cart.isValid()) syncMinecart(cart);
                    else untrack(cart);
                }, () -> untrack(cart)));
    }

    @Override
    public void close() {
        closed = true;
        loadedMinecarts.forEach((id, cart) -> {
            if (boostedMinecarts.contains(id) && cart.isValid() && plugin.getTasks().owns(cart)) {
                resetAndBrake(cart);
            }
        });
        loadedMinecarts.clear();
        boostedMinecarts.clear();
    }
}
