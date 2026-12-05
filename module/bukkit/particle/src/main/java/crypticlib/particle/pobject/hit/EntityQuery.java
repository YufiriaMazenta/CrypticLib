package crypticlib.particle.pobject.hit;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 实体查询工具
 * <p>
 * 统一"以某点为中心取周围候选实体"的过滤口径(有效性、自身排除、自定义谓词),
 * 供形状命中检测与射线碰撞共用。
 */
public class EntityQuery {

    /**
     * 查询给定坐标附近的实体
     *
     * @param point    查询中心
     * @param range    查询半径
     * @param ignoreId 需要排除的实体 UUID(通常是粒子对象自身绑定的实体), 可为 null
     * @param filter   实体过滤器, 返回 true 表示保留, 可为 null
     * @return 候选实体列表, 无结果时返回空列表
     */
    public static List<Entity> nearby(@NotNull Location point, double range,
                                      @Nullable UUID ignoreId, @Nullable Predicate<Entity> filter) {
        World world = point.getWorld();
        if (world == null || !(range >= 0D)) {
            return Collections.emptyList();
        }
        Collection<Entity> candidates = world.getNearbyEntities(point, range, range, range);
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<Entity> result = new ArrayList<>(candidates.size());
        for (Entity entity : candidates) {
            if (entity == null || !entity.isValid()) {
                continue;
            }
            if (ignoreId != null && ignoreId.equals(entity.getUniqueId())) {
                continue;
            }
            if (filter != null && !filter.test(entity)) {
                continue;
            }
            result.add(entity);
        }
        return result;
    }

}
