package crypticlib.scheduler;

/**
 * 通用调度器。
 * <p>
 * 调度器自身即"平台默认上下文": 调用 {@link #submit} 等方法等价于在平台的主线程/全局区域线程上执行。
 * 其他上下文通过工厂方法获取: {@link #async()}, 以及 Bukkit 平台上的 {@code entity(...)} / {@code location(...)}。
 * <p>
 * <b>注意各平台默认上下文的真实语义并不一致, 不要假设"默认上下文的提交彼此单线程串行":</b>
 * <ul>
 *     <li>Bukkit(Spigot): 映射到服务器主线程, 所有任务串行执行。</li>
 *     <li>Folia 及启用区域化线程的 Paper: 映射到全局区域(GlobalRegion)调度线程, 该线程<b>不能</b>安全操作具体实体/区块,
 *         对实体/世界的操作会抛线程检查异常; 需要操作具体实体/坐标时应使用
 *         {@code BukkitScheduler} 的 {@code entity(...)} / {@code location(...)} 上下文。</li>
 *     <li>Bungee/Velocity: 走代理调度器的线程池, 两个任务可能在<b>不同线程并发</b>执行,
 *         没有任何互斥或顺序保证。依赖"默认上下文串行"保护共享状态的代码在代理端会产生数据竞争,
 *         应自行加锁。</li>
 * </ul>
 * 需要明确的"不在游戏线程上执行"时, 一律使用 {@link #async()} 返回的上下文。
 */
public interface Scheduler extends TaskContext {

    /**
     * 获取异步上下文: 任务在平台的异步线程池上执行, 不占用游戏线程。
     * <p>
     * 代理端(Bungee/Velocity)本身没有主线程, 该上下文与默认上下文的执行位置相同,
     * 返回的上下文可能就是调度器自身。
     *
     * @return 异步执行上下文
     */
    TaskContext async();

    /**
     * 取消本调度器创建的任务。
     * <p>
     * 各平台覆盖范围不同: 在 Bukkit(Spigot) 上取消该插件的全部任务; 在区域化线程平台(Folia/Paper) 上,
     * 除全局区域/异步任务外, 通过 {@code location(...)} / {@code entity(...)} 创建的
     * <b>定时</b>任务也会被取消, 但一次性的任务不在覆盖范围内
     * (区域与实体的调度器不提供按插件取消的 API)。
     */
    void cancelAll();

}
