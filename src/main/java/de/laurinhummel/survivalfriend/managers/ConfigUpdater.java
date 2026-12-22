package de.laurinhummel.survivalfriend.managers;

import de.laurinhummel.survivalfriend.events.MinecartSpeed;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Locale;
import java.util.logging.Logger;

/** Migrates a loaded config before it is saved or made active. */
public final class ConfigUpdater {
    public static final String VERSION_PATH = "configVersion";
    public static final String CURRENT_VERSION = "3";

    private ConfigUpdater() { }

    public static boolean update(FileConfiguration config, FileConfiguration defaults, Logger logger)
            throws InvalidConfigurationException {
        int version = readVersion(config);
        if (version > Integer.parseInt(CURRENT_VERSION)) {
            throw new InvalidConfigurationException("Unsupported newer configVersion " + version);
        }
        if (!CURRENT_VERSION.equals(defaults.get(VERSION_PATH))) {
            throw new IllegalStateException("Default configVersion must match ConfigUpdater.CURRENT_VERSION");
        }

        // All releases through 0.9.8 had unversioned configurations. Keep their
        // aliases readable even if an administrator has copied one into a versioned file.
        boolean modified = migrateLegacyKeys(config);

        // Merge actual values and comments before publishing so users can edit the new
        // settings immediately. Existing explicit values (including false/0/empty lists) win.
        config.setDefaults(defaults);
        for (String key : defaults.getKeys(true)) {
            if (config.contains(key, true)) continue;
            if (defaults.isConfigurationSection(key)) {
                config.createSection(key);
            } else {
                config.set(key, defaults.get(key));
            }
            config.setComments(key, defaults.getComments(key));
            config.setInlineComments(key, defaults.getInlineComments(key));
            modified = true;
        }

        if (!CURRENT_VERSION.equals(config.get(VERSION_PATH))) {
            config.set(VERSION_PATH, CURRENT_VERSION);
            modified = true;
        }
        config.options().copyDefaults(true);

        modified |= validateSaplings(config, defaults, logger);
        modified |= validateMinecartSpeed(config, defaults, logger);
        String lightAccess = "craftable-light-blocks.access";
        int access = config.getInt(lightAccess);
        if (!config.isInt(lightAccess) || access < 1 || access > 3) {
            logger.warning(lightAccess + " must be 1, 2 or 3; using 3");
            config.set(lightAccess, 3);
            modified = true;
        }
        int range = config.getInt("beacon-range-extender.range", 100);
        int clamped = Math.max(50, Math.min(1000, range));
        if (!config.isInt("beacon-range-extender.range") || range != clamped) {
            logger.warning("beacon-range-extender.range must be an integer from 50 to 1000; using " + clamped);
            config.set("beacon-range-extender.range", clamped);
            modified = true;
        }
        modified |= clampMinInt(config, logger, "spf.protection-seconds", 300, 1);
        modified |= clampMinInt(config, logger, "spf.max-mobs-per-portal", 64, 1);
        modified |= clampMinInt(config, logger, "pearl-stasis.max-chambers-per-player", 2, 1);
        modified |= clampMinInt(config, logger, "pearl-stasis.max-chunks-total", 180, 1);
        return modified;
    }

    private static int readVersion(FileConfiguration config) throws InvalidConfigurationException {
        if (!config.contains(VERSION_PATH, true)) return 0;
        try {
            int version = Integer.parseInt(String.valueOf(config.get(VERSION_PATH)));
            if (version >= 0) return version;
        } catch (NumberFormatException ignored) { }
        throw new InvalidConfigurationException("configVersion must be a non-negative schema version");
    }

    private static boolean migrateLegacyKeys(FileConfiguration config) {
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
        String lightAccess = "craftable-light-blocks.access";
        String legacyLightSwitch = "craftable-light-blocks.enable";
        if (config.contains(legacyLightSwitch, true)) {
            if (!config.contains(lightAccess, true)) {
                config.set(lightAccess, config.getBoolean(legacyLightSwitch) ? 1 : 3);
            }
            config.set(legacyLightSwitch, null);
            modified = true;
        }
        return modified;
    }

    private static boolean validateSaplings(FileConfiguration config, FileConfiguration defaults, Logger logger) {
        boolean modified = false;
        String enable = "sapling-droprate.enable";
        if (!config.isBoolean(enable)) {
            logger.warning(enable + " must be true or false; using false");
            config.set(enable, false);
            modified = true;
        }
        var rates = defaults.getConfigurationSection("sapling-droprate.rates");
        for (String tree : rates.getKeys(false)) {
            String path = "sapling-droprate.rates." + tree;
            Object value = config.get(path);
            double rate = value instanceof Number number ? number.doubleValue() : Double.NaN;
            double validated = Double.isFinite(rate) ? Math.max(0, Math.min(100, rate)) : defaults.getDouble(path);
            if (rate != validated) {
                logger.warning(path + " must be a finite percentage from 0 to 100; using " + validated);
                config.set(path, validated);
                modified = true;
            }
        }
        return modified;
    }

    private static boolean validateMinecartSpeed(FileConfiguration config, FileConfiguration defaults, Logger logger) {
        boolean modified = false;
        String modePath = MinecartSpeed.MODE_PATH;
        Object rawMode = config.get(modePath);
        MinecartSpeed.Mode parsedMode = MinecartSpeed.Mode.parseOrNull(rawMode);
        if (parsedMode == null) {
            logger.warning(modePath + " must be off, only-players or all; using off");
            config.set(modePath, MinecartSpeed.Mode.OFF.configValue());
            modified = true;
        } else if (!config.isString(modePath) || !parsedMode.configValue().equals(rawMode)) {
            config.set(modePath, parsedMode.configValue());
            modified = true;
        }

        String multiplierPath = MinecartSpeed.MULTIPLIER_PATH;
        Object rawMultiplier = config.get(multiplierPath);
        double multiplier = rawMultiplier instanceof Number number ? number.doubleValue() : Double.NaN;
        double validated = MinecartSpeed.sanitizeMultiplier(multiplier,
                defaults.getDouble(multiplierPath, MinecartSpeed.DEFAULT_MULTIPLIER));
        if (!Double.isFinite(multiplier) || multiplier != validated) {
            logger.warning(multiplierPath + " must be a finite number from 0.01 to 125.00; using "
                    + String.format(Locale.ROOT, "%.2f", validated));
            config.set(multiplierPath, validated);
            modified = true;
        }

        String accelPath = MinecartSpeed.ACCELERATION_MULTIPLIER_PATH;
        Object rawAccel = config.get(accelPath);
        double accel = rawAccel instanceof Number number ? number.doubleValue() : Double.NaN;
        double validatedAccel = MinecartSpeed.sanitizeAccelerationMultiplier(accel,
                defaults.getDouble(accelPath, MinecartSpeed.DEFAULT_ACCELERATION_MULTIPLIER));
        if (!Double.isFinite(accel) || accel != validatedAccel) {
            logger.warning(accelPath + " must be a finite number from 0.00 to 10.00; using "
                    + String.format(Locale.ROOT, "%.2f", validatedAccel));
            config.set(accelPath, validatedAccel);
            modified = true;
        }
        return modified;
    }

    private static boolean clampMinInt(FileConfiguration config, Logger logger, String path, int fallback, int min) {
        int raw = config.getInt(path, fallback);
        int clamped = Math.max(min, raw);
        if (!config.isInt(path) || raw != clamped) {
            logger.warning(path + " must be an integer >= " + min + "; using " + clamped);
            config.set(path, clamped);
            return true;
        }
        return false;
    }
}
