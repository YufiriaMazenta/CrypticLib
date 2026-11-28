package crypticlib.scheduler;

import crypticlib.CrypticLibPlugin;
import crypticlib.PlatformSide;
import crypticlib.lifecycle.LifecyclePhase;
import crypticlib.lifecycle.LifecycleSchedule;
import crypticlib.lifecycle.LifecycleTask;
import crypticlib.lifecycle.LifecycleTaskConfig;
import crypticlib.scheduler.task.SpigotTaskHandle;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 单主线程 Bukkit 服务端(Spigot/Paper 传统线程模型) 的调度器。
 * <p>
 * 所有上下文最终都落在服务器主线程上: 坐标上下文没有额外含义, 直接复用默认上下文;
 * 实体上下文在主线程上模拟区域化线程的语义(实体失效时不执行任务体, 转而执行 retired 回调)。
 */
@LifecycleTaskConfig(
    schedules = @LifecycleSchedule(phase = LifecyclePhase.INIT),
    platforms = PlatformSide.BUKKIT
)
public enum SpigotScheduler implements BukkitScheduler, LifecycleTask {

    INSTANCE;

    private Plugin plugin;

    @Override
    public TaskHandle submit(@NotNull Runnable task) {
        return new SpigotTaskHandle(Bukkit.getScheduler().runTask(plugin, task));
    }

    @Override
    public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
        return new SpigotTaskHandle(Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks));
    }

    @Override
    public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
        return new SpigotTaskHandle(Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks));
    }

    @Override
    public TaskContext async() {
        return new AsyncContext();
    }

    @Override
    public EntityTaskContext entity(@Nullable Entity entity) {
        if (entity == null) {
            return new UnscheduledEntityContext(plugin);
        }
        return new EntityContext(entity, null);
    }

    @Override
    public TaskContext location(@NotNull Location location) {
        // Spigot 没有区域线程, 任何坐标的任务都在主线程执行, 与默认上下文完全等价
        return this;
    }

    @Override
    public void cancelAll() {
        Bukkit.getScheduler().cancelTasks(plugin);
    }

    @Override
    public void onLifecycle(CrypticLibPlugin plugin, LifecyclePhase lifecyclePhase) {
        this.plugin = (Plugin) plugin;
    }

    /**
     * 异步上下文: 走 Bukkit 的异步任务队列。
     */
    private final class AsyncContext implements TaskContext {

        @Override
        public TaskHandle submit(@NotNull Runnable task) {
            return new SpigotTaskHandle(Bukkit.getScheduler().runTaskAsynchronously(plugin, task));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            return new SpigotTaskHandle(Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, task, delayTicks));
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            return new SpigotTaskHandle(Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks));
        }
    }

    /**
     * 实体上下文: 主线程执行, 并在执行前确认实体仍然存在。
     * <p>
     * Spigot 没有区域化平台的实体调度器, 这里通过 UUID 回查实体来逼近其语义;
     * 定时任务在实体失效时取消自身并执行 retired 回调, 避免每个周期都空转。
     */
    private final class EntityContext implements EntityTaskContext {

        private final Entity entity;
        private final Runnable onRetired;

        private EntityContext(@NotNull Entity entity, @Nullable Runnable onRetired) {
            this.entity = entity;
            this.onRetired = onRetired;
        }

        @Override
        public EntityTaskContext onRetired(@NotNull Runnable callback) {
            return new EntityContext(entity, callback);
        }

        @Override
        public TaskHandle submit(@NotNull Runnable task) {
            UUID entityId = entity.getUniqueId();
            return SpigotScheduler.this.submit(() -> runIfPresent(entityId, task));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            UUID entityId = entity.getUniqueId();
            return SpigotScheduler.this.submitLater(() -> runIfPresent(entityId, task), delayTicks);
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            UUID entityId = entity.getUniqueId();
            final TaskHandle[] holder = new TaskHandle[1];
            TaskHandle handle = SpigotScheduler.this.submitRepeating(() -> {
                Entity currentEntity = Bukkit.getServer().getEntity(entityId);
                if (currentEntity == null || !currentEntity.isValid()) {
                    if (holder[0] != null) {
                        holder[0].cancel();
                    }
                    if (onRetired != null) {
                        onRetired.run();
                    }
                    return;
                }
                task.run();
            }, delayTicks, periodTicks);
            holder[0] = handle;
            return handle;
        }

        private void runIfPresent(UUID entityId, Runnable task) {
            Entity currentEntity = Bukkit.getServer().getEntity(entityId);
            if (currentEntity == null || !currentEntity.isValid()) {
                if (onRetired != null) {
                    onRetired.run();
                }
                return;
            }
            task.run();
        }
    }

}
