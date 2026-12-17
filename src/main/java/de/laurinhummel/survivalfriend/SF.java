package de.laurinhummel.survivalfriend;

import de.laurinhummel.survivalfriend.commands.*;
import de.laurinhummel.survivalfriend.events.*;
import de.laurinhummel.survivalfriend.compat.ServerPlatform;
import de.laurinhummel.survivalfriend.managers.ConfigAccess;
import de.laurinhummel.survivalfriend.managers.RulesAgreement;
import de.laurinhummel.survivalfriend.scheduling.ServerTasks;
import org.bukkit.Bukkit;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.configuration.InvalidConfigurationException;

public final class SF extends JavaPlugin {
    private record LoadedSettings(FileConfiguration config, boolean modified) { }

    private static SF plugin;
    private final Object configWriteLock = new Object();
    private Rules rules;
    private ServerTasks tasks;
    private PearlStasis pearlStasis;
    private BlockTransformation blockTransformation;
    private CraftingRecipes craftingRecipes;
    private BeaconRangeExtender beaconRangeExtender;
    private SoloPortalFarm soloPortalFarm;
    private PlayerSitting playerSitting;
    private TPA tpa;
    private MenuSF menu;
    private volatile FileConfiguration liveConfig;

    @Override
    public void onLoad() { plugin = this; }

    @Override
    public void onEnable() {
        tasks = new ServerTasks(this);
        saveDefaultConfig();
        RulesAgreement initialRules;
        try {
            LoadedSettings loaded = loadSettings();
            boolean rulesMigrated = loaded.config().contains("rules.entries", true)
                    || loaded.config().contains("regeln", true);
            initialRules = Rules.load(this, loaded.config());
            if (loaded.modified() || rulesMigrated) {
                try {
                    writeConfigAtomically(loaded.config());
                } catch (IOException error) {
                    getLogger().log(Level.SEVERE, "Could not save SurvivalFriend configuration", error);
                }
            }
            liveConfig = loaded.config();
        } catch (Exception error) {
            throw new IllegalStateException("Could not load SurvivalFriend configuration", error);
        }

        rules = new Rules(this, initialRules);
        menu = new MenuSF();
        tpa = new TPA(this);
        Compass compass = new Compass();
        PluginManager pluginManager = Bukkit.getPluginManager();
        pluginManager.registerEvents(menu, this);
        pluginManager.registerEvents(new CancelCreeper(), this);
        pluginManager.registerEvents(new CancelCropTrampling(), this);
        playerSitting = new PlayerSitting(this);
        playerSitting.registerListeners(pluginManager);
        soloPortalFarm = new SoloPortalFarm(this);
        soloPortalFarm.start(pluginManager);
        beaconRangeExtender = new BeaconRangeExtender(this);
        pluginManager.registerEvents(beaconRangeExtender, this);
        beaconRangeExtender.start();
        blockTransformation = new BlockTransformation(this);
        pluginManager.registerEvents(blockTransformation, this);
        blockTransformation.start();
        craftingRecipes = new CraftingRecipes(this);
        craftingRecipes.start(pluginManager);
        if (ServerPlatform.isFolia()) {
            pluginManager.registerEvents(new GravityDuplication(this), this);
            pearlStasis = new PearlStasis(this);
            pluginManager.registerEvents(pearlStasis, this);
            pearlStasis.refresh();
        }
        pluginManager.registerEvents(new HarderDragon(), this);
        pluginManager.registerEvents(new TotemPop(), this);
        pluginManager.registerEvents(rules, this);
        rules.registerMountListener(pluginManager);
        pluginManager.registerEvents(tpa, this);

        getCommand("menusf").setExecutor(menu);
        getCommand("menusf").setTabCompleter(menu);
        getCommand("compass").setExecutor(compass);
        getCommand("compass").setTabCompleter(compass);
        getCommand("enderchest").setExecutor(new Enderchest());
        getCommand("workbench").setExecutor(new Workbench());
        getCommand("tpa").setExecutor(tpa);
        getCommand("tpa").setTabCompleter(tpa);
        getCommand("rules").setExecutor(rules);
        getCommand("rules").setTabCompleter((sender, command, alias, args) -> java.util.Collections.emptyList());
        Bukkit.getOnlinePlayers().forEach(player -> tasks.execute(player, () -> rules.prompt(player)));
    }

