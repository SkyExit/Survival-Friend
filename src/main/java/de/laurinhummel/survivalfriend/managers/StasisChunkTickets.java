package de.laurinhummel.survivalfriend.managers;

import de.laurinhummel.survivalfriend.SF;
import de.laurinhummel.survivalfriend.compat.FoliaChunkTickets;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Overlapping chambers share plugin tickets of the same ticking level. */
public final class StasisChunkTickets {
    private record ChunkKey(World world, int x, int z) { }
    private record Ticket(ChunkKey chunk, boolean entityTicking) { }

    private final SF plugin;
    private final Map<UUID, Set<Ticket>> areas = new HashMap<>();
    private final Map<Ticket, Integer> references = new HashMap<>();
    private FoliaChunkTickets folia;
    private boolean resolved;

    public StasisChunkTickets(SF plugin) { this.plugin = plugin; }

    public synchronized boolean available() {
        if (!resolved) {
            resolved = true;
            try {
                folia = new FoliaChunkTickets();
            } catch (ReflectiveOperationException | LinkageError error) {
                plugin.getLogger().warning("Pearl stasis is unavailable on this Folia build: " + error);
            }
        }
        return folia != null;
    }

    public synchronized void acquire(UUID id, Location anchor, int entityRadius, int blockRadius) {
        Set<Ticket> held = areas.computeIfAbsent(id, ignored -> new HashSet<>());
        Set<Ticket> desired = new HashSet<>();
        int centerX = anchor.getBlockX() >> 4;
        int centerZ = anchor.getBlockZ() >> 4;
        for (int x = -blockRadius; x <= blockRadius; x++) {
            for (int z = -blockRadius; z <= blockRadius; z++) {
                ChunkKey chunk = new ChunkKey(anchor.getWorld(), centerX + x, centerZ + z);
                boolean entityTicking = Math.max(Math.abs(x), Math.abs(z)) <= entityRadius;
                Ticket ticket = new Ticket(chunk, entityTicking);
                desired.add(ticket);
                if (held.contains(ticket)) continue;
                // Add before awaiting terrain so a chamber can start an idle region.
                int count = references.getOrDefault(ticket, 0);
                if (count == 0) folia.add(plugin, chunk.world, chunk.x, chunk.z, entityTicking);
                references.put(ticket, count + 1);
                held.add(ticket);
            }
        }
        for (Iterator<Ticket> iterator = held.iterator(); iterator.hasNext();) {
            Ticket ticket = iterator.next();
            if (desired.contains(ticket)) continue;
            release(ticket);
            iterator.remove();
        }
    }

    public synchronized void release(UUID id) {
        Set<Ticket> area = areas.get(id);
        if (area == null) return;
        for (Iterator<Ticket> iterator = area.iterator(); iterator.hasNext();) {
            release(iterator.next());
            iterator.remove();
        }
        areas.remove(id);
    }

    private void release(Ticket ticket) {
        int count = references.get(ticket);
        if (count > 1) references.put(ticket, count - 1);
        else {
            remove(ticket);
            references.remove(ticket);
        }
    }

    private void remove(Ticket ticket) {
        ChunkKey chunk = ticket.chunk;
        folia.remove(plugin, chunk.world, chunk.x, chunk.z, ticket.entityTicking);
    }

    public synchronized int activeChunkCount() {
        return (int) references.keySet().stream().map(Ticket::chunk).distinct().count();
    }

    public synchronized boolean isHeld(UUID id) {
        return areas.containsKey(id);
    }

    public synchronized void clear() {
        // Removal does not load chunks and is also valid during plugin shutdown.
        references.keySet().forEach(this::remove);
        references.clear();
        areas.clear();
    }
}
