package crypticlib.scheduler;

import crypticlib.CrypticLibPlugin;
import crypticlib.PlatformSide;
import crypticlib.lifecycle.LifecyclePhase;
import crypticlib.lifecycle.LifecycleSchedule;
import crypticlib.lifecycle.LifecycleTask;
import crypticlib.lifecycle.LifecycleTaskConfig;
import crypticlib.scheduler.task.BukkitTaskHandle;
import crypticlib.scheduler.task.RegionTaskHandle;
import crypticlib.scheduler.task.UnscheduledTaskHandle;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 区域化线程平台(Folia, 以及启用区域化线程的 Paper) 的调度器。
 * <p>
 * 这类平台没有统一的主线程, 任务必须落在拥有目标的那个区域线程上, 因此
 * {@link #entity(Entity)} / {@link #location(Location)} 不是可选的优化, 而是正确性要求:
 * 在默认上下文(全局区域线程)上操作实体或世界会触发线程检查异常。
 * <p>
 * 区域调度器与实体调度器不提供 "按插件取消" 的 API, 因此本类自行追踪自己创建的
 * 定时任务, 供 {@link #cancelAll()} 关闭。
 */
@LifecycleTaskConfig(
    schedules = @LifecycleSchedule(phase = LifecyclePhase.INIT),
    platforms = PlatformSide.BUKKIT
)
public enum RegionizedScheduler implements BukkitScheduler, LifecycleTask {

    INSTANCE;

    private Plugin plugin;
    /**
     * 记录本调度器创建的坐标/实体定时任务, 供 cancelAll 手动取消。
     */
    private final Set<TaskHandle> trackedHandles = ConcurrentHashMap.newKeySet();

    @Override
    public TaskHandle submit(@NotNull Runnable task) {
        return new RegionTaskHandle(Bukkit.getGlobalRegionScheduler().run(plugin, runnableToConsumer(task)));
    }

    @Override
    public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
        return new RegionTaskHandle(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, runnableToConsumer(task), toSafeTick(delayTicks)));
    }

    @Override
    public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
        return new RegionTaskHandle(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, runnableToConsumer(task), toSafeTick(delayTicks), toSafeTick(periodTicks)));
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
        return new LocationContext(location);
    }

    @Override
    public void cancelAll() {
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
        Bukkit.getAsyncScheduler().cancelTasks(plugin);
        // 区域/实体调度器不提供按插件取消的 API,
        // 手动取消本调度器记录的坐标/实体定时任务, 逼近 Spigot cancelAll 的语义。
        for (TaskHandle handle : trackedHandles) {
            handle.cancel();
        }
        trackedHandles.clear();
    }

    @Override
    public void onLifecycle(CrypticLibPlugin plugin, LifecyclePhase lifecyclePhase) {
        this.plugin = (Plugin) plugin;
    }

    /**
     * 异步上下文: 走平台的异步线程池, 与任何区域线程都无关。
     * <p>
     * 异步调度器以毫秒计时, 这里按 50ms/tick 与 Bukkit 的 tick 参数换算。
     */
    private final class AsyncContext implements TaskContext {

        @Override
        public TaskHandle submit(@NotNull Runnable task) {
            return new RegionTaskHandle(Bukkit.getAsyncScheduler().runNow(plugin, runnableToConsumer(task)));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            return new RegionTaskHandle(Bukkit.getAsyncScheduler().runDelayed(plugin, runnableToConsumer(task), toSafeTick(delayTicks) * 50, TimeUnit.MILLISECONDS));
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            return new RegionTaskHandle(Bukkit.getAsyncScheduler().runAtFixedRate(plugin, runnableToConsumer(task), toSafeTick(delayTicks) * 50, toSafeTick(periodTicks) * 50, TimeUnit.MILLISECONDS));
        }
    }

    /**
     * 实体上下文: 任务跟随实体所属的区域线程。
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
            return wrapEntityTask(entity.getScheduler().run(plugin, runnableToConsumer(task), onRetired));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            return wrapEntityTask(entity.getScheduler().runDelayed(plugin, runnableToConsumer(task), onRetired, toSafeTick(delayTicks)));
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            return track(wrapEntityTask(entity.getScheduler().runAtFixedRate(plugin, runnableToConsumer(task), onRetired, toSafeTick(delayTicks), toSafeTick(periodTicks))));
        }
    }

    /**
     * 坐标上下文: 任务在坐标所属的区域线程上执行。
     */
    private final class LocationContext implements TaskContext {

        private final Location location;

        private LocationContext(@NotNull Location location) {
            this.location = location;
        }

        @Override
        public TaskHandle submit(@NotNull Runnable task) {
            return new RegionTaskHandle(Bukkit.getRegionScheduler().run(plugin, location, runnableToConsumer(task)));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            return new RegionTaskHandle(Bukkit.getRegionScheduler().runDelayed(plugin, location, runnableToConsumer(task), toSafeTick(delayTicks)));
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            return track(new RegionTaskHandle(Bukkit.getRegionScheduler().runAtFixedRate(plugin, location, runnableToConsumer(task), toSafeTick(delayTicks), toSafeTick(periodTicks))));
        }
    }

    /**
     * 包装实体调度器的返回值。实体调度器在实体已被移除(死亡、卸载等)时返回 null,
     * 直接包成句柄会在后续 cancel()/isCancelled() 处抛 NPE, 这里换成 "未被调度" 的句柄。
     */
    private BukkitTaskHandle wrapEntityTask(ScheduledTask scheduledTask) {
        if (scheduledTask == null) {
            return new UnscheduledTaskHandle(plugin);
        }
        return new RegionTaskHandle(scheduledTask);
    }

    /**
     * 把定时任务登记进追踪集合, 以便 {@link #cancelAll()} 能覆盖到区域/实体任务。
     */
    private TaskHandle track(BukkitTaskHandle handle) {
        TrackedTaskHandle tracked = new TrackedTaskHandle(handle);
        trackedHandles.add(tracked);
        return tracked;
    }

    private Consumer<ScheduledTask> runnableToConsumer(Runnable runnable) {
        return (final ScheduledTask task) -> runnable.run();
    }

    private long toSafeTick(long originTick) {
        if (originTick < 0) {
            throw new IllegalArgumentException("Tick value must be positive, got " + originTick);
        }
        return originTick != 0 ? originTick : 1;
    }

    /**
     * 包装一个任务句柄, 在 cancel() 时自动从 trackedHandles 移除,
     * 避免任务取消后仍被追踪导致内存泄漏。
     */
    private final class TrackedTaskHandle implements BukkitTaskHandle {

        private final BukkitTaskHandle delegate;

        private TrackedTaskHandle(BukkitTaskHandle delegate) {
            this.delegate = delegate;
        }

        @Override
        public void cancel() {
            delegate.cancel();
            trackedHandles.remove(this);
        }

        @Override
        public boolean isCancelled() {
            return delegate.isCancelled();
        }

        @Override
        public @NotNull Plugin owner() {
            return delegate.owner();
        }

        @Override
        public Integer taskId() {
            return delegate.taskId();
        }

        @Override
        public @NotNull Object platformTask() {
            return delegate.platformTask();
        }
    }

}
