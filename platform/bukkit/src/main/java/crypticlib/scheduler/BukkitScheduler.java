package crypticlib.scheduler;

import crypticlib.CrypticLib;
import crypticlib.scheduler.task.BukkitTaskWrapper;
import crypticlib.scheduler.task.CancelledTaskWrapper;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Bukkit平台调度器接口，扩展了通用调度器接口，增加了实体/坐标调度方法
 * <p>
 * 实体相关的调度方法允许传入 null 实体: 此时任务不会被调度, 而是通过
 * {@link CrypticLib#error(String, Throwable)} 打印错误与调用堆栈, 并返回一个
 * 已取消语义的空任务包装(见 {@link CancelledTaskWrapper})。
 */
public interface BukkitScheduler extends Scheduler {

    default void cancelTask(@NotNull BukkitTaskWrapper task) {
        task.cancel();
    }

    default BukkitTaskWrapper runOnEntity(@Nullable Entity entity, @NotNull Runnable task) {
        return runOnEntity(entity, task, null);
    }

    BukkitTaskWrapper runOnEntity(@Nullable Entity entity, @NotNull Runnable task, @Nullable Runnable retriedTask);

    default BukkitTaskWrapper runOnEntityLater(@Nullable Entity entity, @NotNull Runnable task, long delayTicks) {
        return runOnEntityLater(entity, task, null, delayTicks);
    }

    BukkitTaskWrapper runOnEntityLater(@Nullable Entity entity, @NotNull Runnable task, @Nullable Runnable retriedTask, long delayTicks);

    default BukkitTaskWrapper runOnEntityTimer(@Nullable Entity entity, @NotNull Runnable task, long delayTicks, long periodTicks) {
        return runOnEntityTimer(entity, task, null, delayTicks, periodTicks);
    }

    BukkitTaskWrapper runOnEntityTimer(@Nullable Entity entity, @NotNull Runnable task, @Nullable Runnable retriedTask, long delayTicks, long periodTicks);

    BukkitTaskWrapper runOnLocation(@NotNull Location location, @NotNull Runnable task);

    BukkitTaskWrapper runOnLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks);

    BukkitTaskWrapper runOnLocationTimer(@NotNull Location location, @NotNull Runnable task, long delayTicks, long periodTicks);

    /**
     * 实体为 null 时的统一兜底: 打印错误与调用堆栈, 并返回一个从未被调度的空任务包装。
     *
     * @param plugin     任务归属插件, 作为返回包装的 owner
     * @param methodName 触发兜底的调度方法名, 用于定位调用来源
     * @return 已取消语义的空任务包装, 调用方对其 cancel()/isCancelled() 是安全的
     */
    static BukkitTaskWrapper nullEntityTask(@NotNull Plugin plugin, @NotNull String methodName) {
        CrypticLib.error(
            "BukkitScheduler#" + methodName + " was called with a null entity, the task will not be scheduled",
            new Throwable("Null entity passed to BukkitScheduler#" + methodName)
        );
        return new CancelledTaskWrapper(plugin);
    }

}
