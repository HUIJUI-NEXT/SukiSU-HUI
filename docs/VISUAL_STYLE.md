# 视觉风格

三种界面皮肤：`CLASSIC`（经典）、`AURORA`（极光）、`PAPER`（纸感）。

皮肤只调四个东西：**圆角、高度、表面透明度、描边与字重**。它不携带任何自有颜色，
所有颜色仍然来自 `MaterialTheme.colorScheme` 与 `design/tokens`。这条约束是这套机制能被
信任的全部原因：换皮肤不可能把某个角色的对比度改坏，因为皮肤根本没碰颜色。

## 1. 令牌表

`HuiVisualStyle.tokens()` 是唯一的表格。

| 皮肤 | `key` | cornerScale | elevationScale | surfaceAlpha | borderAlpha | titleWeightDelta | backgroundTintAlpha |
|---|---|---|---|---|---|---|---|
| CLASSIC | `classic` | 1 | 1 | 1 | 0 | 0 | 0 |
| AURORA | `aurora` | 1.85 | 1.6 | 0.84 | 0.42 | +1 | 0.08 |
| PAPER | `paper` | 0.45 | 0 | 1 | 0.20 | -1 | 0 |

含义：

- `cornerScale` 乘在圆角半径上（`HuiRadius.*`）。1 = 原值。
- `elevationScale` 乘在 tonal elevation 上。0 = 完全压平。
- `surfaceAlpha` 乘在不透明表面色的 alpha 上。1 = 原值，0.84 = 半透明。
- `borderAlpha` 是描边透明度。**0 表示没有描边**，这是 CLASSIC 逐像素不变的关键。
- `titleWeightDelta` 以 100 为步长移动标题字重，范围夹在 100–900。
- `backgroundTintAlpha` 是页面底色薄涂的透明度。0 = 不涂。

三套皮肤的表达意图：

- **CLASSIC** —— 身份皮肤。全部中性值，所有 helper 返回输入本身。
- **AURORA** —— 更大圆角、更高高度、半透明表面、用 `primary` 画的细亮描边、标题加重一档。
- **PAPER** —— 更紧的圆角、零高度、不透明表面、用 `outlineVariant` 画的细中性描边、
  标题减重一档。它靠"平"而不是靠颜色跟 AURORA 区分。

## 2. 提供点：风格从哪来

| 位置 | 作用 |
|---|---|
| `core/designsystem/.../design/style/HuiVisualStyle.kt` | 枚举、令牌表、`LocalHuiVisualStyle`、纯函数 helper、`HuiStyleSurface` / `Modifier.huiStyleSurface()` |
| `core/designsystem/.../design/theme/HuiTheme.kt` | `HuiTheme(visualStyle = ...)` 默认 `CLASSIC`；在主题根 provide `LocalHuiVisualStyle`，并用令牌缩放 `HuiShapes` 与标题字重 |
| `app/.../ui/theme/Theme.kt` | `AppSettings.visualStyle`；`ThemeController.getAppSettings()` 从持久化设置解析；`KernelSUTheme` 在**一个** provider 里把值发给 Miuix 与 Material 两个外壳 |

只在一个地方 provide，两个外壳都在它下面。任何界面因此不可能对"当前是哪套皮肤"有不同答案。

## 3. 消费点：谁读它

| 位置 | 读法 |
|---|---|
| `HuiCard`（设计系统组件） | `LocalHuiVisualStyle.current.tokens()`，用 `cornerSize` / `surfaceColor` / `borderStroke` / `titleWeight` 换算 |
| 任意界面容器 | `Modifier.huiStyleSurface(...)`，或直接 `HuiStyleSurface(...) { }`；两者都会把 `surfaceColor` 与 `backgroundTint` 一起铺上 |
| Material 外壳 | `MaterialKernelSUTheme` / `MaterialExpressivePalette` 用 `huiShapes(cornerScale)` 与 `huiTypography(titleWeightDelta)` 缩放形状表与标题字重 |
| 业务代码 | `huiStyleTokens()` 取当前令牌；**不要**在业务代码里写 `when (style)` 分支 |

不变量：`HuiStyleTokens.isNeutral` 为真时 helper 必须原样返回输入。
`Modifier.huiStyleSurface()` 在 CLASSIC 下直接 `return this`，连一层 draw modifier 都不加。

## 4. 持久化与设置入口

- 存储键：`visual_style`，位于 `settings` SharedPreferences（与 `ui_mode` 同一份）。
- 读写：`SettingsRepository.visualStyle` / `SettingsRepositoryImpl.visualStyle`。
  写入时用 `HuiVisualStyle.fromKey(value).key` 归一化，脏值落回 `classic`。
- 默认：`classic`。升级安装不会改写任何已有偏好。
- 设置项：设置页「界面风格」下拉（`VisualStyleSettingMiuix` / `VisualStyleSettingMaterial`），
  行动作 `SettingsScreenActions.onSetVisualStyle` → `SettingsViewModel.setVisualStyle(key)`。
