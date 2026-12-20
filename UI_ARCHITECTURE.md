# 设置界面架构

## 设计原则

- 使用原生 Android `View`，不引入 Compose、Material 或导航库。
- 页面只渲染 `SettingsUiState`，不直接访问 Remote Preferences。
- `LocalDraftStore` 保存本机草稿；模块连接后由 `SettingsActivity` 统一同步。
- 材质配置和宿主材质使用同一个 `MaterialConfig`。
- 未接入宿主的场景只能展示预览，不能写成系统效果已经生效。

## 文件职责

```text
settings/
├─ SettingsActivity.kt       页面装配、状态生命周期、发布与恢复默认
└─ ui/
   ├─ AppleTheme.kt          颜色、字号、间距与圆角
   ├─ AppleComponents.kt     页面骨架、开关、信息行、滑杆、分段控件、底栏
   ├─ SettingsPage.kt        共享页面状态与绑定契约
   ├─ HomePage.kt            概览、总开关与场景开关
   ├─ MaterialPage.kt        材质预览、预设与参数调节
   ├─ SystemPage.kt          服务状态、适配信息、维护与关于
   └─ GlassPreviewView.kt    Canvas 双场景预览
config/
├─ MaterialConfig.kt         材质模型、预设常量与 JSON 兼容读取
├─ LocalDraftStore.kt        本机草稿与待同步标记
├─ ConfigStore.kt            快照读取
└─ Publisher.kt              快照编码、发布与回读校验
```

## 同步状态

- `LOCAL`：使用本机默认配置，没有待同步修改。
- `PENDING`：本机草稿已保存，等待框架连接。
- `PUBLISHING`：正在发布并回读校验。
- `SYNCED`：模块返回的配置与本机一致。
- `FAILED`：发布失败，可手动重试。

## 新增场景

1. 在配置模型中加入稳定字段和默认值。
2. 在解析与编码路径中保持同一 JSON key。
3. 在概览页提供独立开关。
4. 复用同一材质参数和预览组件，不复制参数来源。
5. 宿主尚未实现时，明确标注“仅预览”或“尚未生效”。

## 当前边界

控制中心磁贴和桌面闭合文件夹已经接入宿主材质；其他场景只有在具备独立开关、宿主适配和回退路径后才能从预览提升为可用功能。
