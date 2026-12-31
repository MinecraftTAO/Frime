# Frime（企鹅韵）

<img src="artwork/frime.svg" alt="Frime（企鹅韵）Logo" width="96" height="96">

**Frime（企鹅韵）** 是一款直接调用 [Rime 中州韵](https://github.com/rime) 引擎、沿用 Fcitx5 for Android 键盘与动态配色体系的独立维护 Android 输入法。**Rime 方案**决定怎么打字、打出什么，**键盘布局**决定屏幕上有哪些键和手势，两者分开设置。

[下载安装](https://github.com/MinecraftTAO/Frime/releases) · [反馈问题](https://github.com/MinecraftTAO/Frime/issues)

## 项目定位与差异

Frime 衍生自 [Zhongzhou-Goose（中州鹅）](https://github.com/SandyYuR/Zhongzhou-Goose) 与 [Fcitx5 for Android](https://github.com/fcitx5-android/fcitx5-android)，但在功能取舍与维护方向上明确区分于两者：

- **补齐类原生与 Direct Boot 一致性**：在部分类原生（AOSP 系）Android 设备上，硬重启首次解锁前（Direct Boot / BFU 阶段）系统不会回退到厂商安全键盘，而是直接调起当前输入法。Frime 通过设备保护存储（DE）快照同步，使自定义布局、弹出预设、工具栏、符号与图标/音效在未解锁阶段同样可用，同时严格隔离凭据保护存储（CE）与外部存储边界。
- **收紧敏感输入边界**：密码框始终采用原生按键直通，不提供「在密码框中启用输入法」开关，也不额外叠加密码工具栏数字行，保持行为单一、可预期。
- **主动做减法与架构收敛**：移除自定义字体集（仅保留轻量字号调节）、自动随机换肤、落字上屏特效、按键热力图（保留历史统计数据兼容）等偏装饰性或高维护成本功能，并持续整合内部重复实现（如统一按钮注册表、合并设置分组与搜索目录为单一数据源），控制代码复杂度。

| 对比维度 | 原版 Fcitx5 for Android | 中州鹅（Zhongzhou-Goose） | Frime（企鹅韵） |
| --- | --- | --- | --- |
| **核心定位** | 通用多引擎 Fcitx5 移植版，强调上游规范与多语言生态 | 直连 Rime 的全功能深度定制版，偏向持续扩展丰富体验 | 面向直连 Rime 与类原生日常体验的精简务实分支 |
| **引擎架构** | 完整 Fcitx5 后端；Rime 需另装独立插件 APK | 移除 Fcitx5 后端，内置直连 `librime-evo`（支持外置引擎变体） | 移除 Fcitx5 后端，内置直连 `librime-evo`（支持外置引擎变体） |
| **键盘与布局定制** | 标准键盘与基础自定义，整体克制 | 深度自定义 JSON 布局、手势、弹出预设、工具栏、手机/网页布局编辑器 | 保留完整 JSON 布局、手势、弹出预设、工具栏与网页布局编辑器 |
| **Direct Boot（硬重启未解锁前）** | 基础启动可用，锁屏回退内置默认键盘 | 仅维持内置默认键盘基础可用（已移除自定义配置 DE 快照同步） | **核心增强**：DE 快照同步自定义布局、弹出预设、工具栏/状态区、自定义符号/表情/颜文字、键盘音效、图标主题与自定义按钮图标 |
| **密码框输入策略** | 禁用输入法引擎，按键直通 | 可选开启「允许在密码框中使用输入法」；提供密码工具栏数字行 | **强制原生直通**：永久移除密码框启用 Rime 开关与密码工具栏数字行 |
| **字体与视觉特效** | 简洁主题与 Monet 动态配色，功能克制 | 完整自定义字体集（按键/候选/注释分设）、自动随机换肤、落字上屏特效等 | 移除自定义字体集（保留字号调节）、自动随机换肤与落字特效，保留主题/Monet/图标主题 |
| **输入统计** | 无内置深度统计 | 包含输入统计与按键热力图 | 保留基础输入统计与历史数据兼容，移除按键热力图 |
| **维护取向** | 跟随上游多平台体系，保守稳健 | 围绕 Rime / 万象 EVO 生态积极迭代新特性 | 以核心输入与系统边界可靠性为先，持续精简非核心功能并做代码去重重构 |
| **适合人群** | 需要多语言/多 Fcitx5 引擎或偏好原版纯净体验的用户 | 希望一站式获得自定义字体、视觉特效与全套万象扩展功能的用户 | 重视类原生冷启动解锁体验、偏好密码直通边界清晰且界面功能克制的 Rime 用户 |

## 三步开始使用

1. **安装**：在 [Releases](https://github.com/MinecraftTAO/Frime/releases) 下载与设备 ABI 一致的 `frime-<版本>-<abi>.apk`，多数手机选 `arm64-v8a`。安装后在系统设置中启用并切换到「企鹅韵」。
2. **导入方案**：安装包**不含**中文方案和词典。打开「企鹅韵 → 中州韵引擎 → 中州韵引擎设置」，导入完整的 Rime 方案（或指向已有的用户目录）并部署；万象方案用户也可以在「中州韵引擎 → 中州韵方案更新 → 万象更新」里下载和更新。跳过这一步只能打英文。
3. **开始打字**：短按语言键切换中英文，长按打开方案选单。布局、主题和字号在「键盘」「外观」里调整，设置页可以按名称或拼音搜索。

## 主要功能

| 模块 | 说明 |
| --- | --- |
| 键盘与 Direct Boot | 分体、浮动、单手键盘；滑动与长按手势；手机与局域网网页布局编辑器；支持 Direct Boot（硬重启首次解锁前）同步读取自定义键盘布局、长按弹出预设、工具栏/状态区配置、自定义符号/表情/颜文字、自定义键盘音效、图标主题与自定义按钮图标 |
| 候选 | 工具栏候选栏、展开面板与浮动候选窗（可跟随光标）；万象方案支持手动调整候选顺序 |
| 外观 | 自定义、图片、随机配色与 Monet 动态配色主题，独立字号调节，图标主题，内置多套成套皮肤与森林系图标主题 |
| 语音与 AI | 系统/外部语音应用与 JS 语音插件；AI 文本助手；网页翻译工具（云服务账号与密钥需自备） |
| 剪贴板 | 分组历史、关键词提取、搜索与编辑，可选远端同步 |
| 数据 | 完整备份与恢复（默认加密）；Rime 方案更新与词典快照管理；WebDAV 同步 |

## 安装须知

- 正式版包名为 `org.frime.android`；Debug 版包名为 `org.frime.android.debug`，可与正式版及原版小企鹅/中州鹅共存，数据互相独立。
- 如果从原版 `fcitx5-android`、`fx` 或 `Zhongzhou-Goose` 迁移，请先在旧应用中导出备份保存到应用目录外，再在企鹅韵的「数据备份与词库同步」中手动导入恢复。
- Rime 引擎已内置，不需要另装插件 APK；需要时可在「中州韵引擎 → 中州韵引擎设置 → 引擎变体」接入外部引擎。
- 与其他 Rime 输入法同时使用时，各自用独立的工作目录，通过同步目录交换词典。
- 隐私与安全：密码框强制原生按键直通、不经过 Rime 引擎；输入统计默认关闭，密码、PIN 等敏感输入不计入；语音和 AI 的密钥加密保存，联网按插件逐个授权。

## 参与开发

代码默认分支为 `main`。

默认分支的 Commit CI 验证代码并保留构建产物，不自动创建 Release。维护者要发布时，在 [Actions → Commit CI](https://github.com/MinecraftTAO/Frime/actions/workflows/ci.yml) 选择 **Run workflow**，选 `main` 并勾选 `publish_release`；`arm64-v8a`、`x86_64` 签名构建和 JVM 单元测试全部通过后自动创建 Nightly 预发布版。

工具链以 [Versions.kt](build-logic/convention/src/main/kotlin/Versions.kt) 为准（Java 17、Android SDK 37、NDK `28.0.13004108`、CMake `3.31.6`，最低支持 Android 11 / API 30）。本地构建 ARM64 Debug：

```sh
./prepare_personal_build.sh
./gradlew -PbuildABI=arm64-v8a :app:assembleFxDebug
python3 tools/verify-direct-rime-apk.py app/build/outputs/apk/fx/debug/*.apk
python3 tools/audit-direct-rime-link.py app/build/outputs/apk/fx/debug/*.apk
```

- JVM 测试：`:app:testFxDebugUnitTest`。非空的 `BUILD_ABI` 环境变量优先于 `-PbuildABI`，可用逗号分隔多个 ABI。
- 在线开发：支持 GitHub **Code → Codespaces**（建议 4 核 8 GB）。

## 致谢与许可

本项目基于 [Fcitx5 for Android](https://github.com/fcitx5-android/fcitx5-android)、[fxliang 的 fx 分支](https://github.com/fxliang/fcitx5-android) 与 [Zhongzhou-Goose](https://github.com/SandyYuR/Zhongzhou-Goose) 的开源成果独立维护。

感谢 Fcitx5 for Android、fxliang、SandyYuR、Rime、OpenCC 与所有社区贡献者。许可证沿用 LGPL-2.1-or-later，详见 [LICENSE](LICENSE)。
