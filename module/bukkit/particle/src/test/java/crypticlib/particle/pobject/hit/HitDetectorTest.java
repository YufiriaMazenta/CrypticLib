package crypticlib.particle.pobject.hit;

import crypticlib.particle.pobject.Circle;
import crypticlib.particle.pobject.Point;
import crypticlib.particle.pobject.Ray;
import crypticlib.particle.pobject.Star;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 命中检测的端到端测试
 * <p>
 * 通过真实 {@code show()} -> {@code spawnParticle} 路径验证回调、冷却、过滤与停止语义,
 * 只替换 World/Entity 这两个 API 边界。
 */
class HitDetectorTest {

    private static Field serverField;
    private static Object previousServer;
    /**
     * 供 {@code Bukkit#getEntity} 使用的实体表
     */
    private static final Map<UUID, Entity> ENTITY_LOOKUP = new ConcurrentHashMap<>();

    private World world;
    private final List<Entity> nearby = new ArrayList<>();
    private final AtomicInteger nearbyQueries = new AtomicInteger();
    private final AtomicInteger emissions = new AtomicInteger();

    @BeforeAll
    static void installTestServer() throws ReflectiveOperationException {
        serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        previousServer = serverField.get(null);
        Server server = proxy(Server.class, (instance, method, arguments) -> {
            if (method.getName().equals("getBukkitVersion")) {
                return "1.20.4-R0.1-SNAPSHOT";
            }
            if (method.getName().equals("getEntity")) {
                return ENTITY_LOOKUP.get(arguments[0]);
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
        ENTITY_LOOKUP.clear();
        world = proxy(World.class, (instance, method, arguments) -> {
            switch (method.getName()) {
                case "getName":
                    return "test";
                case "getNearbyEntities": {
                    nearbyQueries.incrementAndGet();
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
                case "getBlockAt": {
                    // 射线会查询方块, 这里统一返回空气, 让射线用例不受地形影响
                    Location location = (Location) arguments[0];
                    return blockAt(location, Material.AIR);
                }
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        });
    }

    @Test
    void hitCallbackReceivesActualParticleLocation() {
        Entity target = entity(UUID.randomUUID(), new Location(world, 10, 64.5, 10));
        nearby.add(target);
        Point point = new Point(new Location(world, 10, 64, 10));
        point.setIncrementY(0.5D);
        List<ParticleHitResult> results = new ArrayList<>();
        point.setHitRange(1.5D).onHit(results::add);

        point.show();
        // 默认 50ms 冷却, 同步连续两次 show 只应触发一次
        point.show();

        assertAll(
            () -> assertEquals(1, results.size()),
            () -> assertSame(target, results.get(0).entity()),
            () -> assertSame(point, results.get(0).source()),
            () -> assertEquals(10D, results.get(0).location().getX(), 1.0e-9),
            () -> assertEquals(64.5D, results.get(0).location().getY(), 1.0e-9),
            () -> assertEquals(10D, results.get(0).location().getZ(), 1.0e-9),
            () -> assertEquals(2, emissions.get(), "命中的粒子仍应正常发包"));
    }

    @Test
    void onHitAloneEnablesDetectionWithDefaultRange() {
        // 默认半径 0.5, 实体放在 0.3 格处应被覆盖
        nearby.add(entity(UUID.randomUUID(), new Location(world, 0.3D, 0, 0)));
        Point point = new Point(new Location(world, 0, 0, 0));
        List<ParticleHitResult> results = new ArrayList<>();
        point.onHit(results::add);

        point.show();

        assertAll(
            () -> assertEquals(1, results.size(), "只设置回调就应该生效, 不需要额外开启"),
            () -> assertEquals(1, point.hitEntities().size()));
    }

    @Test
    void detectionStaysOffUntilRangeAndHandlerAreBothPresent() {
        nearby.add(entity(UUID.randomUUID()));
        Point point = new Point(new Location(world, 0, 0, 0));
        List<ParticleHitResult> results = new ArrayList<>();

        point.show();
        point.setHitRange(2D);
        point.show();
        assertEquals(0, nearbyQueries.get(), "未配置回调时不应查询实体");

        point.onHit(results::add);
        point.show();

        assertAll(
            () -> assertEquals(1, nearbyQueries.get()),
            () -> assertEquals(1, results.size()));
    }

    @Test
    void filterRejectsEntitiesThatDoNotMatch() {
        nearby.add(entity(UUID.randomUUID()));
        Point point = new Point(new Location(world, 0, 0, 0));
        List<ParticleHitResult> results = new ArrayList<>();

        point.setHitRange(1D)
            .setHitFilter(entity -> false)
            .onHit(results::add);
        point.show();

        assertAll(
            () -> assertEquals(1, nearbyQueries.get()),
            () -> assertTrue(results.isEmpty()));
    }

    @Test
    void oncePerEntitySuppressesHitsEvenWithoutCooldown() {
        Entity target = entity(UUID.randomUUID());
        nearby.add(target);
        Point point = new Point(new Location(world, 0, 0, 0));
        List<ParticleHitResult> results = new ArrayList<>();

        point.setHitRange(1D)
            .setHitCooldownMillis(0L)
            .setHitOncePerEntity(true)
            .onHit(results::add);
        point.show();
        point.show();

        assertEquals(1, results.size());

        point.resetHitState();
        point.show();
        assertEquals(2, results.size(), "重置后应允许再次命中");
    }

    @Test
    void attachedEntityNeverHitsItself() {
        Entity owner = entity(UUID.randomUUID());
        nearby.add(owner);
        ENTITY_LOOKUP.put(owner.getUniqueId(), owner);
        Point point = new Point(new Location(world, 0, 0, 0));
        point.attachEntity(owner);
        List<ParticleHitResult> results = new ArrayList<>();

        point.setHitRange(1D).onHit(results::add);
        point.show();

        assertAll(
            () -> assertEquals(1, nearbyQueries.get()),
            () -> assertTrue(results.isEmpty()));
    }

    @Test
    void stopOnHitSuppressesFurtherDetection() {
        nearby.add(entity(UUID.randomUUID()));
        Point point = new Point(new Location(world, 0, 0, 0));
        List<ParticleHitResult> results = new ArrayList<>();

        point.setHitRange(1D)
            .setHitStopOnHit(true)
            .onHit(results::add);
        point.show();
        point.show();

        assertAll(
            () -> assertEquals(1, results.size()),
            () -> assertEquals(1, nearbyQueries.get(), "停止后不应继续查询实体"));
    }

    @Test
    void starHitsEntitiesStandingOnItsLine() {
        Star star = new Star(new Location(world, 0, 0, 0), 1D, 0.1D);
        List<Location> linePoints = star.calculateLocations();
        Location onLine = linePoints.get(linePoints.size() / 2).clone();
        nearby.add(entity(UUID.randomUUID(), onLine));
        List<ParticleHitResult> hits = new ArrayList<>();
        star.setHitRange(0.05D).onHit(hits::add);

        star.show();

        assertAll(
            () -> assertFalse(hits.isEmpty(), "站在五角星线条上的生物应被命中"),
            () -> assertEquals(1, star.hitEntities().size()));
    }

    @Test
    void entityWalkingOntoTheStarLineIsHit() {
        Star star = new Star(new Location(world, 0, 0, 0), 1D, 0.1D);
        List<Location> linePoints = star.calculateLocations();
        Location onLine = linePoints.get(linePoints.size() / 2).clone();
        // 同一条可变坐标: 模拟生物从远处走到线条上
        Location walker = new Location(world, 50, 0, 50);
        nearby.add(entity(UUID.randomUUID(), walker));
        List<ParticleHitResult> hits = new ArrayList<>();
        star.setHitRange(0.05D).onHit(hits::add);

        star.show();
        assertTrue(hits.isEmpty(), "不在线条上时不应命中");

        walker.setX(onLine.getX());
        walker.setY(onLine.getY());
        walker.setZ(onLine.getZ());
        star.show();

        assertAll(
            () -> assertEquals(1, hits.size(), "走进线条后应命中"),
            () -> assertEquals(1, star.hitEntities().size()));
    }

    @Test
    void everyPointOfACircleCanHit() {
        nearby.add(entity(UUID.randomUUID(), new Location(world, 2, 0, 0)));
        nearby.add(entity(UUID.randomUUID(), new Location(world, 0, 0, 2)));
        nearby.add(entity(UUID.randomUUID(), new Location(world, -2, 0, 0)));
        // 半径 2, 角度步长 90 度 -> 圆周上的 0/90/180/270 四个点
        Circle circle = new Circle(new Location(world, 0, 0, 0), 2D, 90D);
        List<ParticleHitResult> hits = new ArrayList<>();
        circle.setHitRange(0.1D).onHit(hits::add);

        circle.show();

        assertAll(
            () -> assertEquals(3, hits.size(), "圆周上位于实体处的点都应命中"),
            () -> assertEquals(3, circle.hitEntities().size()));
    }

    @Test
    void interruptStopsFurtherHitsAcrossFrames() {
        nearby.add(entity(UUID.randomUUID(), new Location(world, 2, 0, 0)));
        Circle circle = new Circle(new Location(world, 0, 0, 0), 2D, 90D);
        List<ParticleHitResult> hits = new ArrayList<>();
        circle.setHitRange(0.1D).setHitStopOnHit(true).onHit(hits::add);

        circle.show();
        circle.show();

        assertAll(
            () -> assertEquals(1, hits.size(), "中断后不再触发"),
            () -> assertEquals(1, circle.hitEntities().size()));

        circle.resetHitState();
        circle.show();
        assertEquals(2, hits.size(), "resetState 后重新允许命中");
    }

    @Test
    void invalidConfigurationIsRejectedEarly() {
        HitDetector detector = new HitDetector();

        assertAll(
            () -> assertThrows(IllegalArgumentException.class, () -> detector.setRange(-1D)),
            () -> assertThrows(IllegalArgumentException.class, () -> detector.setRange(Double.NaN)),
            () -> assertThrows(IllegalArgumentException.class, () -> detector.setCooldownMillis(-1L)));
    }

    @Test
    void rayStopTypeMapsToPierceSwitch() {
        Location origin = new Location(world, 0, 0, 0);
        Vector direction = new Vector(1, 0, 0);
        Ray hitEntity = new Ray(origin, direction, 10D, 0.5D, 1.2D, Ray.RayStopType.HIT_ENTITY, null);
        Ray maxLength = new Ray(origin, direction, 10D, 0.5D, 1.2D, Ray.RayStopType.MAX_LENGTH, null);

        assertAll(
            () -> assertFalse(hitEntity.pierceEntities(), "命中即停等价于不穿透实体"),
            () -> assertTrue(maxLength.pierceEntities()),
            () -> assertEquals(1.2D, hitEntity.range(), 1.0e-9),
            () -> assertEquals(10D, hitEntity.maxLength(), 1.0e-9));
    }

    @Test
    void rayStopsAtHitEvenWithoutCallback() {
        nearby.add(entity(UUID.randomUUID()));
        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 10D, 1D, 1D,
            Ray.RayStopType.HIT_ENTITY, null, null);

        ray.show();

        assertAll(
            () -> assertEquals(1, nearbyQueries.get(), "命中后应立即截断"),
            () -> assertEquals(1, emissions.get(), "命中后不应继续发射剩余点位"));
    }

    @Test
    void rayKeepsExclusionSemanticsForItsOwnFilter() {
        UUID excludedId = UUID.randomUUID();
        Entity allowed = entity(UUID.randomUUID());
        Entity excluded = entity(excludedId);
        Predicate<Entity> exclusionFilter = entity -> entity.getUniqueId().equals(excludedId);

        Ray ray = new Ray(new Location(world, 0, 0, 0), new Vector(1, 0, 0), 5D, 1D, 1D,
            Ray.RayStopType.HIT_ENTITY, null, exclusionFilter);

        assertAll(
            () -> assertFalse(ray.entityFilter().test(allowed)),
            () -> assertTrue(ray.entityFilter().test(excluded)));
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

    private Entity entity(UUID uniqueId) {
        return entity(uniqueId, new Location(world, 0, 0, 0));
    }

    private Entity entity(UUID uniqueId, Location location) {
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
