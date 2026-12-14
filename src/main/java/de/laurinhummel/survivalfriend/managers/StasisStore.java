package de.laurinhummel.survivalfriend.managers;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Only immutable coordinates and UUIDs are persisted; entities belong to their region. */
public final class StasisStore {
    public record RestingCollisions(double y, Set<Integer> blocks) { }

    public static final class Chamber {
        public final UUID id;
        public final UUID owner;
        public final String world;
        public final double x, y, z;
        public volatile boolean pending;
        public volatile RestingCollisions restingCollisions;

        public Chamber(UUID id, UUID owner, Location anchor) {
            this(id, owner, anchor.getWorld().getName(), anchor.getX(), anchor.getY(), anchor.getZ(), false, null);
        }

        private Chamber(UUID id, UUID owner, String world, double x, double y, double z,
                        boolean pending, RestingCollisions restingCollisions) {
            this.id = id;
            this.owner = owner;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.pending = pending;
            this.restingCollisions = restingCollisions;
        }

        public Location location(World loadedWorld, double height) {
            return new Location(loadedWorld, x, Math.floor(y) + height, z);
        }
    }

    private final JavaPlugin plugin;
    private final File file;

    public StasisStore(JavaPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "pearl-stasis.yml");
    }

    public List<Chamber> load() {
        List<Chamber> chambers = new ArrayList<>();
        YamlConfiguration data = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection entries = data.getConfigurationSection("chambers");
        if (entries == null) return chambers;
        for (String key : entries.getKeys(false)) {
            try {
                ConfigurationSection entry = entries.getConfigurationSection(key);
                if (entry == null) throw new IllegalArgumentException("Missing chamber data");
                String world = entry.getString("world");
                double x = entry.getDouble("x", Double.NaN), y = entry.getDouble("y", Double.NaN), z = entry.getDouble("z", Double.NaN);
                if (world == null || world.isBlank() || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                        || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000) {
                    throw new IllegalArgumentException("Invalid chamber coordinates");
                }
                RestingCollisions resting = entry.contains("resting-collisions")
                        ? new RestingCollisions(entry.getDouble("resting-y", y),
                                Set.copyOf(entry.getIntegerList("resting-collisions"))) : null;
                chambers.add(new Chamber(UUID.fromString(key), UUID.fromString(entry.getString("owner", "")), world,
                        x, y, z, entry.getBoolean("pending"), resting));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Ignoring invalid pearl stasis record " + key + ": " + e.getMessage());
            }
        }
        return chambers;
    }

    public synchronized boolean save(Collection<Chamber> chambers) {
        YamlConfiguration data = new YamlConfiguration();
        for (Chamber chamber : chambers) {
            String path = "chambers." + chamber.id + ".";
            data.set(path + "owner", chamber.owner.toString());
            data.set(path + "world", chamber.world);
            data.set(path + "x", chamber.x);
            data.set(path + "y", chamber.y);
            data.set(path + "z", chamber.z);
            data.set(path + "pending", chamber.pending);
            RestingCollisions resting = chamber.restingCollisions;
            if (resting != null) {
                List<Integer> sorted = new ArrayList<>(resting.blocks());
                Collections.sort(sorted);
                data.set(path + "resting-y", resting.y());
                data.set(path + "resting-collisions", sorted);
            }
        }
        Path temporary = null;
        try {
            Files.createDirectories(file.toPath().getParent());
            temporary = Files.createTempFile(file.toPath().getParent(), file.getName() + ".", ".tmp");
            Files.writeString(temporary, data.saveToString(), StandardCharsets.UTF_8);
            try { Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING); }
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save pearl stasis chambers: " + e.getMessage());
            return false;
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException ignored) { }
            }
        }
    }
}
