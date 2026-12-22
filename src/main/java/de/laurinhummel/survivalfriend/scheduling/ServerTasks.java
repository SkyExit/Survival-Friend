package de.laurinhummel.survivalfriend.scheduling;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Optional Paper APIs are resolved through their public interfaces to retain Spigot support. */
public final class ServerTasks implements AutoCloseable {
    private final Plugin plugin;
    private final Method getScheduler;
    private final Method execute;
    private final Method teleportAsync;
    private final Method ownsEntity;
    private final Method ownsLocation;
    private final Method ownsChunk;
    private final Method getRegionScheduler;
    private final Method regionExecute;
    private final Method regionDelayed;
    private final Method getChunkAtAsync;
    private volatile boolean closed;

    public ServerTasks(Plugin plugin) {
        this.plugin = plugin;
        Method scheduler = optionalMethod(Entity.class, "getScheduler");
        getScheduler = scheduler;
        if (scheduler == null) {
            execute = null;
            teleportAsync = null;
            ownsEntity = null;
            ownsLocation = null;
            ownsChunk = null;
            getRegionScheduler = null;
            regionExecute = null;
            regionDelayed = null;
            getChunkAtAsync = null;
            // Never silently use Bukkit's scheduler on a broken/unsupported Folia API.
            try {
                Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
                throw new IllegalStateException("Folia entity scheduler API is unavailable");
            } catch (ClassNotFoundException ignored) { }
        } else {
            try {
                execute = scheduler.getReturnType().getMethod("execute", Plugin.class, Runnable.class, Runnable.class, long.class);
                teleportAsync = Entity.class.getMethod("teleportAsync", Location.class);
                ownsEntity = Bukkit.class.getMethod("isOwnedByCurrentRegion", Entity.class);
                ownsLocation = Bukkit.class.getMethod("isOwnedByCurrentRegion", Location.class);
                ownsChunk = optionalMethod(Bukkit.class, "isOwnedByCurrentRegion", World.class, int.class, int.class);
                getRegionScheduler = Bukkit.class.getMethod("getRegionScheduler");
                regionExecute = getRegionScheduler.getReturnType().getMethod("execute", Plugin.class, Location.class, Runnable.class);
                regionDelayed = getRegionScheduler.getReturnType().getMethod("runDelayed", Plugin.class, Location.class, Consumer.class, long.class);
                getChunkAtAsync = World.class.getMethod("getChunkAtAsync", int.class, int.class, boolean.class);
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException("Incomplete Paper/Folia scheduling API", e);
            }
        }
    }

    public boolean hasEntityScheduler() { return getScheduler != null; }

    public boolean owns(Entity entity) {
        return ownsEntity == null || Boolean.TRUE.equals(invoke(ownsEntity, null, entity));
    }

    public boolean owns(Location location) {
        return ownsLocation == null || Boolean.TRUE.equals(invoke(ownsLocation, null, location));
    }

    public boolean ownsChunk(World world, int chunkX, int chunkZ) {
        if (ownsChunk != null) {
            return Boolean.TRUE.equals(invoke(ownsChunk, null, world, chunkX, chunkZ));
        }
        if (ownsLocation != null) {
            return owns(new Location(world, (chunkX << 4) + 8, 0, (chunkZ << 4) + 8));
        }
        return true;
    }

    /** Use only for immediate work in a command/event's owning region, or to hand off to another entity. */
    public void execute(Entity entity, Runnable task) { execute(entity, task, () -> { }); }

    public void execute(Entity entity, Runnable task, Runnable retired) {
        if (closed || !plugin.isEnabled()) { retired.run(); return; }
        if (!hasEntityScheduler()) task.run();
        else schedule(entity, task, retired);
    }

    /** Always defer inventory changes and post-damage work until the entity's next tick. */
    public void later(Entity entity, Runnable task) {
        later(entity, task, 1L);
    }

    public void later(Entity entity, Runnable task, long delayTicks) {
        later(entity, task, () -> { }, delayTicks);
    }

