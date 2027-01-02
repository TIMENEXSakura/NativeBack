# NativeBack · 原生预测性返回

**NativeBack 1.1（68）针对小米澎湃 OS 4 开发和维护。** 从 Android 版本看，OS 3 理论上支持，但未经实机测试，系统界面和桌面接口也可能不同。如果 OS 3 不兼容，本项目不会为其单独适配，请按项目许可自行 Fork 修改。

## 侧滑时，谁在做什么？

- **NativeBack** 通过 LSPosed 加载到 SystemUI 进程，监听左右边缘触摸，判断方向、触发和取消。返回球由模块基于 Android 17 AOSP 改编的代码在该进程内绘制，跟手形变和回弹也由模块控制。系统自带的整套手势处理器尚未恢复。
- **系统 WM Shell 与应用** 接收模块传递的手势事件和触发状态，在支持的页面计算预测性返回进度、显示上一页并完成或取消返回。部分场景使用普通返回，无法保证每个页面都有预览。
- **小米桌面** 在启用对应选项且接口可用时负责回桌面和图标收回动画。模块协助手势路由与进度传递。底部上滑和多任务另有设置。

## 从 1.0 升级后可以试试

- 展开控制中心或通知中心后侧滑收起。强制接管时，桌面文件夹和下拉搜索也能划出返回球，松手交给桌面处理。
- 起手允许略偏下的斜滑。快速回拉可取消返回，保留返回球缩回动画。
- 从屏幕边缘侧滑操作当前聚焦的小窗，点回主屏后操作主屏。增加全局侧边栏热区避让。部分小窗动画仍可能出现黑角。
- 锁屏上方的相机等全屏应用支持左右侧滑普通返回，保留锁屏验证。返回球增加自动黑白配色。

