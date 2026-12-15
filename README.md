# 译界 LinguaSpace

面向 Android 17 的单 APK 运行时本地化实验版。只将自己开发或获授权的可信应用导入容器。无需 Root、无障碍服务、截图权限或悬浮窗。
注意：当前版本的汉化实现需要先过一边剧情，一键汉化功能未实现。
[下载 v0.3.0-alpha 预览版](https://github.com/star-slide/LinguaSpace/releases/tag/v0.3.0-alpha) · [Android 构建和测试](https://github.com/star-slide/LinguaSpace/actions/workflows/android.yml)

## 已成功复现的应用

真机为 PGT-AN00，Android 17（API 37），运行 arm64-v8a 进程。设备同时支持 32 位，内存页为 4 KB。以下记录仅覆盖列出的版本和场景。

| 应用 | 验证版本 | 实测结果 |
|---|---|---|
| Yurufuwa 1.0.2（`TwinkleSTARs.Yurufuwa`） | 译界 0.3 | 用已导入的专属词库生成 17 个 Unity 剧情脚本，1,497 条译文匹配 1,549 处。开场对白直接逐字显示中文，关闭汉化并重启后恢复日文。未通关，未完全验证存档兼容性 |
| Atlas（仓库内样例） | 译界 0.1 | 原生列表、按钮、动态计数和页面跳转。密码页保持原文 |
| Harbor（仓库内样例） | 译界 0.1 | 原生弹窗标题、正文和按钮翻译，以及多应用切换 |

[复现步骤和限制](docs/verification.md) · [Unity 词库与资源生成](docs/unity.md)。Forest 用于额外的进程调度测试，未列为已验证应用。发布包不含游戏、剧情或译文。生成中文剧情前需自行准备有权使用的原译文对照表。

## 在手机上使用

1. 从上方发布页下载 ARM64 APK，对照同页 SHA-256 校验后安装。预览版使用测试证书签名，仅适合受信任的测试环境。
2. 在「添加应用」中选已安装的启动应用，或选择一个 APK 以及同版本的全部分包。再次导入同签名应用会更新副本。系统原应用的数据不会自动迁入。
3. 点击应用行进入设置，选择源语言。点击「启动」运行副本。已启动的应用可以从最近任务或应用库切换。默认最多保留两个运行进程，低内存设备可在「运行」中改为一个。
4. 点击「显示简体中文」切换原译文，或在系统快捷设置编辑页添加「译界 · 汉化」磁贴。磁贴针对最近激活的副本。
5. 在应用详情的「专属词库与翻译记录」修正译文。全局词条位于「词库」。CSV 以 original,result 为首行，JSON 使用对象数组，每个对象含 original 和 result。导入上限为 4 MiB、10000 项。
6. 可选在线功能使用 HTTPS OpenAI 兼容接口，填写含版本路径的根地址，系统追加 /chat/completions。保存并测试会向所填服务发送单词 Settings。再逐应用开启「允许在线翻译」。不要将不可信地址或长期有效的高额度密钥用于测试。

本地模式包含界面词库、人工修正和历史缓存。未命中的新句子需要在线接口。当前没有打包离线神经网络模型。接口应返回与输入等长的 JSON 字符串数组。占位符、数字或换行错误的结果不显示。

## Unity 日文游戏

在译界内启动游戏副本，源语言选「日语」。进入有对白或弹窗的页面，让文字显示完整。返回应用详情即可查看读到的组件数、成功回写与恢复次数。打开专属词库，点击待译句即可填写译文。最新 100 条待译只保存在内存中，关闭宿主进程后清空。已经保存的人工词条仍可继续使用。

0.3 增加「生成中文剧情」。在应用详情中导入专属词库后点击此按钮，生成成功后停止副本再启动。Yurufuwa 1.0.2 的开场对白已验证可以直接逐字显示中文。资源包单独占用约 329 MiB。修改词库后需重新生成，切换剧情语言需重启副本。可用「移除资源」恢复仅组件翻译。

0.2 针对 UnityPlayerActivity 和 IL2CPP 增加了实验适配器。TextMeshPro 缺少常用汉字时尝试从 Android 系统字体生成动态回退字体。逐字动画会先出现原文，稳定后才切换为整句译文。菜单如果使用贴图，仍会保持原样。详见 [Unity 使用与诊断](docs/unity.md)。

## 安全边界

容器和管理进程共享一个 Android UID。目录分离无法阻止恶意目标代码访问宿主文件或权限。容器允许联网，关闭在线翻译只影响译界的翻译请求。会话密钥不写入译界的数据库或配置文件，在管理进程退出时丢失。缓存和词库保存在应用私有 SQLite，删除副本前先导出需要保留的人工修正。

支持 Android 原生非编辑文本和部分 Unity 文本组件。富文本、可选择文字、密码页面、受保护窗口和部分第三方控件会保留原文。Compose、Flutter、WebView DOM 及 React Native 专用渲染路径未接入。检测到 Unity 启动器时显示提示。请只在可信样例中使用，避开支付、金融或敏感账户。

## 从源代码构建

使用 JDK 21、Gradle Wrapper 9.5.0、AGP 9.3.3、SDK 37、Build Tools 37.0.0、NDK 30.0.16248370、CMake 3.22.1。设置 ANDROID_HOME 或使用 local.properties 指定 SDK。本地构建脚本也支持将 SDK 放在 .work/sdk。

```powershell
./gradlew.bat :app:assembleDebug :samples:assembleDebug
./gradlew.bat :runtime:testDebugUnitTest :adapters:testDebugUnitTest :translation:testDebugUnitTest
./gradlew.bat :app:assembleRelease :app:lintRelease
./tools/device-check.ps1 -Sdk .work/sdk
./tools/verify.ps1
```

verify 脚本使用本机调试证书签名预览包，并给三个自建样例分别签发本地测试证书。不会对导入的 APK 签名。设备测试使用专门的测试机执行 `./gradlew.bat :app:connectedDebugAndroidTest`，该任务可能安装和移除调试应用，不要在存有重要副本的设备上运行。

- [构架与扩展](docs/architecture.md)
- [测试记录与复现步骤](docs/verification.md)
- [容器来源及修改](runtime/NOTICE.md) 和 [许可证](runtime/LICENSE-NestSpace)

## 开源许可

译界 LinguaSpace 的自研代码采用 [Apache License 2.0](LICENSE)（SPDX 标识符为 `Apache-2.0`）。版权与署名见 [NOTICE](NOTICE)。

容器及插件接口部分改编自 [NestSpace](https://github.com/chuccp/NestSpace)，保留上游的 [许可证](runtime/LICENSE-NestSpace) 和 [来源与修改说明](runtime/NOTICE.md)。Gradle Wrapper 及其他第三方组件沿用各自的许可。

仓库不包含游戏安装包、剧情资源或翻译表。项目许可证不涵盖用户导入的应用及其资源。
