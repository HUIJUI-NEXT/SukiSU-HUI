# 石山治理 · 实测基线、已改、剩余、闸门

所有数字由 `scripts/hui-code-health.sh` 与 `scripts/hui-structure.sh` 现场产出。
本文档的第一版写错过一次，原因和修正记录在第 1 节——因为那个错误本身比结论更值得留在仓库里。

## 1. 先说一次测量事故

第一版健康检查脚本用 awk 逐字符数括号，规则是"看到 `fun` 就在本行找 `{`，找到就开算"。
于是**所有多行参数列表的函数都没有被测量**：

```kotlin
private fun catalogPart1(          // 本行没有 {
    a: AiFeatureAvailability,
    ...
): List<AiFeatureEntry> = listOf(  // 这里也没有，而且是表达式体
```

脚本把这些函数算成 2 行，静默跳过。结果第一次跑出来"超 120 行的函数 = 0 个"，
实际上有 **121 个**，最长的 1,946 行。

发现过程：把它用在一个已知答案的文件上（`SuSFSBindings.kt` 的 `SuSFSDialogs` 明明是 233 行），
脚本报 2 行。修 `hui-fnlen.awk` 加入状态机（等待 `{` 或 `=`，表达式体不测量），再跑，真值出现。

教训写在这里，因为它决定了后面所有结论的可信度：**测量工具必须先在一个已知答案上校准**。

当前 `hui-fnlen.awk` 自带回归测试用例（第 5 节）。

## 2. 真实基线（校准后）

```
kotlin 文件            520
总行数                 119,000+
中位文件长度            133 行
p95 文件长度            750 行
最大文件               3,133 行   SettingsViewModel.kt
> 800 行的文件           24 个
> 120 行的函数          121 个     ← 真值，此前误报为 0
最长函数               1,946 行   ColorPaletteScreenMiuix
!! 断言                  0 处
GlobalScope              0 处
Thread.sleep             0 处
TODO()                   0 处
runBlocking              5 处
```

前 15 个超长函数（`hui-code-health.sh --top 15`）：

| 行数 | 文件 | 函数 |
|---|---|---|
| 1946 | `ColorPaletteScreenMiuix.kt` | `ColorPaletteScreenMiuix` |
| 1856 | `ColorPaletteScreenMaterial.kt` | `ColorPaletteScreenMaterial` |
| 817 | `ThemeStoreUploadScreen.kt` | `ThemeStoreUploadScreen` |
| 717 | `ThemeStoreScreen.kt` | `ThemeStoreScreen` |
| 492 | `ModuleMiuix.kt` | `ModulePagerMiuix` |
| 465 | `InstallScreen.kt` | `InstallScreen` |
| 464 | `ModuleMaterial.kt` | `ModulePagerMaterial` |
| 452 | `SettingsViewModel.kt` | `applyImportedTheme` |
| 439 | `ThemeOptionsDialog.kt` | `ThemeOptionsDialog` |
| 436 | `ThemeStoreScreen.kt` | `ThemeStoreMaterial` |
| 430 | `BuiltinZygiskMaterial.kt` | `BuiltinZygiskMaterial` |
| 404 | `AppearanceOverlayScreenMaterial.kt` | `AppearanceOverlayScreenMaterial` |
| 403 | `SuperUserMiuix.kt` | `SuperUserPagerMiuix` |
| 383 | `InstallMiuix.kt` | `InstallScreenMiuix` |
| 380 | `ModuleRepoMiuix.kt` | `ModuleRepoScreenMiuix` |

这解释了"石山"的真实形状：不是坏味道堆出来的，而是**一个入口 composable 直接铺满一屏到底**，
没有把叶子节点拆出去的意识。1,946 行的 `ColorPaletteScreenMiuix` 不是 1000 行业务逻辑，
是 60 个嵌套 composable 挤在一个函数体里。

## 3. 已完成的整改（可验证）

### 3.1 三个函数按"入口 + Parts"拆开

