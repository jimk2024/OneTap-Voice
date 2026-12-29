<div align="center">
<p><img src="docs/assets/app-icon.png" width="112" height="112" alt="OneTap Voice" /></p>
<h1>OneTap Voice</h1>

<p><strong>一个从不把语音传出手机的输入法。</strong><br />点一下胶囊、说话，文字已经落在输入框里——不联网、不中转、不需要账号。</p>

<p>
  <img src="https://img.shields.io/badge/平台-Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin%20%2B%20Rust-JNI-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin + Rust" />
  <img src="https://img.shields.io/badge/推理-100%25%20本地-FF5A36?style=for-the-badge" alt="100% 本地推理" />
  <img src="https://img.shields.io/badge/网络-无权限-18181B?style=for-the-badge" alt="未申请网络权限" />
</p>

<p>
  <a href="https://github.com/jimk2024/OneTap-Voice/stargazers"><img src="https://img.shields.io/github/stars/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Stars&color=FF5A36" alt="Stars" /></a>
  <a href="https://github.com/jimk2024/OneTap-Voice/forks"><img src="https://img.shields.io/github/forks/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Forks&color=18181B" alt="Forks" /></a>
  <a href="https://github.com/jimk2024/OneTap-Voice/issues"><img src="https://img.shields.io/github/issues/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Issues" alt="Issues" /></a>
  <a href="https://github.com/jimk2024/OneTap-Voice/commits/main"><img src="https://img.shields.io/github/last-commit/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Last%20commit" alt="最后提交" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-3DA639?style=for-the-badge&logo=gnu&logoColor=white" alt="GPL-3.0" /></a>
</p>

<p>
  <a href="README.md">English</a> ·
  <a href="#界面">界面</a> ·
  <a href="#工作原理">工作原理</a> ·
  <a href="#快速开始">构建</a> ·
  <a href="https://github.com/jimk2024/OneTap-Voice/issues">Issues</a>
</p>
</div>

## 特别说明：语音识别来自 TinyASR

> [!IMPORTANT]
> **本项目的语音识别能力全部由开源模型 TinyASR 提供，声学模型与语言模型都不是我们训练的。** OneTap Voice 负责的是 Android 输入法本体、音频采集链路，以及包在它外面的 JNI / Rust 桥接层。