- 即时生效：`MainActivityViewModel` 监听 `visual_style`，命中后重建 `appSettings`，
  `KernelSUTheme` 重发 `LocalHuiVisualStyle`，当前帧就是新皮肤，无需重启。

字符串键（`values` 与 `values-zh-rCN` 同键）：

| key | en | zh-rCN |
|---|---|---|
| `settings_visual_style` | Interface style | 界面风格 |
| `settings_visual_style_summary` | Classic, Aurora or Paper: card corners, translucency and title weight. | 经典、极光或纸感：决定卡片圆角、透明质感与标题字重 |
| `visual_style_classic` | Classic | 经典 |
| `visual_style_aurora` | Aurora | 极光 |
| `visual_style_paper` | Paper | 纸感 |

注意与 `settings_ui_mode`（Miuix / Material 外壳切换）区分：那个换的是外壳，
这个换的是外壳内部的表面语言。

## 5. 规则

1. **CLASSIC 是身份与默认值。** 它必须与引入皮肤之前的渲染逐像素一致：
   任何"为了新皮肤好看"而改的默认值，都必须写成令牌行里的非中性值，而不是改 CLASSIC。
2. 皮肤不新增颜色。描边从 `primary` / `outlineVariant` 两个既有角色里取，
   AURORA 取前者、PAPER 取后者，见 `HuiVisualStyle.borderStroke`。
3. 组件签名只加不带破坏的默认参数：新增 `visualStyle` 形参必须带 `CLASSIC` 默认值，
   新增 helper 必须提供恒等行为。
4. 导航、动效时长、间距不属于皮肤。皮肤只在 `style/` 里表达形状与表面。

新增第四种皮肤的最小改动面：

1. `HuiVisualStyle` 加一个 `key`；
2. `tokens()` 加一行；
3. `borderStroke` 决定描边取哪个角色；
4. `values` 与 `values-zh-rCN` 各加一个标签键。

组件不需要改。

## 6. 验证

```sh
cd manager
sh ../scripts/hui-structure.sh .
sh ../scripts/hui-symbols.sh .
sh ../scripts/hui-preflight.sh .
awk -v BUDGET=120 -f ../scripts/hui-fnlen.awk \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/style/HuiVisualStyle.kt
```

## 7. 卡片打磨

这一轮只动卡片语言，不改配色。

### 7.1 两套卡片都跟着皮肤走

| 组件 | 改动 |
|---|---|
| `HuiCard`（Material 设计系统） | 圆角 `tokens.cornerSize(HuiRadius.card)`；图标徽章加 1px `iconTint` 22% 内描边；标题与副标题间距 2dp → `HuiSpacing.xs`（4dp） |
| `HuiStatTile` | 圆角从固定 `HuiRadius.card` 改为 `tokens.cornerSize(...)` |
| `AppCard`（Miuix 外壳） | 之前只换颜色，不读皮肤。现在 `cornerRadius` 经 `tokens.cornerSize(...)` 缩放；AURORA 用 `primary` 描边、PAPER 用 `onSurface` 10% 描边，CLASSIC 返回 `null` 不画 |

`borderStroke()` 在 CLASSIC 下恒为 `null`，所以默认皮肤仍然是逐像素旧渲染。Miuix 卡片第一次和 Material 卡片共享同一套形状令牌。

### 7.2 间距 token 化

把页面里的字面量间距按“值相等”替换成令牌，视觉不变，只统一语义：

| 字面量 | 替换为 | 处数 |
|---|---|---|
| `spacedBy(24.dp)` 等圆角 → `HuiRadius.*` | 32 个文件 | 80 处 |
| `spacedBy(12.dp)` | `HuiSpacing.cardGap` | 68 个文件 |
| `spacedBy(8.dp)` / `spacedBy(4.dp)` | `HuiSpacing.s` / `HuiSpacing.xs` | 70 个文件 |
| `spacedBy(16.dp)` / `spacedBy(2.dp)` | `HuiSpacing.l` / `HuiSpacing.xxs` | 42 个文件 |

结果：

```
HuiSpacing 引用   385
HuiRadius 引用     65（原 8）
字面量 spacedBy     75（原 243，剩 6/10/3/20 四档）
硬编码圆角          30（剩 6/14/18/25/26/32/34，无对应令牌）
p95                669（门限 669）
```

剩下的 6dp / 10dp 是行内紧凑间距（图标与文字、徽章内部），不属于卡片节奏；14dp / 18dp 是对话框的独立尺寸。这些不强行收敛，避免把紧凑列表撑松。

### 7.3 视觉参考

生成的两张参考稿只作方向对照，不进入资源目录：

1. 三皮肤卡片并排（CLASSIC / AURORA / PAPER），对应 `HuiVisualStyle.tokens()` 的圆角、透明度、描边三列；
2. 首页竖版构图，对应 `HuiCard` + `HuiStatRow` + 浮动底栏的层级。
