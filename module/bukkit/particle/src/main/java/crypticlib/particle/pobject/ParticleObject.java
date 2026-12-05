package crypticlib.particle.pobject;

import crypticlib.CrypticLibBukkit;
import crypticlib.MinecraftVersion;
import crypticlib.particle.pobject.hit.HitDetector;
import crypticlib.particle.pobject.hit.ParticleHitResult;
import crypticlib.particle.utils.matrix.Matrix;
import crypticlib.scheduler.CrypticLibRunnable;
import crypticlib.scheduler.TaskHandle;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 表示一个特效对象
 *
 * @author Zoyn IceCold
 */
public abstract class ParticleObject {

    protected static final Particle REDSTONE;//因为1.20.5以上REDSTONE更名为DUST,需要做一些小小的兼容
    /**
     * 未显式指定范围时, {@link #onHit(Consumer)} 使用的默认判定半径
     */
    protected static final double DEFAULT_HIT_RANGE = 0.5D;
    protected Location originLocation;

    protected volatile ShowType showType = ShowType.NONE;
    protected volatile TaskHandle showTask;
    /**
     * 渲染周期, 单位为 tick
     * <p>
     * 必须为正: 0 会让调度器拒绝提交, 因此这里给出默认值, 而不是依赖每个子类记得设置。
     */
    protected long period = 20L;
    protected volatile boolean running = false;

    protected Particle particle;
    protected int count = 1;
    protected double offsetX = 0;
    protected double offsetY = 0;
    protected double offsetZ = 0;
    protected double extra = 0;
    protected Object data = null;
    protected Color color;
    protected UUID entityId;
    /**
     * X的变化量
     */
    protected double incrementX;
    protected double incrementY;
    protected double incrementZ;
    /**
     * 表示该特效对象所拥有的矩阵
     */
    protected Matrix matrix;
    /**
     * 实体命中检测器
     * <p>
     * 所有形状最终都通过 {@link ParticleObject#spawnParticle(Location)} 发包,
     * 检测挂在该方法上, 因此任意形状都具备"粒子打中实体"的能力。
     */
    protected final HitDetector hitDetector = new HitDetector();

    static {
        if (MinecraftVersion.current().afterOrEquals(MinecraftVersion.V1_20_5)) {
            REDSTONE = Particle.valueOf("DUST");
        } else {
            REDSTONE = Particle.valueOf("REDSTONE");
        }
    }

    public ParticleObject() {
        //1.20.5以上VILLAGER_HAPPY更名为HAPPY_VILLAGER,做一些小小的兼容
        if (MinecraftVersion.current().afterOrEquals(MinecraftVersion.V1_20_5)) {
            particle = Particle.valueOf("HAPPY_VILLAGER");
        } else {
            particle = Particle.valueOf("VILLAGER_HAPPY");
        }
    }

    public ParticleObject(Particle particle) {
        this.particle = particle;
    }

    /**
     * 校验粒子的步长/密度参数。
     * <p>
     * 这些值会被直接当作渲染循环的自增量使用（{@code for (...; i += step)}），
     * 因此 0、负数、NaN、Infinity 都会让循环永远无法结束：循环跑在主线程 / 区域线程上，
     * 会以无异常的形态冻结整个服务端。这里在入口处快速失败，把问题暴露在参数传入点。
     *
     * @param value     待校验的值
     * @param paramName 参数名，用于异常信息
     * @return 原值，便于在使用处内联赋值
     * @throws IllegalArgumentException 值不是有限正数时抛出
     */
    protected static double requirePositiveStep(double value, @NotNull String paramName) {
        if (!(value > 0) || !Double.isFinite(value)) {
            throw new IllegalArgumentException(paramName
                + " must be a positive finite number, otherwise the render loop can never terminate, but got " + value);
        }
        return value;
    }

    /**
     * 将计算好的粒子展示位置以列表的方式返回
     *
     * @return 粒子位置列表
     */
    public abstract List<Location> calculateLocations();

    /**
     * 将特效对象展示
     */
    public abstract void show();

