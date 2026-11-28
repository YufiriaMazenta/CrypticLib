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

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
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
 * 区域调度器与实体调度器不提供 "按插件取消" 的 API, 因此本类以弱引用登记自己创建的
 * 区域/实体任务, 供 {@link #cancelAll()} 关闭。
 */
@LifecycleTaskConfig(
    schedules = @LifecycleSchedule(phase = LifecyclePhase.INIT),
    platforms = PlatformSide.BUKKIT
)
public enum RegionizedScheduler implements BukkitScheduler, LifecycleTask {

    INSTANCE;

    private Plugin plugin;
    /**
     * 登记本调度器创建的区域/实体任务, 供 cancelAll 取消。
     * <p>
     * 以弱引用持有平台任务: 任务自然结束(实体移除、区域卸载、一次性任务跑完)后平台不再持有它,
     * 它随之被回收并从集合摘除, 不会长期滞留拖住类加载器。
     */
    private final Set<TrackedTask> trackedTasks = ConcurrentHashMap.newKeySet();
    /**
     * 被回收的任务引用进入此队列, 由 {@link #purgeRetiredTasks()} 摘除。
     */
    private final ReferenceQueue<ScheduledTask> retiredTaskQueue = new ReferenceQueue<>();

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
        // 手动取消本调度器登记的区域/实体任务, 逼近 Spigot cancelAll 的语义。
        purgeRetiredTasks();
        for (TrackedTask tracked : trackedTasks) {
            ScheduledTask task = tracked.get();
            if (task != null) {
                task.cancel();
            }
        }
        trackedTasks.clear();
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
            return trackScheduledTask(entity.getScheduler().run(plugin, runnableToConsumer(task), onRetired));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            return trackScheduledTask(entity.getScheduler().runDelayed(plugin, runnableToConsumer(task), onRetired, toSafeTick(delayTicks)));
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            return trackScheduledTask(entity.getScheduler().runAtFixedRate(plugin, runnableToConsumer(task), onRetired, toSafeTick(delayTicks), toSafeTick(periodTicks)));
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
            return trackScheduledTask(Bukkit.getRegionScheduler().run(plugin, location, runnableToConsumer(task)));
        }

        @Override
        public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
            return trackScheduledTask(Bukkit.getRegionScheduler().runDelayed(plugin, location, runnableToConsumer(task), toSafeTick(delayTicks)));
        }

        @Override
        public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
            return trackScheduledTask(Bukkit.getRegionScheduler().runAtFixedRate(plugin, location, runnableToConsumer(task), toSafeTick(delayTicks), toSafeTick(periodTicks)));
        }
    }

    /**
     * 把平台返回的任务包装成句柄并登记。
     * 实体调度器在实体已被移除(死亡、卸载等)时返回 null, 直接包成句柄会在后续 cancel()/isCancelled()
     * 处抛 NPE, 这里换成 "未被调度" 的句柄, 也没必要登记。
     */
    private BukkitTaskHandle trackScheduledTask(@Nullable ScheduledTask scheduledTask) {
        if (scheduledTask == null) {
            return new UnscheduledTaskHandle(plugin);
        }
        track(scheduledTask);
        return new RegionTaskHandle(scheduledTask);
    }

    /**
     * 弱引用登记一个区域/实体任务, 并顺带摘除已被回收的登记项。
     */
    private void track(ScheduledTask scheduledTask) {
        trackedTasks.add(new TrackedTask(scheduledTask, retiredTaskQueue));
        purgeRetiredTasks();
    }

    /**
     * 摘除已被回收的任务登记项。任务在结束前, 平台必然持有它的强引用, 因此这里的摘除只发生在任务已经结束之后。
     */
    private void purgeRetiredTasks() {
        Reference<? extends ScheduledTask> retired;
        while ((retired = retiredTaskQueue.poll()) != null) {
            //队列里入队的就是注册时创建的那个 TrackedTask 实例, 按身份移除即可
            trackedTasks.remove((TrackedTask) retired);
        }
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
     * 一个任务登记项, 以弱引用持有平台任务。
     */
    private static final class TrackedTask extends WeakReference<ScheduledTask> {

        private TrackedTask(ScheduledTask task, ReferenceQueue<ScheduledTask> queue) {
            super(task, queue);
        }
    }

}