    public void later(Entity entity, Runnable task, Runnable retired, long delayTicks) {
        if (delayTicks < 1L) throw new IllegalArgumentException("Task delay must be at least one tick");
        if (closed || !plugin.isEnabled()) { retired.run(); return; }
        if (!hasEntityScheduler()) Bukkit.getScheduler().runTaskLater(plugin, guarded(task), delayTicks);
        else schedule(entity, task, retired, delayTicks);
    }

    /** Schedule on a block's region without requesting or generating its chunk. */
    public void later(Location location, Runnable task, long delayTicks) {
        if (delayTicks < 1L) throw new IllegalArgumentException("Task delay must be at least one tick");
        if (closed || !plugin.isEnabled()) return;
        if (getRegionScheduler == null) Bukkit.getScheduler().runTaskLater(plugin, guarded(task), delayTicks);
        else invoke(regionDelayed, invoke(getRegionScheduler, null), plugin, location.clone(),
                (Consumer<Object>) ignored -> guarded(task).run(), delayTicks);
    }

    /** Load terrain asynchronously, then run block/entity work on the destination region. */
    public CompletableFuture<Void> at(Location location, Runnable task) {
        if (closed || !plugin.isEnabled()) return CompletableFuture.completedFuture(null);
        Location destination = location.clone();
        if (getRegionScheduler == null) {
            Bukkit.getScheduler().runTask(plugin, guarded(task));
            return CompletableFuture.completedFuture(null);
        }
        try {
            CompletableFuture<?> loaded = (CompletableFuture<?>) invoke(getChunkAtAsync, destination.getWorld(),
                    destination.getBlockX() >> 4, destination.getBlockZ() >> 4, true);
            return loaded.thenCompose(ignored -> {
                if (closed || !plugin.isEnabled()) return CompletableFuture.completedFuture(null);
                CompletableFuture<Void> completed = new CompletableFuture<>();
                invoke(regionExecute, invoke(getRegionScheduler, null), plugin, destination, (Runnable) () -> {
                    try {
                        if (!closed && plugin.isEnabled()) task.run();
                        completed.complete(null);
                    } catch (Throwable error) { completed.completeExceptionally(error); }
                });
                return completed;
            });
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private void schedule(Entity entity, Runnable task, Runnable retired) {
        schedule(entity, task, retired, 1L);
    }

    private void schedule(Entity entity, Runnable task, Runnable retired, long delayTicks) {
        try {
            boolean accepted = Boolean.TRUE.equals(invoke(execute, invoke(getScheduler, entity), plugin,
                    (Runnable) () -> {
                        if (closed || !plugin.isEnabled()) retired.run();
                        else task.run();
                    }, retired, delayTicks));
            if (!accepted) retired.run();
        } catch (RuntimeException e) {
            retired.run();
            if (!closed && plugin.isEnabled()) throw e;
        }
    }

    private Runnable guarded(Runnable task) {
        return () -> { if (!closed && plugin.isEnabled()) task.run(); };
    }

    /** Must be called on the teleported entity's thread; never block on the returned future. */
    @SuppressWarnings("unchecked")
    public CompletableFuture<Boolean> teleport(Entity entity, Location destination) {
        if (closed || !plugin.isEnabled()) return CompletableFuture.completedFuture(false);
        try {
            if (teleportAsync != null) return (CompletableFuture<Boolean>) invoke(teleportAsync, entity, destination);
            return CompletableFuture.completedFuture(entity.teleport(destination));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public void close() { closed = true; }

    private static Method optionalMethod(Class<?> type, String name, Class<?>... params) {
        try { return type.getMethod(name, params); }
        catch (NoSuchMethodException ignored) { return null; }
    }

    private static Object invoke(Method method, Object receiver, Object... args) {
        try { return method.invoke(receiver, args); }
        catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            if (e.getCause() instanceof Error cause) throw cause;
            throw new IllegalStateException("Server API failed: " + method.getName(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot invoke server API: " + method.getName(), e);
        }
    }
}