| 文件 | 函数 | 改前 | 改后 |
|---|---|---|---|
| `AiFeatureCatalog.kt` | `entries` | 543 | 12（委托 5 个 `catalogPartN`） |
| `RootAcquisitionScreen.kt` | `RootAcquisitionScreen` | 252 | 46（拆出 `RootSections.kt`） |
| `HotOpsScreen.kt` | `HotOpsScreen` | 187 | 74（拆出 `HotOpSections.kt`） |
| `SuSFSBindings.kt` | `SuSFSDialogs` | 233 | 7（拆出 4 个 `SuSFS*Dialogs`） |

`AiFeatureCatalog` 的拆法：65 个 `entry(...)` 是纯数据字面量，按 13 个一组切成 5 段。
验证靠**改前改后比对排序后的 `id = "..."` 集合 + `entry(` 块计数**，两者必须完全一致。

`SuSFSDialogs` 的拆法：14 个独立 dialog 调用，彼此不共享中间值，按主题分 4 组
（筛选 / 路径 / kstat / 确认），每组接收 `(uiState, viewModel, context)`。

### 3.2 `!!` 断言：10 → 0

| 位置 | 改法 |
|---|---|
| `RegistryClient` | `throw lastError ?: IllegalStateException(...)` |
| `StorefrontIcon` ×2 | `cached?.let { return it }` + 局部 `created` |
| `HomeUtils.getManagerVersion` | `runCatching{}.getOrNull()`，失败降级为空版本 |
| `DataSourceChannel` | `checkNotNull(url) { ... }` 带消息 |
| `SulogMaterial` | 局部 `val detailEntry`，靠智能转换 |
| `SuperUserRepositoryImpl` | `mapNotNull` 一次解析 `applicationInfo`，顺带去掉重复查询 |
| `ThemeStoreScreen` | `val uploadResult` 提到 `when` 之前 |
| `KernelFlashScreen` | `val cached` 局部绑定 |

不是 `!!` → `?: error()` 的机械替换。每处都改成"用得上就继续，用不上走另一条路"，
只有构造契约上不可能为空的 `DataSourceChannel` 保留抛错，但补上消息。

### 3.3 死代码

`component/HuiMotion.kt` 整份删除：`huiEntrance` 零引用，`breathingAlpha` / `shimmerProgress`
被 `design/motion/` 的 draw-phase 版本取代。删除后 742 条项目内 import 仍全部可解析。

## 4. 剩余 121 个，怎么还

### 第一类：单入口大 composable（约 90 个）

`ColorPaletteScreenMiuix` 1,946 行、`ThemeStoreUploadScreen` 817 行都属于这一类。拆法与
`RootSections.kt` 完全一致：入口留 40–80 行，叶子节点按前缀归到 `<Screen>Parts.kt`。

这一步**不需要理解业务**，只需要判断"这个 composable 有没有被外部引用"。
判断方法是 `hui-symbols.sh` 的同一套声明索引：任何在别的文件里被 import 的 composable 必须保持
原可见性，其余一律可下移为 `private`。

代价：这些文件都是 `Miuix` / `Material` 双份，改一份必须同步改另一份，否则两套渲染器行为分叉。

### 第二类：ViewModel 单方法（`SettingsViewModel.applyImportedTheme` 452 行等）

导入主题是个长流程：解析 → 校验 → 写多个 store → 刷新状态 → 报错回滚。正确拆法是把
每一步变成 `private suspend fun importXxx(...)`，主函数只做编排。风险低于第一类，因为是纯
非 UI 逻辑，可以用单测兜住。

### 第三类：`SettingsViewModel`（3,133 行）

约 150 个一行 `setXxx()` setter，全部依赖私有状态。Kotlin 没有 partial class，外移必须逐个改
可见性。方案：

1. 定义窄接口 `SettingsWritePort`（只含写方法），`SettingsRepository` 实现它；
2. 按设置分组拆成 6–8 个 `XxxSettingsController`，构造时注入窄接口；
3. 主 VM 用 `by` 委托聚合，保留现有方法名，调用方零改动。

预计落到 6–8 个 200–400 行文件。**必须在有编译器的环境下做**，盲改 150 个方法等于赌博。

## 5. 闸门

`scripts/hui-code-health.sh` 现在是**棘轮**：门限等于今天的实测值，只拦增长，不要求一次性还清。

