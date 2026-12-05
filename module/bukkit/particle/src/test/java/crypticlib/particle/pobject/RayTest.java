package crypticlib.particle.pobject;

import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 射线测试
 * <p>
 * 覆盖采样、方块与实体碰撞、穿透、命中列表、回调时序与旧 API 映射。
 */
class RayTest {

    private static Field serverField;
    private static Object previousServer;

    private World world;
    private final List<Entity> nearby = new ArrayList<>();
    private final java.util.concurrent.atomic.AtomicInteger emissions = new java.util.concurrent.atomic.AtomicInteger();
    /**
     * 判定某个坐标处是否为固体方块
     */
    private Predicate<Location> solidAt = location -> false;

    @BeforeAll
    static void installTestServer() throws ReflectiveOperationException {
        serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        previousServer = serverField.get(null);
        Server server = proxy(Server.class, (instance, method, arguments) -> {
            if (method.getName().equals("getBukkitVersion")) {
                return "1.20.4-R0.1-SNAPSHOT";
            }
            if (method.getName().equals("getRegistry")) {
                return new Registry<Keyed>() {
                    @Override
                    public Keyed get(NamespacedKey key) {
                        return null;
                    }

                    @Override
                    public Stream<Keyed> stream() {
                        return Stream.empty();
                    }

                    @Override
                    public Iterator<Keyed> iterator() {
                        return Collections.<Keyed>emptyList().iterator();
                    }
                };
            }
            throw new UnsupportedOperationException(method.toString());
        });
        serverField.set(null, server);
    }

    @AfterAll
    static void restoreServer() throws IllegalAccessException {
        if (serverField != null) {
            serverField.set(null, previousServer);
        }
    }

