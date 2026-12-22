package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Rail;
import org.bukkit.block.data.type.RedstoneRail;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class MinecartSpeed implements Listener, AutoCloseable {
    public static final double VANILLA_BASE_SPEED = 0.4D;
    public static final double DEFAULT_MULTIPLIER = 1.00D;
    public static final double MIN_MULTIPLIER = 0.01D;
    public static final double MAX_MULTIPLIER = 125.00D;
    public static final double DEFAULT_ACCELERATION_MULTIPLIER = 2.00D;
    public static final double MIN_ACCELERATION_MULTIPLIER = 0.00D;
    public static final double MAX_ACCELERATION_MULTIPLIER = 10.00D;
    public static final double STANDARD_OCCUPIED_MAX_MULTIPLIER = 3.75D;
    public static final double STANDARD_EMPTY_MAX_MULTIPLIER = 5.00D;
    public static final double VANILLA_POWERED_RAIL_BOOST = 0.06D;
    private static final int MAX_PATH_SCAN_STEPS = 24;
    private static final double STANDARD_ABS_MAX_SPEED = 2.0D;
    private static final double STANDARD_OCCUPIED_FACTOR = 0.75D;
    private static final double HAZARD_VELOCITY_CAP = 0.8D;
    public static final String MODE_PATH = "minecart-speed.mode";
    public static final String MULTIPLIER_PATH = "minecart-speed.multiplier";
    public static final String ACCELERATION_MULTIPLIER_PATH = "minecart-speed.acceleration-multiplier";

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

    private record Settings(boolean enabled, Mode mode, double multiplier, double accelerationMultiplier) { }

    private final SF plugin;
    private final Map<UUID, Minecart> loadedMinecarts = new ConcurrentHashMap<>();
    private final Map<UUID, Double> appliedMaxSpeed = new ConcurrentHashMap<>();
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

    public static double readAccelerationMultiplier(SF plugin) {
        return ConfigAccess.read(plugin, config -> readAccelerationMultiplierValue(config.get(ACCELERATION_MULTIPLIER_PATH)));
    }

    public static double sanitizeMultiplier(double raw, double fallback) {
        double value = Double.isFinite(raw) ? raw : fallback;
        double clamped = Math.max(MIN_MULTIPLIER, Math.min(MAX_MULTIPLIER, value));
        return Math.round(clamped * 100.0D) / 100.0D;
    }

    public static double sanitizeAccelerationMultiplier(double raw, double fallback) {
        double value = Double.isFinite(raw) ? raw : fallback;
        double clamped = Math.max(MIN_ACCELERATION_MULTIPLIER, Math.min(MAX_ACCELERATION_MULTIPLIER, value));
        return Math.round(clamped * 100.0D) / 100.0D;
    }

    public static double targetMaxSpeed(double multiplier) {
        return VANILLA_BASE_SPEED * sanitizeMultiplier(multiplier, DEFAULT_MULTIPLIER);
    }

    public static double normalEffectiveMaxSpeed(boolean inWater, boolean poweredMinecart) {
        return normalEffectiveMaxSpeed(VANILLA_BASE_SPEED, inWater, poweredMinecart);
    }

    public static double normalEffectiveMaxSpeed(double baseMaxSpeed, boolean inWater, boolean poweredMinecart) {
        if (poweredMinecart) {
            return inWater ? baseMaxSpeed * 0.375D : baseMaxSpeed * 0.5D;
        }
        return inWater ? baseMaxSpeed * 0.5D : baseMaxSpeed;
    }

    public static double effectiveBoostCap(
            double targetMaxSpeed,
            boolean inWater,
            boolean poweredMinecart,
            boolean experimental,
            boolean occupied
    ) {
        double cap = normalEffectiveMaxSpeed(targetMaxSpeed, inWater, poweredMinecart);
        if (experimental) return cap;
        return Math.min(STANDARD_ABS_MAX_SPEED, occupied ? cap / STANDARD_OCCUPIED_FACTOR : cap);
    }

    public static Vector applyPoweredRailBoost(
            Vector velocity,
            double multiplier,
            double accelerationMultiplier,
            int poweredRailsCrossed,
            double velocityCap
    ) {
        if (poweredRailsCrossed <= 0 || !(multiplier > 1.0D) || !(accelerationMultiplier > 0.0D)) {
            return velocity;
        }
        double horiz = Math.hypot(velocity.getX(), velocity.getZ());
        if (!(horiz > 0.01D) || !(horiz < velocityCap - 1.0E-4D)) {
            return velocity;
        }
        double extra = VANILLA_POWERED_RAIL_BOOST * (multiplier - 1.0D) * accelerationMultiplier * poweredRailsCrossed;
        double nextHoriz = Math.min(velocityCap, horiz + extra);
        double scale = nextHoriz / horiz;
        return new Vector(velocity.getX() * scale, velocity.getY(), velocity.getZ() * scale);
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

    private static double readAccelerationMultiplierValue(Object raw) {
        double value = raw instanceof Number number ? number.doubleValue() : Double.NaN;
        return sanitizeAccelerationMultiplier(value, DEFAULT_ACCELERATION_MULTIPLIER);
    }

    private Settings readSettings() {
        return ConfigAccess.read(plugin, config -> new Settings(
                config.getBoolean("enabled"),
                Mode.parse(config.get(MODE_PATH)),
                readMultiplierValue(config.get(MULTIPLIER_PATH)),
                readAccelerationMultiplierValue(config.get(ACCELERATION_MULTIPLIER_PATH))
        ));
    }

    private void logPhysicsAdvice(Settings current) {
        if (!current.enabled() || current.mode() == Mode.OFF) return;
        if (current.multiplier() > STANDARD_OCCUPIED_MAX_MULTIPLIER) {
            for (World world : Bukkit.getWorlds()) {
                if (!ServerApi.hasMinecartImprovements(world)) {
                    plugin.getLogger().warning(String.format(Locale.ROOT,
                            "minecart-speed.multiplier is %.2fx, but world '%s' does not have minecart_improvements enabled. "
                                    + "Standard physics caps on-rail speed at 3.75x (30 B/s occupied) / 5.00x (40 B/s empty).",
                            current.multiplier(), world.getName()));
                    break;
                }
            }
        }
        if (current.multiplier() > 12.0D) {
            plugin.getLogger().info(String.format(Locale.ROOT,
                    "minecart-speed.multiplier is %.2fx (%.1f B/s target). Extreme speeds increase chunk loading and tick load.",
                    current.multiplier(), current.multiplier() * 8.0D));
        }
    }

    public void start(PluginManager manager) {
        logPhysicsAdvice(this.settings);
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
        if (!closed && cart.isValid()) loadedMinecarts.putIfAbsent(cart.getUniqueId(), cart);
    }

    private void untrack(Minecart cart) {
        UUID id = cart.getUniqueId();
        loadedMinecarts.remove(id);
        appliedMaxSpeed.remove(id);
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
                ignoredSub -> hasStackedPassenger(cart, added, removed, ignoredSub)
        );
        if (eligible) {
            applyBoost(cart, current, ServerApi.hasMinecartImprovements(cart.getWorld()), null, null);
        } else if (appliedMaxSpeed.remove(cart.getUniqueId()) != null) {
            resetAndBrake(cart);
        }
    }

    private static boolean hasStackedPassenger(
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

    private void applyBoost(Minecart cart, Settings current, boolean experimental, Location from, Location to) {
        UUID id = cart.getUniqueId();
        double target = targetMaxSpeed(current.multiplier());
        double effective = target;
        boolean hazard = false;
        Double previousApplied = appliedMaxSpeed.get(id);

        if (target > VANILLA_BASE_SPEED && !experimental) {
            boolean blockChanged = from == null || to == null
                    || from.getBlockX() != to.getBlockX()
                    || from.getBlockY() != to.getBlockY()
                    || from.getBlockZ() != to.getBlockZ();
            boolean wasSlowed = previousApplied != null && previousApplied <= VANILLA_BASE_SPEED;
            if (blockChanged || wasSlowed) {
                hazard = isApproachingHazardRail(cart, target, from, to);
            }
            if (hazard) {
                effective = VANILLA_BASE_SPEED;
                double safeCap = Math.min(HAZARD_VELOCITY_CAP,
                        normalEffectiveMaxSpeed(VANILLA_BASE_SPEED, cart.isInWater(), cart instanceof PoweredMinecart)
                                / (cart.isEmpty() ? 1.0D : STANDARD_OCCUPIED_FACTOR));
                Vector velocity = cart.getVelocity();
                Vector clamped = clampHorizontalVelocity(velocity, safeCap);
                if (clamped != velocity) {
                    cart.setVelocity(clamped);
                }
            }
        }

        if (previousApplied == null || Double.compare(previousApplied, effective) != 0) {
            cart.setMaxSpeed(effective);
            appliedMaxSpeed.put(id, effective);
        }

        if (from != null && to != null && !hazard
                && current.multiplier() > 1.0D && current.accelerationMultiplier() > 0.0D) {
            double cap = effectiveBoostCap(
                    target,
                    cart.isInWater(),
                    cart instanceof PoweredMinecart,
                    experimental,
                    !cart.isEmpty()
            );
            Vector velocity = cart.getVelocity();
            double horiz = Math.hypot(velocity.getX(), velocity.getZ());
            if (horiz > 0.01D && horiz < cap - 1.0E-4D) {
                World world = to.getWorld();
                if (world != null) {
                    int poweredCrossed = scanPoweredRailsOnPath(
                            world, from, to, to.getBlockX() >> 4, to.getBlockZ() >> 4);
                    if (poweredCrossed > 0) {
                        Vector boosted = applyPoweredRailBoost(
                                velocity, current.multiplier(), current.accelerationMultiplier(), poweredCrossed, cap);
                        if (boosted != velocity) {
                            cart.setVelocity(boosted);
                        }
                    }
                }
            }
        }
    }

    private void resetAndBrake(Minecart cart) {
        double baseMax = ServerApi.worldBaseMinecartMaxSpeed(cart.getWorld());
        cart.setMaxSpeed(baseMax);
        double normalCap = normalEffectiveMaxSpeed(baseMax, cart.isInWater(), cart instanceof PoweredMinecart);
        Vector current = cart.getVelocity();
        Vector clamped = clampHorizontalVelocity(current, normalCap);
        if (clamped != current) {
            cart.setVelocity(clamped);
        }
    }

    private boolean isApproachingHazardRail(Minecart cart, double targetMaxSpeed, Location from, Location to) {
        Location loc = to != null ? to : cart.getLocation();
        World world = loc.getWorld();
        if (world == null) return false;
        int bx = loc.getBlockX();
        int by = loc.getBlockY();
        int bz = loc.getBlockZ();
        int originChunkX = bx >> 4;
        int originChunkZ = bz >> 4;

        Boolean currentHazard = checkHazardRailColumn(world, bx, by, bz, originChunkX, originChunkZ);
        if (Boolean.TRUE.equals(currentHazard)) return true;

        double vx;
        double vz;
        if (from != null && to != null) {
            vx = to.getX() - from.getX();
            vz = to.getZ() - from.getZ();
            if (Math.abs(vx) <= 1.0E-4D && Math.abs(vz) <= 1.0E-4D) {
                Vector velocity = cart.getVelocity();
                vx = velocity.getX();
                vz = velocity.getZ();
            }
        } else {
            Vector velocity = cart.getVelocity();
            vx = velocity.getX();
            vz = velocity.getZ();
        }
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
            if (Boolean.TRUE.equals(checkHazardRailColumn(world, nx, by, nz, originChunkX, originChunkZ))) {
                return true;
            }
        }
        return false;
    }

    private Boolean checkHazardRailColumn(World world, int x, int y, int z, int originChunkX, int originChunkZ) {
        int cx = x >> 4;
        int cz = z >> 4;
        if (cx != originChunkX || cz != originChunkZ) {
            if (!world.isChunkLoaded(cx, cz)) return Boolean.TRUE;
            if (!plugin.getTasks().ownsChunk(world, cx, cz)) return Boolean.TRUE;
        }
        Boolean atY = inspectRailBlock(world.getBlockAt(x, y, z));
        if (atY != null) return atY;
        Boolean below = inspectRailBlock(world.getBlockAt(x, y - 1, z));
        if (below != null) return below;
        return inspectRailBlock(world.getBlockAt(x, y + 1, z));
    }

    private static boolean isRailMaterial(Material type) {
        return type == Material.RAIL
                || type == Material.POWERED_RAIL
                || type == Material.DETECTOR_RAIL
                || type == Material.ACTIVATOR_RAIL;
    }

    private static Boolean inspectRailBlock(Block block) {
        if (!isRailMaterial(block.getType())) return null;
        if (block.getBlockData() instanceof Rail rail) {
            return isHazardRailShape(rail.getShape());
        }
        return null;
    }

    private int scanPoweredRailsOnPath(World world, Location from, Location to, int originChunkX, int originChunkZ) {
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        double dist = Math.hypot(dx, dz);
        if (dist <= 1.0E-4D || dist > MAX_PATH_SCAN_STEPS) return 0;

        int steps = Math.max(1, Math.min(MAX_PATH_SCAN_STEPS, (int) Math.ceil(dist * 2.0D)));
        int poweredCount = 0;
        int lastSampleX = Integer.MIN_VALUE;
        int lastSampleY = Integer.MIN_VALUE;
        int lastSampleZ = Integer.MIN_VALUE;
        int lastCountedX = Integer.MIN_VALUE;
        int lastCountedY = Integer.MIN_VALUE;
        int lastCountedZ = Integer.MIN_VALUE;

        for (int i = 0; i <= steps; i++) {
            double t = (double) i / (double) steps;
            int bx = (int) Math.floor(from.getX() + dx * t);
            int by = (int) Math.floor(from.getY() + dy * t);
            int bz = (int) Math.floor(from.getZ() + dz * t);
            if (bx == lastSampleX && by == lastSampleY && bz == lastSampleZ) continue;
            lastSampleX = bx;
            lastSampleY = by;
            lastSampleZ = bz;

            int cx = bx >> 4;
            int cz = bz >> 4;
            if (cx != originChunkX || cz != originChunkZ) {
                if (!world.isChunkLoaded(cx, cz) || !plugin.getTasks().ownsChunk(world, cx, cz)) continue;
            }

            for (int ry = by; ry >= by - 1; ry--) {
                Block block = world.getBlockAt(bx, ry, bz);
                if (block.getType() != Material.POWERED_RAIL) continue;
                if (block.getBlockData() instanceof RedstoneRail redstoneRail) {
                    if (!redstoneRail.isPowered()) {
                        return -1;
                    }
                    if (bx != lastCountedX || ry != lastCountedY || bz != lastCountedZ) {
                        poweredCount++;
                        lastCountedX = bx;
                        lastCountedY = ry;
                        lastCountedZ = bz;
                    }
                }
                break;
            }
        }
        return poweredCount;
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
        UUID id = cart.getUniqueId();
        Settings current = this.settings;
        if (!current.enabled() || current.mode() == Mode.OFF) {
            if (appliedMaxSpeed.remove(id) != null) resetAndBrake(cart);
            return;
        }
        boolean trackedBoost = appliedMaxSpeed.containsKey(id);
        // Zero-overhead fast path for empty farm/hopper minecarts in ONLY_PLAYERS mode.
        if (current.mode() == Mode.ONLY_PLAYERS && cart.isEmpty() && !trackedBoost) {
            return;
        }
        if (!loadedMinecarts.containsKey(id)) track(cart);
        boolean experimental = ServerApi.hasMinecartImprovements(cart.getWorld());
        // On experimental worlds with no acceleration boost needed, already-synced carts need no per-tick work.
        if (experimental && trackedBoost && (current.multiplier() <= 1.0D || current.accelerationMultiplier() <= 0.0D)) {
            return;
        }
        if (trackedBoost && current.mode() == Mode.ALL) {
            applyBoost(cart, current, experimental, event.getFrom(), event.getTo());
            return;
        }
        boolean eligible = shouldBoost(
                current.enabled(),
                current.mode(),
                cart.getPassengers(),
                null,
                null,
                null,
                MinecartSpeed::isRealPlayer,
                ignoredSub -> hasStackedPassenger(cart, null, null, ignoredSub)
        );
        if (eligible) {
            applyBoost(cart, current, experimental, event.getFrom(), event.getTo());
        } else if (appliedMaxSpeed.remove(id) != null) {
            resetAndBrake(cart);
        }
    }

    public void refresh() {
        Settings current = readSettings();
        settings = current;
        logPhysicsAdvice(current);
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
            if (appliedMaxSpeed.containsKey(id) && cart.isValid() && plugin.getTasks().owns(cart)) {
                resetAndBrake(cart);
            }
        });
        loadedMinecarts.clear();
        appliedMaxSpeed.clear();
    }
}
