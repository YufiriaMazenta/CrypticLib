package crypticlib.scheduler;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Bukkit 平台调度器: 在通用调度器的基础上增加"实体"与"坐标"两种执行上下文。
 * <p>
 * 这两种上下文用于区域化线程平台(Folia/Paper): 任务必须落在实体/坐标所属的区域线程上,
 * 在全局区域线程上操作实体或世界会触发线程检查异常; 在 Spigot 上它们会退化为主线程执行。
 * <p>
 * 实体上下文允许传入 null 实体: 此时任务不会被调度, 而是通过
 * {@link crypticlib.CrypticLib#error(String, Throwable)} 打印错误与调用堆栈,
 * 并返回一个 "未被调度" 的任务句柄(见 {@link crypticlib.scheduler.task.UnscheduledTaskHandle})。
 */
public interface BukkitScheduler extends Scheduler {

    /**
     * 获取以实体为锚点的执行上下文: 任务在实体当前所属的区域线程上执行,
     * 实体在区域之间移动时任务跟随。
     *
     * @param entity 目标实体, 允许为 null
     * @return 实体上下文, 永不为 null
     */
    EntityTaskContext entity(@Nullable Entity entity);

    /**
     * 获取以坐标为锚点的执行上下文: 任务在坐标所属的区域线程上执行。
     *
     * @param location 目标坐标
     * @return 坐标上下文, 永不为 null
     */
    TaskContext location(@NotNull Location location);

}