    @Override
    public FileConfiguration getConfig() { return liveConfig == null ? super.getConfig() : liveConfig; }

    @Override
    public void saveConfig() {
        synchronized (configWriteLock) {
            FileConfiguration current;
            synchronized (ConfigAccess.LOCK) {
                current = getConfig();
            }
            try {
                writeConfigAtomically(current);
            } catch (IOException error) {
                getLogger().log(Level.SEVERE, "Could not save SurvivalFriend configuration", error);
            }
        }
    }

    /** Mutates a copy of the live config, replaces config.yml atomically, and publishes only on success. */
    public void updateConfig(Consumer<FileConfiguration> mutator) throws IOException {
        synchronized (configWriteLock) {
            YamlConfiguration candidate;
            synchronized (ConfigAccess.LOCK) {
                try {
                    candidate = copyConfig(getConfig());
                } catch (InvalidConfigurationException error) {
                    throw new IOException("Could not copy SurvivalFriend configuration", error);
                }
            }
            mutator.accept(candidate);
            writeConfigAtomically(candidate);
            synchronized (ConfigAccess.LOCK) {
                liveConfig = candidate;
            }
        }
    }

    private YamlConfiguration copyConfig(FileConfiguration source) throws InvalidConfigurationException {
        YamlConfiguration copy = new YamlConfiguration();
        copy.loadFromString(source.saveToString());
        if (source.getDefaults() != null) copy.setDefaults(source.getDefaults());
        copy.options().copyDefaults(source.options().copyDefaults());
        return copy;
    }

