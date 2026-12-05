package crypticlib.particle.pobject.hit;

import crypticlib.particle.pobject.ParticleObject;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;

/**
 * 一次粒子命中的结果
 * <p>
 * 由 {@link HitDetector} 在检测到实体时构造并传给命中回调。
 * 其中的 {@link Location} 是粒子实际发包的坐标(已经过矩阵与增量变换), 调用方可以自由修改。
 */
public class ParticleHitResult {

    private final Entity entity;
    private final Location location;
    private final ParticleObject source;

    public ParticleHitResult(@NotNull Entity entity, @NotNull Location location, @NotNull ParticleObject source) {
        this.entity = entity;
        this.location = location;
        this.source = source;
    }

    /**
     * 被命中的实体
     *
     * @return {@link Entity}
     */
    public @NotNull Entity entity() {
        return entity;
    }

    /**
     * 命中位置, 即触发命中的那颗粒子的实际坐标
     *
     * @return {@link Location}
     */
    public @NotNull Location location() {
        return location;
    }

    /**
     * 触发本次命中的粒子对象
     *
     * @return {@link ParticleObject}
     */
    public @NotNull ParticleObject source() {
        return source;
    }

}
