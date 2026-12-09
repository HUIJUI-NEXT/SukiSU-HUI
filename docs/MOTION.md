# 动效系统

## 1. 三条硬规则

1. **不超过 480 ms**。`HuiMotion.Emphasized` 是上限，任何超过它的动效需要评审。
2. **`Off` 档零成本**。`HuiMotionLevel.Off` 时组件直接渲染目标状态，不创建
   `AnimatedVisibility` / `AnimatedContent` / `InfiniteTransition`，不挂 lambda，不多一次组合。
3. **尽量走 draw phase**。`graphicsLayer` 的属性由渲染器直接读取，不触发重组与重新布局；
   动 `Modifier.offset` / `Modifier.size` 会让每一帧都重新测量。

第 3 条是低功耗目标的落点：一套 60 fps 的入场动画，走布局是 60 次 measure/layout，
走 `graphicsLayer` 是 0 次。这就是"动画丰富"和"功耗压到极低"能同时成立的原因。

## 2. 三档动效

| 档位 | 触发条件 | 表现 |
|---|---|---|
| `Full` | 默认 | 位移 + 缩放 + 淡入，直接子项 40 ms 步进 |
| `Reduced` | 系统动画缩放 < 1.0，或用户选择 | **只保留淡入**，去掉所有位移与缩放（位移是引起晕动的主因，淡入不是） |
| `Off` | 系统动画缩放 = 0，或用户选择 | 无动画，无额外组合 |

系统设置优先：`HuiRoot` 读 `Settings.Global.ANIMATOR_DURATION_SCALE`，与用户偏好取更严格的一侧。
用户在系统里关掉动画，应用不能自作主张继续动。

## 3. 时长与曲线（`tokens/Tokens.kt`）

```
Fast        120 ms    按下反馈、淡出
Standard    220 ms    淡入、值切换
Container   320 ms    入场、容器变换
Emphasized  480 ms    上限

EmphasizedDecelerate  (0.05, 0.70, 0.10, 1.00)   进入：起步快，收尾软
EmphasizedAccelerate  (0.30, 0.00, 0.80, 0.15)   退出：快速让位

spring(damping 0.80, stiffness 380)    一般弹簧
spring(damping 0.85, stiffness 300)    空间位移
```

## 4. 原语清单

### `motion/HuiDrawMotion.kt`

| 原语 | 用途 | 实现 |
|---|---|---|
| `Modifier.huiPressFeedback(interaction)` | 按钮/卡片按下反馈 | `graphicsLayer.scale`，弹簧 0.972 |
| `Modifier.huiStaggeredEntrance(index)` | 网格与短列表逐项入场 | `graphicsLayer` alpha+scale+translationY，按索引 40 ms 步进，索引上限 10 |
| `Modifier.huiLift(lift)` | 拖拽/长按抬起 | `shadowElevation` + scale 1.02 |
| `Modifier.huiShimmerSweep(base, highlight)` | 骨架屏扫光 | `drawWithCache` 内平移渐变，**不逐帧重组** |
| `huiShimmerPhase()` | 需要自己画时取相位 | 无限过渡，`Off` 返回 0.5 |
| `huiCountUp(target)` | 数字滚动 | `Animatable`，按整数分桶，避免每帧重排 |

`huiShimmerSweep` 的取舍值得说明：常见写法是把 alpha 一个 0..1 值喂给背景色，
那会**每帧重组**整个骨架块。这里把相位读进 `drawWithCache`，只在相位变化时重建 brush，
绘制阶段平移即可。

### `motion/HuiTransitions.kt`

| 原语 | 用途 |
|---|---|
| `HuiAnimatedContent(targetState, axis)` | 内容切换，`Off` 时直接渲染目标 |
| `huiContainerEnter()` | 卡片展开成整页（scale 0.94→1.0 + fade） |
| `huiListEnter()` | 整列表出现（单向 1/16 位移 + fade） |
| `huiValueSwap()` | 数值/徽标原地更新（scale 0.92→1.06 交叠） |

**为什么不做逐项 stagger 长列表**：200 行列表逐项延迟入场 = 200 个挂起的协程，
观感是"卡"不是"精致"。逐项 stagger 只用于 10 项以内的网格，这一点写在
`huiStaggeredEntrance` 的 `maxStaggered` 参数默认值里。

**为什么没有真正的共享元素**：`huiContainerEnter` 用 scale+fade 近似。真共享元素要求
前后两个节点在同一次组合里，而这里每次都是导航到独立页面。要真做，得把 Navigation
换成支持共享元素的方案，代价远超收益。

### `motion/HuiCoordinated.kt`

