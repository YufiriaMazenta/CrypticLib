package crypticlib.scheduler;

import crypticlib.CrypticLib;
import crypticlib.scheduler.task.UnscheduledTaskHandle;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * 实体为 null 时使用的空上下文: 创建时打印一次错误与调用堆栈, 之后的所有提交都是 no-op,
 * 返回的任务句柄恒为 "未被调度" 状态。
 * <p>
 * 把兜底收敛到这里之后, 每个调度方法不必再各自判断 null 并拼接方法名,
 * 堆栈信息本身就会指向调用方那一行。
 */
final class UnscheduledEntityContext implements EntityTaskContext {

    private final TaskHandle handle;

    UnscheduledEntityContext(@NotNull Plugin plugin) {
        CrypticLib.error(
            "Scheduler#entity(null) was called with a null entity, the task will not be scheduled",
            new Throwable("Null entity passed to Scheduler#entity")
        );
        this.handle = new UnscheduledTaskHandle(plugin);
    }

    @Override
    public EntityTaskContext onRetired(@NotNull Runnable callback) {
        return this;
    }

    @Override
    public TaskHandle submit(@NotNull Runnable task) {
        return handle;
    }

    @Override
    public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
        return handle;
    }

    @Override
    public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
        return handle;
    }

}
