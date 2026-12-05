package crypticlib.particle.pobject;

import crypticlib.particle.pobject.hit.EntityQuery;
import crypticlib.scheduler.CrypticLibRunnable;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 代表一条射线
 * <p>
 * 沿给定方向逐段推进, 以 {@link #setStep(double) step} 为间隔采样, 因此可以拿到沿途经过的每一个坐标,
 * 并在采样点上做方块与实体判定。
 *
 * <p><b>展示方式:</b>
 * <pre>{@code
 * ray.show();                    // 瞬时画出整条射线(撞击点截断)
 * ray.play();                    // 逐点播放
 * ray.launch();                  // 逐 tick 推进
 * TraceResult result = ray.trace();  // 只求解, 不发射
 * }</pre>
 *
 * <p><b>穿透:</b> {@link #setPierceEntities(boolean)} 与 {@link #setPierceBlocks(boolean)}
 * 分别控制是否穿过实体与方块。关闭穿透时, 首次碰撞即终止;
 * 开启穿透时会继续推进, 但所有被扫到的目标都会记入命中列表。
 *
 * <p><b>线程:</b> 方块与实体查询都是同步 API, 请勿在异步渲染模式下使用。
 */
public class Ray extends ParticleObject implements Playable {

    /**
     * 推进方向(单位向量)
     */
    private Vector direction = new Vector(1, 0, 0);
    /**
     * 最大长度
     */
    private double maxLength = 20D;
    /**
     * 采样间隔
     */
    private double step = 0.2D;
    /**
     * 实体判定半径
     */
    private double range = 0.5D;
    /**
     * 逐 tick 发射时每 tick 推进的距离
     */
    private double speed = 0.5D;
    /**
     * 是否做实体检测
     */
    private boolean detectEntities = false;
    /**
     * 命中实体后是否终止
     */
    private boolean stopOnHitEntity = true;
    /**
     * 是否穿透方块
     */
    private boolean pierceBlocks = false;

    private Predicate<Entity> entityFilter = null;
    /**
     * 取反后的实体过滤器(内部使用标准语义)
     */
    private Predicate<Entity> detectorFilter = null;
    private Predicate<Block> blockFilter = null;

    private Consumer<Entity> hitEntityConsumer = null;
    private Consumer<Location> pointConsumer = null;
    private Consumer<BlockHitResult> blockHitConsumer = null;
    private Consumer<TraceResult> completeConsumer = null;

    private final List<Location> trail = new ArrayList<>();
    private final List<Entity> hitEntities = new ArrayList<>();
    private final List<Block> hitBlocks = new ArrayList<>();
    private final Set<UUID> hitEntityIds = new LinkedHashSet<>();
    private final Set<String> hitBlockKeys = new LinkedHashSet<>();
    /**
     * 每个采样点上命中的实体, 下标与 {@link #trail} 一一对应
     * <p>
     * 用于按渲染进度触发回调: 求解阶段只记录, 播放到该帧时才回调。
     */
    private final List<List<Entity>> entityHitsByPoint = new ArrayList<>();
    /**
     * 每个采样点上命中的方块, 下标与 {@link #trail} 一一对应
     */
    private final List<List<Block>> blockHitsByPoint = new ArrayList<>();

    private double traveled = 0D;
    /**
     * 下一个待采样点的下标, 采样距离恒为 {@code sampleIndex * step}
     */
    private int sampleIndex = 0;
    private int cursor = 0;
    private TraceResult.StopReason stopReason = TraceResult.StopReason.MAX_DISTANCE;
    private boolean finished = false;

    public Ray(Location origin, Vector direction, double maxLength) {
        this(origin, direction, maxLength, 0.2D);
    }

    public Ray(Location origin, Vector direction, double maxLength, double step) {
        this(origin, direction, maxLength, step, 0.5D, RayStopType.MAX_LENGTH, null);
    }

    public Ray(Location origin, Vector direction, double maxLength, double step, double range,
               RayStopType stopType, Consumer<Entity> hitEntityConsumer) {
        this(origin, direction, maxLength, step, range, stopType, hitEntityConsumer, null);
    }

    public Ray(Location origin, Vector direction, double maxLength, double step, double range,
               RayStopType stopType, Consumer<Entity> hitEntityConsumer, Predicate<Entity> entityFilter) {
        setOriginLocation(origin);
        // launch() 以 period 为步进单位逐 tick 推进, 必须为正
        setPeriod(1L);
        setDirection(direction);
        setMaxLength(maxLength);
        setStep(step);
        setRange(range);
        setStopType(stopType);
        setHitEntityConsumer(hitEntityConsumer);
        setEntityFilter(entityFilter);
    }

    /**
     * 瞬时求解整条射线
     * <p>
     * 纯计算: 不发射粒子, 也不触发任何回调, 结果只通过返回值给出。
     *
     * @return {@link TraceResult}
     */
    public TraceResult trace() {
        resetTrail();
        advance(maxLength, false, false);
        return snapshot();
    }

    @Override
    public List<Location> calculateLocations() {
        return trace().points();
    }

    /**
     * 瞬时展示整条射线
     * <p>
     * 所有采样点在同一 tick 内发出, 因此回调也会在同一 tick 内全部触发。
     */
    @Override
    public void show() {
        resetTrail();
        advance(maxLength, true, true);
    }

    /**
     * 按 period 逐点播放
     * <p>
     * 先求解整条轨迹(不触发回调), 再随时间逐点发射; 每个点的回调都等到该点被渲染的那一帧才触发。
     */
    @Override
    public void play() {
        turnOffTask();
        resetTrail();
        advance(maxLength, false, false);
        cursor = 0;
        if (trail.isEmpty()) {
            return;
        }
        showTask = startShowTimer(new CrypticLibRunnable() {
            @Override
            public void run() {
                if (cursor >= trail.size()) {
                    cancel();
                    cursor = 0;
                    finish();
                    return;
                }
                renderPoint(cursor);
                cursor++;
            }
        });
    }

    /**
     * 逐点推进一帧
     */
    @Override
    public void playNextPoint() {
        if (trail.isEmpty()) {
            resetTrail();
            advance(maxLength, false, false);
            cursor = 0;
        }
        if (cursor >= trail.size()) {
            cursor = 0;
        }
        renderPoint(cursor);
        cursor++;
    }

    /**
     * 逐 tick 发射
     * <p>
     * 每 tick 沿方向推进 {@link #setSpeed(double) speed}, 推进过程中按 step 采样并发射粒子。
     */
    public void launch() {
        turnOffTask();
        resetTrail();
        showTask = startShowTimer(new CrypticLibRunnable() {
            @Override
            public void run() {
                boolean alive = tick();
                if (!alive || traveled >= maxLength - 1.0E-9) {
                    cancel();
                    finish();
                }
            }
        });
    }

    /**
     * 推进一帧
     *
     * @return 未因碰撞而终止时返回 true
     */
    protected boolean tick() {
        // 已经因碰撞终止后不再推进, 避免自定义调度忽略返回值时继续飞行
        if (stopReason != TraceResult.StopReason.MAX_DISTANCE) {
            return false;
        }
        return advance(traveled + speed, true, true);
    }

    /**
     * 沿方向推进到目标距离
     * <p>
     * 采样点固定在 {@code 0, step, 2*step, ...}, 与推进量无关:
     * 这一步会把所有落在目标距离内的采样点补齐, 因此每个坐标只会被记录一次。
     *
     * @param target        目标距离
     * @param render        是否同时发射粒子
     * @param fireCallbacks 是否在推进时立即触发回调; 逐点播放模式传 false,
     *                      由 {@link #renderPoint(int)} 在渲染那一帧补触发
     * @return 未因碰撞而终止时返回 true
     */
    private boolean advance(double target, boolean render, boolean fireCallbacks) {
        double limit = Math.min(target, maxLength);
        while (true) {
            double distance = sampleIndex * step;
            if (distance > limit + 1.0E-9) {
                break;
            }
            Location point = pointAt(distance);
            int index = trail.size();
            trail.add(point);
            entityHitsByPoint.add(new ArrayList<Entity>());
            blockHitsByPoint.add(new ArrayList<Block>());
            if (render) {
                spawnParticle(point);
            }
            if (fireCallbacks && pointConsumer != null) {
                pointConsumer.accept(point.clone());
            }
            traveled = distance;

            boolean blockHit = hitBlockAt(point, index, fireCallbacks);
            if (blockHit && !pierceBlocks) {
                stopReason = TraceResult.StopReason.BLOCK;
                return false;
            }
            if (detectEntities) {
                if (stopOnHitEntity) {
                    if (hitEntityAt(point, index, fireCallbacks)) {
                        stopReason = TraceResult.StopReason.ENTITY;
                        return false;
                    }
                } else {
                    collectEntities(point, index, fireCallbacks);
                }
            }
            sampleIndex++;
        }
        // 即使这一帧没跨过一个采样点, 推进量也要增长, 否则射线会卡住
        traveled = Math.max(traveled, limit);
        return true;
    }

    /**
     * 渲染指定下标的采样点, 并按时间线触发该点对应的回调
     *
     * @param index 采样点下标
     */
    private void renderPoint(int index) {
        Location point = trail.get(index);
        spawnParticle(point);
        if (pointConsumer != null) {
            pointConsumer.accept(point.clone());
        }
        List<Entity> entities = entityHitsByPoint.get(index);
        if (!entities.isEmpty() && hitEntityConsumer != null) {
            for (Entity entity : entities) {
                hitEntityConsumer.accept(entity);
            }
        }
        List<Block> blocks = blockHitsByPoint.get(index);
        if (!blocks.isEmpty() && blockHitConsumer != null) {
            for (Block block : blocks) {
                blockHitConsumer.accept(new BlockHitResult(block, point.clone(), this));
            }
        }
    }

    private Location pointAt(double distance) {
        return getOriginLocation().clone().add(direction.clone().multiply(distance));
    }

    private boolean hitBlockAt(Location point, int index, boolean fireCallbacks) {
        Block block = point.getWorld().getBlockAt(point);
        if (!blocksRay(block)) {
            return false;
        }
        String key = blockKey(block);
        if (hitBlockKeys.add(key)) {
            hitBlocks.add(block);
            blockHitsByPoint.get(index).add(block);
            if (fireCallbacks && blockHitConsumer != null) {
                blockHitConsumer.accept(new BlockHitResult(block, point.clone(), this));
            }
        }
        return true;
    }

    private boolean blocksRay(Block block) {
        Predicate<Block> currentFilter = blockFilter;
        if (currentFilter != null) {
            return currentFilter.test(block);
        }
        Material type = block.getType();
        return type != Material.AIR && type.isSolid();
    }

    private boolean hitEntityAt(Location point, int index, boolean fireCallbacks) {
        List<Entity> candidates = EntityQuery.nearby(point, range, entityId(), detectorFilter);
        if (candidates.isEmpty()) {
            return false;
        }
        recordEntity(nearest(candidates, point), point, index, fireCallbacks);
        return true;
    }

    private void collectEntities(Location point, int index, boolean fireCallbacks) {
        List<Entity> candidates = EntityQuery.nearby(point, range, entityId(), detectorFilter);
        for (Entity entity : candidates) {
            recordEntity(entity, point, index, fireCallbacks);
        }
    }

    private Entity nearest(List<Entity> candidates, Location point) {
        Entity best = candidates.get(0);
        double bestDistance = best.getLocation().distanceSquared(point);
        for (int i = 1; i < candidates.size(); i++) {
            Entity candidate = candidates.get(i);
            double distance = candidate.getLocation().distanceSquared(point);
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    private void recordEntity(Entity entity, Location point, int index, boolean fireCallbacks) {
        if (!hitEntityIds.add(entity.getUniqueId())) {
            return;
        }
        hitEntities.add(entity);
        entityHitsByPoint.get(index).add(entity);
        if (fireCallbacks && hitEntityConsumer != null) {
            hitEntityConsumer.accept(entity);
        }
    }

    private String blockKey(Block block) {
        return block.getWorld().getName() + ':' + block.getX() + ',' + block.getY() + ',' + block.getZ();
    }

    private void resetTrail() {
        trail.clear();
        hitEntities.clear();
        hitBlocks.clear();
        hitEntityIds.clear();
        hitBlockKeys.clear();
        entityHitsByPoint.clear();
        blockHitsByPoint.clear();
        traveled = 0D;
        sampleIndex = 0;
        cursor = 0;
        stopReason = TraceResult.StopReason.MAX_DISTANCE;
        finished = false;
    }

    private TraceResult snapshot() {
        Location end = trail.isEmpty() ? getOriginLocation().clone() : trail.get(trail.size() - 1).clone();
        return new TraceResult(trail, hitEntities, hitBlocks, end, stopReason);
    }

    private void finish() {
        if (finished) {
            return;
        }
        finished = true;
        Consumer<TraceResult> consumer = completeConsumer;
        if (consumer != null) {
            consumer.accept(snapshot());
        }
    }

    /**
     * 沿途经过的所有坐标(模型坐标, 未叠加矩阵与增量)
     *
     * @return 不可变列表
     */
    public List<Location> trail() {
        return Collections.unmodifiableList(trail);
    }

    /**
     * 已命中的实体列表
     *
     * @return 不可变列表
     */
    public List<Entity> hitEntities() {
        return Collections.unmodifiableList(hitEntities);
    }

    /**
     * 已命中的方块列表
     *
     * @return 不可变列表
     */
    public List<Block> hitBlocks() {
        return Collections.unmodifiableList(hitBlocks);
    }

    public double traveled() {
        return traveled;
    }

    public TraceResult.StopReason stopReason() {
        return stopReason;
    }

    public Vector direction() {
        return direction;
    }

    public Ray setDirection(@NotNull Vector direction) {
        if (direction.lengthSquared() <= 0D) {
            throw new IllegalArgumentException("direction must not be a zero vector");
        }
        this.direction = direction.clone().normalize();
        return this;
    }

    public double maxLength() {
        return maxLength;
    }

    public Ray setMaxLength(double maxLength) {
        if (!(maxLength > 0D) || !Double.isFinite(maxLength)) {
            throw new IllegalArgumentException("maxLength must be a positive finite number, but got " + maxLength);
        }
        this.maxLength = maxLength;
        return this;
    }

    public double step() {
        return step;
    }

    public Ray setStep(double step) {
        this.step = requirePositiveStep(step, "step");
        return this;
    }

    public double range() {
        return range;
    }

    public Ray setRange(double range) {
        if (!(range >= 0D) || !Double.isFinite(range)) {
            throw new IllegalArgumentException("range must be a non-negative finite number, but got " + range);
        }
        this.range = range;
        return this;
    }

    public double speed() {
        return speed;
    }

    public Ray setSpeed(double speed) {
        this.speed = requirePositiveStep(speed, "speed");
        return this;
    }

    public RayStopType stopType() {
        return detectEntities && stopOnHitEntity ? RayStopType.HIT_ENTITY : RayStopType.MAX_LENGTH;
    }

    /**
     * 设置停止类型
     *
     * @param stopType 停止类型
     * @return {@link Ray}
     */
    public Ray setStopType(RayStopType stopType) {
        this.detectEntities = stopType == RayStopType.HIT_ENTITY;
        this.stopOnHitEntity = true;
        return this;
    }

    public boolean pierceEntities() {
        return !detectEntities || !stopOnHitEntity;
    }

    /**
     * 设置是否穿透实体
     * <p>
     * 开启后仍会检测并记录沿途实体, 只是不因命中而终止。
     *
     * @param pierceEntities 是否穿透
     * @return {@link Ray}
     */
    public Ray setPierceEntities(boolean pierceEntities) {
        this.detectEntities = true;
        this.stopOnHitEntity = !pierceEntities;
        return this;
    }

    public boolean pierceBlocks() {
        return pierceBlocks;
    }

    public Ray setPierceBlocks(boolean pierceBlocks) {
        this.pierceBlocks = pierceBlocks;
        return this;
    }

    public @Nullable Predicate<Entity> entityFilter() {
        return entityFilter;
    }

    /**
     * 设置实体过滤器
     * <p>
     * 注意: 该过滤器的语义为"排除", 即 {@code test} 返回 {@code true} 的实体会被排除在命中候选之外。
     * 内部判定使用取反后的标准语义。
     *
     * @param entityFilter 实体过滤器(返回 true 表示排除该实体)
     * @return {@link Ray}
     */
    public Ray setEntityFilter(@Nullable Predicate<Entity> entityFilter) {
        this.entityFilter = entityFilter;
        this.detectorFilter = entityFilter == null ? null : entityFilter.negate();
        return this;
    }

    public @Nullable Predicate<Block> blockFilter() {
        return blockFilter;
    }

    /**
     * 设置方块过滤器
     * <p>
     * 返回 {@code true} 表示该方块阻挡射线, 用于替代默认的"固体方块"判定。
     *
     * @param blockFilter 过滤器, null 表示使用默认判定
     * @return {@link Ray}
     */
    public Ray setBlockFilter(@Nullable Predicate<Block> blockFilter) {
        this.blockFilter = blockFilter;
        return this;
    }

    public @Nullable Consumer<Entity> hitEntityConsumer() {
        return hitEntityConsumer;
    }

    /**
     * 设置实体命中回调
     *
     * @param hitEntityConsumer 回调
     * @return {@link Ray}
     */
    public Ray setHitEntityConsumer(@Nullable Consumer<Entity> hitEntityConsumer) {
        this.hitEntityConsumer = hitEntityConsumer;
        return this;
    }

    public @Nullable Consumer<Location> pointConsumer() {
        return pointConsumer;
    }

    /**
     * 设置每个采样点的回调
     *
     * @param pointConsumer 回调
     * @return {@link Ray}
     */
    public Ray onPoint(@Nullable Consumer<Location> pointConsumer) {
        this.pointConsumer = pointConsumer;
        return this;
    }

    public @Nullable Consumer<BlockHitResult> blockHitConsumer() {
        return blockHitConsumer;
    }

    /**
     * 设置方块命中回调
     *
     * @param blockHitConsumer 回调
     * @return {@link Ray}
     */
    public Ray onHitBlock(@Nullable Consumer<BlockHitResult> blockHitConsumer) {
        this.blockHitConsumer = blockHitConsumer;
        return this;
    }

    public @Nullable Consumer<TraceResult> completeConsumer() {
        return completeConsumer;
    }

    /**
     * 设置射线结束回调
     *
     * @param completeConsumer 回调
     * @return {@link Ray}
     */
    public Ray onComplete(@Nullable Consumer<TraceResult> completeConsumer) {
        this.completeConsumer = completeConsumer;
        return this;
    }

    public enum RayStopType {
        /**
         * 固定长度(同时也是最大长度)
         */
        MAX_LENGTH,
        /**
         * 碰撞至实体时停止
         */
        HIT_ENTITY,
    }

}