**1.1 正式版**　[下载 APK](https://github.com/TIMENEXSakura/NativeBack/releases/download/v1.1/NativeBack-1.1-api102.apk) · [SHA-256 校验文件](https://github.com/TIMENEXSakura/NativeBack/releases/download/v1.1/NativeBack-1.1-api102.apk.sha256) · [所有版本](https://github.com/TIMENEXSakura/NativeBack/releases)

正式包版本代码为 68。相同签名的 1.0 和 1.0.x 可直接覆盖升级。更新后请重载系统界面和系统桌面。

[反馈问题](https://github.com/TIMENEXSakura/NativeBack/issues) · [使用许可](LICENSE) · [第三方声明](bridge/src/main/resources/META-INF/NativeBack-NOTICE.txt)

> **AI 生成声明**　本项目的原创代码、界面和文档由 OpenAI Codex（AI）根据用户需求生成。第三方代码和改编内容保留原作者署名与许可。项目与小米、Google、HyperLight 均无官方合作关系。

## 使用前

需要支持 **libxposed API 102** 和原生模块的 LSPosed 兼容框架、已启用的全面屏手势，以及 ARM64 设备。APK 安装下限为 Android 14（API 34）。依赖小米桌面的功能需要设备实际提供对应接口。

**请先备份桌面布局和重要数据，确认自己能停用模块。** 模块运行在系统界面和桌面进程中。系统更新或其他模块同时修改导航时，可能出现手势失效、动画异常或进程重启。

### 实测环境

| 项目 | 测试设备 |
| --- | --- |
| 手机 | Xiaomi 17 Ultra by Leica（25128PNA1C） |
| 系统 | Android 17（API 37），HyperOS 4.0.9.0.XPACNXM |
| 系统界面 | `com.android.systemui`，版本代码 202602260 |
| 系统桌面 | `com.miui.home`，版本代码 801030338 |

以上是测试记录。代码通过类、方法签名、原生导出符号和调用结构判断能力，已移除机型、系统增量版本、桌面版本号及指定原生库构建 ID 的白名单。**其他设备和版本尚未实测。** 系统接口不匹配时，相关功能可能无法启用。图标收回优先针对主用户、主屏、竖屏全屏任务。

## 安装和启用

1. 从 [Releases](https://github.com/TIMENEXSakura/NativeBack/releases) 下载 `NativeBack-版本号-api102.apk`。已有相同签名版本可直接覆盖安装，无需清除桌面或模块数据。
2. 在框架中启用「原生预测性返回」，勾选「系统界面」和「系统桌面」。普通使用只需要这两个作用域。 小米截屏和安全服务是可选作用域，分别用于截图浮窗焦点和侧边栏搜索兼容。
3. 等待框架刷新，重新加载系统界面与桌面进程，或者重启手机。更新模块后也需要重新加载。
4. 打开桌面上的 **NativeBack**。若已隐藏图标，可在框架的模块设置里打开。从主页查看系统手势接入和桌面连接状态。
5. 在「设置 → 接管范围」选择「所有应用」。首次安装默认的「仅测试页」只作用于开发测试页。也可先选择「酷安和测试页」观察效果。
6. 先测试普通侧滑、取消、上滑回桌面和停留进多任务。确认可用后，再按需打开「强制全局接管」或其他选项。主页右上角的问号可查看本地帮助。

### 选项说明

| 位置 | 用法 |
| --- | --- |
| 主页 | 搜索应用，查看默认、已授权和强制开启状态。点按顶部状态卡进入设置。 |
| 强制全局接管 | 模块在 SystemUI 进程内处理侧滑。桌面主页和文件夹共用窗口，都会显示箭头，松手后由桌面处理返回。 |
| 左右镜像 | 调整从右侧返回时的页面位置。关闭后沿用系统轨迹。 |
| 小米桌面动画 | 将回桌面进度交给已安装的小米桌面，使用其缩放、模糊、图标定位和收回动画。 |
| 兼容第三方动画 | 停用加速与启动回拖，减少与其他动画模块同时控制窗口的情况。 |
| AOSP 最近任务 | 可选的任务卡片界面，按 AOSP 交互方式在 SystemUI 中实现。关闭时使用小米自己的多任务。 |
| 第三方桌面手势 | 更换默认桌面后尝试保留导航功能。实际能力取决于桌面和系统提供的接口。 |
| 返回球外观 | 关闭液态玻璃后，在「配色」中直接选「系统取色」「黑白 · 正色」「黑白 · 反色」或「自定义 RGB」。可以单独调整球底和箭头透明度、描边、模糊与大小。 |
| 液态玻璃水滴 · 实验性 | 默认关闭。水滴与普通黑白各自保存配色。正色在浅色模式下为白底黑箭头，深色模式下为黑底白箭头。反色将两者对调。 |
| 高级调试 | 调整横向偏移、向上抬升、上下跟手、阻尼曲线、窗口缩放幅度和桌面模糊。 |
| 关于 | 查看当前设备、测试设备、使用许可、来源和 AI 生成说明。 |

### 单个应用的强制开启

「接管范围」控制系统手势。「主页 → 应用 → 强制开启预测性返回」会额外请求进入该应用进程的作用域。这两个开关互相独立。

**部分平台可能将加载模块识别为第三方修改或作弊，造成账号受限或封禁。** 在看清提示并愿意承担风险后再确认。应用名单仅用于风险提醒。批准框架的请求后，完全退出并重新打开目标应用。恢复默认时，模块会尝试撤销由它申请的作用域，手工添加的作用域请自行核对。

该功能仅调整 Android 的预测性返回开关。应用自绘页面、弹窗和自行消费返回事件的界面可能仍没有上一页预览。遇到误退、白屏或动画冲突，请对该应用恢复默认。

## 实现原理

1. **系统界面**　[Entry](bridge/src/main/java/dev/local/nativeback/Entry.java) 在已授权的进程中加载。SystemUI 侧由输入监听器识别起手边、方向、移动、取消和提交，圆形指示器沿用并改编 Android 17 的 BackPanel。
2. **窗口返回**　[Shell](bridge/src/main/java/dev/local/nativeback/Shell.java) 与 WM Shell 的返回控制器协作，使用系统提供的目标窗口及应用回调。系统没有提供有效目标时，应用是否能预览取决于它自身的导航实现。
3. **小米桌面**　[QuickstepLink](bridge/src/main/java/dev/local/nativeback/QuickstepLink.java) 通过已有 Quickstep 初始化连接建立本机通信，发送手势进度和状态。[原生适配层](bridge/src/main/cpp) 匹配桌面已有的渲染入口。强制模式依据起手时的前台任务和系统登记的桌面、最近任务组件确定归属，同一手势保持到结束。
4. **指示器**　普通模糊随返回球轮廓绘制。实验性水滴使用 Android 的 [RenderNode 背景特效](https://developer.android.com/reference/android/graphics/RenderNode#setBackdropRenderEffect(android.graphics.RenderEffect)) 和 AGSL 计算折射、色散与高光。具体效果取决于系统能提供的背景图层和跨窗口模糊开关。
5. **设置**　界面使用 [Miuix Compose](https://github.com/compose-miuix-ui/miuix) 和预测性返回导航。外观与曲线通过框架的远程偏好同步，手势开始时读取快照，拖动中不逐帧读取设置。

## 遇到问题

- 主页提示未连接时，先检查作用域和手势导航模式，再确认两个相关进程已重新加载。
- 若桌面或多任务异常，先关闭「强制全局接管」与「AOSP 最近任务」。若系统界面仍不稳定，请在框架中停用模块并重启。无需清除桌面数据。
- 系统界面或小米桌面同一主进程在 60 秒内连续崩溃两次时，可在模块主页查看安全模式提示并按提示恢复。
- [反馈问题](https://github.com/TIMENEXSakura/NativeBack/issues/new?template=bug_report.yml) 时，请说明模块版本、机型、系统和桌面版本、开启的选项、起手位置及复现步骤。请先移除截图和日志中的个人信息、账号与通知内容。

## 从源码构建

构建环境使用 JDK 21、Gradle 9.9.4、Android Gradle Plugin 9.4.0、Kotlin 2.5.0、SDK Platform 37.2、Android Build Tools 37 和 NDK 30。可选的 `probe` 工程使用 SDK Platform 36。原生构建脚本面向带 Bash 的环境。首次构建需能访问 Google Maven、Maven Central 和 Gradle 插件仓库。

将 `ANDROID_HOME` 和 `ANDROID_NDK_HOME` 分别指向 SDK 与 NDK 根目录，在仓库根目录执行以下命令。

```bash
bash build-native.sh
gradle :bridge:testDebugUnitTest :bridge:assembleRelease --max-workers=2
```

未签名产物为 `bridge/build/outputs/apk/release/bridge-release-unsigned.apk`。安装前请使用自己的密钥签名。不同签名无法覆盖作者发行包。仓库不含签名密钥。Debug 包使用独立包名并移除了 Xposed 入口，仅供调试设置界面。

可用 Python 3.9 以上版本、`patch` 和支持 C++20 的主机编译器检查移植文件及手势队列。

```bash
python3 tools/port_panel.py --check
python3 tools/port_overview.py --check
c++ -std=c++20 -Ibridge/src/main/cpp bridge/src/test/cpp/gesture_test.cpp -o /tmp/nativeback-test
/tmp/nativeback-test
```

[返回球像素检查](bridge/src/test/device/GlassRimPixels.java) 是独立的设备测试。将它与 `GlassRim.java` 一同编译为 DEX，在 Android 上用 `app_process` 运行 `dev.local.nativeback.GlassRimPixels`。它用离屏画布和 GPU 分别检查左右镜像、拉伸、缩放、描边关闭时的透明度，无需打开界面或操作手势。

## 来源、隐私与许可

- Android 17 SystemUI、WM Shell、Launcher3 与 AndroidX 的来源及改编范围见 [上游记录](upstream/README.md)、[第三方声明](bridge/src/main/resources/META-INF/NativeBack-NOTICE.txt) 和 [Apache 2.0](bridge/src/main/resources/META-INF/NativeBack-Apache-2.0.txt)。
- 液态玻璃外观及渲染思路参考 [KiminonawaResa / HyperLight](https://github.com/KiminonawaResa/HyperLight)，其液态玻璃贡献者为 Aymon。模块按 [HyperLight SFG v1 文档](https://github.com/KiminonawaResa/HyperLight/blob/main/HyperLight%20SFG%20API/SOFT_GLASS_API.md) 标记自管视图以避免重复处理。水滴着色器由本项目独立实现，不包含 HyperLight 的程序或资源。
- 手势、应用选择和任务信息在本机处理。模块不主动录屏，不将任务缩略图保存到文件或上传。帮助链接由外部应用打开。
- 项目原创部分按 [非商业使用许可](LICENSE) 提供，允许按条款免费分享及修改。第三方代码和材料各自适用原许可。项目不包含小米桌面或 SystemUI 安装包。
