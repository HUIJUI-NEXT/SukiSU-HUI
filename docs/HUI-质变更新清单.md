# HUI 质变级更新清单

目标：把 HUI 从“KernelSU 下游管理器”升级为一个以设备能力、可验证操作和可回滚工作流为核心的 Root 控制台。Agent 作为 HUI 主 APK 的内置工作台，不拆分成独立应用。

## 已有能力

- SukiSU-HUI 主工程、ksud、内核扩展、KPM、SuSFS、Zygisk、模块和 Root Profile 管理。
- HUI Agent v2.0 作为 `:agent` library 内嵌到主 APK，复用 HUI 的主导航和宿主 Activity。
- 首页卡片统一视觉皮肤，Material / Miuix 双套导航同步支持 Agent 入口。
- 模块 ZIP 安全扫描：路径穿越、绝对路径、超大条目、极端压缩比和脚本入口风险。
- 热刷入快照、失败恢复、模块依赖 / 冲突预检和 Root Doctor 诊断。
- App Profile、模块仓库、主题商店、镜像、诊断、HCL 和扩展能力页。

## 本轮新增

### P0：统一控制底座

- [x] Agent 以内嵌 library 形式进入 HUI 主导航，不创建第二个应用、Launcher 或任务栈。
- [x] 模块安装在写设备前执行安全扫描和依赖 / 冲突预检。
- [x] 主工程导航页数量、Material 导航、Miuix 导航和设置入口保持一致。
- [x] 统一设备能力中心：Root、UAPI、KMI、ABI、SELinux、SUSFS、KPM、Zygisk、模块系统、Shizuku、Agent；统一状态、证据和建议已接入 Root 获取页与环境自检页。
- [x] 统一任务中心：模块安装 / 卸载、热刷入、启动镜像刷写、KPM 模块安装 / 卸载与补丁、Root 卸载、分级重启，以及 Agent 页面跳转 / 已确认写工具结果进入可持久化任务记录；Tools 页可查看风险、阶段、失败原因和回滚引用。
- [ ] 补齐诊断任务与显式回滚任务和原操作的关联；不能把“存在快照”误报为“已回滚”。

### P1：可控的 Agent 融合

- [x] Agent 读取 HUI 能力中心，不再维护与管理器冲突的设备状态。
- [x] Agent 的写操作统一经过 HUI 宿主确认控制器、风险分级和审计记录；支持批准、拒绝、模拟，弹窗关闭按拒绝处理。
- [x] 确认摘要显示限长脱敏目标参数；确认决定与已执行工具结果镜像进入 HUI 审计 / 任务记录。
- [x] Agent 工具可以直接打开 HUI 对应页面，并读取当前设备能力快照。
- [ ] Agent 可生成诊断报告、模块兼容报告、变更 diff 和回滚计划。
- [ ] Agent 的权限、环境、终端、编辑器和审计入口与 HUI 设置 / Root 页面联动。

### P1：Root Profile 策略模拟

- [ ] 修改前后 diff：UID / GID、Linux capabilities、SELinux context、mount namespace、模块可见性、`no_new_privs`。
- [ ] 支持“模拟应用”模式，先计算风险和受影响范围，再由用户确认写入。
- [ ] 支持模板化策略、批量应用、多用户配置和一键恢复默认策略。

### P1：一键诊断和修复

- [ ] 诊断结果不只显示结论，还显示证据、失败原因、影响范围和下一步动作。
- [ ] 修复动作按阶段执行，每一步显示确认、日志、验证结果和可回滚点。
- [ ] 修复失败自动恢复上一个已知良好状态，并生成可分享诊断包。

### P2：统一供应链

- [ ] 本地 ZIP、模块仓库、主题商店和 Agent 安装入口统一走同一安装管线。
- [ ] 展示 SHA-256、来源签名、作者身份、版本锁定、SBOM、兼容性和撤销状态。
- [ ] 高风险模块支持隔离安装、只读预览、脚本权限解释和安装后行为追踪。
- [ ] 按设备、Android 版本、KMI、ABI 和 Root 方案建立兼容性数据库。

### P2：设备控制台 UI

- [ ] 首页改为“当前状态 / 证据 / 下一步动作”的设备控制台，而不是静态功能卡片集合。
- [ ] Root、模块、KPM、SuSFS、诊断和 Agent 统一使用状态卡片：加载、成功、失败、禁用、处理中、可回滚、已完成。
- [ ] 横屏和平板使用双栏控制台；窄屏保持单列阅读顺序和可操作性。
- [ ] 所有动效遵守 Reduce Motion；200% 字号下不截断、不重叠、不挤压按钮。

## 质变验收标准

1. 任何高风险写操作都能回答：谁发起、改了什么、为什么允许、失败如何恢复。
2. Agent 和 HUI 展示同一份设备能力事实，不出现两个互相矛盾的状态页。
3. 模块、主题、脚本和 Agent 工具调用可以追溯到来源、哈希、版本和审计记录。
4. 没有真实设备时，核心逻辑仍可通过 JVM 测试；有设备时，诊断和回滚流程可重复验证。
5. Agent 始终是 HUI 内置工作台，不产生独立应用入口或额外任务栈。

## 当前验证边界

- 在 ASCII 映射路径 `R:\manager` 下，`:agent:compileDebugKotlin :app:compileDebugKotlin -Phui.skipNative=true -Phui.allowMissingKpmTools=true` 已通过；构建期间备用 KPM 工具源成功提供工具。
- `:app:testDebugUnitTest --tests io.github.mangi.hui.hotops.TaskCenterTest --tests io.github.mangi.hui.hotops.ModuleZipSafetyTest` 已通过。
- `:app:assembleDebug -Phui.skipNative=true -Phui.allowMissingKpmTools=true` 已打包通过；APK 含备用源取得的 KPM 工具，但因跳过主工程 native 构建，仅作界面 / JVM 集成验证，不可发布或用于 Root 实机验证。
- 当前定向测试通过；完整 `:app:testDebugUnitTest` 为 246 项、9 项失败，失败集中在下载/上传网络、Windows 文件与脚本测试，新增能力中心、任务中心和模块 ZIP 安全测试通过。
- 中文工作区路径会触发 AGP AIDL 增量依赖的 `MalformedInputException`，应在 CI 或本地构建时使用 ASCII 路径。
- 尚未在真实 Android 设备或 AVD 上验证 Root、KPM、SuSFS、模块刷入和回滚。
