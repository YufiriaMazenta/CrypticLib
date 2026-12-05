package crypticlib.particle.pobject.hit;

import crypticlib.particle.pobject.ParticleObject;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 粒子对象的实体命中检测器
 * <p>
 * 由 {@link ParticleObject} 持有, 并在每次发包时对实际发射坐标做一次实体查询,
 * 因此任意形状(线、圆、球、网格等)都具备"粒子打中生物"的能力。
 *
 * <p><b>使用方式:</b>
 * <pre>{@code
 * new Star(origin, 2, 0.08)
 *     .setHitRange(1.2D)
 *     .setHitFilter(entity -> !(entity instanceof Player))
 *     .onHit(result -> result.entity().sendMessage("命中"))
 *     .setHitStopOnHit(true)
 *     .alwaysShow();
 * }</pre>
 *
 * <p><b>匹配语义:</b> {@link #setFilter(Predicate)} 采用 {@link Predicate} 的标准语义,
 * 即 {@code test} 返回 {@code true} 表示该实体<b>可以</b>被命中;
 * 注意这与 {@link crypticlib.particle.pobject.Ray#setEntityFilter(Predicate)} 的"排除"语义正好相反。
 *
 * <p><b>线程与性能:</b> 检测在粒子的渲染线程上执行({@code show}/播放定时器所在线程),
 * 命中回调也在该线程触发, 请勿在回调中做跨线程的实体操作。
 * 每次检测都会调用一次 {@link World#getNearbyEntities(Location, double, double, double)},
 * 因此对一个有 N 个点位的形状, 每帧会产生 N 次查询; 未设置范围或回调时不会产生任何开销。
 */
public class HitDetector {

    /**
     * 默认的命中冷却时间(毫秒), 略大于一个 tick, 避免同一帧内的多个点位对同一实体重复触发
     */
    private static final long DEFAULT_COOLDOWN_MILLIS = 50L;

    /**
     * 命中检测半径, 小于等于 0 表示关闭检测
     */
    private volatile double range = 0D;
    /**
     * 实体过滤器, 返回 true 表示允许命中
     */
    private volatile Predicate<Entity> filter = null;
    /**
     * 命中回调
     */
    private volatile Consumer<ParticleHitResult> handler = null;
    /**
     * 命中后是否停止渲染
     */
    private volatile boolean stopOnHit = false;
    /**
     * 是否对同一实体只触发一次(直到调用 {@link #resetState()})
     */
    private volatile boolean oncePerEntity = false;
    /**
     * 同一实体的命中冷却时间(毫秒), 小于等于 0 表示不限制
     */
    private volatile long cooldownMillis = DEFAULT_COOLDOWN_MILLIS;

    private final Map<UUID, Long> lastHitAt = new ConcurrentHashMap<>();
    /**
     * 已触发过命中的实体, 用于命中列表去重与一次性判定
     */
    private final Set<UUID> recordedEntityIds = ConcurrentHashMap.newKeySet();
    /**
     * 已命中的实体列表(按命中顺序去重)
     */
    private final List<Entity> hitEntities = new ArrayList<>();
    /**
     * 已经因为命中而请求过停止, 避免重复关闭
     */
    private volatile boolean stopped = false;

    /**
     * 是否已经具备检测条件
     *
     * @return 设置了正数范围与命中回调时返回 true
     */
    public boolean enabled() {
        return range > 0D && handler != null;
    }

    /**
     * 对给定坐标做一次命中检测
     *
     * @param point  粒子实际发射的坐标
     * @param source 触发检测的粒子对象
     * @return 应当停止渲染时返回 true
     */
    public boolean detect(@NotNull Location point, @NotNull ParticleObject source) {
        if (stopped || !enabled()) {
            return false;
        }
        List<Entity> candidates = EntityQuery.nearby(point, range, source.entityId(), filter);
        if (candidates.isEmpty()) {
            return false;
        }

        long now = System.currentTimeMillis();
        boolean requestStop = false;

        for (Entity entity : candidates) {
            UUID uniqueId = entity.getUniqueId();
            // 先判断一次性与冷却, 通过后才记账, 避免被拒绝的实体污染去重状态
            if (oncePerEntity && recordedEntityIds.contains(uniqueId)) {
                continue;
            }
            if (!passCooldown(uniqueId, now)) {
                continue;
            }
            // 同一实体只进一次列表, 但重复触发仍由冷却控制
            if (recordedEntityIds.add(uniqueId)) {
                hitEntities.add(entity);
            }

            Consumer<ParticleHitResult> currentHandler = handler;
            if (currentHandler == null) {
                return false;
            }
            currentHandler.accept(new ParticleHitResult(entity, point.clone(), source));
            if (stopOnHit) {
                requestStop = true;
                break;
            }
        }

        if (requestStop) {
            stopped = true;
        }
        return requestStop;
    }

    /**
     * 冷却检查
     *
     * @param uniqueId 实体 UUID
     * @param now      当前时间戳
     * @return 允许本次命中时返回 true, 并记录时间戳
     */
    private boolean passCooldown(UUID uniqueId, long now) {
        if (cooldownMillis <= 0L) {
            return true;
        }
        Long last = lastHitAt.get(uniqueId);
        if (last != null && now - last < cooldownMillis) {
            return false;
        }
        lastHitAt.put(uniqueId, now);
        return true;
    }

    /**
     * 是否已经因为命中而请求过停止
     *
     * @return 已命中并请求停止时返回 true
     */
    public boolean stopped() {
        return stopped;
    }

    /**
     * 清空冷却与一次性命中的记账, 并解除已停止的状态
     * <p>
     * 在复用同一个粒子对象重新开始渲染时调用, 即可让已经被命中过的实体重新参与检测。
     */
    public void resetState() {
        lastHitAt.clear();
        recordedEntityIds.clear();
        hitEntities.clear();
        stopped = false;
    }

    /**
     * 已命中的实体列表
     * <p>
     * 按命中顺序去重, 跨多次 {@code show()}/{@code play()} 累积, 直到调用 {@link #resetState()}。
     *
     * @return 不可变列表
     */
    public List<Entity> hitEntities() {
        return Collections.unmodifiableList(hitEntities);
    }

    /**
     * 解除"已请求停止"的状态, 但不清理命中记账
     */
    public void resetStopState() {
        stopped = false;
    }

    public double range() {
        return range;
    }

    /**
     * 设置命中检测半径
     * <p>
     * 以每颗粒子的发射位置为中心做立方体查询, 实体碰撞箱落在该范围内即视为命中。
     * 设置为 0 可以关闭检测。
     *
     * @param range 半径
     * @return {@link HitDetector}
     */
    public HitDetector setRange(double range) {
        if (!Double.isFinite(range) || range < 0D) {
            throw new IllegalArgumentException("hit range must be a non-negative finite number, but got " + range);
        }
        this.range = range;
        return this;
    }

    public @Nullable Predicate<Entity> filter() {
        return filter;
    }

    /**
     * 设置实体过滤器
     * <p>
     * 采用 {@link Predicate} 的标准语义: 返回 {@code true} 表示允许该实体被命中。
     *
     * @param filter 过滤器, 为 null 表示不做过滤
     * @return {@link HitDetector}
     */
    public HitDetector setFilter(@Nullable Predicate<Entity> filter) {
        this.filter = filter;
        return this;
    }

    public @Nullable Consumer<ParticleHitResult> handler() {
        return handler;
    }

    /**
     * 设置命中回调
     *
     * @param handler 回调, 在粒子渲染线程上触发
     * @return {@link HitDetector}
     */
    public HitDetector onHit(@Nullable Consumer<ParticleHitResult> handler) {
        this.handler = handler;
        return this;
    }

    public boolean stopOnHit() {
        return stopOnHit;
    }

    /**
     * 设置命中后是否停止渲染
     * <p>
     * 开启后会取消该粒子对象的播放定时器; 当前这一批次的剩余点位仍会被绘制。
     *
     * @param stopOnHit 是否停止
     * @return {@link HitDetector}
     */
    public HitDetector setStopOnHit(boolean stopOnHit) {
        this.stopOnHit = stopOnHit;
        return this;
    }

    public boolean oncePerEntity() {
        return oncePerEntity;
    }

    /**
     * 设置是否对同一实体只触发一次
     * <p>
     * 适合"一次性法阵"这类场景, 避免生物站在粒子里被反复触发。
     *
     * @param oncePerEntity 是否只触发一次
     * @return {@link HitDetector}
     */
    public HitDetector setOncePerEntity(boolean oncePerEntity) {
        this.oncePerEntity = oncePerEntity;
        return this;
    }

    public long cooldownMillis() {
        return cooldownMillis;
    }

    /**
     * 设置同一实体的命中冷却时间
     *
     * @param cooldownMillis 冷却毫秒数, 小于等于 0 表示不限制
     * @return {@link HitDetector}
     */
    public HitDetector setCooldownMillis(long cooldownMillis) {
        if (cooldownMillis < 0L) {
            throw new IllegalArgumentException("hit cooldown must be non-negative, but got " + cooldownMillis);
        }
        this.cooldownMillis = cooldownMillis;
        return this;
    }

}
