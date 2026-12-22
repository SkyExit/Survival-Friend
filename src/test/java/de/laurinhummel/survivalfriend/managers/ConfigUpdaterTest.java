package de.laurinhummel.survivalfriend.managers;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.Assert.*;

public class ConfigUpdaterTest {
    private static final Logger LOGGER = Logger.getLogger(ConfigUpdaterTest.class.getName());

    private YamlConfiguration resource(String name) throws Exception {
        var config = new YamlConfiguration();
        try (var input = getClass().getResourceAsStream(name)) {
            assertNotNull(name, input);
            config.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        return config;
    }

    private YamlConfiguration defaults() throws Exception {
        return resource("/config.yml");
    }

    private YamlConfiguration roundTrip(YamlConfiguration config) throws InvalidConfigurationException {
        var reloaded = new YamlConfiguration();
        reloaded.loadFromString(config.saveToString());
        return reloaded;
    }

    @Test
    public void migratesRelease098WithoutOverwritingSettings() throws Exception {
        var old = resource("/config/0.9.8.yml");
        old.set("enabled", false);
        old.set("spf.mobs", List.of());
        old.set("craftable-light-blocks.access", 2);
        old.set("pearl-stasis.dummy-height", 0.6);
        old.set("custom-key", "keep me");
        var original = roundTrip(old);

        assertTrue(ConfigUpdater.update(old, defaults(), LOGGER));
        var migrated = roundTrip(old);
        for (String key : original.getKeys(true)) {
            if (!original.isConfigurationSection(key)) {
                assertEquals(key, original.get(key), migrated.get(key));
            }
        }
        assertEquals(ConfigUpdater.CURRENT_VERSION, migrated.get("configVersion"));
        assertTrue(migrated.isString("configVersion"));
        assertFalse(migrated.getBoolean("sapling-droprate.enable"));
        assertEquals(5.0, migrated.getDouble("sapling-droprate.rates.oak"), 0);
        assertEquals(2.5, migrated.getDouble("sapling-droprate.rates.jungle"), 0);
        assertEquals(5.0, migrated.getDouble("sapling-droprate.rates.poplar"), 0);
        assertEquals(0.0, migrated.getDouble("sapling-droprate.rates.mangrove"), 0);
        assertFalse(migrated.getComments("sapling-droprate.rates").isEmpty());
        assertEquals("off", migrated.getString("minecart-speed.mode"));
        assertTrue(migrated.isString("minecart-speed.mode"));
        assertEquals(1.0, migrated.getDouble("minecart-speed.multiplier"), 0);
        assertEquals(2.0, migrated.getDouble("minecart-speed.acceleration-multiplier"), 0);
        assertFalse(migrated.getComments("minecart-speed.mode").isEmpty());
        assertFalse(migrated.getComments("minecart-speed.multiplier").isEmpty());
        assertFalse(migrated.getComments("minecart-speed.acceleration-multiplier").isEmpty());
        assertFalse(ConfigUpdater.update(migrated, defaults(), LOGGER));
    }

    @Test
    public void migratesRelease0910WithoutOverwritingSettings() throws Exception {
        var old = resource("/config/0.9.10.yml");
        old.set("enabled", false);
        old.set("sapling-droprate.enable", true);
        old.set("sapling-droprate.rates.oak", 22.5);
        old.set("tpa.cooldown-seconds", 99);
        old.set("custom-key", "keep-0910");
        var original = roundTrip(old);

        assertTrue(ConfigUpdater.update(old, defaults(), LOGGER));
        var migrated = roundTrip(old);
        for (String key : original.getKeys(true)) {
            if (!"configVersion".equals(key) && !original.isConfigurationSection(key)) {
                assertEquals(key, original.get(key), migrated.get(key));
            }
        }
        assertEquals(ConfigUpdater.CURRENT_VERSION, migrated.get("configVersion"));
        assertTrue(migrated.isString("configVersion"));
        assertEquals("off", migrated.getString("minecart-speed.mode"));
        assertTrue(migrated.isString("minecart-speed.mode"));
        assertEquals(1.0, migrated.getDouble("minecart-speed.multiplier"), 0);
        assertEquals(2.0, migrated.getDouble("minecart-speed.acceleration-multiplier"), 0);
        assertFalse(migrated.getComments("minecart-speed.mode").isEmpty());
        assertFalse(migrated.getComments("minecart-speed.multiplier").isEmpty());
        assertFalse(migrated.getComments("minecart-speed.acceleration-multiplier").isEmpty());
        assertFalse(ConfigUpdater.update(migrated, defaults(), LOGGER));
    }

    @Test
    public void normalizesAndValidatesMinecartSpeedSettings() throws Exception {
        var yamlOff = defaults();
        yamlOff.set("minecart-speed.mode", false);
        assertTrue(ConfigUpdater.update(yamlOff, defaults(), LOGGER));
        assertEquals("off", yamlOff.getString("minecart-speed.mode"));
        assertTrue(yamlOff.isString("minecart-speed.mode"));
        assertFalse(ConfigUpdater.update(roundTrip(yamlOff), defaults(), LOGGER));

        var variant1 = defaults();
        variant1.set("minecart-speed.mode", "ONLY_PLAYERS");
        assertTrue(ConfigUpdater.update(variant1, defaults(), LOGGER));
        assertEquals("only-players", variant1.getString("minecart-speed.mode"));
        assertFalse(ConfigUpdater.update(roundTrip(variant1), defaults(), LOGGER));

        var variant2 = defaults();
        variant2.set("minecart-speed.mode", "Only Players");
        assertTrue(ConfigUpdater.update(variant2, defaults(), LOGGER));
        assertEquals("only-players", variant2.getString("minecart-speed.mode"));

        var variant3 = defaults();
        variant3.set("minecart-speed.mode", "ALL");
        assertTrue(ConfigUpdater.update(variant3, defaults(), LOGGER));
        assertEquals("all", variant3.getString("minecart-speed.mode"));

        for (Object bad : List.of(true, 42, "turbo")) {
            var invalid = defaults();
            invalid.set("minecart-speed.mode", bad);
            assertTrue(ConfigUpdater.update(invalid, defaults(), LOGGER));
            assertEquals("off", invalid.getString("minecart-speed.mode"));
            assertTrue(invalid.isString("minecart-speed.mode"));
        }

        double[][] validAndRounded = {
                {0.01, 0.01}, {1.00, 1.00}, {2.50, 2.50}, {125.00, 125.00}, {1.236, 1.24}
        };
        for (double[] pair : validAndRounded) {
            var cfg = defaults();
            cfg.set("minecart-speed.multiplier", pair[0]);
            boolean expectedModified = pair[0] != pair[1];
            assertEquals(expectedModified, ConfigUpdater.update(cfg, defaults(), LOGGER));
            assertEquals(pair[1], cfg.getDouble("minecart-speed.multiplier"), 0.0);
        }

        double[][] clamped = {{0.0, 0.01}, {-2.0, 0.01}, {500.0, 125.00}};
        for (double[] pair : clamped) {
            var cfg = defaults();
            cfg.set("minecart-speed.multiplier", pair[0]);
            assertTrue(ConfigUpdater.update(cfg, defaults(), LOGGER));
            assertEquals(pair[1], cfg.getDouble("minecart-speed.multiplier"), 0.0);
        }

        for (Object bad : new Object[]{"fast", Double.NaN, Double.POSITIVE_INFINITY, null}) {
            var cfg = defaults();
            cfg.set("minecart-speed.multiplier", bad);
            assertTrue(ConfigUpdater.update(cfg, defaults(), LOGGER));
            assertEquals(1.0, cfg.getDouble("minecart-speed.multiplier"), 0.0);
        }

        double[][] validAccel = {{0.0, 0.0}, {1.0, 1.0}, {2.0, 2.0}, {10.0, 10.0}, {1.236, 1.24}};
        for (double[] pair : validAccel) {
            var cfg = defaults();
            cfg.set("minecart-speed.acceleration-multiplier", pair[0]);
            assertEquals(pair[0] != pair[1], ConfigUpdater.update(cfg, defaults(), LOGGER));
            assertEquals(pair[1], cfg.getDouble("minecart-speed.acceleration-multiplier"), 0.0);
        }

        double[][] clampedAccel = {{-1.0, 0.0}, {25.0, 10.0}};
        for (double[] pair : clampedAccel) {
            var cfg = defaults();
            cfg.set("minecart-speed.acceleration-multiplier", pair[0]);
            assertTrue(ConfigUpdater.update(cfg, defaults(), LOGGER));
            assertEquals(pair[1], cfg.getDouble("minecart-speed.acceleration-multiplier"), 0.0);
        }

        for (Object bad : new Object[]{"fast", Double.NaN, Double.POSITIVE_INFINITY, null}) {
            var cfg = defaults();
            cfg.set("minecart-speed.acceleration-multiplier", bad);
            assertTrue(ConfigUpdater.update(cfg, defaults(), LOGGER));
            assertEquals(2.0, cfg.getDouble("minecart-speed.acceleration-multiplier"), 0.0);
        }
    }

    @Test
    public void migratesHistoricalAliasesAndPreservesExplicitNewValues() throws Exception {
        var legacy = new YamlConfiguration();
        legacy.set("block-transformation.enable", false);
        legacy.set("oven-glass.enable", true);
        legacy.set("pearl-stasis.chunk-radius", 4);
        legacy.set("craftable-light-blocks.enable", true);
        legacy.set("rules.entries", List.of("Keep this rule for the rules.yml importer"));

        assertTrue(ConfigUpdater.update(legacy, defaults(), LOGGER));
        var migrated = roundTrip(legacy);
        assertFalse(migrated.getBoolean("cauldron-concrete.enable"));
        assertTrue(migrated.getBoolean("oven-glass.enable"));
        assertFalse(migrated.contains("block-transformation", true));
        assertEquals(4, migrated.getInt("pearl-stasis.block-ticking-radius"));
        assertFalse(migrated.contains("pearl-stasis.chunk-radius", true));
        assertEquals(1, migrated.getInt("craftable-light-blocks.access"));
        assertFalse(migrated.contains("craftable-light-blocks.enable", true));
        assertEquals(legacy.getStringList("rules.entries"), migrated.getStringList("rules.entries"));
        assertFalse(ConfigUpdater.update(migrated, defaults(), LOGGER));
    }

    @Test
    public void fillsMissingKeysAndValidatesRatesOnEveryReload() throws Exception {
        var config = defaults();
        config.set("sapling-droprate.enable", true);
        config.set("sapling-droprate.rates.oak", 0);
        config.set("sapling-droprate.rates.birch", 100);
        config.set("sapling-droprate.rates.spruce", 12.75);
        config.set("sapling-droprate.rates.jungle", -3);
        config.set("sapling-droprate.rates.cherry", 101);
        config.set("sapling-droprate.rates.pale-oak", "invalid");
        config.set("sapling-droprate.rates.mangrove", Double.NaN);
        config.set("sapling-droprate.rates.poplar", null);
        config.set("spf.protection-seconds", 0);

        assertTrue(ConfigUpdater.update(config, defaults(), LOGGER));
        assertTrue(config.getBoolean("sapling-droprate.enable"));
        assertEquals(0.0, config.getDouble("sapling-droprate.rates.oak"), 0);
        assertEquals(100.0, config.getDouble("sapling-droprate.rates.birch"), 0);
        assertEquals(12.75, config.getDouble("sapling-droprate.rates.spruce"), 0);
        assertEquals(0.0, config.getDouble("sapling-droprate.rates.jungle"), 0);
        assertEquals(100.0, config.getDouble("sapling-droprate.rates.cherry"), 0);
        assertEquals(5.0, config.getDouble("sapling-droprate.rates.pale-oak"), 0);
        assertEquals(0.0, config.getDouble("sapling-droprate.rates.mangrove"), 0);
        assertEquals(5.0, config.getDouble("sapling-droprate.rates.poplar"), 0);
        assertEquals(1, config.getInt("spf.protection-seconds"));
        assertFalse(ConfigUpdater.update(roundTrip(config), defaults(), LOGGER));
    }

    @Test
    public void repairsMalformedSaplingSettings() throws Exception {
        var config = defaults();
        config.set("sapling-droprate.enable", "invalid");
        config.set("sapling-droprate.rates", "invalid");

        assertTrue(ConfigUpdater.update(config, defaults(), LOGGER));
        assertFalse(config.getBoolean("sapling-droprate.enable"));
        assertTrue(config.isBoolean("sapling-droprate.enable"));
        assertEquals(5.0, config.getDouble("sapling-droprate.rates.oak"), 0);
        assertEquals(2.5, config.getDouble("sapling-droprate.rates.jungle"), 0);
        assertFalse(ConfigUpdater.update(roundTrip(config), defaults(), LOGGER));
    }

    @Test
    public void leavesCompleteCurrentConfigUnmodified() throws Exception {
        var config = defaults();
        String original = config.saveToString();
        assertFalse(ConfigUpdater.update(config, defaults(), LOGGER));
        assertEquals(original, config.saveToString());
    }

    @Test
    public void normalizesNumericVersionToString() throws Exception {
        var config = defaults();
        config.set("configVersion", Integer.parseInt(ConfigUpdater.CURRENT_VERSION));
        assertTrue(ConfigUpdater.update(config, defaults(), LOGGER));
        assertTrue(roundTrip(config).isString("configVersion"));
    }

    @Test(expected = InvalidConfigurationException.class)
    public void rejectsUnknownFutureSchema() throws Exception {
        var config = defaults();
        config.set("configVersion", String.valueOf(Integer.parseInt(ConfigUpdater.CURRENT_VERSION) + 1));
        ConfigUpdater.update(config, defaults(), LOGGER);
    }
}
