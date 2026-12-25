# HUI 3.0.0rel 正式版构建

## GitHub Actions

正式发布由 `.github/workflows/build-all.yml` 负责。推送 `v3.0.0rel` tag 后，工作流会：

1. 按 KMI 构建 8 个 ARM64 `kernelsu.ko`。
2. 将本次工作流构建的 `.ko` 放入 `manager/app/src/main/assets/kernel/` 的构建副本。
3. 使用完整 NDK/CMake 构建 APK，禁止跳过 `libkernelsu.so` / `libadbroot.so`。
4. 校验 APK 中 `.ko` 与本次内核构建逐字节相同，并检查 native 库、KPM payload、版本名和 APK 签名。
5. 生成 SHA-256 清单，将 APK、内核模块和 `ksud` 发布到 GitHub Release。

`build-manager.yml` 只生成完整 native 的 CI Debug 包，不发布正式版。它不会再触发 tag 发布，避免把 Debug 签名包误当正式包。

Gradle 已增加硬性保护：任何 `assembleRelease` 在缺少四项签名属性、keystore 不存在或使用 `-Phui.skipNative=true` 时都会直接失败，不会生成“看起来像 Release、实际无法升级或启动缺库”的伪正式包。

## 签名密钥

必须在 GitHub 仓库 **Settings → Secrets and variables → Actions** 配置以下 repository secrets：

- `HUI_RELEASE_KEYSTORE_BASE64`：发布 keystore 的单行 Base64。
- `HUI_RELEASE_KEYSTORE_PASSWORD`：keystore 密码。
- `HUI_RELEASE_KEY_ALIAS`：签名 alias。
- `HUI_RELEASE_KEY_PASSWORD`：alias 密码。

不要使用仓库公开的 `manager/app/keystore/hui-debug.jks` 签正式版，也不要把私钥、密码写入仓库或 workflow。建议离线加密备份 release keystore；丢失签名密钥会阻止已安装用户升级。

Windows 可用 PowerShell 生成单行 Base64：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('D:\secure\hui-release.jks')) | Set-Clipboard
```

将剪贴板内容粘贴到 `HUI_RELEASE_KEYSTORE_BASE64` secret。其余三项分别建立为同名 secrets。

## 发版顺序

1. 确认四项 GitHub secrets 已设置，且 keystore 是希望长期用于 HUI 正式版的证书。
2. 提交并推送本次源码到 GitHub。
3. 在该源码 commit 上创建并推送 tag `v3.0.0rel`。
4. 等待 `build-all` 中 kernel、manager、签名校验和 release 发布全部成功，再从 Release 下载 APK 与 `SHA256SUMS.txt`。

Android 不允许用不同签名证书覆盖更新。若当前安装的是仓库 debug 签名包，而正式版 keystore 不同，首次安装正式版前需要卸载旧包；先备份重要的应用数据/配置。
