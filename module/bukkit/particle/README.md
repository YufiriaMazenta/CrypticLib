# CrypticLib Particle

面向 Bukkit / Folia 的粒子特效模块。提供几何形状绘制、矩阵变换、静态命中检测，以及可穿透的弹道模型。

---

## 引入

源码依赖：

```kotlin
dependencies {
    implementation(project(":module:bukkit:particle"))
}
```

发布依赖（坐标以实际发布为准）：

```kotlin
dependencies {
    implementation("com.crypticlib:bukkit:${crypticlibVersion}")
    implementation("com.crypticlib:bukkit-particle:${crypticlibVersion}")
}
```

> 与主模块一致，请对 `crypticlib` 包做 relocate，避免与其他插件冲突。

---

## 快速开始

```java
// 画一个五角星，站在星形线条上的生物会被命中
new Star(origin, 2, 0.08)
    .setHitRange(0.1)
    .onHit(result -> result.entity().damage(5))
    .setPeriod(2)
    .alwaysShow();

// 在玩家脚下画一个半径 2 的圆
new Circle(player.getLocation(), 2).alwaysShow();
```

---

## 模块结构

```
crypticlib/particle
├── pobject                 特效对象
│   ├── ParticleObject      抽象基类：粒子参数、原点、矩阵、调度、发包
│   ├── Playable            可逐点播放
│   ├── EffectGroup         特效组
│   ├── bezier/             贝塞尔曲线
│   ├── equation/           方程渲染器
│   ├── Ray                 射线：沿方向采样、方块/实体碰撞、穿透
│   └── hit/                形状命中检测（HitDetector / EntityQuery）
└── utils                   矩阵、坐标器、投影器、向量与数学工具
```

---

## 一、几何形状

### 可用形状

| 类别 | 类 |
|---|---|
| 二维 | `Point` `Line` `Arc` `Circle` `FilledCircle` `Polygon` `Star` `NStar` `OctagonalStar` `Heart` `Astroid` `Lotus` `Wing` `Grid` |
| 三维 | `Sphere` `Cube` `Cone` `Pyramid` `Ray` |
| 曲线 | `TwoRankBezierCurve` `ThreeRankBezierCurve` `NRankBezierCurve` |
| 方程 | `ParametricEquationRenderer` `PolarEquationRenderer` `GeneralEquationRenderer` |
| 图像 | `Image` |

### 通用配置

所有形状都继承 `ParticleObject`，下面这些方法都返回 `this`，可以链式调用。

| 方法 | 作用 |
|---|---|
| `setParticle(Particle)` | 粒子类型 |
| `setCount(int)` | 每个点的粒子数量 |
| `setOffsetX/Y/Z(double)` | 偏移 |
| `setExtra(double)` | 速度等额外参数 |
| `setColor(Color)` | 颜色（内部转成 REDSTONE / DUST） |
| `setPeriod(long)` | 渲染周期，单位 tick |
| `setOriginLocation(Location)` | 原点 |
| `attachEntity(Entity)` | 绑定实体，原点跟随实体实时坐标 |
| `setIncrementX/Y/Z(double)` | 渲染时整体平移 |
| `addMatrix(Matrix)` | 叠加矩阵；`removeMatrix()` 清除 |

### 展示方式

| 方法 | 行为 |
|---|---|
| `show()` | 立刻完整绘制一次 |
| `alwaysShow()` | 每 `period` tick 重绘一次，直到 `turnOffTask()` |
| `play()` | 按 `period` 逐点绘制一次（需要实现 `Playable`） |
| `alwaysPlay()` | 逐点循环播放 |
| `alwaysShowAsync()` / `alwaysPlayAsync()` | 异步变体，**仅适用于纯计算场景** |

> `show()` / `alwaysShow()` 会在渲染线程直接调用 `World#spawnParticle`，因此 `alwaysShowAsync` 虽然存在，但发包 API 并非线程安全，实际使用时应保持同步调度。

### 矩阵与增量

```java
new Sphere(origin, 60, 2)
    .addMatrix(Matrixs.rotateAroundYAxis(45))
    .setIncrementY(1.5)
    .alwaysShow();
```

矩阵以「原点」为基准对每个点做变换，增量则在变换后整体平移。

---

## 二、形状的命中检测（所有形状通用）

命中配置定义在 `ParticleObject` 上，因此**任意形状的每一个粒子点都参与命中判定**——
五角星、圆、球、立方体、贝塞尔曲线、图像都一样，不需要为某个形状单独实现。

