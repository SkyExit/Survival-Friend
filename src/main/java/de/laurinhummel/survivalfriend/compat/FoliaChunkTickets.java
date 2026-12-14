package de.laurinhummel.survivalfriend.compat;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Folia's Bukkit API only supports entity-ticking plugin tickets. */
public final class FoliaChunkTickets {
    private final Method getHandle;
    private final Method getScheduler;
    private final Field holderManager;
    private final Method addTicket;
    private final Method removeTicket;
    private final Object ticketType;
    private final int entityLevel;
    private final int blockLevel;

    public FoliaChunkTickets() throws ReflectiveOperationException {
        ClassLoader serverLoader = Bukkit.getServer().getClass().getClassLoader();
        Class<?> craftWorld = serverLoader.loadClass("org.bukkit.craftbukkit.CraftWorld");
        Class<?> type = serverLoader.loadClass("net.minecraft.server.level.TicketType");
        getHandle = craftWorld.getMethod("getHandle");
        getScheduler = getHandle.getReturnType().getMethod("moonrise$getChunkTaskScheduler");
        holderManager = getScheduler.getReturnType().getField("chunkHolderManager");
        Class<?> manager = holderManager.getType();
        addTicket = manager.getMethod("addTicketAtLevel", type, int.class, int.class, int.class, Object.class);
        removeTicket = manager.getMethod("removeTicketAtLevel", type, int.class, int.class, int.class, Object.class);
        ticketType = type.getField("PLUGIN_TICKET").get(null);
        entityLevel = manager.getField("ENTITY_TICKING_TICKET_LEVEL").getInt(null);
        blockLevel = manager.getField("BLOCK_TICKING_TICKET_LEVEL").getInt(null);
    }

    public void add(Plugin plugin, World world, int x, int z, boolean entityTicking) {
        update(addTicket, plugin, world, x, z, entityTicking);
    }

    public void remove(Plugin plugin, World world, int x, int z, boolean entityTicking) {
        update(removeTicket, plugin, world, x, z, entityTicking);
    }

    private void update(Method method, Plugin plugin, World world, int x, int z, boolean entityTicking) {
        try {
            Object manager = holderManager.get(getScheduler.invoke(getHandle.invoke(world)));
            method.invoke(manager, ticketType, x, z, entityTicking ? entityLevel : blockLevel, plugin);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not update a Folia pearl stasis ticket", error);
        }
    }
}
