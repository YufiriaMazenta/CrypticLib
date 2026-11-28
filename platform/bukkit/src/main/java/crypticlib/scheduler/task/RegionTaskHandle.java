package crypticlib.scheduler.task;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * 区域化线程平台(Folia/Paper) 的任务句柄。
 * <p>
 * 这类任务没有数字 id, {@link #taskId()} 会抛 {@link UnsupportedOperationException}。
 */
public class RegionTaskHandle implements BukkitTaskHandle {

    private final ScheduledTask scheduledTask;

    public RegionTaskHandle(ScheduledTask scheduledTask) {
        this.scheduledTask = scheduledTask;
    }

    @Override
    public void cancel() {
        scheduledTask.cancel();
    }

    @Override
    public @NotNull Plugin owner() {
        return scheduledTask.getOwningPlugin();
    }

    @Override
    public Integer taskId() {
        throw new UnsupportedOperationException("Region task can not get task id");
    }

    @Override
    public boolean isCancelled() {
        return scheduledTask.isCancelled();
    }

    @Override
    public @NotNull ScheduledTask platformTask() {
        return scheduledTask;
    }

}
