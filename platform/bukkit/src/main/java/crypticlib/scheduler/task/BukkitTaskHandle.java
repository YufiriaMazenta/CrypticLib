package crypticlib.scheduler.task;

import crypticlib.scheduler.TaskHandle;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

public interface BukkitTaskHandle extends TaskHandle {

    @NotNull
    Plugin owner();

    Integer taskId();

    @NotNull
    Object platformTask();

}
