package de.laurinhummel.survivalfriend.compat;

import org.bukkit.attribute.Attribute;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.Event;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Bridges Bukkit renames and class/interface changes between 1.19.4 and 26.3. */
public final class ServerApi {
    public static final Attribute MAX_HEALTH = constant(Attribute.class, "MAX_HEALTH", "GENERIC_MAX_HEALTH");
    public static final PotionEffectType RESISTANCE = constant(PotionEffectType.class, "RESISTANCE", "DAMAGE_RESISTANCE");
    public static final Enchantment POWER = constant(Enchantment.class, "POWER", "ARROW_DAMAGE");
    public static final Enchantment FORTUNE = constant(Enchantment.class, "FORTUNE", "LOOT_BONUS_BLOCKS");
    @SuppressWarnings("unchecked")
    public static final GameRule<Boolean> BLOCK_DROPS = constant(GameRule.class, "BLOCK_DROPS", "DO_TILE_DROPS");
    private static final Method TOP_INVENTORY = inventoryViewMethod("getTopInventory");
    private static final Method VIEWER = inventoryViewMethod("getPlayer");
    private static final Method GET_FEATURE_FLAGS = optionalMethod(World.class, "getFeatureFlags");
    private static final Object MINECART_IMPROVEMENTS_FLAG = optionalStaticField(
            "org.bukkit.FeatureFlag", "MINECART_IMPROVEMENTS");
    private static final GameRule<Integer> MAX_MINECART_SPEED_RULE = optionalMaxMinecartSpeedRule();
    private static final Map<UUID, Boolean> MINECART_IMPROVEMENTS_CACHE = new ConcurrentHashMap<>();
    private static final Class<? extends Event> MOUNT_EVENT_TYPE = entityEventType("EntityMountEvent");
    private static final Class<? extends Event> DISMOUNT_EVENT_TYPE = entityEventType("EntityDismountEvent");
    private static final Method MOUNTED_ENTITY = eventMethod(MOUNT_EVENT_TYPE, "getMount");
    private static final Method DISMOUNTED_ENTITY = eventMethod(DISMOUNT_EVENT_TYPE, "getDismounted");

    private ServerApi() { }

    private static <T> T constant(Class<T> type, String... names) {
        for (String name : names) {
            try { return type.cast(type.getField(name).get(null)); }
            catch (NoSuchFieldException ignored) { }
            catch (IllegalAccessException e) { throw new IllegalStateException("Cannot access Bukkit constant " + name, e); }
        }
        throw new IllegalStateException("Missing Bukkit constant: " + type.getName());
    }

    private static Method inventoryViewMethod(String name) {
        try { return InventoryView.class.getMethod(name); }
        catch (NoSuchMethodException e) { throw new IllegalStateException("Missing InventoryView API", e); }
    }

    // InventoryView was an abstract class in 1.19.4 and is now an interface.
    // Reflection avoids emitting an invokevirtual/invokeinterface tied to one API version.
    public static Inventory topInventory(InventoryView view) {
        return readInventoryView(TOP_INVENTORY, view, Inventory.class);
    }

    public static HumanEntity viewer(InventoryView view) {
        return readInventoryView(VIEWER, view, HumanEntity.class);
    }

    private static <T> T readInventoryView(Method method, InventoryView view, Class<T> type) {
        try { return type.cast(method.invoke(view)); }
        catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw new IllegalStateException("Cannot call InventoryView." + method.getName(), e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call InventoryView." + method.getName(), e);
        }
    }

    public static Class<? extends Event> mountEventType() {
        return MOUNT_EVENT_TYPE;
    }

    public static Class<? extends Event> dismountEventType() {
        return DISMOUNT_EVENT_TYPE;
    }

    public static Entity mountedEntity(Event event) {
        return readEntity(MOUNTED_ENTITY, event);
    }

    public static Entity dismountedEntity(Event event) {
        return readEntity(DISMOUNTED_ENTITY, event);
    }

    public static boolean hasMinecartImprovements(World world) {
        if (world == null || GET_FEATURE_FLAGS == null || MINECART_IMPROVEMENTS_FLAG == null) return false;
        UUID uid = world.getUID();
        Boolean cached = MINECART_IMPROVEMENTS_CACHE.get(uid);
        if (cached != null) return cached;
        boolean enabled;
        try {
            Object flags = GET_FEATURE_FLAGS.invoke(world);
            enabled = flags instanceof Set<?> set && set.contains(MINECART_IMPROVEMENTS_FLAG);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw new IllegalStateException("Cannot call World.getFeatureFlags", e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call World.getFeatureFlags", e);
        }
        MINECART_IMPROVEMENTS_CACHE.put(uid, enabled);
        return enabled;
    }

    public static double worldBaseMinecartMaxSpeed(World world) {
        if (world == null || !hasMinecartImprovements(world) || MAX_MINECART_SPEED_RULE == null) {
            return 0.4D;
        }
        try {
            Integer value = world.getGameRuleValue(MAX_MINECART_SPEED_RULE);
            if (value != null && value > 0) {
                return value / 20.0D;
            }
        } catch (RuntimeException ignored) {
            // Fall back to vanilla base speed if the rule is unsupported on this server.
        }
        return 0.4D;
    }

    @SuppressWarnings("unchecked")
    private static GameRule<Integer> optionalMaxMinecartSpeedRule() {
        for (String[] pair : new String[][]{
                {"org.bukkit.GameRule", "MAX_MINECART_SPEED"},
                {"org.bukkit.GameRule", "MINECART_MAX_SPEED"},
                {"org.bukkit.GameRules", "MAX_MINECART_SPEED"}
        }) {
            Object field = optionalStaticField(pair[0], pair[1]);
            if (field instanceof GameRule<?> rule) {
                return (GameRule<Integer>) rule;
            }
        }
        return null;
    }

    private static Method optionalMethod(Class<?> type, String name) {
        try { return type.getMethod(name); }
        catch (NoSuchMethodException ignored) { return null; }
    }

    private static Object optionalStaticField(String className, String fieldName) {
        try { return Class.forName(className).getField(fieldName).get(null); }
        catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException ignored) { return null; }
    }

    private static Method eventMethod(Class<? extends Event> type, String name) {
        try { return type.getMethod(name); }
        catch (NoSuchMethodException e) { throw new IllegalStateException("Missing " + type.getSimpleName() + "." + name, e); }
    }

    private static Entity readEntity(Method method, Event event) {
        try { return (Entity) method.invoke(event); }
        catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw new IllegalStateException("Cannot call " + method.getDeclaringClass().getSimpleName() + "." + method.getName(), e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call " + method.getDeclaringClass().getSimpleName() + "." + method.getName(), e);
        }
    }

    private static Class<? extends Event> entityEventType(String name) {
        for (String prefix : new String[]{"org.bukkit.event.entity.", "org.spigotmc.event.entity."}) {
            try { return Class.forName(prefix + name).asSubclass(Event.class); }
            catch (ClassNotFoundException ignored) { }
        }
        throw new IllegalStateException(name + " API is unavailable");
    }
}
