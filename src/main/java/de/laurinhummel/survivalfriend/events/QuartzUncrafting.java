package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.commands.MenuSF.MenuItems;
import de.laurinhummel.survivalfriend.managers.PermissionManager;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.PluginManager;

public final class QuartzUncrafting implements Listener, AutoCloseable {
    private final SF plugin;
    private final NamespacedKey recipeKey;
    private boolean registered;

    public QuartzUncrafting(SF plugin) {
        this.plugin = plugin;
        recipeKey = new NamespacedKey(plugin, "quartz_uncrafting");
    }

    public void start(PluginManager manager) {
        // Register at startup so Folia region threads never need to change the recipe registry.
        ShapelessRecipe recipe = new ShapelessRecipe(recipeKey, new ItemStack(Material.QUARTZ, 4));
        recipe.addIngredient(new RecipeChoice.MaterialChoice(Material.QUARTZ_BLOCK, Material.QUARTZ_PILLAR));
        if (!Bukkit.addRecipe(recipe)) {
            throw new IllegalStateException("Cannot register quartz uncrafting recipe: " + recipeKey);
        }
        registered = true;
        manager.registerEvents(this, plugin);
        try {
            Class.forName("org.bukkit.event.block.CrafterCraftEvent");
        } catch (ClassNotFoundException ignored) {
            return; // Older servers have no Crafter event.
        }
        manager.registerEvents(new CrafterListener(), plugin);
    }

    private boolean isBlocked(Recipe recipe) {
        return recipe instanceof Keyed keyed && recipeKey.equals(keyed.getKey())
                && !PermissionManager.checkEnabled(MenuItems.QUARTZ_UNCRAFTING);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent event) {
        if (isBlocked(event.getRecipe())) event.getInventory().setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (isBlocked(event.getRecipe())) {
            // The result may already be visible when an operator changes the switch.
            event.setCancelled(true);
            event.getInventory().setResult(null);
        }
    }

    private final class CrafterListener implements Listener {
        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onCraft(CrafterCraftEvent event) {
            if (isBlocked(event.getRecipe())) event.setCancelled(true);
        }
    }

    @Override
    public void close() {
        if (registered) {
            Bukkit.removeRecipe(recipeKey);
            registered = false;
        }
    }
}
