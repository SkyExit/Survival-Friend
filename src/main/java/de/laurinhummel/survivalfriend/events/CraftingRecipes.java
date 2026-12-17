package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.commands.MenuSF.MenuItems;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.PermissionManager;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.PluginManager;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CraftingRecipes implements Listener, AutoCloseable {
    private final SF plugin;
    private final Map<NamespacedKey, MenuItems> registeredRecipes = new ConcurrentHashMap<>();

    public CraftingRecipes(SF plugin) {
        this.plugin = plugin;
    }

    public void start(PluginManager manager) {
        // Register at startup so Folia region threads never need to change the recipe registry.
        ShapelessRecipe quartz = new ShapelessRecipe(new NamespacedKey(plugin, "quartz_uncrafting"),
                new ItemStack(Material.QUARTZ, 4));
        quartz.addIngredient(new RecipeChoice.MaterialChoice(Material.QUARTZ_BLOCK, Material.QUARTZ_PILLAR));
        register(quartz, MenuItems.QUARTZ_UNCRAFTING);

        ShapedRecipe light = new ShapedRecipe(new NamespacedKey(plugin, "light_block"), new ItemStack(Material.LIGHT));
        light.shape(" G ", "GTG", " G ");
        light.setIngredient('G', Material.GLASS_PANE);
        light.setIngredient('T', Material.TORCH);
        register(light, MenuItems.CRAFTABLE_LIGHT_BLOCKS);

        manager.registerEvents(this, plugin);
        try {
            Class.forName("org.bukkit.event.block.CrafterCraftEvent");
        } catch (ClassNotFoundException ignored) {
            return; // Older servers have no Crafter event.
        }
        manager.registerEvents(new CrafterListener(), plugin);
    }

    private <T extends Recipe & Keyed> void register(T recipe, MenuItems feature) {
        if (!Bukkit.addRecipe(recipe)) {
            throw new IllegalStateException("Cannot register crafting recipe: " + recipe.getKey());
        }
        registeredRecipes.put(recipe.getKey(), feature);
    }

    private boolean isBlocked(Recipe recipe, InventoryView view) {
        if (!(recipe instanceof Keyed keyed)) return false;
        MenuItems feature = registeredRecipes.get(keyed.getKey());
        if (feature == MenuItems.CRAFTABLE_LIGHT_BLOCKS) {
            HumanEntity player = view == null ? null : ServerApi.viewer(view);
            return !PermissionManager.canUse(feature, player != null && player.isOp());
        }
        return feature != null && !PermissionManager.checkEnabled(feature);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent event) {
        if (isBlocked(event.getRecipe(), event.getView())) event.getInventory().setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (isBlocked(event.getRecipe(), event.getView())) {
            // The result may already be visible when an operator changes the switch.
            event.setCancelled(true);
            event.getInventory().setResult(null);
        }
    }

    private final class CrafterListener implements Listener {
        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onCraft(CrafterCraftEvent event) {
            if (isBlocked(event.getRecipe(), null)) event.setCancelled(true);
        }
    }

    @Override
    public void close() {
        registeredRecipes.keySet().forEach(Bukkit::removeRecipe);
        registeredRecipes.clear();
    }
}
