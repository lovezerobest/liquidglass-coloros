# 液态玻璃（LiquidGlass）

LiquidGlass 是一个面向 ColorOS 17（Android 17）的实验性 LSPosed 模块，为控制中心磁贴、通知栏通知和桌面闭合文件夹提供基于 Android `RuntimeShader` 的液态玻璃材质。

> 项目仍处于实验阶段，兼容范围很窄。Release 页提供 `v0.10` 实验构建，使用调试签名，仅用于目标基线侧载；请勿将其他 ColorOS 版本、其他厂商系统或旧版 SystemUI/Launcher 视为受支持环境。

## 当前能力

- 控制中心磁贴底板：使用实时硬件背景输入，叠加模糊、折射和边缘高光。
- 通知栏通知底板：普通通知与锁屏通知路径已接入，仍需按目标基线真机验收。
- 桌面闭合文件夹底板：读取当前壁纸作为背景输入，并跟随文件夹动画与壁纸变化。
- 设置界面：提供总开关、场景开关、材质预设、参数调节、离线草稿和配置同步。
- 安全回退：签名不匹配、输入不可用或材质初始化失败时继续使用宿主原生绘制。
- 默认关闭：首次安装不会自动改变宿主外观。

## 目标基线

当前源码围绕以下环境开发：

| 项目 | 基线 |
| --- | --- |
| 设备 | OnePlus `PJZ110` |
| 系统 | ColorOS `17.0.0.100` / Android 17 / SDK 37 |
| SystemUI | `17.99.02` |
| Launcher | `17.5.4` |
| LSPosed | libxposed API `102` |

其他 ColorOS 构建可能缺少对应类、字段或资源。本仓库不承诺跨版本兼容，也不保证当前快照已经过本轮真机复测。

## 隐私

项目没有声明 `INTERNET` 权限，不包含分析、遥测或上传逻辑。

控制中心材质启用且可见时，模块会通过系统隐藏接口读取低分辨率显示屏帧，用于生成实时背景；桌面文件夹路径会读取当前壁纸供材质合成。帧和位图只保存在进程内存中，不写入文件，也不上传网络。详细说明见 [PRIVACY.md](PRIVACY.md)。

## 从源码构建

前置条件：

- JDK 21
- Android SDK Platform 37
- Android SDK Build-Tools 37.0.0
- 可通过 `ANDROID_HOME`、`ANDROID_SDK_ROOT` 或未提交的 `local.properties` 找到 Android SDK

Linux / macOS：

```bash
./gradlew --no-daemon --console=plain assembleDebug
./gradlew --no-daemon --console=plain lintDebug
```

Windows：

```bat
gradlew.bat --no-daemon --console=plain assembleDebug
gradlew.bat --no-daemon --console=plain lintDebug
```

调试包输出到 `app/build/outputs/apk/debug/app-debug.apk`。本地 `assembleRelease` 默认输出未签名包；Release 页的 `app-release.apk` 使用调试签名，仅用于侧载验证，不用于生产签名。构建产物和签名文件不得提交到仓库。

### 固定工具链

- Gradle Wrapper：`9.4.1`
- Android Gradle Plugin：`9.2.1`
- Kotlin Gradle Plugin：`2.4.10`
- `compileSdk` / `targetSdk`：`37`
- `minSdk`：`33`
- 应用 ID：`com.liquidglass`
- 作用域：`com.android.systemui`、`com.android.launcher`

## 使用

1. 构建并安装调试包。
2. 在 LSPosed 中启用 LiquidGlass。
3. 作用域只勾选“系统界面”和“系统桌面”。
4. 重启这两个宿主进程后打开设置页。
5. 保持总开关关闭，先确认设备版本与作用域；再按需启用单个场景。

日志标签为 `LiquidGlass`：

```bash
adb logcat -s LiquidGlass
```

提交日志前请删除设备序列号、账号、通知内容、壁纸和任何个人信息。更多说明见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 架构

- [总体架构](docs/ARCHITECTURE.md)
- [设置界面架构](UI_ARCHITECTURE.md)

材质直接依赖 `io.github.kyant0:backdrop:2.0.1`，项目不复制或改写上游 AGSL 源码。

## 安全

请通过 GitHub 的私密漏洞报告功能提交安全问题，不要公开贴出可绕过权限边界、读取敏感画面或影响系统稳定性的细节。见 [SECURITY.md](SECURITY.md)。

## 许可

Copyright (C) 2026 lovezerobest。

项目代码采用 `GPL-3.0-only`，全文见 [LICENSE](LICENSE)。

第三方组件继续使用各自许可证：

- `io.github.kyant0:backdrop:2.0.1`：Apache-2.0
- `io.github.libxposed:*:102.0.0`：Apache-2.0
- `org.jetbrains.compose.foundation:foundation:1.12.0`：Apache-2.0

来源和边界见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，Apache-2.0 全文见 [licenses/Apache-2.0.txt](licenses/Apache-2.0.txt)。