    /**
     * 将特效对象展示任务提交到合适的调度器
     * <p>
     * 在 Folia 上根据是否绑定实体选择实体的上下文/坐标的上下文,
     * 使任务落到粒子所在区域线程, 避免在全局区域线程访问区域敏感的世界/实体 API;
     * 在 Spigot 上这些方法会退化为主线程执行。
     *
     * @param runnable 展示任务
     * @return {@link TaskHandle}
     */
    protected TaskHandle startShowTimer(Runnable runnable) {
        if (runnable instanceof CrypticLibRunnable) {
            CrypticLibRunnable crypticLibRunnable = (CrypticLibRunnable) runnable;
            if (entityId != null) {
                Entity entity = getEntity();
                return crypticLibRunnable.submitOnEntityRepeating(entity, 0L, period);
            }

            if (originLocation != null) {
                return crypticLibRunnable.submitOnLocationRepeating(originLocation, 0L, period);
            }

            return crypticLibRunnable.submitRepeating(0L, period);
        } else {
            if (entityId != null) {
                Entity entity = getEntity();
                return CrypticLibBukkit.scheduler().entity(entity).submitRepeating(runnable, 0L, period);
            }

            if (originLocation != null) {
                return CrypticLibBukkit.scheduler().location(originLocation).submitRepeating(runnable, 0L, period);
            }

            return CrypticLibBukkit.scheduler().submitRepeating(runnable, 0L, period);
        }
    }

    /**
     * 将特效对象持续地展示
     * <p>
     * 由于 Bukkit/Folia 的 cancel 是即时生效的, 这里先同步取消旧任务再直接创建新任务,
     * 不再使用 2tick 延迟缓冲, 避免延迟窗口内重复调用导致定时器泄漏或关闭被静默撤销。
     */
    public void alwaysShow() {
        hitDetector.resetStopState();
        turnOffTask();
        running = true;
        showTask = startShowTimer(() -> {
            if (!running) {
                return;
            }
            show();
        });
        setShowType(ShowType.ALWAYS_SHOW);
    }

    /**
     * 将特效对象持续地异步地展示
     * <p>
     * 注意: 异步变体仅适用于纯计算场景。World#spawnParticle 等发包 API 并非线程安全,
     * 在异步线程调用可能与主线程并发出错, 使用者需自行确保安全。
     */
    public void alwaysShowAsync() {
        hitDetector.resetStopState();
        turnOffTask();
        running = true;
        showTask = CrypticLibBukkit.scheduler().async().submitRepeating(() -> {
            if (!running) {
                return;
            }
            show();
        }, 0L, period);
        setShowType(ShowType.ALWAYS_SHOW_ASYNC);
    }

    /**
     * 将特效对象持续地播放
     */
    public void alwaysPlay() {
        if (!(this instanceof Playable)) {
            try {
                throw new NoSuchMethodException("This particle object does not support playback");
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
                return;
            }
        }
        Playable playable = (Playable) this;
        hitDetector.resetStopState();
        turnOffTask();
        running = true;
        showTask = startShowTimer(() -> {
            if (!running) {
                return;
            }
            playable.playNextPoint();
        });
        setShowType(ShowType.ALWAYS_PLAY);
    }

    /**
     * 将特效对象持续地异步地播放
     * <p>
     * 注意: 异步变体仅适用于纯计算场景, 发包 API 并非线程安全, 使用者需自行确保安全。
     */
    public void alwaysPlayAsync() {
        if (!(this instanceof Playable)) {
            try {
                throw new NoSuchMethodException("This particle object does not support playback");
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
                return;
            }
        }
        Playable playable = (Playable) this;
        hitDetector.resetStopState();
        turnOffTask();
        running = true;
        showTask = CrypticLibBukkit.scheduler().async().submitRepeating(() -> {
            if (!running) {
                return;
            }
            playable.playNextPoint();
        }, 0L, period);
        setShowType(ShowType.ALWAYS_PLAY_ASYNC);
    }

    /**
     * 将正在展示或播放的特效关闭
     */
    public void turnOffTask() {
        if (showTask != null) {
            running = false;
            showTask.cancel();
            setShowType(ShowType.NONE);
        }
    }

    /**
     * 给该特效对象叠加一个矩阵
     *
     * @param matrix 给定的矩阵
     * @return {@link ParticleObject}
     */
    public ParticleObject addMatrix(Matrix matrix) {
        if (this.matrix == null) {
            setMatrix(matrix);
            return this;
        }
        this.matrix = matrix.multiply(this.matrix);
        return this;
    }

    /**
     * 移除该特效对象的矩阵
     *
     * @return {@link ParticleObject}
     */
    public ParticleObject removeMatrix() {
        matrix = null;
        return this;
    }

    /**
     * 判断该特效对象是否拥有矩阵
     *
     * @return 当拥有矩阵时返回 true
     */
    public boolean hasMatrix() {
        return matrix != null;
    }