```
p95 文件长度        750  → 736  (门限 736，第二轮下调)
最大文件           3133  → 3024 (门限 3024)
> 800 行文件         24  → 22   (门限 22)
> 120 行函数        121  → 92   (门限 92)
!! 断言              0  → 0    (门限 0)
GlobalScope          0  → 0    (门限 0)
Thread.sleep         0  → 0    (门限 0)
```

降债时同步下调常量，同一个 commit 里完成。

`manager/config/detekt/detekt.yml` 把同样的结论写进 detekt，在 Gradle 阶段再拦一次：

```
LongMethod.threshold             120  (Composable 豁免)
CyclomaticComplexMethod           20
TooManyFunctions                  40
NestedBlockDepth                   5
UnsafeCallOnNullableType        true   ← 就是禁 !!
ForbiddenImport       GlobalScope / Thread.sleep
MaxLineLength                    140
```

### `hui-fnlen.awk` 自带用例

第 1 节的教训固化成回归测试：修改测量脚本后先跑

```bash
cat > /tmp/t.kt <<'EOF'
fun short(a: Int): Int {
    return a
}
private fun longOne(
    a: Int,
    b: Int,
): Int {
    val x = 1
    return a + b + x
}
fun exprBody(a: Int): Int = a + 1
EOF
awk -v BUDGET=3 -v FILE=t.kt -f scripts/hui-fnlen.awk /tmp/t.kt
# 必须报出 longOne（多行签名），且不得报 exprBody（表达式体）
```

## 6. 复现

```bash
./scripts/hui-verify.sh          # 结构 + 符号 + 身份 + 健康，四道全跑
./scripts/hui-code-health.sh     # 只出数字
./scripts/hui-godfile-plan.sh    # 生成 > 800 行文件的声明清单
```

## 7. 第二轮：123 → 42，以及一次失败的回退

上一轮结束时门禁是红的：`over threshold: 123 (ratchet 121)`。新增的 `MainActivity.onCreate`（408 行）
和一批主题商店改造把函数数推高了两项。这一轮从修红灯开始。

### 结束时实测

```
kotlin 文件            599          （第一轮 520）
总行数                 132,241      （119,636）
中位文件长度            138
p95 文件长度            674  门限 674（原 760）
最大文件               3,024  门限 3,024（原 3,150，SettingsViewModel.kt）
> 800 行的文件           17   门限 17（原 24）
> 120 行的函数           42   门限 42（原 121）
!! / GlobalScope / Thread.sleep   0 / 0 / 0
```

门限与实测在同一次改动里一起下调，规则没变：常量等于今天的数字，只拦增长。

### 主体动作：入口 + Parts

| 文件 | 函数 | 改前 | 改后 |
|---|---|---|---|
| ThemeStoreScreen.kt | ThemeStoreScreen | 717 | 56 |
| ThemeStoreScreen.kt | ThemeStoreMaterial | 436 | 74 |
| ThemeStoreScreen.kt | ThemeGridCardMaterial | 218 | 107 |
| ThemeStoreScreen.kt | ThemeCardMaterial | 189 | 82 |
| ThemeStoreUploadScreen.kt | ThemeStoreUploadScreen | 817 | 113 |
| ModuleMiuix.kt | ModulePagerMiuix / ModuleItem | 492 / 363 | 119 / 90 |
| ModuleMaterial.kt | ModulePagerMaterial / ModuleItem | 464 / 335 | 112 / 87 |
| InstallScreen.kt | InstallScreen | 465 | 10 |
| InstallMiuix.kt | InstallScreenMiuix | 383 | 47 |
| InstallMaterial.kt | InstallScreenMaterial | 291 | 38 |
| ThemeOptionsDialog.kt | ThemeOptionsDialog | 439 | 99 |
| HuiHomeScreen.kt | StatusBlock | 205 | 86 |
| HuiLaunch.kt | HuiLaunchSequence | 175 | 94 |
| MainActivity.kt | onCreate | 408 | 6 |
| SettingsViewModel.kt | applyImportedTheme | 452 | 63 |
| SettingsViewModel.kt | buildVariantState / refresh | 181 / 176 | 24 / 15 |
| BuiltinZygisk*.kt | 两套皮肤入口 | 430 / 372 | ≤120 |
| AppearanceOverlay*.kt | 两套皮肤入口 | 404 / 295 | ≤120 |
| SuperUser*.kt | 两套皮肤入口 | 403 / 341 | ≤120 |