    private void writeConfigAtomically(FileConfiguration config) throws IOException {
        Path target = new File(getDataFolder(), "config.yml").toPath();
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, "config.yml.", ".tmp");
        try {
            Files.writeString(temporary, config.saveToString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException error) {
                getLogger().log(Level.WARNING, "Could not remove temporary config file", error);
            }
        }
    }

    /** Parse before publishing: malformed YAML leaves the running configuration intact. */
    private LoadedSettings loadSettings() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.load(new File(getDataFolder(), "config.yml"));
        YamlConfiguration defaults;
        try (var resource = getResource("config.yml")) {
            if (resource == null) throw new IllegalStateException("Missing default config.yml");
            defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(resource, StandardCharsets.UTF_8));
            config.setDefaults(defaults);
        }
        boolean modified = false;
        if (config.contains("block-transformation.enable", true)) {
            boolean previous = config.getBoolean("block-transformation.enable");
            for (String path : new String[]{"cauldron-concrete.enable", "oven-glass.enable"}) {
                if (!config.contains(path, true)) config.set(path, previous);
            }
            config.set("block-transformation", null);
            modified = true;
        }
        if (config.contains("pearl-stasis.chunk-radius", true)) {
            if (!config.contains("pearl-stasis.block-ticking-radius", true)) {
                config.set("pearl-stasis.block-ticking-radius", config.getInt("pearl-stasis.chunk-radius", 1));
            }
            config.set("pearl-stasis.chunk-radius", null);
            modified = true;
        }
        String lightAccess = MenuSF.MenuItems.CRAFTABLE_LIGHT_BLOCKS.getPath();
        String legacyLightSwitch = "craftable-light-blocks.enable";
        if (config.contains(legacyLightSwitch, true)) {
            if (!config.contains(lightAccess, true)) {
                config.set(lightAccess, config.getBoolean(legacyLightSwitch) ? 1 : 3);
            }
            config.set(legacyLightSwitch, null);
            modified = true;
        }
        if (config.contains(lightAccess, true)) {
            int access = config.getInt(lightAccess);
            if (!config.isInt(lightAccess) || access < 1 || access > 3) {
                getLogger().warning(lightAccess + " must be 1, 2 or 3; using 3");
                config.set(lightAccess, 3);
                modified = true;
            }
        }
        for (String key : defaults.getKeys(true)) {
            if (!defaults.isConfigurationSection(key) && !config.contains(key, true)) {
                modified = true;
                break;
            }
        }
        config.options().copyDefaults(true);
        int range = config.getInt("beacon-range-extender.range", 100);
        int clamped = Math.max(50, Math.min(1000, range));
        if (!config.isInt("beacon-range-extender.range") || range != clamped) {
            getLogger().warning("beacon-range-extender.range must be an integer from 50 to 1000; using " + clamped);
            modified = true;
        }
        config.set("beacon-range-extender.range", clamped);
        modified |= clampMinInt(config, "spf.protection-seconds", 300, 1);
        modified |= clampMinInt(config, "spf.max-mobs-per-portal", 64, 1);
        modified |= clampMinInt(config, "pearl-stasis.max-chambers-per-player", 2, 1);
        modified |= clampMinInt(config, "pearl-stasis.max-chunks-total", 180, 1);
        // A configuration carried over from Folia must not retain enabled Folia fixes.
        for (MenuSF.MenuItems item : MenuSF.MenuItems.values()) {
            if (!item.isAvailable() && config.getBoolean(item.getPath())) {
                config.set(item.getPath(), false);
                String reason = ServerPlatform.isCanvas()
                        ? "Canvas handles this natively; the Folia workaround is not needed."
                        : "this feature requires Folia.";
                getLogger().info("Disabled " + item.getPath() + ": " + reason);
                modified = true;
            }
        }
        return new LoadedSettings(config, modified);
    }

    private boolean clampMinInt(FileConfiguration config, String path, int fallback, int min) {
        int raw = config.getInt(path, fallback);
        int clamped = Math.max(min, raw);
        if (!config.isInt(path) || raw != clamped) {
            getLogger().warning(path + " must be an integer >= " + min + "; using " + clamped);
            config.set(path, clamped);
            return true;
        }
        return false;
    }

    public void reloadSettings() throws Exception {
        synchronized (configWriteLock) {
            LoadedSettings loaded = loadSettings();
            boolean rulesMigrated = loaded.config().contains("rules.entries", true)
                    || loaded.config().contains("regeln", true);
            RulesAgreement next = Rules.load(this, loaded.config());
            if (loaded.modified() || rulesMigrated) {
                writeConfigAtomically(loaded.config());
            }
            // Match the lock order of rules menu clicks and publish both configurations together.
            synchronized (rules) {
                synchronized (ConfigAccess.LOCK) {
                    rules.reload(next);
                    liveConfig = loaded.config();
                }
            }
        }
        soloPortalFarm.reload();
        tpa.reload();
        if (pearlStasis != null) pearlStasis.reload();
        playerSitting.refresh();
        Bukkit.getOnlinePlayers().forEach(player -> tasks.later(player, () -> {
            rules.refresh(player);
            menu.refresh(player);
        }));
    }

    @Override
    public void onDisable() {
        if (beaconRangeExtender != null) beaconRangeExtender.close();
        if (blockTransformation != null) blockTransformation.close();
        if (craftingRecipes != null) craftingRecipes.close();
        if (soloPortalFarm != null) soloPortalFarm.close();
        if (pearlStasis != null) pearlStasis.close();
        if (playerSitting != null) playerSitting.close();
        if (tasks != null) tasks.close();
    }

    public static SF getPlugin() { return plugin; }
    public Rules getRules() { return rules; }
    public ServerTasks getTasks() { return tasks; }
    public PearlStasis getPearlStasis() { return pearlStasis; }
    public PlayerSitting getPlayerSitting() { return playerSitting; }
}
