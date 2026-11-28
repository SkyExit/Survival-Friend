package de.laurinhummel.survivalfriend.events;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.commands.MenuSF.MenuItems;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.PluginManager;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerSitting implements Listener {
    private final SF plugin;
    private final Map<Player, Player> seats = new ConcurrentHashMap<>();

    public PlayerSitting(SF plugin) {
        this.plugin = plugin;
    }

    public void registerListeners(PluginManager manager) {
        manager.registerEvents(this, plugin);
        manager.registerEvent(ServerApi.dismountEventType(), this, EventPriority.MONITOR,
                (listener, event) -> {
                    if (((EntityEvent) event).getEntity() instanceof Player rider) seats.remove(rider);
                }, plugin, true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof Player carrier)
                || !enabled()) return;

        Player rider = event.getPlayer();
        if (rider.equals(carrier) || !plugin.getTasks().owns(carrier)) return;
        if (!carrier.isOnline() || carrier.isDead() || rider.isDead() || rider.getWorld() != carrier.getWorld()
                || rider.getGameMode() == GameMode.SPECTATOR || carrier.getGameMode() == GameMode.SPECTATOR
                || rider.isInsideVehicle() || !carrier.isEmpty()) return;

        // Target players can already be passengers. The server rejects cycles in the stack.
        if (carrier.addPassenger(rider)) {
            seats.put(rider, carrier);
            event.setCancelled(true);
            if (!enabled()) scheduleDismount(rider, carrier);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractAt(PlayerInteractAtEntityEvent event) {
        onInteract(event);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        seats.remove(event.getPlayer());
    }

    private boolean enabled() {
        return ConfigAccess.read(plugin, config -> config.getBoolean("enabled")
                && config.getBoolean(MenuItems.PLAYER_SITTING.getPath()));
    }

    public void refresh() {
        if (!enabled()) seats.forEach(this::scheduleDismount);
    }

    private void scheduleDismount(Player rider, Player carrier) {
        plugin.getTasks().later(rider, () -> {
            if (!enabled() && seats.get(rider) == carrier) dismount(rider, carrier);
        }, () -> seats.remove(rider, carrier), 1L);
    }

    private void dismount(Player rider, Player carrier) {
        if (plugin.getTasks().owns(rider) && plugin.getTasks().owns(carrier)) {
            if (rider.getVehicle() == carrier) rider.leaveVehicle();
            else seats.remove(rider, carrier);
        }
    }

    public void close() {
        seats.forEach(this::dismount);
        seats.clear();
    }
}