    /**
     * 得到该特效对象的矩阵
     *
     * @return {@link Matrix}
     */
    public Matrix matrix() {
        return matrix;
    }

    /**
     * 设置命中回调, 并自动启用命中检测
     * <p>
     * 每个粒子点都会以自己为中心做一次实体判定, 所以画出来的线条、圆周上的点都能命中经过的生物。
     * 首次设置回调时若未指定范围, 会使用默认半径, 之后可用 {@link #setHitRange(double)} 调整。
     * <pre>{@code
     * new Star(origin, 2, 0.08)
     *     .onHit(result -> result.entity().damage(2))
     *     .setPeriod(2)
     *     .alwaysShow();
     * }</pre>
     *
     * @param handler 命中回调, 传 null 表示关闭检测
     * @return {@link ParticleObject}
     */
    public ParticleObject onHit(@Nullable Consumer<ParticleHitResult> handler) {
        if (handler != null && hitDetector.range() <= 0D) {
            hitDetector.setRange(DEFAULT_HIT_RANGE);
        }
        hitDetector.onHit(handler);
        return this;
    }

    /**
     * 设置命中判定半径
     *
     * @param range 半径, 0 表示关闭检测
     * @return {@link ParticleObject}
     */
    public ParticleObject setHitRange(double range) {
        hitDetector.setRange(range);
        return this;
    }

    /**
     * 设置命中过滤器
     * <p>
     * 采用标准语义: 返回 {@code true} 表示该实体可以被命中。
     *
     * @param filter 过滤器
     * @return {@link ParticleObject}
     */
    public ParticleObject setHitFilter(@Nullable Predicate<Entity> filter) {
        hitDetector.setFilter(filter);
        return this;
    }

    /**
     * 设置命中后是否停止渲染
     *
     * @param stopOnHit 是否停止
     * @return {@link ParticleObject}
     */
    public ParticleObject setHitStopOnHit(boolean stopOnHit) {
        hitDetector.setStopOnHit(stopOnHit);
        return this;
    }

    /**
     * 设置是否对同一实体只触发一次
     *
     * @param oncePerEntity 是否只触发一次
     * @return {@link ParticleObject}
     */
    public ParticleObject setHitOncePerEntity(boolean oncePerEntity) {
        hitDetector.setOncePerEntity(oncePerEntity);
        return this;
    }

    /**
     * 设置同一实体的命中冷却时间
     *
     * @param cooldownMillis 冷却毫秒数
     * @return {@link ParticleObject}
     */
    public ParticleObject setHitCooldownMillis(long cooldownMillis) {
        hitDetector.setCooldownMillis(cooldownMillis);
        return this;
    }

    /**
     * 已命中的实体列表
     *
     * @return 不可变列表
     */
    public List<Entity> hitEntities() {
        return hitDetector.hitEntities();
    }

    /**
     * 清空命中列表与去重记录
     *
     * @return {@link ParticleObject}
     */
    public ParticleObject resetHitState() {
        hitDetector.resetState();
        return this;
    }

    /**
     * 在粒子实际发射坐标处做一次命中检测
     * <p>
     * 只有配置了正数范围与命中回调时才会产生查询开销。
     *
     * @param showLocation 粒子实际发包的坐标
     */
    protected void detectHit(@NotNull Location showLocation) {
        if (hitDetector.detect(showLocation, this)) {
            turnOffTask();
        }
    }

    /**
     * 给该特效对象设置一个矩阵
     * <p>
     * 该方法将会直接覆盖之前所有已经变换好的矩阵
     *
     * @param matrix 给定的矩阵
     * @return {@link ParticleObject}
     */
    public ParticleObject setMatrix(Matrix matrix) {
        this.matrix = matrix;
        return this;
    }

