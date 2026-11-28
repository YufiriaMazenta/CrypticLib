package crypticlib.scheduler.task;

import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * 一个 "从未真正被调度" 的任务句柄:
 * cancel() 为 no-op, isCancelled() 恒为 true。
 * <p>
 * 用于平台无法完成调度的场景(如实体已被移除、实体为 null), 避免调用方在
 * cancel()/isCancelled() 处遇到 null 或 NPE。注意它的语义是 "未被调度",
 * 而不是 "被取消了"。
 */
public class UnscheduledTaskHandle implements BukkitTaskHandle {

    private final Plugin plugin;

    public UnscheduledTaskHandle(@NotNull Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void cancel() {
    }

    @Override
    public boolean isCancelled() {
        return true;
    }

    @Override
    public @NotNull Plugin owner() {
        return plugin;
    }

    @Override
    public Integer taskId() {
        throw new UnsupportedOperationException("Unscheduled task can not get task id");
    }

    @Override
    public @NotNull Object platformTask() {
        throw new UnsupportedOperationException("Unscheduled task has no platform task");
    }

}
