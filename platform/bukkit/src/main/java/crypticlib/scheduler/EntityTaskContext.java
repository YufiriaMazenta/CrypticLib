package crypticlib.scheduler;

import org.jetbrains.annotations.NotNull;

/**
 * 以实体为锚点的执行上下文。
 * <p>
 * 除三种提交方式外, 额外提供 {@link #onRetired(Runnable)} 用于挂载 "实体消失" 的回调:
 * 实体在任务执行前被移除(死亡、卸载、传送出区块等)时, 任务体不再执行, 转而执行该回调。
 * 对应 Folia 的 retired 回调, 在 Spigot 上由调度器尽力模拟。
 * <p>
 * 本接口是不可变的: {@link #onRetired(Runnable)} 返回新的上下文实例, 不影响已取得的上下文。
 */
public interface EntityTaskContext extends TaskContext {

    /**
     * 挂载实体消失时的回调。
     *
     * @param callback 实体在任务执行前被移除时执行的回调, 不允许为 null
     * @return 挂载了回调的新上下文
     */
    EntityTaskContext onRetired(@NotNull Runnable callback);

}
