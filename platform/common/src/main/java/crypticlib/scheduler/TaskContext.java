package crypticlib.scheduler;

/**
 * 一个执行上下文上可提交的任务类型。
 * <p>
 * 调度有两个正交维度, 本接口只描述"何时执行", "在哪个线程执行"由持有本接口的上下文决定:
 * <ul>
 *     <li>时机: {@link #submit}(立即) / {@link #submitLater}(延迟一次) /
 *         {@link #submitRepeating}(固定周期重复)。</li>
 *     <li>上下文: {@link Scheduler} 自身(平台默认上下文)、{@link Scheduler#async()}(异步线程池)、
 *         Bukkit 平台的 {@code entity(...)} / {@code location(...)}。</li>
 * </ul>
 * 两个维度分开后, 新增一种上下文只需要多一个工厂方法, 不必为每种时机再复制一遍方法名。
 */
public interface TaskContext {

    /**
     * 在当前上下文上提交一个立即执行的一次性任务。
     *
     * @param task 任务体
     * @return 任务句柄
     */
    TaskHandle submit(Runnable task);

    /**
     * 在当前上下文上提交一个延迟执行的一次性任务。
     *
     * @param task       任务体
     * @param delayTicks 延迟, Bukkit 平台为 tick(20 tick = 1 秒); 代理端没有 tick 概念, 按 50ms/tick 换算成毫秒
     * @return 任务句柄
     */
    TaskHandle submitLater(Runnable task, long delayTicks);

    /**
     * 在当前上下文上提交一个固定周期重复执行的任务。
     *
     * @param task        任务体
     * @param delayTicks  首次执行的延迟, 单位同 {@link #submitLater}
     * @param periodTicks 执行周期, 单位同 {@link #submitLater}
     * @return 任务句柄
     */
    TaskHandle submitRepeating(Runnable task, long delayTicks, long periodTicks);

}