    @BeforeEach
    void installWorld() {
        nearby.clear();
        emissions.set(0);
        solidAt = location -> false;
        world = proxy(World.class, (instance, method, arguments) -> {
            switch (method.getName()) {
                case "getName":
                    return "test";
                case "getBlockAt": {
                    Location location = (Location) arguments[0];
                    return blockAt(location, solidAt.test(location) ? Material.STONE : Material.AIR);
                }
                case "getNearbyEntities": {
                    Location center = (Location) arguments[0];
                    double range = (Double) arguments[1];
                    List<Entity> result = new ArrayList<>();
                    for (Entity candidate : nearby) {
                        if (candidate.getLocation().distance(center) <= range + 1.0E-9) {
                            result.add(candidate);
                        }
                    }
                    return result;
                }
                case "spawnParticle":
                    emissions.incrementAndGet();
                    return null;
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        });
    }

    @Test
    void traceRecordsEverySampledPoint() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(5, result.points().size(), "0/0.25/0.5/0.75/1.0 共 5 个采样点"),
            () -> assertCoordinates(result.points().get(0), 0),
            () -> assertCoordinates(result.points().get(2), 0.5),
            () -> assertCoordinates(result.points().get(4), 1),
            () -> assertEquals(TraceResult.StopReason.MAX_DISTANCE, result.stopReason()),
            () -> assertEquals(0, emissions.get(), "trace 只求解, 不发射粒子"));
    }

    @Test
    void stopsAtSolidBlockWhenPiercingDisabled() {
        solidAt = location -> location.getX() >= 0.5D;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 2D, 0.25D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(3, result.points().size(), "撞墙即终止, 只保留到 0.5"),
            () -> assertCoordinates(result.points().get(2), 0.5),
            () -> assertEquals(TraceResult.StopReason.BLOCK, result.stopReason()),
            () -> assertEquals(1, result.hitBlocks().size()));
    }

    @Test
    void piercingBlocksContinuesAndCollectsThem() {
        solidAt = location -> location.getX() >= 0.5D;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        ray.setPierceBlocks(true);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(5, result.points().size(), "穿透方块应走完全程"),
            () -> assertEquals(TraceResult.StopReason.MAX_DISTANCE, result.stopReason()),
            () -> assertTrue(result.hitBlocks().size() >= 2, "沿途的方块都应被记录"));
    }

    @Test
    void traceStopsAtFirstEntityWithoutFiringCallbacks() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 2D, 0.25D);
        List<Entity> hits = new ArrayList<>();
        ray.setStopType(Ray.RayStopType.HIT_ENTITY).setRange(0.1D).setHitEntityConsumer(hits::add);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(3, result.points().size()),
            () -> assertEquals(TraceResult.StopReason.ENTITY, result.stopReason()),
            () -> assertEquals(1, result.hitEntities().size()),
            () -> assertTrue(hits.isEmpty(), "trace 是纯计算, 不应触发回调"));
    }

    @Test
    void showFiresCallbacksOnTheSameTick() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 2D, 0.25D);
        List<Location> points = new ArrayList<>();
        List<Entity> hits = new ArrayList<>();
        ray.setStopType(Ray.RayStopType.HIT_ENTITY)
            .setRange(0.1D)
            .setHitEntityConsumer(hits::add)
            .onPoint(points::add);

        ray.show();

        assertAll(
            () -> assertEquals(3, points.size(), "show 是瞬时的, 回调同 tick 全部触发"),
            () -> assertEquals(1, hits.size()));
    }

    @Test
    void playNextPointFiresCallbacksInStepWithRendering() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 2D, 0.25D);
        List<Location> points = new ArrayList<>();
        List<Entity> hits = new ArrayList<>();
        ray.setStopType(Ray.RayStopType.HIT_ENTITY)
            .setRange(0.1D)
            .setHitEntityConsumer(hits::add)
            .onPoint(points::add);

        ray.playNextPoint();
        assertAll(
            () -> assertEquals(1, emissions.get()),
            () -> assertEquals(1, points.size()),
            () -> assertTrue(hits.isEmpty(), "求解阶段不应提前触发命中回调"));

        ray.playNextPoint();
        assertAll(
            () -> assertEquals(2, emissions.get()),
            () -> assertEquals(2, points.size()),
            () -> assertTrue(hits.isEmpty()));

        ray.playNextPoint();
        assertAll(
            () -> assertEquals(3, emissions.get()),
            () -> assertEquals(3, points.size()),
            () -> assertEquals(1, hits.size()));
    }

    @Test
    void piercingEntitiesCollectsEveryTargetWithoutStopping() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        nearby.add(entity(new Location(world, 0.8D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.1D);
        ray.setRange(0.25D).setPierceEntities(true);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(11, result.points().size(), "穿透实体应走完全程"),
            () -> assertEquals(TraceResult.StopReason.MAX_DISTANCE, result.stopReason()),
            () -> assertEquals(2, result.hitEntities().size()));
    }

    @Test
    void entityFilterExcludesTargets() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        // Ray 的过滤器语义是"排除": 返回 true 表示排除该实体
        ray.setStopType(Ray.RayStopType.HIT_ENTITY).setEntityFilter(entity -> true);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(5, result.points().size()),
            () -> assertTrue(result.hitEntities().isEmpty()));
    }

    @Test
    void pierceSwitchesAreIndependent() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        solidAt = location -> location.getX() >= 0.75D;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 2D, 0.25D);
        ray.setPierceEntities(true).setPierceBlocks(false).setRange(0.1D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(TraceResult.StopReason.BLOCK, result.stopReason(), "方块仍应阻挡"),
            () -> assertEquals(1, result.hitEntities().size(), "实体已被穿透并记录"),
            () -> assertEquals(4, result.points().size()));
    }

    @Test
    void showEmitsOneParticlePerPoint() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);

        ray.show();

        assertAll(
            () -> assertEquals(5, emissions.get()),
            () -> assertEquals(5, ray.trail().size()));
    }

    @Test
    void launchUsesAOneTickPeriodByDefault() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D);

        assertEquals(1L, ray.period(), "周期为 0 会被调度器拒绝, 默认必须是 1 tick");
    }

    @Test
    void launchSamplesByStepEvenWhenSpeedIsSmaller() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D, 1D);
        ray.setSpeed(0.1D);

        for (int i = 0; i < 50; i++) {
            ray.tick();
        }

        assertAll(
            () -> assertEquals(6, ray.trail().size()),
            () -> assertCoordinates(ray.trail().get(0), 0),
            () -> assertCoordinates(ray.trail().get(5), 5));
    }

    @Test
    void tickStopsAtBlock() {
        solidAt = location -> location.getX() >= 1D;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D, 0.5D);
        ray.setSpeed(1D);

        boolean alive = true;
        for (int i = 0; i < 10 && alive; i++) {
            alive = ray.tick();
        }

        boolean finalAlive = alive;
        assertAll(
            () -> assertFalse(finalAlive),
            () -> assertEquals(TraceResult.StopReason.BLOCK, ray.stopReason()),
            () -> assertEquals(3, ray.trail().size(), "0 / 0.5 / 1.0 后撞墙"));
    }

    @Test
    void tickAfterCollisionDoesNotAdvance() {
        solidAt = location -> location.getX() >= 0.5D;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D, 0.5D);
        ray.setSpeed(1D);

        boolean alive = true;
        for (int i = 0; i < 10 && alive; i++) {
            alive = ray.tick();
        }
        int sizeAfterCollision = ray.trail().size();

        assertAll(
            () -> assertFalse(ray.tick(), "碰撞后不应再推进"),
            () -> assertEquals(sizeAfterCollision, ray.trail().size()));
    }

    @Test
    void tinyMaxLengthStillRecordsOrigin() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 0.05D, 0.2D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(1, result.points().size()),
            () -> assertCoordinates(result.points().get(0), 0),
            () -> assertEquals(TraceResult.StopReason.MAX_DISTANCE, result.stopReason()));
    }

    @Test
    void maxLengthEqualToStepRecordsBothEnds() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 0.2D, 0.2D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(2, result.points().size()),
            () -> assertCoordinates(result.points().get(1), 0.2));
    }

    @Test
    void repeatedTraceDoesNotAccumulate() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);

        ray.trace();
        TraceResult second = ray.trace();

        assertAll(
            () -> assertEquals(5, second.points().size()),
            () -> assertEquals(5, ray.trail().size()),
            () -> assertTrue(ray.hitEntities().isEmpty()));
    }

    @Test
    void sameEntityIsRecordedOnceAcrossSamples() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        ray.setRange(0.5D).setPierceEntities(true);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(5, result.points().size()),
            () -> assertEquals(1, result.hitEntities().size(), "同一实体被多个采样点扫到也只记录一次"));
    }

    @Test
    void sameBlockIsRecordedOnceAcrossSamples() {
        solidAt = location -> true;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.1D);
        ray.setPierceBlocks(true);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(11, result.points().size()),
            () -> assertEquals(2, result.hitBlocks().size(), "0.0-0.9 属于同一方块, 1.0 属于下一块"));
    }

    @Test
    void nonUnitDirectionIsNormalized() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(5, 0, 0), 2D, 1D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(3, result.points().size()),
            () -> assertCoordinates(result.points().get(2), 2));
    }

    @Test
    void blockFilterOverridesDefaultSolidity() {
        solidAt = location -> true;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        ray.setBlockFilter(block -> false);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(5, result.points().size(), "过滤器放行后不应被墙挡住"),
            () -> assertEquals(TraceResult.StopReason.MAX_DISTANCE, result.stopReason()));
    }

    @Test
    void piercingBothDimensionsWalksTheWholePath() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        solidAt = location -> location.getX() >= 0.25D;
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        ray.setRange(0.1D).setPierceEntities(true).setPierceBlocks(true);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(5, result.points().size()),
            () -> assertEquals(TraceResult.StopReason.MAX_DISTANCE, result.stopReason()),
            () -> assertEquals(1, result.hitEntities().size()),
            () -> assertEquals(2, result.hitBlocks().size(), "0.25~0.75 同属方块(0), 1.0 属方块(1)"));
    }

    @Test
    void zeroRangeHitsEntityAtTheSamePoint() {
        nearby.add(entity(new Location(world, 0.5D, 0, 0)));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        ray.setStopType(Ray.RayStopType.HIT_ENTITY).setRange(0D);

        TraceResult result = ray.trace();

        assertAll(
            () -> assertEquals(3, result.points().size()),
            () -> assertEquals(TraceResult.StopReason.ENTITY, result.stopReason()));
    }

    @Test
    void showDoesNotFireCompleteCallback() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 1D, 0.25D);
        List<TraceResult> completed = new ArrayList<>();
        ray.onComplete(completed::add);

        ray.show();

        assertTrue(completed.isEmpty(), "show 是瞬时展示, 不产生一次生命周期");
    }

    @Test
    void playNextPointLoopsBackToStart() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 0.5D, 0.25D);
        List<Location> points = new ArrayList<>();
        ray.onPoint(points::add);

        for (int i = 0; i < 4; i++) {
            ray.playNextPoint();
        }

        assertAll(
            () -> assertEquals(4, points.size()),
            () -> assertEquals(0D, points.get(3).getX(), 1.0E-9, "第 4 次应回到起点"));
    }

    @Test
    void legacyApiStillDrivesTheBehaviour() {
        Ray maxLength = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D, 1D, 1.2D,
            Ray.RayStopType.MAX_LENGTH, null);
        Ray hitEntity = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D, 1D, 1.2D,
            Ray.RayStopType.HIT_ENTITY, null);

        assertAll(
            () -> assertEquals(Ray.RayStopType.MAX_LENGTH, maxLength.stopType()),
            () -> assertTrue(maxLength.pierceEntities(), "MAX_LENGTH 不做实体检测, 等价于完全穿透"),
            () -> assertEquals(Ray.RayStopType.HIT_ENTITY, hitEntity.stopType()),
            () -> assertFalse(hitEntity.pierceEntities()),
            () -> assertEquals(1.2D, hitEntity.range(), 1.0E-9),
            () -> assertEquals(5D, hitEntity.maxLength(), 1.0E-9),
            () -> assertSame(maxLength.direction(), maxLength.direction()));
    }

    @Test
    void invalidConfigurationIsRejected() {
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D);

        assertAll(
            () -> assertThrows(IllegalArgumentException.class, () -> ray.setStep(0D)),
            () -> assertThrows(IllegalArgumentException.class, () -> ray.setSpeed(-1D)),
            () -> assertThrows(IllegalArgumentException.class, () -> ray.setMaxLength(0D)),
            () -> assertThrows(IllegalArgumentException.class, () -> ray.setRange(-1D)),
            () -> assertThrows(IllegalArgumentException.class, () -> ray.setDirection(new Vector())));
    }

    private void assertCoordinates(Location location, double x) {
        assertAll(
            () -> assertSame(world, location.getWorld()),
            () -> assertEquals(x, location.getX(), 1.0E-9),
            () -> assertEquals(0D, location.getY(), 1.0E-9),
            () -> assertEquals(0D, location.getZ(), 1.0E-9));
    }

    private Block blockAt(Location location, Material type) {
        return proxy(Block.class, (instance, method, arguments) -> {
            switch (method.getName()) {
                case "getType":
                    return type;
                case "getX":
                    return location.getBlockX();
                case "getY":
                    return location.getBlockY();
                case "getZ":
                    return location.getBlockZ();
                case "getWorld":
                    return world;
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        });
    }

    private Entity entity(Location location) {
        UUID uniqueId = UUID.randomUUID();
        return proxy(Entity.class, (instance, method, arguments) -> {
            switch (method.getName()) {
                case "getUniqueId":
                    return uniqueId;
                case "isValid":
                    return true;
                case "getLocation":
                    return location.clone();
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
            (instance, method, arguments) -> {
                if (method.getDeclaringClass() == Object.class) {
                    switch (method.getName()) {
                        case "equals":
                            return instance == arguments[0];
                        case "hashCode":
                            return System.identityHashCode(instance);
                        case "toString":
                            return "Test" + type.getSimpleName();
                        default:
                            throw new AssertionError(method);
                    }
                }
                return handler.invoke(instance, method, arguments);
            }));
    }
}
