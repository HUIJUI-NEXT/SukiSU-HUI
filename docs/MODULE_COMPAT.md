# 模块依赖与冲突预检

热刷入在**第一次写设备之前**先读 `module.prop`，把“装了会打架”的情况拦下来。这是 Nova 没有的一层：它的模块安装是直接交给 `ksud module install`，冲突只能等装完再手动回滚。

## 读取什么

`hotops/ModuleCompatibility.kt`：

| 字段 | 来源键 | 说明 |
|---|---|---|
| id / name / version / versionCode / author / description | `module.prop` 同名键 | 缺 `name` 时回落为 `id` |
| requires | `requires`、`depends` | 逗号 / 分号 / 空白分隔，去重 |
| conflicts | `conflicts` | 同上 |

解析对 CRLF、UTF-8 BOM、`key = value` 空格、`#` 注释都容错；标量只被“后出现的非空值”覆盖，所以尾部空值不会抹掉前面的值。

归档通过 `ZipFile` 读取，`module.prop` 可以在任意深度；多份时取层级最浅、名字最小的那一份，结果不依赖归档遍历顺序。**不解压、不执行。**

## 判定

```kotlin
data class CompatibilityReport(
    val replacesInstalled: Boolean,
    val missingRequirements: List<String>,
    val hardConflicts: List<String>,
    val softConflicts: List<String>,
)
```

| 条件 | 结果 | 处理 |
|---|---|---|
| 候选 id 与已装模块同名 | `replacesInstalled = true` | 允许，按升级处理 |
| `requires` 里的 id 未安装或已禁用 | `missingRequirements` | 告警，安装继续 |
| `conflicts` 命中已安装 id | `hardConflicts` | **阻断**，一次写入都不做 |
| 已装模块 `requires` 候选 id，而候选要替换它 | `softConflicts` | 告警，提示升级会影响依赖方 |

阻断的语义是“连快照都不建”：`HotModuleInstaller.install()` 在读档之后、预检之前就返回，`Outcome.installed = false`，`steps` 里带一条 `Compatibility` 的 `Failed`，并写明冲突 id。

## 与热刷入的关系

```
读档（ModuleLevelDetector）
   ↓
兼容性预检（ModuleCompat）── blocked ──▶ 直接返回，设备零改动
   ↓
空间预检 → 快照旧模块 → ksud module install → 失败回滚 → 纯用户态模块跑 service.sh
```

结果里多了一个字段：

```kotlin
data class Outcome(
    …
    val compatibility: CompatibilityReport? = null,   // null = 没读到 module.prop，不等于“干净”
)
```

## 边界

- 只认 `module.prop` 自己声明的依赖与冲突，不做版本区间比较（`module.prop` 没有版本约束语法）。
- 不联网解析“推荐模块”，不自动安装缺失依赖。
- 已禁用模块视为“缺失依赖”，因为它的 id 不会参与挂载。
- 目录扫描对不可读项静默跳过，**不会**因为某个模块 `module.prop` 损坏而让整次预检失败。
- 当前版本由热刷入路径调用；模块页“打开 zip 直接安装”走的是既有安装流程，尚未切到这条事务路径（见 README 的下一步）。
