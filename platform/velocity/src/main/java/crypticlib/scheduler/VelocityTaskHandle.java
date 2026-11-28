package crypticlib.scheduler;

import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.scheduler.TaskStatus;

public class VelocityTaskHandle implements TaskHandle {

    private final ScheduledTask scheduledTask;

    public VelocityTaskHandle(ScheduledTask scheduledTask) {
        this.scheduledTask = scheduledTask;
    }

    @Override
    public void cancel() {
        scheduledTask.cancel();
    }

    @Override
    public boolean isCancelled() {
        return scheduledTask.status() == TaskStatus.CANCELLED;
    }

}