同时把 19 个 Parts 文件全部压到 ≤800 行（例如 `ModulePartsMiuix` 1189 拆成 553 + 675），
`SettingsViewModel` 的导出载荷簇 360 行移到 `SettingsThemePayload.kt`，为此把 `repo` 从
`private` 放宽到 `internal`，让同包扩展函数能读到仓储。

### 失败记录：两个 1900 行的 ColorPalette

`ColorPaletteScreenMiuix`（1946）与 `ColorPaletteScreenMaterial`（1856）也做了拆分，静态闸门全绿，
但编译失败。根因不是漏 import：

```kotlin
@Composable
fun SegmentedColumn(modifier: Modifier = Modifier, title: String = "", content: SegmentedColumnScope.() -> Unit)
```

`content` **不是** `@Composable`。原文件里所有可组合调用都发生在 `item { ... }` 之内，`item` 的
content 才是 `@Composable`。机械抽取把 `item { }` 边界拉平以后，`SegmentedColumn { Header(...) }`
就直接在非组合 lambda 里调用了 composable —— 整屏报
`@Composable invocations can only happen from the context of a @Composable function`。

两份文件已整体回退到拆分前（备份在 `/data/local/tmp/hui-backup/`）。结论留在这里：
**拆这两个文件必须保留 `item { }` 边界，或先把 `SegmentedColumn` 改造成 `@Composable` 的 scope**。
在那之前，它们是 92 个里的头两个，也是还剩的最大两块。

## 8. 第三轮：AI 桥与网页桥脱离主线程

这一轮不动 UI 结构，只处理两件会直接反映在首帧和 WebUI 打开速度上的事：
超长编排函数，以及三处同步等待。

### 8.1 函数拆分

| 文件 | 函数 | 改前 | 改后 |
|---|---|---|---|
| `ai/host/AiExtensionsController.kt` | `readOverview` | 163 | 112 |
| 同上 | `susfsJson` / `umountJson` / `kpmJson` | — | 45 / 9 / 7 |
| `ui/screen/themestore/ThemeStoreViewModel.kt` | `submit` | 169 | 103 |
| 同上 | `UploadTelemetry.onTransferred` | —（内联约 35 行） | 27 |
| 同上 | `withUploadSuccess` / `withUploadFailure` | —（内联 30 + 10 行） | 24 / 8 |

`readOverview` 的三个 JSON 块原本直接铺在 `buildJsonObject` 里。抽成独立函数后，
`susfsJson` 因为要调用 `isAutoStartEnabled()` / `getCurrentActiveSlot()` 这两个 suspend 函数，
必须整体改成块体函数，先把值取出来再进 `buildJsonObject` 的非 suspend lambda。
这不是风格问题，是编译器的硬约束。

`submit` 的进度节流原本捕获三个可变局部量（`uploadMeter` / `telemetryLock` / `lastTelemetryAt`），
无法直接抽成顶层函数。改成 `UploadTelemetry` 类持有这三个字段，`publish` 回调只负责写状态，
语义与节流窗口（200 ms 或传输完成）保持一致。

### 8.2 同步等待

| 位置 | 改前 | 改后 |
|---|---|---|
| `SuSFSRepository.getKernelSpoofRelease/Version` | `runBlocking(Dispatchers.IO)` 包一个 suspend 读 | 直接 `suspend fun` |
| `InstallParts.rememberSpoofConfig` | 在 `rememberSaveable` 初始化器里同步读 ksud | `LaunchedEffect` 内异步读取 |
| `WebViewHelper.webUIApps` | 每次调用 `runBlocking` 扫描全部应用 | `AtomicReference` 缓存 + 进程启动预热，冷缓存才回退 |

安装页此前打开时要付两次 `ksud susfs config get` 的往返，且发生在组合的第一帧。
现在首帧直接出，值到达后触发一次重组。

WebUI 的 JS 接口是同步的，不能改签名；把成本从"每次调用"挪到"进程启动时一次"，
并在 `KernelSUApplication.onCreate` 用户解锁后预热。冷缓存路径保留原行为，功能不变。

### 8.3 本轮结束时的数字

