package crypticlib.particle.pobject;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次射线/弹道求解的结果
 * <p>
 * 包含沿途经过的每一个采样坐标、命中的实体与方块, 以及终止位置和终止原因。
 */
public class TraceResult {

    private final List<Location> points;
    private final List<Entity> hitEntities;
    private final List<Block> hitBlocks;
    private final Location endLocation;
    private final StopReason stopReason;

    public TraceResult(List<Location> points, List<Entity> hitEntities, List<Block> hitBlocks,
                       Location endLocation, StopReason stopReason) {
        this.points = Collections.unmodifiableList(new ArrayList<>(points));
        this.hitEntities = Collections.unmodifiableList(new ArrayList<>(hitEntities));
        this.hitBlocks = Collections.unmodifiableList(new ArrayList<>(hitBlocks));
        this.endLocation = endLocation;
        this.stopReason = stopReason;
    }

    /**
     * 沿途经过的所有采样坐标(按推进顺序)
     *
     * @return 不可变列表
     */
    public List<Location> points() {
        return points;
    }

    /**
     * 命中的实体(穿透模式下可能多个, 按命中顺序去重)
     *
     * @return 不可变列表
     */
    public List<Entity> hitEntities() {
        return hitEntities;
    }

    /**
     * 命中的方块(穿透模式下可能多个, 按命中顺序去重)
     *
     * @return 不可变列表
     */
    public List<Block> hitBlocks() {
        return hitBlocks;
    }

    /**
     * 射线的终止位置
     *
     * @return {@link Location}
     */
    public Location endLocation() {
        return endLocation;
    }

    /**
     * 射线的终止原因
     *
     * @return {@link StopReason}
     */
    public StopReason stopReason() {
        return stopReason;
    }

    /**
     * 终止原因
     */
    public enum StopReason {
        /**
         * 达到最大长度
         */
        MAX_DISTANCE,
        /**
         * 撞到实体(未开启穿透)
         */
        ENTITY,
        /**
         * 撞到方块(未开启穿透)
         */
        BLOCK
    }

}
