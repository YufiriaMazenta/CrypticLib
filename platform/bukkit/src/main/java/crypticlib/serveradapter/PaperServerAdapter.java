package crypticlib.serveradapter;

import crypticlib.scheduler.RegionScheduler;
import crypticlib.scheduler.SpigotScheduler;
import crypticlib.scheduler.BukkitScheduler;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.Future;

/**
 * Paper平台的一些方法集成
 */
public enum PaperServerAdapter implements ServerAdapter {

    INSTANCE;

    private final BukkitScheduler scheduler = initScheduler();

    private BukkitScheduler initScheduler() {
        try {
            Class.forName("io.papermc.paper.threadedregions.scheduler.RegionScheduler");
            return RegionScheduler.INSTANCE;
        } catch (ClassNotFoundException e) {
            return SpigotScheduler.INSTANCE;
        }
    }

    @Override
    @NotNull
    public ServerAdapter.ServerType type() {
        return ServerType.PAPER;
    }

    @Override
    @NotNull
    public BukkitScheduler scheduler() {
        return scheduler;
    }

    @Override
    public Future<Boolean> teleportEntity(@NotNull Entity entity, @NotNull Location location, PlayerTeleportEvent.@NotNull TeleportCause cause) {
        return entity.teleportAsync(location, cause);
    }

    @Override
    public Future<Boolean> teleportEntity(@NotNull Entity entity, @NotNull Location location) {
        return entity.teleportAsync(location);
    }

    @Override
    public boolean isBukkit() {
        return true;
    }

    @Override
    public boolean isPaper() {
        return true;
    }

    @Override
    public boolean isFolia() {
        return false;
    }

}
