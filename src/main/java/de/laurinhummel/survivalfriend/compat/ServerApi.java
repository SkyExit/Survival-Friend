package de.laurinhummel.survivalfriend.compat;

import org.bukkit.attribute.Attribute;
import org.bukkit.GameRule;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.Event;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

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
        return entityEventType("EntityMountEvent");
    }

    public static Class<? extends Event> dismountEventType() {
        return entityEventType("EntityDismountEvent");
    }

    private static Class<? extends Event> entityEventType(String name) {
        for (String prefix : new String[]{"org.bukkit.event.entity.", "org.spigotmc.event.entity."}) {
            try { return Class.forName(prefix + name).asSubclass(Event.class); }
            catch (ClassNotFoundException ignored) { }
        }
        throw new IllegalStateException(name + " API is unavailable");
    }
}