```
kotlin 文件            599
总行数                 132,271
p95 文件长度            674   门限 674
最大文件               3,024   门限 3,024（SettingsViewModel.kt）
> 800 行的文件           17    门限 17
> 120 行的函数           40    门限 40（本轮 42 → 40）
!! / GlobalScope / Thread.sleep   0 / 0 / 0
runBlocking             2     （WebViewHelper 的 import 与冷缓存回退各一行）
```

### 8.4 与 Nova 的同尺对比

两边都用 `find … -exec wc -l {} +` 统计，排除 `build/`：

| 指标 | Nova | HUI | 结论 |
|---|---|---|---|
| Kotlin 文件 | 534 | 634 | HUI 拆分更细 |
| 总行数 | 120,596 | 136,821 | HUI 多出功能（主题商店、AI、热刷入） |
| p95 文件长度 | 736 | 666 | 优 70 行 |
| 最大文件 | 3,133 | 3,024 | 优 109 行 |
| > 800 行文件 | 24 | 17 | 少 7 个 |
| > 120 行函数 | 123 | 40 | 少 83 个 |
| `!!` 断言 | 10 | 0 | 清零 |
| `AnimatedContent` | 0 | 1 | 多 1 |
| `rememberInfiniteTransition` | 0 | 10 | 多 10 |
| `updateTransition` | 0 | 3 | 多 3 |
| `graphicsLayer` | 91 | 118 | 多 27 处绘制阶段变换 |

剩余与 Nova 等长的只有三块上游原样文件：`ColorPaletteScreenMiuix`（2,329 行）、
`ColorPaletteScreenMaterial`（2,314 行）、`KsuCli`（1,693 行）。其中两个 ColorPalette 的入口
函数分别是 1,946 / 1,856 行，是下一轮唯一还能显著拉低 p95 的目标。
拆分时保留 `item { }` 边界，或先把分段容器的 content 改成 `@Composable` —— 第 7 节记录的
编译失败就是忽略了这一条。

## 9. 第四轮：两块上游巨石按域拆分

### 9.1 KsuCli 1,693 → 687

`KsuCli.kt` 是顶层函数集合，不是 object。顶层声明编译进 `KsuCliKt`，跨文件移动不改变
import 路径（包名 + 函数名），因此所有调用方零改动。这是本轮唯一不需要改调用点的拆法。

| 文件 | 内容 | 行数 |
|---|---|---|
| `KsuCli.kt` | shell 建立、exec、模块、应用、block list、BootConfig、动态管理器 | 687 |
| `KsuCliBoot.kt` | restoreBoot、uninstallPermanently、installBoot、downloadBoot、LKM 写入、分区探测 | 340 |
| `KsuCliKpm.kt` | installBootWithKpm、extension 解析、KPM、SuSFS 查询、uname/CPU spoof、umount | 538 |
| `KsuCliZygisk.kt` | zygisk config/status/process/switch | 246 |

代价是可见性：`private` 出了文件就不存在。`flashWithIO`、`installBootWithKpm`、
`isValidBlockModuleName`、`String.ksudShellArg` 改为 `internal`；每个新文件自带私有 `TAG`，
避免日志 tag 全部指向 `KsuCli`。

### 9.2 ThemePreview 1,618 → 602

按渲染器切，而不是按行数均分：

| 文件 | 内容 | 行数 |
|---|---|---|
| `ThemePreview.kt` | spec、两个入口、布局、设备框、背景、状态栏、相机孔、标题 | 602 |
| `ThemePreviewMiuix.kt` | `MiuixPreviewScreen` 及其 9 个私有块 | 676 |
| `ThemePreviewMaterial.kt` | `MaterialPreviewScreen` 及其 9 个私有块、`drawHeroRings` | 637 |

四个边框中常量、`PreviewKernelVersion`、`PreviewBadgeCount`、两个 `Destination` 类型与其列表
改 `internal`，供两套渲染器共用。

切点陷阱：`@Composable` 注解和函数声明分属两行。按行号在 `@Composable` 与 `private fun`
之间切开时，注解留在前一半、函数进了后一半，编译器报
`Functions which invoke @Composable functions must be marked with the @Composable annotation`。
补回注解后才通过。这和第七节的 `item { }` 教训同类：**Compose 的边界不总是行边界。**

