# 贡献指南

## 开发流程

1. 从最新 `main` 创建小范围分支。
2. 保持改动聚焦，不把格式化、重构和行为修改混在同一提交。
3. 构建并运行 Lint。
4. 在 PR 中说明根因、改动范围、验证方式和未验证项。

本地检查：

```bash
./gradlew --no-daemon --console=plain assembleDebug lintDebug
```

## 代码边界

- 材质必须直接使用 `io.github.kyant0:backdrop:2.0.1`，不要复制或改写上游 AGSL。
- `io.github.libxposed:service` 必须继续排除传递依赖 `io.github.libxposed:api`。
- 作用域只能包含 `com.android.systemui` 和 `com.android.launcher`。
- 首次安装默认关闭；失败路径必须回到宿主原生绘制。
- 不要在日志中输出像素内容、账号、通知文本或其他敏感信息。
- 不要提交 APK、AAB、签名文件、`local.properties`、构建目录或本机路径。

## Issue 信息

兼容性或故障报告至少提供：

- 设备型号与系统版本
- Android、ColorOS、SystemUI、Launcher 版本
- LSPosed 与 libxposed API 版本
- 使用的提交或自行构建的 APK SHA-256
- 复现场景、步骤、预期现象和实际现象
- 已删除个人信息的 `LiquidGlass` 日志

没有真机证据时，请明确写“未在真机验证”，不要用构建成功代替运行结论。

## 提交许可

提交贡献即表示你有权提供该代码，并同意其按项目的 `GPL-3.0-only` 许可发布。第三方代码继续遵循原许可证。
