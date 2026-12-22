package de.laurinhummel.survivalfriend.managers;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.commands.MenuSF;
import de.laurinhummel.survivalfriend.events.MinecartSpeed;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.logging.Level;

public class MenuClickManager {
    private final int position;

    public MenuClickManager(int position) {
        this.position = position;
    }

    public void updateConfig() {
        updateConfig(null);
    }

    public boolean updateConfig(Player actor) {
        MenuSF.MenuItems selected = null;
        if (position != 49) {
            for (MenuSF.MenuItems element : MenuSF.MenuItems.values()) {
                if (element.getPosition() == position) {
                    selected = element;
                    break;
                }
            }
            if (selected == null || !selected.isAvailable()) return false;
        }

        MenuSF.MenuItems target = selected;
        try {
            SF.getPlugin().updateConfig(config -> {
                if (position == 49) {
                    config.set("enabled", !config.getBoolean("enabled"));
                    return;
                }
                String path = target.getPath();
                if (target == MenuSF.MenuItems.MINECART_SPEED) {
                    config.set(path, MinecartSpeed.Mode.parse(config.get(path)).next().configValue());
                    return;
                }
                switch (String.valueOf(config.get(path))) {
                    case "true" -> config.set(path, false);
                    case "false" -> config.set(path, true);
                    case "1" -> config.set(path, 2);
                    case "2" -> config.set(path, 3);
                    case "3" -> config.set(path, 1);
                }
            });
        } catch (IOException error) {
            SF.getPlugin().getLogger().log(Level.SEVERE, "Could not save SurvivalFriend configuration", error);
            if (actor != null) {
                actor.sendMessage(ChatColor.RED
                        + "Could not save SurvivalFriend configuration. The previous setting remains active.");
            }
            return false;
        }

        boolean refreshRules = position == 49 || target == MenuSF.MenuItems.RULES;
        boolean refreshStasis = position == 49 || target == MenuSF.MenuItems.PEARL_STASIS;
        if (refreshStasis && SF.getPlugin().getPearlStasis() != null) SF.getPlugin().getPearlStasis().refresh();
        if (position == 49 || target == MenuSF.MenuItems.PLAYER_SITTING) {
            SF.getPlugin().getPlayerSitting().refresh();
        }
        if (position == 49 || target == MenuSF.MenuItems.MINECART_SPEED) {
            SF.getPlugin().getMinecartSpeed().refresh();
        }
        if (refreshRules) {
            Bukkit.getOnlinePlayers().forEach(player ->
                    SF.getPlugin().getTasks().execute(player, () -> SF.getPlugin().getRules().refresh(player)));
        }
        return true;
    }
}
