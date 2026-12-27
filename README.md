# Frime（企鹅韵）

<img src="artwork/frime.svg" alt="Frime（企鹅韵）Logo" width="96" height="96">

**Frime（企鹅韵）** 是一款直接调用 [Rime 中州韵](https://github.com/rime) 引擎、沿用 Fcitx5 for Android 键盘与动态配色体系的独立维护 Android 输入法。**Rime 方案**决定怎么打字、打出什么，**键盘布局**决定屏幕上有哪些键和手势，两者分开设置。

[下载安装](https://github.com/MinecraftTAO/Frime/releases) · [反馈问题](https://github.com/MinecraftTAO/Frime/issues)

## 三步开始使用

1. **安装**：在 [Releases](https://github.com/MinecraftTAO/Frime/releases) 下载与设备 ABI 一致的 `frime-<版本>-<abi>.apk`，多数手机选 `arm64-v8a`。安装后在系统设置中启用并切换到「企鹅韵」。
2. **导入方案**：安装包**不含**中文方案和词典。打开「企鹅韵 → 中州韵引擎 → 中州韵引擎设置」，导入完整的 Rime 方案（或指向已有的用户目录）并部署；万象方案用户也可以在「中州韵引擎 → 中州韵方案更新 → 万象更新」里下载和更新。跳过这一步只能打英文。
3. **开始打字**：短按语言键切换中英文，长按打开方案选单。布局、主题和外观在「键盘」「外观」里调整，设置页可以按名称或拼音搜索。

## 主要功能

| 模块 | 说明 |
| --- | --- |
| 键盘与 Direct Boot | 分体、浮动、单手键盘；滑动与长按手势；手机与局域网网页布局编辑器；支持 Direct Boot（硬重启首次解锁前）同步读取自定义键盘布局、长按弹出预设、工具栏/状态区配置、自定义符号/表情/颜文字、自定义键盘音效、图标主题与自定义按钮图标 |
| 候选 | 工具栏候选栏、展开面板与浮动候选窗（可跟随光标）；万象方案支持手动调整候选顺序 |
| 外观 | 自定义、图片、随机与 Monet 动态配色主题，图标主题，内置多套成套皮肤与森林系图标主题 |
| 语音与 AI | 系统/外部语音应用与 JS 语音插件；AI 文本助手；网页翻译工具（云服务账号与密钥需自备） |
| 剪贴板 | 分组历史、关键词提取、搜索与编辑，可选远端同步 |
| 数据 | 完整备份与恢复（默认加密）；Rime 方案更新与词典快照管理；WebDAV 同步 |

## 安装须知

- 正式版包名为 `org.frime.android`；Debug 版包名为 `org.frime.android.debug`，可与正式版及原版小企鹅/中州鹅共存，数据互相独立。
- 如果从原版 `fcitx5-android`、`fx` 或 `Zhongzhou-Goose` 迁移，请先在旧应用中导出备份保存到应用目录外，再在企鹅韵的「数据备份与词库同步」中手动导入恢复。
- Rime 引擎已内置，不需要另装插件 APK；需要时可在「中州韵引擎 → 中州韵引擎设置 → 引擎变体」接入外部引擎。
- 与其他 Rime 输入法同时使用时，各自用独立的工作目录，通过同步目录交换词典。
- 隐私：输入统计默认关闭，密码、PIN 等敏感输入不计入；语音和 AI 的密钥加密保存，联网按插件逐个授权。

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
