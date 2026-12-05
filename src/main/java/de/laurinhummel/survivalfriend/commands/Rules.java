package de.laurinhummel.survivalfriend.commands;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.compat.ServerApi;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import de.laurinhummel.survivalfriend.managers.RulesAgreement;
import de.laurinhummel.survivalfriend.managers.RulesAgreement.Category;
import de.laurinhummel.survivalfriend.misc.SkyLogger;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.plugin.PluginManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class Rules implements CommandExecutor, Listener {
    private static final int PAGE_SIZE = 45;
    private static final int PREVIOUS_PAGE_SLOT = 45;
    private static final int ACCEPT_SLOT = 49;
    private static final int NEXT_PAGE_SLOT = 53;
    private final SF plugin;
    private volatile RulesAgreement agreement;
    private final File file;
    private final YamlConfiguration data = new YamlConfiguration();

    public Rules(SF plugin, RulesAgreement rules) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "accepted-rules.yml");
        if (file.exists()) {
            try {
                data.load(file);
            } catch (Exception e) {
                throw new IllegalStateException("Could not load accepted-rules.yml", e);
            }
        }
        reload(rules);
    }

    public static RulesAgreement load(SF plugin, FileConfiguration settings) throws IOException, InvalidConfigurationException {
        File rulesFile = new File(plugin.getDataFolder(), "rules.yml");
        YamlConfiguration config = new YamlConfiguration();
        if (!rulesFile.exists()) {
            String legacyPath = settings.isList("rules.entries") ? "rules.entries" : "regeln";
            if (settings.isList(legacyPath)) {
                List<String> rules = settings.getStringList(legacyPath);
                config.set("categories", rules.isEmpty() ? List.of()
                        : List.of(Map.of("title", "Server rules", "rules", rules)));
                saveAtomically(config, rulesFile, plugin.getLogger());
            } else {
                plugin.saveResource("rules.yml", false);
            }
        }
        try {
            config.load(rulesFile);
        } catch (IOException | InvalidConfigurationException error) {
            throw new InvalidConfigurationException("Could not read rules.yml", error);
        }
        List<?> configuredCategories = config.getList("categories");
        if (configuredCategories == null) {
            throw new InvalidConfigurationException("rules.yml requires a categories list");
        }
        List<Category> categories = new ArrayList<>();
        for (Object entry : configuredCategories) {
            if (!(entry instanceof Map<?, ?> category) || !(category.get("title") instanceof String title)
                    || title.isBlank() || !(category.get("rules") instanceof List<?> entries)) {
                throw new InvalidConfigurationException("Each rules.yml category requires a title and a rules list");
            }
            List<String> ruleTexts = new ArrayList<>();
            for (Object rule : entries) {
                if (!(rule instanceof String text)) {
                    throw new InvalidConfigurationException("Rules in category '" + title + "' must be text");
                }
                ruleTexts.add(text);
            }
            categories.add(new Category(title.trim(), ruleTexts));
        }
        settings.set("rules.entries", null);
        settings.set("regeln", null);
        return new RulesAgreement(categories);
    }

    public synchronized void reload(RulesAgreement next) {
        if (agreement != null && agreement.getCategories().equals(next.getCategories())) return;
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) {
            for (String id : players.getKeys(false)) {
                try {
                    next.restore(UUID.fromString(id), players.getString(id));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("Ignoring invalid player UUID in accepted-rules.yml: " + id);
                }
            }
        }
        agreement = next;
    }

    public boolean requiresAcceptance(Player player) {
        return ConfigAccess.read(plugin, config -> {
            RulesAgreement current = agreement;
            return isEnabled(config) && !current.getCategories().isEmpty()
                    && !current.hasAccepted(player.getUniqueId());
        });
    }

    private boolean isEnabled() {
        return ConfigAccess.read(plugin, Rules::isEnabled);
    }

    private static boolean isEnabled(FileConfiguration config) {
        return config.getBoolean("enabled") && config.getBoolean("rules.enable");
    }

    public synchronized void refresh(Player player) {
        if (!player.isOnline()) return;
        if (ServerApi.topInventory(player.getOpenInventory()).getHolder() instanceof RulesMenu menu) {
            if (isEnabled() && !agreement.getCategories().isEmpty()) open(player, menu.page);
            else player.closeInventory();
        } else {
            prompt(player);
        }
    }

    public void prompt(Player player) {
        if (!plugin.isEnabled() || !requiresAcceptance(player)) return;
        player.leaveVehicle();
        SkyLogger.sendPlayer(player, "Please accept all server rules with /rules first.", SkyLogger.LogType.WARNING);
        plugin.getTasks().later(player, () -> {
            if (player.isOnline() && !player.isDead() && requiresAcceptance(player)) open(player, 0);
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command is for players only.");
        } else if (!isEnabled()) {
            SkyLogger.sendPlayer(player, "The /rules feature is disabled.", SkyLogger.LogType.INFO);
        } else if (agreement.getCategories().isEmpty()) {
            SkyLogger.sendPlayer(player, "No server rules have been configured.", SkyLogger.LogType.INFO);
        } else {
            open(player, 0);
        }
        return true;
    }

    private synchronized void open(Player player, int page) {
        List<Category> categories = agreement.getCategories();
        if (!isEnabled() || categories.isEmpty()) return;
        int pages = (categories.size() + PAGE_SIZE - 1) / PAGE_SIZE;
        page = Math.max(0, Math.min(page, pages - 1));
        RulesMenu menu = new RulesMenu(player.getUniqueId(), page, agreement);
        menu.inventory = Bukkit.createInventory(menu, 54, "Server rules " + (page + 1) + "/" + pages);
        int first = page * PAGE_SIZE;
        int end = Math.min(first + PAGE_SIZE, categories.size());
        for (int index = first; index < end; index++) {
            Category category = categories.get(index);
            List<String> lore = new ArrayList<>();
            for (String rule : category.rules()) lore.addAll(wrap("• " + rule));
            menu.inventory.setItem(index - first, item(Material.BOOK, category.title(), lore));
        }
        if (page > 0) menu.inventory.setItem(PREVIOUS_PAGE_SLOT, item(Material.ARROW, "Previous page", List.of()));
        if (page + 1 < pages) menu.inventory.setItem(NEXT_PAGE_SLOT, item(Material.ARROW, "Next page", List.of()));
        boolean accepted = agreement.hasAccepted(player.getUniqueId());
        menu.inventory.setItem(ACCEPT_SLOT, item(Material.LIME_CONCRETE,
                accepted ? "Bereits akzeptiert" : "Alles akzeptieren", List.of()));
        player.openInventory(menu.inventory);
    }

    private static ItemStack item(Material material, String title, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = Objects.requireNonNull(item.getItemMeta());
        meta.setDisplayName(ChatColor.GOLD + ChatColor.translateAlternateColorCodes('&', title));
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private static List<String> wrap(String text) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : ChatColor.translateAlternateColorCodes('&', text).split("\\R", -1)) {
            String line = ChatColor.GRAY.toString();
            for (String word : paragraph.split("\\s+")) {
                // Split long words as well, so a rule remains readable in an item tooltip.
                while (word.length() > 42) {
                    if (!ChatColor.stripColor(line).isEmpty()) lines.add(line);
                    lines.add(ChatColor.GRAY + word.substring(0, 42));
                    word = word.substring(42);
                    line = ChatColor.GRAY.toString();
                }
                if (ChatColor.stripColor(line + word).length() > 42) {
                    lines.add(line.trim());
                    line = ChatColor.GRAY + ChatColor.getLastColors(line);
                }
                line += word + " ";
            }
            lines.add(line.trim());
        }
        return lines;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public synchronized void onClick(InventoryClickEvent event) {
        if (!(ServerApi.topInventory(event.getView()).getHolder() instanceof RulesMenu menu)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !menu.owner.equals(player.getUniqueId())) return;
        if (!isEnabled() || menu.agreement != agreement) {
            plugin.getTasks().later(player, () -> refresh(player));
            return;
        }
        if (event.getClick() != ClickType.LEFT) return;
        int slot = event.getRawSlot();
        if (slot == ACCEPT_SLOT) {
            if (!agreement.hasAccepted(player.getUniqueId()) && !saveAcceptance(player)) return;
            plugin.getTasks().later(player, () -> {
                if (player.isOnline() && ServerApi.topInventory(player.getOpenInventory()) == menu.inventory) player.closeInventory();
            });
            return;
        }
        if ((slot != PREVIOUS_PAGE_SLOT && slot != NEXT_PAGE_SLOT) || event.getCurrentItem() == null) return;
        int page = menu.page + (slot == PREVIOUS_PAGE_SLOT ? -1 : 1);
        plugin.getTasks().later(player, () -> {
            if (player.isOnline() && ServerApi.topInventory(player.getOpenInventory()) == menu.inventory) open(player, page);
        });
    }

    private boolean saveAcceptance(Player player) {
        String path = "players." + player.getUniqueId();
        Object previous = data.get(path);
        data.set(path, agreement.getRevision());
        try {
            saveAtomically(data, file, plugin.getLogger());
        } catch (IOException e) {
            data.set(path, previous);
            plugin.getLogger().log(Level.SEVERE, "Could not save rules acceptance", e);
            SkyLogger.sendPlayer(player, "Your acceptance could not be saved. Please try again.", SkyLogger.LogType.ERROR);
            return false;
        }
        agreement.restore(player.getUniqueId(), agreement.getRevision());
        SkyLogger.sendPlayer(player, "You have accepted all rules and can now move freely.", SkyLogger.LogType.INFO);
        return true;
    }

    private static void saveAtomically(YamlConfiguration config, File file, Logger logger) throws IOException {
        Path target = file.toPath();
        Path temporary = Files.createTempFile(target.getParent(), file.getName(), ".tmp");
        try {
            Files.writeString(temporary, config.saveToString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException e) {
                logger.log(Level.WARNING, "Could not remove temporary rules file", e);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (ServerApi.topInventory(event.getView()).getHolder() instanceof RulesMenu) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!plugin.isEnabled() || !(event.getInventory().getHolder() instanceof RulesMenu menu)
                || !(event.getPlayer() instanceof Player player)) return;
        plugin.getTasks().later(player, () -> {
            if (player.isOnline() && !player.isDead() && requiresAcceptance(player)
                    && !(ServerApi.topInventory(player.getOpenInventory()).getHolder() instanceof RulesMenu)) {
                open(player, menu.page);
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) { prompt(event.getPlayer()); }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) { prompt(event.getPlayer()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!requiresAcceptance(event.getPlayer()) || !changesPosition(event)) return;
        Location from = event.getFrom().clone();
        from.setYaw(event.getTo().getYaw());
        from.setPitch(event.getTo().getPitch());
        event.setTo(from);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (requiresAcceptance(event.getPlayer()) && changesPosition(event)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) { onTeleport(event); }

    private static boolean changesPosition(PlayerMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        return to != null && (from.getWorld() != to.getWorld() || from.getX() != to.getX()
                || from.getY() != to.getY() || from.getZ() != to.getZ());
    }

    public void registerMountListener(PluginManager manager) {
        manager.registerEvent(ServerApi.mountEventType(), this, EventPriority.HIGHEST,
                (listener, event) -> onMount((EntityEvent) event), plugin, true);
    }

    public void onMount(EntityEvent event) {
        if (event instanceof Cancellable cancellable && event.getEntity() instanceof Player player
                && requiresAcceptance(player)) cancellable.setCancelled(true);
    }

    private static final class RulesMenu implements InventoryHolder {
        private final UUID owner;
        private final int page;
        private final RulesAgreement agreement;
        private Inventory inventory;

        private RulesMenu(UUID owner, int page, RulesAgreement agreement) {
            this.owner = owner;
            this.page = page;
            this.agreement = agreement;
        }
        @Override
        public Inventory getInventory() { return inventory; }
    }
}