命中判定是按「粒子点」逐个做的：画出来的每一颗粒子，都会以自己为中心查一次附近实体。
所以「生物走到五角星线条上就被命中」是天然成立的——线条由一串粒子组成，生物站到哪一段上，
那一段的粒子就会把它识别出来。

```java
// 五角星：线条上的每一颗粒子都能命中经过的生物
new Star(origin, 2, 0.08)
    .setHitRange(0.15)                 // 以每个粒子点为中心检测
    .setHitFilter(e -> e instanceof LivingEntity)
    .onHit(result -> {
        LivingEntity target = (LivingEntity) result.entity();
        target.damage(2);
        // 已被打中的所有目标
        List<Entity> all = result.source().hitEntities();
    })
    .setPeriod(2)                      // 每 2 tick 重绘并判定一次
    .alwaysShow();                     // 持续绘制，生物走进来就会被命中
```

```java
// 圆：圆周上的每个点都能命中
new Circle(origin, 2)
    .setHitRange(0.1)
    .setHitStopOnHit(true)             // 命中后中断渲染
    .onHit(result -> result.entity().damage(2))
    .setPeriod(2)
    .alwaysShow();
```

| 方法 | 默认 | 说明 |
|---|---|---|
| `onHit(Consumer<ParticleHitResult>)` | 无 | 命中回调；设置后自动启用检测 |
| `setHitRange(double)` | 0.5 | 检测半径（`onHit` 未指定时用默认值） |
| `setHitFilter(Predicate<Entity>)` | 无 | 返回 `true` 表示可命中 |
| `setHitStopOnHit(boolean)` | false | 命中后中断渲染 |
| `setHitOncePerEntity(boolean)` | false | 同一实体只触发一次，直到 `resetHitState()` |
| `setHitCooldownMillis(long)` | 50 | 同一实体的触发间隔，避免一帧内重复触发 |
| `hitEntities()` | — | 已命中实体列表，按 UUID 去重，跨多次渲染累积 |
| `resetHitState()` | — | 清空命中列表、冷却与一次性记录 |

`ParticleHitResult` 提供 `entity()`、`location()`（粒子的实际坐标）、`source()`（触发的粒子对象）。

> 检测挂在基类的发包方法上，所以**任意形状**都自动具备该能力。
> 未设置范围或回调时该方法直接返回，不产生任何查询开销。
> 「中断」就是 `setHitStopOnHit(true)`：第一次命中后不再检测，`alwaysShow` 的定时器也会被取消。
>
> 只需 `onHit(...)` 就会自动启用检测（默认半径 0.5）；想更精确就再用 `setHitRange(...)` 覆盖。
>
> **判定频率**等于 `period`（形状默认 20 tick ≈ 1 秒）。生物移动较快时建议 `setPeriod(1)`~`setPeriod(2)`，
> 否则可能出现「整个身体从两颗粒子之间穿过去」而漏检；同时 `setHitRange` 略大于粒子间距也能兜住这种空隙。

### 与 Ray 的能力对照

| 能力 | 形状（`ParticleObject`） | `Ray` |
|---|---|---|
| 每个粒子点判定实体 | ✔ 每帧全部点位 | ✔ 沿方向的采样点 |
| 命中实体列表 | ✔ `hitEntities()` | ✔ `hitEntities()` |
| 命中后中断 | ✔ `setHitStopOnHit(true)` | ✔ `setStopType(HIT_ENTITY)` |
| 穿透并继续 | ✔ `setHitStopOnHit(false)` | ✔ `setPierceEntities(true)` |
| 实体过滤 | ✔ `setHitFilter` （保留语义） | ✔ `setEntityFilter`（排除语义） |
| 冷却 / 一次性 | ✔ | ✘（射线只推进一步一次） |
| 方块碰撞 | ✘ | ✔ `setPierceBlocks`（墙体阻挡推进） |
| 沿途坐标 | ✔ `calculateLocations()` | ✔ `trail()` |
| 不发射预判 | ✘（可先取 `calculateLocations()`） | ✔ `trace()` |
| 位置随时间移动 | ✘ | ✔ `launch()` / `play()` |

两处差异需要留意：

- **方块**：形状只判定实体，方块碰撞是 `Ray` 独有的（射线会被墙挡住）。
- **过滤**：形状用标准语义（`true` = 可命中），`Ray` 沿用旧的排除语义（`true` = 排除）。

---

## 三、可选：射线（Ray）