    /**
     * 得到 X 轴上的增量
     *
     * @return X 轴的增量
     */
    public double incrementX() {
        return incrementX;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时 X 轴上的增量
     * <p>
     * 换言之是在 X 轴上固定移动 incrementX 个单位
     *
     * @param incrementX X 轴的增量
     * @return {@link ParticleObject}
     */
    public ParticleObject setIncrementX(double incrementX) {
        this.incrementX = incrementX;
        return this;
    }

    /**
     * 得到 Y 轴上的增量
     *
     * @return Y 轴的增量
     */
    public double incrementY() {
        return incrementY;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时 Y 轴上的增量
     * <p>
     * 换言之是在 Y 轴上固定移动 incrementY 个单位
     *
     * @param incrementY Y 轴的增量
     * @return {@link ParticleObject}
     */
    public ParticleObject setIncrementY(double incrementY) {
        this.incrementY = incrementY;
        return this;
    }

    /**
     * 得到 Z 轴上的增量
     *
     * @return Z 轴的增量
     */
    public double incrementZ() {
        return incrementZ;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时 Z 轴上的增量
     * <p>
     * 换言之是在 Z 轴上固定移动 incrementZ 个单位
     *
     * @param incrementZ Z 轴的增量
     * @return {@link ParticleObject}
     */
    public ParticleObject setIncrementZ(double incrementZ) {
        this.incrementZ = incrementZ;
        return this;
    }

    /**
     * 获取该特效对象的原点
     * <p>
     * 当特效对象内已经 attachEntity 时则会返回该实体的 Location
     * 如果绑定的实体无法获取,将会结束播放
     *
     * @return {@link Location}
     */
    public Location getOriginLocation() {
        if (entityId != null) {
            Entity entity = getEntity();
            if (entity == null) {
                turnOffTask();
                return originLocation;
            } else {
                return entity.getLocation();
            }
        }
        return originLocation;
    }

    /**
     * 设置特效对象的原点
     *
     * @param originLocation 给定的原点
     * @return {@link ParticleObject}
     */
    public ParticleObject setOriginLocation(Location originLocation) {
        this.originLocation = originLocation;
        return this;
    }

    /**
     * 得到特效对象的 周期(period) 参数
     *
     * @return 单位为 tick
     */
    public long period() {
        return period;
    }

    /**
     * 设置特效对象的 周期(period) 参数
     *
     * @param period 给定的周期参数
     * @return {@link ParticleObject}
     */
    public ParticleObject setPeriod(long period) {
        this.period = period;
        return this;
    }

    /**
     * 得到该特效对象的展示类型
     *
     * @return {@link ShowType}
     */
    public ShowType showType() {
        return showType;
    }

    /**
     * 设置该特效对象的展示类型
     *
     * @param showType 给定的展示类型
     * @return {@link ParticleObject}
     */
    public ParticleObject setShowType(ShowType showType) {
        this.showType = showType;
        return this;
    }

    /**
     * 得到该特效对象的粒子类型
     *
     * @return {@link Particle}
     */
    public Particle particle() {
        return particle;
    }

    /**
     * 设置该特效对象的粒子类型
     * <p>
     * 该方法将会覆盖已设置的 color 参数
     *
     * @param particle 给定的粒子类型
     * @return {@link ParticleObject}
     */
    public ParticleObject setParticle(Particle particle) {
        this.particle = particle;
        // 记得重置颜色
        if (color != null) {
            color = null;
        }
        return this;
    }

    /**
     * 得到 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的粒子数量
     *
     * @return 一个点的粒子数量
     */
    public int count() {
        return count;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的粒子数量
     *
     * @param count 粒子数量
     * @return {@link ParticleObject}
     */
    public ParticleObject setCount(int count) {
        this.count = count;
        return this;
    }

    /**
     * 得到 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 X 轴偏移量
     *
     * @return 一个点的 X 轴偏移量
     */
    public double offsetX() {
        return offsetX;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 X 轴偏移量
     *
     * @param offsetX X 轴偏移量
     * @return {@link ParticleObject}
     */
    public ParticleObject setOffsetX(double offsetX) {
        this.offsetX = offsetX;
        return this;
    }

    /**
     * 得到 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 Y 轴偏移量
     *
     * @return 一个点的 Y 轴偏移量
     */
    public double offsetY() {
        return offsetY;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 Y 轴偏移量
     *
     * @param offsetY Y 轴偏移量
     * @return {@link ParticleObject}
     */
    public ParticleObject setOffsetY(double offsetY) {
        this.offsetY = offsetY;
        return this;
    }

    /**
     * 得到 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 Z 轴偏移量
     *
     * @return 一个点的 Z 轴偏移量
     */
    public double offsetZ() {
        return offsetZ;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 Z 轴偏移量
     *
     * @param offsetZ Z 轴偏移量
     * @return {@link ParticleObject}
     */
    public ParticleObject setOffsetZ(double offsetZ) {
        this.offsetZ = offsetZ;
        return this;
    }

    /**
     * 得到 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 extra 参数
     *
     * @return 一个点的 extra 参数
     */
    public double extra() {
        return extra;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 extra 参数
     * <p>
     * 通常为 速度
     *
     * @param extra extra 参数
     * @return {@link ParticleObject}
     */
    public ParticleObject setExtra(double extra) {
        this.extra = extra;
        return this;
    }

    /**
     * 得到 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 data 参数
     *
     * @return 一个点的 data 参数
     */
    public Object data() {
        return data;
    }

    /**
     * 设置 {@link ParticleObject#spawnParticle(Location, Particle, int, double, double, double, double, Object)} 时的 data 参数
     *
     * @param data data 参数
     * @return {@link ParticleObject}
     */
    public ParticleObject setData(Object data) {
        this.data = data;
        return this;
    }

    /**
     * 得到当前特效对象的颜色
     *
     * @return {@link Color}
     */
    public Color color() {
        return color;
    }

    /**
     * 设置当前特效对象的颜色(支持 RGB)
     * <p>
     * 该方法将会覆盖 particle 的作用
     *
     * @param color 给定的颜色
     * @return {@link ParticleObject}
     */
    public ParticleObject setColor(Color color) {
        this.color = color;
        return this;
    }

    /**
     * 得到当前特效对象所连接的实体的UUID
     * @return {@link UUID}
     */
    public @Nullable UUID entityId() {
        return entityId;
    }

    /**
     * 得到当前特效对象的所连接的实体
     * 如果当前实体/玩家死亡或退出游戏等情况,可能会返回null
     *
     * @return {@link Entity}
     */
    public @Nullable Entity getEntity() {
        if (entityId == null) {
            return null;
        }
        return Bukkit.getEntity(entityId);
    }

    /**
     * 设置当前特效对象的所连接的实体
     * <p>
     * 该方法将会在 {@link ParticleObject#getOriginLocation()} 时自动替换成实体的实时 Location
     *
     * @param entity 给定的实体
     * @return {@link ParticleObject}
     */
    public ParticleObject attachEntity(@NotNull Entity entity) {
        this.entityId = entity.getUniqueId();
        return this;
    }

    /**
     * 通过给定一个坐标就可以使用已经指定的参数来播放粒子
     *
     * @param location 坐标
     */
    public void spawnParticle(Location location) {
        spawnParticle(location, this.particle, count, offsetX, offsetY, offsetZ, extra, data);
    }

    /**
     * 自定义程度较高的生成粒子方法
     *
     * @param location 坐标
     * @param particle 粒子
     * @param count    粒子数量
     * @param offsetX  X轴偏移量
     * @param offsetY  Y轴偏移量
     * @param offsetZ  Z轴偏移量
     * @param extra    粒子额外参数
     * @param data     特殊粒子属性
     */
    public void spawnParticle(Location location, Particle particle, int count, double offsetX, double offsetY, double offsetZ, double extra, Object data) {
        // 在副本上施加增量, 避免修改调用方坐标或图形缓存。
        Location showLocation = location.clone();
        // originLocation 为 null 时无法计算相对向量, 退化为不施加矩阵, 避免 NPE
        if (hasMatrix() && originLocation != null) {
            Vector vector = location.clone().subtract(originLocation).toVector();
            Vector changed = matrix.applyVector(vector);

            showLocation = originLocation.clone().add(changed);
        }

        // 在这里可以设置一个XYZ的变化量
        showLocation.add(incrementX, incrementY, incrementZ);

        // 可以在这里设置 Color
        if (color != null) {
            Particle.DustOptions dust = new Particle.DustOptions(color, 1);
            location.getWorld().spawnParticle(REDSTONE, showLocation.getX(), showLocation.getY(), showLocation.getZ(), 0, offsetX, offsetY, offsetZ, 1, dust);
            detectHit(showLocation);
            return;
        }
        location.getWorld().spawnParticle(particle, showLocation, count, offsetX, offsetY, offsetZ, extra, data);
        detectHit(showLocation);
    }

    public void spawnColorParticle(Location location, int r, int g, int b) {
        // 在副本上施加增量, 避免修改调用方坐标或图形缓存。
        Location showLocation = location.clone();
        // originLocation 为 null 时无法计算相对向量, 退化为不施加矩阵, 避免 NPE
        if (hasMatrix() && originLocation != null) {
            Vector vector = location.clone().subtract(originLocation).toVector();
            Vector changed = matrix.applyVector(vector);

            showLocation = originLocation.clone().add(changed);
        }

        // 在这里可以设置一个XYZ的变化量
        showLocation.add(incrementX, incrementY, incrementZ);

        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(r, g, b), 1);
        location.getWorld().spawnParticle(REDSTONE, showLocation.getX(), showLocation.getY(), showLocation.getZ(), 0, r, g, b, 1, dust);
        detectHit(showLocation);
    }

}