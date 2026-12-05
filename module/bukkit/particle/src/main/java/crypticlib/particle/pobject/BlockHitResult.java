package crypticlib.particle.pobject;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.jetbrains.annotations.NotNull;

/**
 * 一次方块命中的结果
 */
public class BlockHitResult {

    private final Block block;
    private final Location location;
    private final ParticleObject source;

    public BlockHitResult(@NotNull Block block, @NotNull Location location, @NotNull ParticleObject source) {
        this.block = block;
        this.location = location;
        this.source = source;
    }

    /**
     * 被命中的方块
     *
     * @return {@link Block}
     */
    public @NotNull Block block() {
        return block;
    }

    /**
     * 命中位置, 即触发命中的那颗粒子的坐标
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