> **先说明**：如果只是想让画出来的符号/形状上的点命中生物（法阵、五角星、光环），
> 第二节的形状命中已经完全够用，**不需要本章**。
> `Ray` 只用于「沿方向扫过去」的场景：光束、射线检测、拖尾。

`Ray` 沿方向逐段推进，以 `step` 为间隔采样，每个采样点做方块与实体判定，
同时保留原有的 `maxLength / range / stopType` API。

### 行为

| 调用 | 行为 |
|---|---|
| `show()` | 瞬时画出整条射线（撞击点截断） |
| `play()` | 逐点播放，每 tick 点亮一个采样点 |
| `launch()` | 逐 tick 推进 `speed` |
| `trace()` | 纯计算，不发射粒子、不触发回调，只返回结果 |

### 参数

| 方法 | 默认 | 说明 |
|---|---|---|
| `setMaxLength(double)` | 20 | 最大射程 |
| `setStep(double)` | 0.2 | 采样间距，决定「经过坐标」的密度与判定精度 |
| `setRange(double)` | 0.5 | 实体判定半径 |
| `setSpeed(double)` | 0.5 | `launch()` 每 tick 前进的距离 |
| `setStopType(RayStopType)` | MAX_LENGTH | `MAX_LENGTH` 不检测实体；`HIT_ENTITY` 命中即停 |
| `setPierceEntities(boolean)` | — | 检测实体但不停止（穿透并记录） |
| `setPierceBlocks(boolean)` | false | 是否穿透方块 |
| `setEntityFilter(Predicate<Entity>)` | 无 | 注意语义是「排除」 |
| `setBlockFilter(Predicate<Block>)` | 无 | `true` = 该方块阻挡；默认用 `isSolid()` |
| `setPeriod(long)` | 1 | `play()` / `launch()` 的 tick 间隔 |

### 回调与触发时机

| 回调 | `launch()` | `play()` | `show()` | `trace()` |
|---|---|---|---|---|
| `onPoint(Consumer<Location>)` | 每 tick 推进到的点 | 渲染那一帧 | 同 tick 全部 | 不触发 |
| `setHitEntityConsumer(Consumer<Entity>)` | 命中那一刻 | 播放到那个点 | 同 tick 全部 | 不触发 |
| `onHitBlock(Consumer<BlockHitResult>)` | 命中那一刻 | 播放到那个点 | 同 tick 全部 | 不触发 |
| `onComplete(Consumer<TraceResult>)` | 结束触发一次 | 播完触发一次 | 不触发 | 不触发 |

`play()` 与 `playNextPoint()` 都是「渲染到哪个点，才触发哪个点的回调」，不会提前结算。

### 结果

```java
TraceResult result = ray.trace();
result.points();        // 沿途每个采样坐标
result.hitEntities();   // 命中的实体（穿透时多个，已按 UUID 去重）
result.hitBlocks();     // 命中的方块（已按方块坐标去重）
result.endLocation();   // 终止位置
result.stopReason();    // MAX_DISTANCE / ENTITY / BLOCK
```

运行中也可以随时查询：`trail()`、`hitEntities()`、`hitBlocks()`、`traveled()`、`stopReason()`。

### 示例

**射线技能**

```java
new Ray(shooter.getEyeLocation(), shooter.getLocation().getDirection(), 32, 0.15)
    .setSpeed(0.8)
    .setRange(0.35)
    .setStopType(Ray.RayStopType.HIT_ENTITY)
    .onPoint(loc -> world.spawnParticle(Particle.END_ROD, loc, 1, 0, 0, 0, 0))
    .setHitEntityConsumer(entity -> entity.damage(6))
    .onHitBlock(hit -> world.playSound(hit.location(), Sound.BLOCK_STONE_BREAK, 1, 1))
    .launch();
```

**穿透（一穿多）**

```java
new Ray(eye, direction, 40, 0.2)
    .setPierceEntities(true)
    .setPierceBlocks(true)
    .onComplete(result -> result.hitEntities().forEach(e -> e.damage(3)))
    .launch();
```

穿透模式下 `setHitEntityConsumer` 会每命中一个就回调一次；若希望一次发射只结算一次总伤害，把结算放进 `onComplete`。

**沿路径描线**

```java
new Ray(origin, direction, 12, 0.2)
    .setPeriod(1)
    .play();
```

**只预判，不发射**

```java
TraceResult trace = new Ray(eye, dir, 32, 0.2)
    .setPierceEntities(true)
    .trace();

if (!trace.hitEntities().isEmpty()) {
    // 这条射线会打到人
}
```

**自定义调度**

