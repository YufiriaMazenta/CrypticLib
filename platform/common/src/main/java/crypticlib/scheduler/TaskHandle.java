package crypticlib.scheduler;

/**
 * 一次调度结果的句柄。
 * <p>
 * 调度在提交时已经完成, 句柄只负责取消与状态查询, 不提供重新提交能力。
 * 某些平台上任务可能压根没被调度(例如实体已被移除), 此时会得到一个
 * "unscheduled" 句柄, 对其调用 {@link #cancel()} 是安全的 no-op,
 * {@link #isCancelled()} 恒为 true。
 */
public interface TaskHandle {

    /**
     * 取消任务。重复调用应当是安全的。
     */
    void cancel();

    /**
     * 任务是否已取消, 或从未被成功调度。
     */
    boolean isCancelled();

}