| 项目 | 说明 |
|---|---|
| 识别引擎 | [TinyASR](https://github.com/TelegramMessenger/TinyASR)，由 Telegram Messenger 开源 |
| 模型结构 | Zipformer2 流式编解码 + 全上下文第二遍精修 + Silero VAD |
| 随包模型 | `zh.tzf.gz` —— 中文量化模型（`zh-Hans` + `zh-Hant`），37 MB，完全在设备上运行。词表与英文共享，英文语音同样能转写 |
| 运行时 | [`tinyasr`](https://crates.io/crates/tinyasr) 0.1 crate，交叉编译为 `arm64-v8a` / `x86_64` |
| 许可证 | 运行时 GPL-3.0-or-later · 模型适用 TinyASR 自带的许可例外 |

这个仓库在它之上补的是：Compose 写的输入法界面、16 kHz 采集与不阻塞音频线程的流式喂入、带跨线程草稿回调的 JNI 桥接、模型安装，以及"两遍识别 + composing 上屏"的时序逻辑。

所以——如果你关心的是识别质量本身，功劳和问题都归上游 TinyASR 仓库；如果是键盘交互、上屏时机这类问题，那才是我们的。

## 界面

<table>
<tr>
<td width="50%" valign="top">
<p align="center"><strong>待机——画面中央只有一枚胶囊</strong></p>
<img src="docs/assets/keyboard-idle.png" alt="待机态键盘" />
</td>
<td width="50%" valign="top">
<p align="center"><strong>录音——品牌胶囊 + 实时声波</strong></p>
<img src="docs/assets/keyboard-recording.png" alt="录音态键盘" />
</td>
</tr>
</table>

<table>
<tr>
<td width="50%" valign="top">
<p align="center"><strong>设置页（中文）</strong></p>
<img src="docs/assets/settings-zh.png" alt="中文设置页" />
</td>
<td width="50%" valign="top">
<p align="center"><strong>设置页（English）</strong></p>
<img src="docs/assets/settings-en.png" alt="英文设置页" />
</td>
</tr>
</table>

<details>
<summary><strong>更多截图</strong></summary>

<table>
<tr>
<td width="50%" valign="top">
<p align="center"><strong>桌面图标——深底自适应图标上的橙色胶囊</strong></p>
<img src="docs/assets/launcher.png" alt="桌面图标" />
</td>
<td width="50%" valign="top">
<p align="center"><strong>录音态完整面板</strong></p>
<img src="docs/assets/keyboard-recording.png" alt="录音态完整面板" />
</td>
</tr>
</table>
</details>

## 为什么做 OneTap Voice？

在手机上打中文，是一件需要双手、需要盯着屏幕的事。语音更快——但市面上几乎所有语音输入法都要把音频发到服务器：多一次往返延迟、多一次隐私让渡，而且一旦在地铁、飞机或没信号的地方就彻底失效。

OneTap Voice 把这次往返删掉了。37 MB 的中文量化模型（TinyASR）跑在输入法进程里，边说边解码，识别结果直接写进你正在用的 App。它**根本没有申请 `INTERNET` 权限**——这不是隐私政策里的承诺，而是在清单文件层面就做不到。

键盘本身刻意做到极简：中间一枚胶囊、两侧各一个圆形按钮、角落一个小齿轮。其余一切不动，面板高度在任何状态下都不变，所以你说话时背后的 App 不会跟着上下跳。

## 功能

- **🟠 一枚胶囊，三种状态** —— 待机、录音、精修。录音态就是应用自己的标识：橙色胶囊里跳动着的声波。
- **🖐️ 点按 / 按住两种模式** —— 点一下开始、再点一下结束；或者按住说话、松手上屏。可随时切换，重启后仍保留。
- **↩️ 上滑取消** —— 按住时向上滑过 56 dp，胶囊会翻成「松开取消」，此时松手什么都不写。
- **⌨️ 边说边出字** —— 第一遍识别通过 `setComposingText` 直接流式写入输入框，长段落也不会被键盘截断。
- **✨ 第二遍精修** —— 松手后跑一遍全上下文解码，补标点、改错字，再用 `commitText` 正式上屏。
- **🔒 不联网、无统计** —— 没有 `INTERNET` 权限，音频在设备内采集、解码、丢弃。
- **🎨 两套配色** —— 橙白（默认）与黑绿，切换只改颜色，不动布局与尺寸。
- **🤚 左右手模式** —— 右手模式把两侧按钮沿中轴镜像，方便单手够到。
- **⚙️ 角落里的齿轮** —— 任何 App 里都能一键跳回设置页。
- **🗣️ 中英文都能说** —— 随包模型以中文为主（`zh-Hans` + `zh-Hant`），英文借同一套词表转写，出来自带标点与大小写。
- **🌏 中英文界面** —— 跟随系统语言自动切换。
- **📴 模型随包安装** —— 模型打包在 APK 内，首次启动解压到私有目录，之后完全离线可用。

### 两种说话方式怎么区分

同一枚胶囊要表达两套操作契约，所以差异做成了分层的，而不是藏进菜单：

| | 按住模式 | 点按模式 |
|---|---|---|
| 待机文案 | `按住说话` | `轻点说话` |
| 录音中胶囊 | 只有声波——保持纯图标形态 | 声波 + 右侧一枚白色**停止方块** |
| 底部提示 | `松手上屏 · 上滑取消` | `再点一下结束` |
| 怎么结束 | 松手 | 再点一次胶囊 |
| 取消 | 松手前上滑 | — |

## 工作原理

```mermaid
flowchart LR
    A["AudioRecord<br/>16 kHz · 单声道 · PCM16"] --> B["20 ms 一帧<br/>RMS → 0..1 音量"]
    B --> C["JNI 桥接层<br/>libtinyasr_jni.so"]
    C --> D["TinyASR 运行时<br/>libtinyasr_android.so<br/>Zipformer2 流式 + Silero VAD"]
    D -->|草稿| E["setComposingText<br/>实时写入输入框"]
    D -->|finish| F["全上下文第二遍<br/>补标点、纠错"]
    F --> G["commitText<br/>最终上屏"]
```

1. **采集。** `AudioRecorderManager` 用 `AudioRecord` 以 16 kHz / 单声道 / PCM 16-bit 读取音频，每 20 ms 一帧，算出 RMS 并归一化到 `0..1` 驱动声波动画，同时把这一帧交给引擎。
2. **喂数据不阻塞。** `tinyasr_feed()` 只做 `i16 → f32` 转换后入队，真正的解码发生在 Rust 识别线程。音频线程永远不等解码器，所以界面始终跟手。
3. **流式上屏。** 第一遍识别吐出 `Commit` / `Replace` / `Partial` 事件，被折叠成一个累积草稿字符串，通过 JNI 回调推给 Kotlin，整段替换 composing 区——因为文本是累积的，即使解码器改写了前面几个字，输入框里也不会重复。
4. **精修。** `finish()` 排空队列、跑完全上下文第二遍，返回最终文本，服务用 `commitText` 覆盖草稿。
5. **不改变高度。** 所有提示（缺权限、没听清、模型加载中）都复用底部那一行说明文字，2.5 秒后自动复原，所以任何状态下卡片高度都一致。

## 技术栈

| 层 | 选型 |
|---|---|
| 界面 | Jetpack Compose（BOM 2024.09.03）、Material 3、自定义主题 |
| 输入法框架 | `InputMethodService` + 为 Compose 补的 `LifecycleOwner` / `SavedStateRegistryOwner` |
| 音频 | `AudioRecord`，16 kHz、单声道、PCM 16-bit、20 ms 一帧 |
| 原生桥接 | C++ JNI 层，产出 `libtinyasr_jni.so` |
| 识别运行时 | Rust，[`tinyasr`](https://crates.io/crates/tinyasr) 0.1 —— Zipformer2 流式 + 全上下文第二遍 + Silero VAD |
| 构建 | AGP 8.7.2、Kotlin 2.0.21、Gradle 8.11.1、JDK 17、NDK 28 |
| SDK | `minSdk` 26 · `targetSdk` 35 · ABI：`arm64-v8a`、`x86_64` |

## 目录结构

```
onekey/
├── app/src/main/
│   ├── java/com/example/onetapvoice/
│   │   ├── OneTapImeService.kt        # 输入法生命周期、状态机、上屏与 composing
│   │   ├── OneTapVoiceKeyboard.kt     # Compose 面板：胶囊、按钮、底栏、手势
│   │   ├── AudioRecorderManager.kt    # AudioRecord 采集 + RMS 音量流
│   │   ├── TinyAsrEngine.kt           # 引擎接口 + NativeTinyAsrEngine
│   │   ├── AsrEngineProvider.kt       # 库与模型就绪时选择引擎
│   │   ├── ModelInstaller.kt          # 首次启动解压 assets/*.gz
│   │   ├── KeyboardPalette.kt         # 橙白 / 黑绿
│   │   ├── HandMode.kt                # 左右手偏好
│   │   └── MainActivity.kt            # 引导 + 设置
│   ├── cpp/tinyasr_jni.cpp            # JNI 符号与回调
│   ├── assets/tinyasr/                # zh.tzf.gz（37 MB）+ silero_vad.onnx.gz
│   └── res/                           # values（英文）、values-zh（中文）、图标
├── native/
│   ├── tinyasr-android/               # 包装 tinyasr crate 的 Rust cdylib
│   └── build-android.ps1              # cargo 交叉编译 → NDK clang++ 编 JNI
└── docs/assets/                       # 本 README 使用的截图
```

## 快速开始

### 获取代码

```bash
git clone https://github.com/jimk2024/OneTap-Voice.git
cd OneTap-Voice
```

### 环境要求

- JDK 17 与 Android SDK 35
- NDK 28（`$ANDROID_HOME/ndk/28.0.13004108`）
- Rust **stable ≥ 1.89** —— `tinyasr` crate 启用了 AVX-512 target feature
- 安装 Android target：

```bash
rustup target add aarch64-linux-android x86_64-linux-android
```

### 构建

```bash
# 1. 原生库（产物写入 app/src/main/jniLibs/）
powershell -File native/build-android.ps1            # 只编 arm64-v8a
powershell -File native/build-android.ps1 -Abi all   # 额外编 x86_64（模拟器用）

# 2. 打包 APK
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk（约 68 MB，含模型）
```

模型文件已在仓库内的 `app/src/main/assets/tinyasr/`：

| 文件 | 大小 | 用途 |
|---|---|---|
| `zh.tzf.gz` | 37 MB | 中文声学 + 语言量化模型 |
| `silero_vad.onnx.gz` | 1.9 MB | 人声活动检测 |

`ModelInstaller` 会在首次启动时把它们解压到应用私有目录（流式写入 `.part` 后原子改名），此后不再重复读取 APK 内的压缩副本。

### 运行

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 启用并切到本输入法
adb shell ime enable com.example.onetapvoice/.OneTapImeService
adb shell ime set    com.example.onetapvoice/.OneTapImeService

# 麦克风权限
adb shell pm grant com.example.onetapvoice android.permission.RECORD_AUDIO
```

之后打开任意输入框即可。首次打开 App 会申请麦克风权限并引导完成三步系统设置；之后从键盘角落的齿轮就能直接回到那个页面。

## 增加其他语种

TinyASR 提供多个多语种模型。把任意 `*.tzf.gz` 放到中文模型旁边，然后改两行：

```kotlin
// AsrEngineProvider.kt
private val MODEL_ASSET = "en-es-it-pt.tzf.gz"
private val LANGUAGES = listOf("en", "es", "it", "pt")
```

语种代码写错不会崩——引擎会退回到模型声明的全部语种。

## 性能说明

以下数据来自 x86_64 模拟器，只能作为量级参考：

- 模型加载约 0.5–0.9 s，在键盘创建时后台完成
- 2 个解码线程，`low_cpu` 配置，流式分块 640 ms
- APK 68.4 MB；模型不压缩存储，避免运行期再复制一份

**识别准确率未在仓库内做过基准测试**——模拟器没有麦克风输入，端到端转写需要在真机上验证。

## 隐私

- 清单里没有 `INTERNET` 权限，即使想联网也做不到。
- 音频只存在于内存：采集 → 解码 → 丢弃，不落盘。
- 没有统计、没有崩溃上报、没有设备标识。

## 已知限制

- 只打包了中文模型。英文能转写是因为共用该模型的词表——没有独立的英文模型，英文准确率未做基准测试。
- 没有标点编辑 UI——标点由第二遍精修决定。
- 没有滑行输入、剪贴板工具、表情面板。它是一枚语音键，不是全键盘。
- 本项目是 GPL-3.0、识别器是 GPL-3.0-or-later，所以想闭源分发只能换掉 `TinyAsrEngine` 背后的引擎。

## 许可证

[GPL-3.0](LICENSE) © 2026 [jimk2024](https://github.com/jimk2024)

本项目采用 GNU GPL v3.0 发布——与被它包装的识别器同属一个许可证家族，不存在混合授权的灰色地带。

第三方组件：

| 组件 | 许可证 |
|---|---|
| [`tinyasr`](https://crates.io/crates/tinyasr) 运行时 | GPL-3.0-or-later |
| 中文模型 `zh.tzf.gz` | TinyASR 模型分发，自带许可例外条款——再分发前请先确认 |
| [Silero VAD](https://github.com/snakers4/silero-vad) | MIT |
| Jetpack Compose、Material Icons | Apache-2.0 |

署名：识别链路是 [Telegram Messenger 的 TinyASR](https://github.com/TelegramMessenger/TinyASR) 的成果，上游与本仓库的边界见 [特别说明](#特别说明语音识别来自-tinyasr)。

## 致谢

- **[TinyASR](https://github.com/TelegramMessenger/TinyASR)** —— 这个键盘打出的每一个字都来自它：Zipformer2 流式解码、全上下文第二遍精修、中文量化模型与 Rust 运行时，全部是 Telegram Messenger 的上游成果。
- [Silero VAD](https://github.com/snakers4/silero-vad)：人声检测模型。
- Compose 团队：让输入法也能写得顺手。