`tick()` 是 `protected`，每次调用推进「一 tick」的进度：

```java
protected boolean tick()   // 返回 false 表示已因碰撞终止
```

适合接入自己的调度器或做固定步长的服务端模拟。

### 停止方式对照

| 调用 | 是否检测实体 | 命中后 |
|---|---|---|
| `setStopType(MAX_LENGTH)` | 否 | — |
| `setStopType(HIT_ENTITY)` | 是 | 终止 |
| `setPierceEntities(true)` | 是 | 继续并记录 |
| `setPierceEntities(false)` | 是 | 终止 |

> `setEntityFilter` 的语义是「排除」：`test` 返回 `true` 的实体会被排除，内部判定时自动取反。

---

## 四、EffectGroup

把多个特效当成一组统一操作。

```java
new EffectGroup(
    new Circle(origin, 2),
    new Sphere(origin, 40, 1)
)
.setParticle(Particle.FLAME)
.setPeriod(2)
.scale(1.5)
.rotateAroundYAxis(45)
.alwaysShow();
```

命中相关也支持批量转发：`setHitRange`、`onHit`、`setHitStopOnHit`、`resetHitState`。

> 注意：`EffectGroup` 目前**没有**批量关闭方法。需要停止时，遍历 `effectList()` 逐个调用 `turnOffTask()`。
> 另外，批量配置只作用于调用时已在组内的成员，之后 `addEffect` 加入的需要单独配置。

---

## 五、线程与性能

- 命中检测与弹道碰撞都会调用 `World#getNearbyEntities` 和方块查询，**都是同步 API**，
  不要在 `alwaysShowAsync` / `alwaysPlayAsync` 下使用。
- 弹道的开销约为「采样点数 × 一次实体查询」。`step` 越小越精确也越贵；
  静态形状的 `setRange` 同理，半径越小返回的候选实体越少。
- 静态形状的 `setHitCooldownMillis(50)` 与 `setHitOncePerEntity(true)` 能显著减少重复触发。
- `Ray` 自带碰撞判定，不要再对它配置基类命中（`onHit` / `setHitRange`），否则会多一层被动查询。

---

## 七、常见问题

**Q：为什么生物走到五角星线条上会被命中？**
A：线条是由一颗粒子组成的，命中检测让每一颗粒子都以自己为中心查一次附近实体，
所以生物站到哪一段上，那一段的粒子就会识别到它。任何形状都是这个机制，不需要额外配置。

**Q：只有弹道类才能命中实体吗？**
A：不是。命中配置在基类上，任意形状的每个粒子点都能命中实体，并支持中断、过滤、命中列表。
`Ray` 是可选工具，只用于「沿方向扫过去」的场景（光束、射线检测）。

**Q：为什么 `play()` 的命中回调不是一开始就全部触发？**
A：`play()` 先求解轨迹、再逐帧渲染，回调绑定在渲染那一帧上，因此命中只在粒子飞到目标位置时才触发。
需要「瞬时结算」请用 `show()`，需要「运行时结算」用 `launch()`。

**Q：`period` 默认是多少？**
A：`Ray` 与基类都给了正数默认值（`Ray` 为 1，形状为 20）。直接提交 0 会被调度器拒绝，
所以自定义形状若要缩短判定间隔，用 `setPeriod(...)` 覆盖即可。

**Q：`play()` 和 `launch()` 怎么选？**
A：`play()` 每 tick 点亮一个采样点，适合描线、逐个显现；`launch()` 每 tick 前进 `speed` 并带拖尾，适合飞行道具。

**Q：为什么弹道终点和 `maxDistance` 不完全一致？**
A：采样点固定为 `0, step, 2*step...`，终点是落在射程内的最后一个采样点。需要精确终点时把 `step` 调小。

**Q：`trace()` 为什么没有触发回调？**
A：`trace()` 是纯计算接口，只返回结果，不产生副作用。需要回调请用 `show()` / `play()` / `launch()`。

---

## 测试

```bash
./gradlew :module:bukkit:particle:test
```

覆盖内容包括：几何点位、矩阵与增量不污染输入、形状逐点命中（含五角星线条、生物走入线条）、
命中列表、中断、冷却与去重、射线的采样、穿透、过滤、回调时序、状态重置、
边界值（零射程、零半径、非单位方向）以及 Ray 的兼容映射，共 67 个用例。

> 本机若 `JAVA_HOME` 指向不兼容的 JDK（例如 Gradle 8.8 + JDK 25），需切换到 JDK 17 再执行。
