package crypticlib.scheduler;

import com.velocitypowered.api.scheduler.ScheduledTask;
import crypticlib.CrypticLibPlugin;
import crypticlib.PlatformSide;
import crypticlib.VelocityPlugin;
import crypticlib.lifecycle.LifecyclePhase;
import crypticlib.lifecycle.LifecycleTask;
import crypticlib.lifecycle.LifecycleTaskConfig;
import crypticlib.lifecycle.LifecycleSchedule;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

/**
 * Velocity 的调度器。
 * <p>
 * Velocity 没有主线程, 所有任务都在代理事件循环上执行, 因此默认上下文与异步上下文是同一个东西,
 * {@link #async()} 直接返回调度器自身。
 */
@LifecycleTaskConfig(
    schedules = @LifecycleSchedule(phase = LifecyclePhase.INIT),
    platforms = PlatformSide.VELOCITY
)
public enum VelocityScheduler implements Scheduler, LifecycleTask {

    INSTANCE;

    private VelocityPlugin plugin;

    @Override
    public TaskHandle submit(@NotNull Runnable task) {
        return new VelocityTaskHandle(
            plugin.proxyServer().getScheduler().buildTask(plugin, task).schedule()
        );
    }

    @Override
    public TaskHandle submitLater(@NotNull Runnable task, long delayTicks) {
        return new VelocityTaskHandle(
            plugin.proxyServer().getScheduler().buildTask(plugin, task)
                .delay(Duration.ofMillis(delayTicks * 50))
                .schedule()
        );
    }

    @Override
    public TaskHandle submitRepeating(@NotNull Runnable task, long delayTicks, long periodTicks) {
        return new VelocityTaskHandle(
            plugin.proxyServer().getScheduler().buildTask(plugin, task)
                .delay(Duration.ofMillis(delayTicks * 50))
                .repeat(Duration.ofMillis(periodTicks * 50))
                .schedule()
        );
    }

    @Override
    public TaskContext async() {
        return this;
    }

    @Override
    public void cancelAll() {
        plugin.proxyServer().getScheduler().tasksByPlugin(plugin).forEach(ScheduledTask::cancel);
    }

    @Override
    public void onLifecycle(CrypticLibPlugin plugin, LifecyclePhase lifecyclePhase) {
        this.plugin = (VelocityPlugin) plugin;
    }

}