`Modifier.huiCoordinated(active)` 用 **一个** `updateTransition` 同时驱动 scale / alpha /
lift。三个独立的 `animateFloatAsState` 会各分配一条协程和一个快照观察者，还可能在不同时刻
结束，看起来"糊"。一个 transition 一个时钟，更省也更整齐。

当前用在热刷入页的重启档位卡：调用进行中整张卡轻微缩小、变淡、抬起。

### `component/HuiPulse.kt`

`huiPulseAlpha(active)` 给状态点做呼吸。`!active` 或非 `Full` 档直接返回 1f——
不活跃的点一个动画对象都不分配。

## 5. 覆盖率现状（实测）

```
AnimatedVisibility        94 处
animate*AsState           70 处
graphicsLayer             99 处
rememberInfiniteTransition 4 处
AnimatedContent            1 处   ← HUI 新增
updateTransition           3 处   ← HUI 新增
```

上游 118k 行里 `AnimatedContent` 与 `updateTransition` 都是 0：有淡入淡出，但没有
"内容替换"和"多属性协调"。这两个缺口由 `motion/` 补齐，新页面直接消费，老页面按需迁移。

## 6. 使用约定

```kotlin
// 入场：网格子项
HuiMetricCard(modifier = Modifier.huiStaggeredEntrance(index))

// 按下：按钮
val interaction = remember { MutableInteractionSource() }
Button(
    interactionSource = interaction,
    modifier = Modifier.huiPressFeedback(interaction),
    onClick = ...,
)

// 内容切换
HuiAnimatedContent(targetState = tab, axis = SwapAxis.Horizontal) { current ->
    when (current) { ... }
}

// 忙碌态：一个 transition 三个属性
HuiGroupCard(modifier = Modifier.huiCoordinated(active = busy)) { ... }
```

不要写：

- `Modifier.animateContentSize()` 套长列表 —— 每一帧都重新测量；
- 自己写 `infiniteRepeatable` 做装饰动画 —— 必须走 `huiShimmerPhase` / `huiPulseAlpha`，
  否则不响应 `Off` 档；
- 用 `AnimatedVisibility(visible = true)` 包静态内容 —— 白拿一次组合。

## 7. 大密度粒子层（1200）

`motion/HuiParticles.kt`：

```kotlin
HuiParticleStorm(
    color = MaterialTheme.colorScheme.primary,
    particleCount = 1200,
    knotCount = 48,
)
```

三层画在同一个 Canvas 上：

| 层 | 规模 | 行为 |
|---|---|---|
| 光源 | 1 | 缓存径向渐变，3.6 s 亮度变化，给粒子一个亮度中心 |
| 星尘 | 1,200 | 轻微纵向漂浮、横摆和闪烁，完整周期首尾衔接 |
| 节点 | 48 | 轨道半径 2–8%，彼此距离 < 106 dp 画线，越近越亮（0.11 × 强度） |

性能取舍写进代码注释：

- 粒子对象只在组合期分配一次（`remember(count)`），帧内没有 `new`；
- 节点坐标写进复用 `FloatArray`，不逐帧构造 `Offset` 列表；
- O(n²) 只跑在 48 个节点上（1,128 次距离），不跑在 1,200 颗尘上；
- 绘制拆成 缓存的光源与 `drawStormDust` / `drawStormKnots` 两个 DrawScope 函数，
  主函数留在拆分阈值以内。

档位：

| 档位 | 尘 | 节点 | 光源 |
|---|---|---|---|
| `Full` | 1,200 | 48 | 有 |
| `Reduced` | 240 | 0 | 有 |
| `Off` | 不组合，不创建 transition | — | — |

接入点：首页 `StatusBackdrop(active = false)`。原来那里是 14 颗粒子，现在是 1,200；
`active = true` 时仍然回到白色线性渐变，不叠加粒子。

## 8. 卡片扫光

`huiShineSweep` 只在 `Full` 档生效，480 ms 横向高光，复用渐变并绘制于卡片内容上方。现在 `HuiCard` 的头部点击和展开会推进
`trigger`，扫光一次；`trigger = null` 表示“还没发生过”，首次组合不播放。

这一条是必须的：卡片是列表项，如果首次组合就播，一屏二十张会同时闪一次，看起来像加载错误而不是质感。

## 9. 动效覆盖（本轮实测）

```
AnimatedVisibility          91
AnimatedContent              1
animate*AsState             72
graphicsLayer              118
rememberInfiniteTransition  12   （新增 storm 1）
updateTransition             3
```

`graphicsLayer` 数量高于动画调用数，是刻意结果：位移、缩放、透明度都落在绘制阶段，
不做 measure/layout。粒子层同样是单次绘制，不是 1,200 个 composable。
