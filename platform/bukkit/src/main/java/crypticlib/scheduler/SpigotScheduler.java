package crypticlib.scheduler;

import crypticlib.CrypticLibPlugin;
import crypticlib.PlatformSide;
import crypticlib.lifecycle.LifecycleTaskConfig;
import crypticlib.lifecycle.LifecycleTask;
import crypticlib.lifecycle.LifecyclePhase;
import crypticlib.lifecycle.LifecycleSchedule;
import crypticlib.scheduler.task.SpigotTaskWrapper;
import crypticlib.scheduler.task.BukkitTaskWrapper;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jspecify.annotations.NonNull;

import java.util.UUID;

/**
 * Bukkit平台的调度器
 */
@LifecycleTaskConfig(
    schedules = @LifecycleSchedule(phase = LifecyclePhase.INIT),
    platforms = PlatformSide.BUKKIT
)
public enum SpigotScheduler implements BukkitScheduler, LifecycleTask {

    INSTANCE;
    
    private Plugin plugin;

    @Override
    public BukkitTaskWrapper sync(@NotNull Runnable task) {
        return new SpigotTaskWrapper(Bukkit.getScheduler().runTask(plugin, task));
    }

    @Override
    public BukkitTaskWrapper async(@NotNull Runnable task) {
        return new SpigotTaskWrapper(Bukkit.getScheduler().runTaskAsynchronously(plugin, task));
    }

    @Override
    public BukkitTaskWrapper syncLater(@NotNull Runnable task, long delayTicks) {
        return new SpigotTaskWrapper(Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks));
    }

    @Override
    public BukkitTaskWrapper asyncLater(@NotNull Runnable task, long delayTicks) {
        return new SpigotTaskWrapper(Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, task, delayTicks));
    }

    @Override
    public BukkitTaskWrapper syncTimer(@NotNull Runnable task, long delayTicks, long periodTicks) {
        return new SpigotTaskWrapper(Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks));
    }

    @Override
    public BukkitTaskWrapper asyncTimer(@NotNull Runnable task, long delayTicks, long periodTicks) {
        return new SpigotTaskWrapper(Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks));
    }

    @Override
    public BukkitTaskWrapper runOnEntity(@Nullable Entity entity, @NotNull Runnable task, @Nullable Runnable retriedTask) {
        if (entity == null) {
            return BukkitScheduler.nullEntityTask(plugin, "runOnEntity");
        }
        return sync(() -> {
            if (!entity.isValid()) {
                if (retriedTask != null) {
                    retriedTask.run();
                }
                return;
            }
            task.run();
        });
    }

    @Override
    public BukkitTaskWrapper runOnEntityLater(@Nullable Entity entity, @NotNull Runnable task, Runnable retriedTask, long delayTicks) {
        if (entity == null) {
            return BukkitScheduler.nullEntityTask(plugin, "runOnEntityLater");
        }
        UUID entityId = entity.getUniqueId();
        return syncLater(() -> {
            Entity currentEntity = Bukkit.getServer().getEntity(entityId);
            if (currentEntity == null || !currentEntity.isValid()) {
                if (retriedTask != null) {
                    retriedTask.run();
                }
                return;
            }
            task.run();
        }, delayTicks);
    }

    @Override
    public BukkitTaskWrapper runOnEntityTimer(@Nullable Entity entity, @NotNull Runnable task, Runnable retriedTask, long delayTicks, long periodTicks) {
        if (entity == null) {
            return BukkitScheduler.nullEntityTask(plugin, "runOnEntityTimer");
        }
        // Spigot 没有 Folia 的 EntityScheduler, 这里在每个周期检查实体有效性以逼近其语义:
        // 实体失效时取消定时任务并执行 retriedTask (Folia 的 retired 回调)。
        UUID entityId = entity.getUniqueId();
        final BukkitTaskWrapper[] holder = new BukkitTaskWrapper[1];
        BukkitTaskWrapper wrapper = syncTimer(() -> {
            Entity currentEntity = Bukkit.getServer().getEntity(entityId);
            if (currentEntity == null || !currentEntity.isValid()) {
                if (holder[0] != null) {
                    holder[0].cancel();
                }
                if (retriedTask != null) {
                    retriedTask.run();
                }
                return;
            }
            task.run();
        }, delayTicks, periodTicks);
        holder[0] = wrapper;
        return wrapper;
    }

    @Override
    public BukkitTaskWrapper runOnLocation(@NonNull Location location, @NotNull Runnable task) {
        return sync(task);
    }

    @Override
    public BukkitTaskWrapper runOnLocationLater(@NonNull Location location, @NonNull Runnable task, long delayTicks) {
        return syncLater(task, delayTicks);
    }

    @Override
    public BukkitTaskWrapper runOnLocationTimer(@NonNull Location location, @NotNull Runnable task, long delayTicks, long periodTicks) {
        return syncTimer(task, delayTicks, periodTicks);
    }

    @Override
    public void cancelTasks() {
        Bukkit.getScheduler().cancelTasks(plugin);
    }

    @Override
    public void onLifecycle(CrypticLibPlugin plugin, LifecyclePhase lifecyclePhase) {
        this.plugin = (Plugin) plugin;
    }
    
}
