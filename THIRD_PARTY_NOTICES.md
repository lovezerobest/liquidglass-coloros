# 第三方组件与许可

本文件记录随本模块分发或移植的第三方代码。

## Kyant0 / AndroidLiquidGlass（官方库，Apache-2.0）

- 上游：`https://github.com/Kyant0/AndroidLiquidGlass`
- Maven Central：`io.github.kyant0:backdrop:2.0.1`
- 许可：Apache License 2.0（原始版权 `Copyright 2025 Kyant`）
- `GlassRenderer` 调用库的 `colorControls`、`blur`、`lens` 和默认高光着色器。
  `AndroidBackdropScope` 将 Android 宿主的底板尺寸、圆角和像素密度提供给上游的
  `BackdropEffectScopeImpl`。宿主提供背景采样和裁剪，Android 画布合成独立高光。
- Apache-2.0 许可全文见 `licenses/Apache-2.0.txt`。

## libxposed（编译/运行期依赖，不打包源码）

- `io.github.libxposed:api:102.0.0`：`compileOnly`，仅编译期可见，不进 APK。
- `io.github.libxposed:service:102.0.0`（并传递 `interface`）：`implementation`，
  随 APK 分发，用于设置页与框架通信，并自动合并 `XposedProvider`。
- 许可：Apache License 2.0（以对应 AAR 内附带声明为准）。
