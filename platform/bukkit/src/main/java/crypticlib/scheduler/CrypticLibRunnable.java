package crypticlib.scheduler;

import crypticlib.CrypticLibBukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;

/**
 * 一个 "能把自己提交给调度器" 的 Runnable。
 * <p>
 * 免去 {@code scheduler().entity(player).submitLater(this, 20)} 这类调用反复书写上下文的噪声,
 * 同时记录最近一次提交得到的句柄, 便于后续 {@link #cancel()}。
 * <p>
 * 方法名不能叫 {@code run*}, 因为 {@link Runnable#run()} 已经被任务体占用。
 * 同一实例同一时间只能绑定一个任务, 重复提交会抛 {@link IllegalStateException}, 需先取消。
 */
public abstract class CrypticLibRunnable implements Runnable {

    protected volatile TaskHandle taskHandle;

    @Override
    public abstract void run();

    /**
     * 在平台默认上下文上立即执行。
     */
    public TaskHandle submit() {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().submit(this));
    }

    /**
     * 在平台默认上下文上延迟执行一次。
     */
    public TaskHandle submitLater(long delayTicks) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().submitLater(this, delayTicks));
    }

    /**
     * 在平台默认上下文上按固定周期重复执行。
     */
    public TaskHandle submitRepeating(long delayTicks, long periodTicks) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().submitRepeating(this, delayTicks, periodTicks));
    }

    /**
     * 在异步线程池上立即执行。
     */
    public TaskHandle submitAsync() {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().async().submit(this));
    }

    /**
     * 在异步线程池上延迟执行一次。
     */
    public TaskHandle submitAsyncLater(long delayTicks) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().async().submitLater(this, delayTicks));
    }

    /**
     * 在异步线程池上按固定周期重复执行。
     */
    public TaskHandle submitAsyncRepeating(long delayTicks, long periodTicks) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().async().submitRepeating(this, delayTicks, periodTicks));
    }

    /**
     * 在坐标所属的区域线程上立即执行。
     */
    public TaskHandle submitOnLocation(Location location) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().location(location).submit(this));
    }

    /**
     * 在坐标所属的区域线程上延迟执行一次。
     */
    public TaskHandle submitOnLocationLater(Location location, long delayTicks) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().location(location).submitLater(this, delayTicks));
    }

    /**
     * 在坐标所属的区域线程上按固定周期重复执行。
     */
    public TaskHandle submitOnLocationRepeating(Location location, long delayTicks, long periodTicks) {
        requireUnbound();
        return bind(CrypticLibBukkit.scheduler().location(location).submitRepeating(this, delayTicks, periodTicks));
    }

    public TaskHandle submitOnEntity(Entity entity) {
        return submitOnEntity(entity, null);
    }

    /**
     * 在实体所属的区域线程上立即执行。
     *
     * @param entity    目标实体
     * @param onRetired 实体在任务执行前被移除时的回调, 可为 null
     */
    public TaskHandle submitOnEntity(Entity entity, Runnable onRetired) {
        requireUnbound();
        return bind(entityContext(entity, onRetired).submit(this));
    }

    public TaskHandle submitOnEntityLater(Entity entity, long delayTicks) {
        return submitOnEntityLater(entity, null, delayTicks);
    }

    /**
     * 在实体所属的区域线程上延迟执行一次。
     *
     * @see #submitOnEntity(Entity, Runnable)
     */
    public TaskHandle submitOnEntityLater(Entity entity, Runnable onRetired, long delayTicks) {
        requireUnbound();
        return bind(entityContext(entity, onRetired).submitLater(this, delayTicks));
    }

    public TaskHandle submitOnEntityRepeating(Entity entity, long delayTicks, long periodTicks) {
        return submitOnEntityRepeating(entity, null, delayTicks, periodTicks);
    }

    /**
     * 在实体所属的区域线程上按固定周期重复执行。
     *
     * @see #submitOnEntity(Entity, Runnable)
     */
    public TaskHandle submitOnEntityRepeating(Entity entity, Runnable onRetired, long delayTicks, long periodTicks) {
        requireUnbound();
        return bind(entityContext(entity, onRetired).submitRepeating(this, delayTicks, periodTicks));
    }

    public void cancel() {
        TaskHandle handle = this.taskHandle;
        if (handle == null) {
            return;
        }
        handle.cancel();
    }

    public boolean isCancelled() {
        TaskHandle handle = this.taskHandle;
        if (handle == null) {
            return true;
        }
        return handle.isCancelled();
    }

    protected TaskHandle bind(TaskHandle taskHandle) {
        this.taskHandle = taskHandle;
        return this.taskHandle;
    }

    /**
     * 校验当前实例还没有绑定任务。
     * <p>
     * 一个实例只能被调度一次: 允许重复调度会让旧句柄被静默覆盖, 旧任务再也无法取消。
     */
    protected void requireUnbound() {
        if (this.taskHandle != null) {
            throw new IllegalStateException("Task is already assigned; cancel the existing task before re-scheduling");
        }
    }

    private EntityTaskContext entityContext(Entity entity, Runnable onRetired) {
        EntityTaskContext context = CrypticLibBukkit.scheduler().entity(entity);
        if (onRetired == null) {
            return context;
        }
        return context.onRetired(onRetired);
    }

}