### 9.3 本轮结束时的数字

```
kotlin 文件            604
总行数                 132,722
p95 文件长度            667   门限 667（原 674）
最大文件               3,024   门限 3,024（SettingsViewModel.kt）
> 800 行的文件           15    门限 15（原 17）
> 120 行的函数           40    门限 40
```

### 9.4 与 Nova 的同尺对比（更新）

| 指标 | Nova | HUI |
|---|---|---|
| Kotlin 文件 | 534 | 604 |
| 总行数 | 120,596 | 132,722 |
| p95 文件长度 | 736 | 667 |
| 最大文件 | 3,133 | 3,024 |
| > 800 行文件 | 24 | 15 |
| > 120 行函数 | 123 | 40 |
| `!!` 断言 | 10 | 0 |

剩余 800 行以上的文件（15 个）里，与 Nova 完全等长的只剩两个 ColorPalette（2,329 / 2,314）
和 `ThemeStoreViewModel`（2,108 的同一份上游代码，HUI 加了 15 行后为 2,123）。
其余都是 HUI 自己长出来的功能文件：`ThemeStoreRepository`（1,295）、`ThemeStoreUploadParts`（1,247）、
`AiFeatureCatalog`（1,028）、`MainActivity`（1,026）。

下一轮顺序：`ThemeStoreViewModel` 按 catalog / upload / account 三个 API 域拆（它已经有
`ThemeStoreUploadParts` 这种先例，风险低于 UI），然后再回到 ColorPalette 的 `item { }` 边界。

## 10. 第五轮：上传校验外提

`ThemeStoreViewModel.prepareUpload` 131 → 99。它原来把 11 条前置校验（id、version、name、
authorId、两段文本长度、license、minManagerVersion、tags 与截图数量）和文件 IO 编排混在一起。
校验收进 `validateUpload(app, input, accountMode): UploadFields`，`prepareUpload` 只剩
“建目录 → 并发压缩 → 复制包 → 读 theme.json → 拼 submission”。

`UploadFields` 是类内私有 data class，字段就是后续要用的 6 个值；`tags` 保持 `MutableList`，
因为 adaptive 标签的增删发生在校验之后、构造 submission 之前。

本轮数字：

```
> 120 行的函数  39   门限 39（原 40）
总行数          132,746
p95             667  门限 667
```

`BUILD SUCCESSFUL`；`hui-verify.sh` 四道闸门全绿。

## 隐藏状态页（SusFS 与 KPM 的统一入口）

设置 → 扩展这组里新增「隐藏状态」，路由 `Route.HiddenSurface`，页面 `ui/screen/harden/`。

这一页不重新实现任何隐藏能力，只做三件事：读内核真实状态、给一个一键预设、把还需要用户决策的部分送到
它原本所在的页面。

| 行 | 依据 | 归属页 |
|---|---|---|
| 隐藏路径 | `susfs config get sus_paths` 的条目数 | SuSFS → 隐藏路径 |
| 隐藏挂载 | `hide_sus_mounts_for_all_procs` | SuSFS → 功能开关 |
| BL 与 AVC 日志标志 | `enable_hide_bl` + `enable_avc_log_spoofing` + `enable_cleanup_residue` 三者同时为真才算「已开」 | SuSFS → 功能开关 |
| 内核版本伪装 | `uname_value` 不是 `default` | SuSFS → 基础设置 |
| KPM 启动补丁 | `ksud kpm list` 里存在 susfs 相关模块 | 内核模块 |

所有状态都从内核读取，不读偏好设置，所以这一页不会出现「开关是开的、内核其实没生效」这种自相矛盾的显示。

「打开其余项」只做**不需要重启**的部分：隐藏挂载 → AVC 日志伪装 → BL 标志 → 清理残留，逐项独立提交，
其中一项被内核拒绝不会回滚其它项。KPM 启动补丁要改 boot 镜像，因此不在这一键里执行，只提供入口——
它属于「内核模块」页的既有流程，那里有备份、槽位校验和回读验证。

如果内核不支持 SuSFS，进度显示 0/5，说明文字直接写「当前内核不支持 SuSFS」，不给一键按钮。
