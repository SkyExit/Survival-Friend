package de.laurinhummel.survivalfriend.managers;

import de.laurinhummel.survivalfriend.SF;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Overlapping chambers share one plugin ticket until the last chamber releases it. */
public final class StasisChunkTickets {
    private record ChunkKey(World world, int x, int z) { }

    private final SF plugin;
    private final Map<UUID, Set<ChunkKey>> areas = new HashMap<>();
    private final Map<ChunkKey, Integer> references = new HashMap<>();

    public StasisChunkTickets(SF plugin) { this.plugin = plugin; }

    public synchronized void acquire(UUID id, Location anchor, int radius) {
        Set<ChunkKey> held = areas.computeIfAbsent(id, ignored -> new HashSet<>());
        Set<ChunkKey> desired = new HashSet<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                ChunkKey key = new ChunkKey(anchor.getWorld(), (anchor.getBlockX() >> 4) + x, (anchor.getBlockZ() >> 4) + z);
                desired.add(key);
                if (held.contains(key)) continue;
                // Register Folia's plugin ticket before awaiting the chunk. It can start loading an idle region.
                int count = references.getOrDefault(key, 0);
                if (count == 0) key.world.addPluginChunkTicket(key.x, key.z, plugin);
                references.put(key, count + 1);
                held.add(key);
            }
        }
        for (Iterator<ChunkKey> iterator = held.iterator(); iterator.hasNext();) {
            ChunkKey key = iterator.next();
            if (desired.contains(key)) continue;
            release(key);
            iterator.remove();
        }
    }

    public synchronized void release(UUID id) {
        Set<ChunkKey> area = areas.get(id);
        if (area == null) return;
        for (Iterator<ChunkKey> iterator = area.iterator(); iterator.hasNext();) {
            release(iterator.next());
            iterator.remove();
        }
        areas.remove(id);
    }

    private void release(ChunkKey key) {
        int count = references.get(key);
        if (count > 1) references.put(key, count - 1);
        else {
            key.world.removePluginChunkTicket(key.x, key.z, plugin);
            references.remove(key);
        }
    }

    public synchronized int activeChunkCount() {
        return references.size();
    }

    public synchronized boolean isHeld(UUID id) {
        return areas.containsKey(id);
    }

    public synchronized void clear() {
        // Removal does not load chunks and is also valid during plugin shutdown.
        for (ChunkKey key : references.keySet()) key.world.removePluginChunkTicket(key.x, key.z, plugin);
        references.clear();
        areas.clear();
    }
}
