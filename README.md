<div align="center">

# 🍋 Lemon IPTV / 柠檬 IPTV

**基于 [jia070310/lemonTV](https://github.com/jia070310/lemonTV) 的 Android TV / 电视盒子二次开发版**

面向电视与电视盒子使用场景的TV版IPTV应用，支持本地导入直播源，重点优化直播源缓存、多源合并、故障线路自动切换、冷启动与关联/链式启动稳定性。

## 界面预览

| **直播界面** | **设置界面** |
|:---:|:---:|
| <img src="UI/柠檬iptv1.png" alt="柠檬IPTV主页" width="480"> | <img src="UI/柠檬iptv2.png" alt="柠檬IPTV设置页" width="480"> |

<p>
  <a href="#中文">🇨🇳 中文</a>
  &nbsp;|&nbsp;
  <a href="#english">🇺🇸 English</a>
</p>

[![Base Project](https://img.shields.io/badge/Base-jia070310%2FlemonTV-blue?style=flat-square)](https://github.com/jia070310/lemonTV)
[![相关项目:柠檬桌面](https://img.shields.io/badge/相关项目-柠檬桌面-blue?style=flat-square)](https://github.com/1921865594/TV-LemonLnch)
[![Android](https://img.shields.io/badge/Android-5%2B-brightgreen?style=flat-square&logo=android)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.x-purple?style=flat-square&logo=kotlin)](https://kotlinlang.org/)
[![Media3](https://img.shields.io/badge/Media3-1.5.0-orange?style=flat-square)](https://developer.android.com/media/media3)
[![License](https://img.shields.io/badge/License-MIT-green?style=flat-square)](LICENSE)

</div>

---

<a id="中文"></a>

# 🇨🇳 中文文档

## 📖 项目简介

本项目是基于开源项目 **[jia070310/lemonTV](https://github.com/jia070310/lemonTV)** 进行的二次开发版本。

上游项目本身定位为面向 **Android TV / 电视盒子** 的 IPTV 直播播放器，支持 M3U/TvBox 直播源、EPG 节目单、频道收藏、数字选台、局域网推送、多种电视端界面以及 Media3/ExoPlayer 播放等能力。上游仓库采用 MIT License 开源。

本项目在保留原有 IPTV 播放能力的基础上，重点针对实际 Android TV 设备使用场景进行了播放链路和启动链路改造，目标是：

- 打开应用后尽快进入直播画面，而不是等待所有网络任务完成。
- 关联启动、链式启动、开机启动等场景尽量避免重复 Activity / 播放器实例造成的崩溃。
- 多直播源启用后，将不同源中的同名频道汇聚为一个频道。
- 同频道存在多条播放地址时，根据历史播放表现优先选择更稳定的线路。
- 换台时立即取消上一频道的网络/播放器准备任务，避免旧请求拖住下一台。
- 直播源拥有独立的 User-Agent / Referer 时，按播放地址分别使用，减少跨源请求头污染。
- 启动或后台合并直播源时，在右上角显示透明悬浮状态提示，完成后自动隐藏。

> **说明：** 本项目是二次开发项目，并非 `jia070310/lemonTV` 官方发行版。上游项目的名称、版权声明和许可证请以原仓库为准。

---

## 🎯 本项目适合什么场景

本项目主要面向以下设备和使用场景：

- Android TV 电视
- Android 电视盒子 / TV Box
- 支持遥控器方向键、确认键、返回键、数字键的客厅设备
- 家庭局域网直播播放
- 多套 IPTV 直播源并存，希望统一频道列表的场景
- 与 **[TV-LemonLnch（柠檬桌面）](https://github.com/1921865594/TV-LemonLnch)** 配合，实现桌面级内嵌播放与无缝切换的场景
- 老年人家庭电视使用场景：尽量减少复杂菜单操作，通过遥控器快捷按键直接选台、切台和播放

---

## 🧩 与 [TV-LemonLnch（柠檬桌面）](https://github.com/1921865594/TV-LemonLnch) 配合

本项目可以作为 **[TV-LemonLnch（柠檬桌面）](https://github.com/1921865594/TV-LemonLnch)** 的直播播放能力组成部分使用。

典型组合方式为：

```text
TV-LemonLnch（柠檬桌面）
          │
          │ 桌面级调用 / 关联启动 / 链式启动
          ▼
     Lemon TV IPTV
          │
          ├── 直播源解析
          ├── 多源合并
          ├── 频道去重
          ├── 播放地址择优
          └── Media3 / ExoPlayer 播放
```

### 配合后的使用体验

- 柠檬桌面负责桌面入口、遥控器快捷操作以及应用之间的快速联动。
- Lemon TV 负责 IPTV 直播源解析、频道管理和视频播放。
- 关联启动时通过 `singleTask` 等 Activity 生命周期控制减少重复实例。
- 电视端可通过遥控器快捷键快速进入、切换和返回直播。
- 适合需要“开机即看、少步骤操作”的客厅电视环境。

> 本 README 不对 [TV-LemonLnch](https://github.com/1921865594/TV-LemonLnch) 的具体实现、版本及许可证作额外归属声明；请以该项目自身仓库及许可证文件为准。

---

## ✨ 当前项目主要功能

### 📺 电视端直播播放

- 针对 Android TV 大屏布局优化。
- 支持遥控器方向键、确认键、返回键等操作。
- 支持数字选台。
- 支持频道收藏。
- 支持经典播放面板、快速面板、频道/节目单列表与播放错误提示界面。
- 支持 Android 画中画（PIP）能力及相应页面配置。
- 支持开机广播接收器；是否开机启动由设置项控制。

### 📡 直播源支持

当前源码包含多种解析器：

- M3U / M3U8
- TvBox 格式
- 简单文本直播源
- 默认直播源解析
- 本地导入直播源

直播源可以通过设置或局域网网页端进行管理。

### 🔄 多源合并播放

项目增加了显式的 **“多源合并播放”** 开关：

**关闭时：**

```text
只使用当前直播源
      ↓
当前源的频道列表
      ↓
当前源的播放地址
```

不会为了换台主动搜索其它直播源。

**开启时：**

```text
直播源 A ─┐
直播源 B ─┤
直播源 C ─┼──► 频道名称归一化 / 去重
直播源 D ─┘                │
                           ▼
                    同名频道合并
                           │
                           ▼
                   多播放地址候选池
                           │
                           ▼
                优先选择更稳定/更快线路
```

同名频道原则上只显示一个频道条目，其底层可以携带多条播放 URL。

### 🚀 多源加载与换台优化

- 当前直播源优先加载。
- 已存在的本地缓存优先恢复。
- 其它直播源后台加载，不阻塞首屏。
- 单个直播源加载失败不会拖垮整个频道列表。
- 换台时取消上一频道的播放准备任务。
- 当前 URL 连接超时与读取超时采用较短上限，避免坏地址长时间占用播放器。
- 失败后允许尝试其它候选地址。
- 保存每个 URL 对应的 User-Agent / Referer。
- 根据线路历史表现进行候选线路排序。

### 🧠 冷启动 / 关联启动 / 链式启动优化

针对 Android TV 实际使用中常见的以下启动路径进行了优化：

```text
系统桌面启动
     │
     ▼
LeanbackActivity
     │
     ├── 优先读取本地直播源缓存
     ├── 立即建立 UI / 播放器
     ├── 当前直播源优先准备播放
     └── 其它网络任务后台执行

外部关联启动 / 链式启动
     │
     ▼
singleTask Activity 复用
     │
     └── 避免重复创建播放页面
```

应用级初始化尽量只执行轻量工作，HTTP Server、后台 EPG 等非首屏任务不作为首播阻塞条件。

### 🔔 右上角透明加载提示

启动或直播源后台合并过程中，右上角会显示轻量透明状态提示，例如：

```text
正在加载中，请稍等…
```

或：

```text
正在加载直播源…（2/5）
```

完成后显示：

```text
多源直播源已加载完成，欢迎观看
```

完成提示随后自动隐藏，不占用遥控器焦点，不应影响正常播放。

### 📅 EPG 节目单

- 支持 XML / XML.GZ 节目单。
- 支持多级备用地址。
- 支持从 M3U 元数据中提取相关 UA / EPG 信息。
- EPG 更新在后台进行，尽量避免阻塞直播首播。

### 🌐 局域网网页推送

应用内置 HTTP Server，可在局域网环境下通过网页端：

- 推送直播源地址。
- 上传本地 M3U/TXT 直播源文件。
- 管理直播源名称。
- 管理部分 EPG / 直播源配置。

电视与手机通常需要位于同一局域网。

### 🔗 伴随应用预览播放接口

项目声明了跨进程预览播放 Service 与全屏预览 Activity，提供给配套桌面/启动器进行播放联动。预览 Service 运行在独立 `:preview` 进程，并声明媒体播放前台服务类型；Manifest 同时保留兼容旧组件名的入口。Binder 接口定义位于 `app/src/main/java/com/tv/player/`。

### ⬆️ 应用更新与 ABI 自动匹配

应用内提供版本检查、更新下载进度提示和系统安装器调起流程。更新信息默认从项目 GitHub 最新 Release 获取，并通过 GitHub 加速器配置及自动测速逻辑改善访问成功率。

**GitHub Release 下载会按当前运行进程的 ARM ABI 精确选择 APK：**

| 当前应用进程 | Release 附件名称必须以此结尾 |
|---|---|
| 64 位 ARM | `-arm64-v8a-release.apk` |
| 32 位 ARM | `-armeabi-v7a-release.apk` |

例如，64 位应用会选择 `v1.2-arm64-v8a-release.apk`。Android 6.0 及以上优先使用 `Process.is64Bit()` 判断当前应用进程位数；Android 5.x 使用运行时架构信息和兼容回退判断。若最新 GitHub Release 中没有匹配当前 ABI 的附件，更新解析会报错，不会误下载另一种架构或 universal APK。

**发布 Release 时请遵守附件命名规则：** 每个支持的架构分别上传一个 APK，并保留上述完整后缀。当前工程只构建 `arm64-v8a` 与 `armeabi-v7a`，不生成 universal APK，也不包含 x86 / x86_64 构建产物。

下载完成后由应用调起 Android 系统安装器；最终安装仍由系统和用户确认。GitHub 资产的 ABI 严格匹配由 `GithubGitReleaseParser` 与 `GithubApkAssetMatcher` 实现。

### 🧾 崩溃报告与私有运行日志

应用启动时会初始化 `CrashReporter`，并将日志写入应用私有目录，不需要申请外部存储权限：

```text
<filesDir>/crash-reports/
/data/user/0/com.lemoniptv.lite/files/crash-reports/  # 当前 applicationId 下的常见路径
```

日志能力包括：

- 项目 `Logger` 产生的 DEBUG / INFO / WARN / ERROR 等日志。
- Application 与 Activity 生命周期时间线。
- 未捕获的 Java / Kotlin 线程异常及完整堆栈。
- 崩溃时的应用版本、Android 版本、设备型号、Build fingerprint 和 ABI 信息。
- Android 11（API 30）及以上，在下次启动时读取系统历史进程退出原因；系统提供 trace 时一并保存，可辅助分析 Java 崩溃、Native 崩溃和 ANR。

主要文件包括 `app-YYYY-MM-DD.log`、`crash-latest.txt`、带时间戳的 `crash-*.txt`，以及系统提供 trace 时生成的 `system-trace-*.txt`。单日日志达到 2 MiB 时会进行轮转，并保留有限备份。

**清理策略：每次应用进程启动时，都会删除 `crash-reports` 目录内上一次运行留下的文件和子目录，然后开始记录本次运行日志。** 为了避免退出记录游标被清除，系统退出时间戳标记文件保存在 `filesDir` 根目录。

> 排查问题时，请在复现故障后、再次启动应用前先复制日志；因为下一次启动会按设计清理旧日志。Android 原生信号崩溃不一定能进入 Java 异常处理器，Native 崩溃分析仍依赖 Android 系统历史退出记录、可用 trace 或 logcat。日志目录只记录项目接入的日志，不等同于完整系统 logcat。

---

## 🏗️ 项目技术架构

项目整体以 Kotlin + Jetpack Compose for TV + Media3 为核心。

```text
┌────────────────────────────────────┐
│            Jetpack Compose TV      │
│  Main / Panel / Settings / Dialog  │
└────────────────┬───────────────────┘
                 │
                 ▼
┌────────────────────────────────────┐
│         MainViewModel / State      │
│  UI State / Startup Status / EPG   │
└────────────────┬───────────────────┘
                 │
                 ▼
┌────────────────────────────────────┐
│            IPTV Repository          │
│ Cache / Fetch / Parse / Merge       │
└───────┬─────────────┬──────────────┘
        │             │
        ▼             ▼
   M3U / TvBox     Local Source
   / Text Parser    Repository
        │             │
        └──────┬──────┘
               ▼
        IptvGroupList
               │
               ▼
      Multi-source Merge
       Channel Dedup
       URL Candidate Pool
               │
               ▼
┌────────────────────────────────────┐
│          Media3 / ExoPlayer        │
│ HLS / RTSP / Progressive Media     │
│ Hardware Decoder + FFmpeg Extension│
└────────────────┬───────────────────┘
                 │
                 ▼
              SurfaceView
                 │
                 ▼
             TV 屏幕输出
```

---

## 🔬 多源合并的技术原理

多源合并并不是简单把多个列表直接拼接，而是对频道进行归并。

核心数据模型为：

```kotlin
data class Iptv(
    val name: String = "",
    val channelName: String = "",
    val urlList: List<String> = emptyList(),
    val userAgent: String? = null,
    val referer: String? = null,
    val urlUserAgentMap: Map<String, String> = emptyMap(),
    val urlRefererMap: Map<String, String> = emptyMap(),
)
```

当多个直播源出现相同或可归一化的频道名称时，会形成类似：

```text
CCTV-1
 ├── source-A / url-1
 ├── source-B / url-2
 ├── source-C / url-3
 └── source-D / url-4
```

播放器实际拿到的是一个频道下的多个候选播放地址。

### URL 级请求头

每一个 URL 可以保留自己的：

- User-Agent
- Referer

因此多源合并时不会简单地把某一个源的请求头覆盖其它线路。

---

## 🎬 播放器技术原理

当前项目使用：

- AndroidX Media3 / ExoPlayer
- HLS MediaSource
- RTSP MediaSource
- Progressive MediaSource
- Jellyfin Media3 FFmpeg Decoder

播放器设计重点：

1. 系统硬件解码优先。
2. FFmpeg 作为扩展解码能力，用于补充部分系统不支持的音视频格式。
3. Android 9 TV 设备降低直播首播缓冲深度，缩短坏地址等待时间。
4. 切台时先停止旧 MediaSource，再准备新 MediaSource。
5. 通过播放状态、错误状态和播放历史对候选地址进行处理。
6. SurfaceView 由 UI 持有，切台过程中尽量保持现有 Surface，避免频繁重建渲染目标。

---

## 💾 直播源缓存机制

项目会针对不同远程直播源建立独立缓存，而不是让多个直播源共同覆盖一个缓存文件。

逻辑可以理解为：

```text
source URL
    │
    ▼
SHA-256(source URL)
    │
    ▼
iptv_<hash>.txt
```

这样可以避免：

```text
直播源 A → iptv.txt
直播源 B → 覆盖 iptv.txt
直播源 C → 再覆盖 iptv.txt
```

从而让多源合并能够优先读取已有缓存，改善冷启动速度。

---

## 📱 启动流程设计

启动阶段采用“首屏优先、后台补充”的思路：

```text
Application.onCreate
        │
        ├── 初始化 AppGlobal
        ├── 初始化 SharedPreferences
        └── 后台执行兼容性 TLS 初始化

LeanbackActivity
        │
        ▼
读取当前直播源缓存
        │
        ├── 有缓存 → 立即解析并展示
        │
        └── 无缓存 → 使用内置默认直播源作为兜底
        │
        ▼
播放器初始化
        │
        ▼
优先开始当前频道播放
        │
        └──── 后台加载其它直播源 / EPG / HTTP Server
```

这类设计的目标不是保证所有网络环境都“0 秒出画面”，而是尽量避免由于无关后台任务阻塞直播首播。

---

## 🛠️ 开发环境要求

以下版本来自当前工程的 Gradle 配置文件，不是泛化建议：

| 项目 | 当前配置 |
|---|---|
| 开发工具 | 支持当前 Android Gradle Plugin 的 Android Studio 或兼容 Android IDE |
| Gradle Daemon JDK | **JDK 21**（`gradle/gradle-daemon-jvm.properties` 固定为 21） |
| Android Gradle Plugin | **9.5.0** |
| Gradle Wrapper | **9.6.0** |
| Kotlin | **2.2.10**（Compose Compiler Gradle Plugin / AGP 内置 Kotlin 编译配置） |
| Android SDK Platform | **36**（`compileSdk`） |
| `targetSdk` | **34** |
| `minSdk` | **21**（Android 5.0 及以上） |
| Android NDK | **29.0.14206865**（工程中固定的 NDK 版本） |
| Java / Kotlin 字节码目标 | **JVM 17**（请注意：Gradle Daemon 使用 JDK 21） |
| ABI 输出 | `arm64-v8a`、`armeabi-v7a`；不生成 universal APK |
| UI | Jetpack Compose、AndroidX TV Foundation `1.0.0-alpha10`、TV Material `1.0.0-beta01` |
| 播放器 | AndroidX Media3 **1.5.0**；Jellyfin FFmpeg Decoder **1.5.0+1** |
| 网络 | OkHttp **4.12.0**、AndroidAsync **3.1.0** |
| 序列化 | kotlinx.serialization **1.7.0** |
| Application ID | `com.lemoniptv.lite` |
| Kotlin namespace | `top.yogiczy.mytv` |
| 当前源码版本 | `versionName = 1.2`、`versionCode = 102` |

还需要在 Android SDK Manager 中安装 Android 36 平台和工程指定的 NDK。当前应用没有自有 C/C++ 源码，也没有 CMake 工程；不要因为 `ndkVersion` 配置就额外创建 CMake/Ninja 构建步骤。依赖版本的完整清单以 `gradle/libs.versions.toml` 为准。

关键配置文件：

- `gradle/wrapper/gradle-wrapper.properties`：Gradle 版本。
- `gradle/gradle-daemon-jvm.properties`：Gradle Daemon JDK 版本。
- `gradle/libs.versions.toml`：AGP、Kotlin 和第三方依赖版本。
- `app/build.gradle.kts`：应用 ID、SDK、ABI splits、签名和依赖配置。


---

## 🚀 编译项目

### 1. 获取源码

```bash
git clone https://github.com/1921865594/Lemon-IPTV-v2.git
cd Lemon-IPTV-v2
```

首次构建需要联网下载 Gradle Wrapper、Android Gradle Plugin、Android SDK/NDK 组件和 Maven 依赖。请先在 IDE 中配置 JDK 21 与 Android SDK 36。

### 2. 构建 Debug APK

macOS / Linux / Android IDE 终端：

```bash
./gradlew :app:assembleDebug
```

Windows：

```bat
gradlew.bat :app:assembleDebug
```

当前 ABI Split 配置只生成两个独立 APK，不生成 universal APK：

```text
app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
```

### 3. 构建 Release APK

```bash
./gradlew :app:assembleRelease
```

Release 输出目录：

```text
app/build/outputs/apk/release/
```

构建系统同样只输出 `arm64-v8a` 和 `armeabi-v7a` 两种架构。上传到 GitHub Release 供应用内更新使用时，请分别重命名为带版本号且符合匹配规则的文件，例如：

```text
v1.2-arm64-v8a-release.apk
v1.2-armeabi-v7a-release.apk
```

### 4. 配置 Release 签名

签名读取优先级为环境变量，其次为项目根目录 `key.properties`。环境变量名称：

```text
KEYSTORE
KEYSTORE_PASSWORD
KEY_ALIAS
KEY_PASSWORD
```

也可以在项目根目录创建 `key.properties`：

```properties
storeFile=release-key.jks
storePassword=替换为密钥库密码
keyAlias=替换为密钥别名
keyPassword=替换为密钥密码
```

`storeFile` 相对路径以项目根目录为基准。请勿将真实密钥库、密码或 `key.properties` 提交到公开仓库。

若没有配置完整且有效的正式签名信息，当前 Gradle 脚本会回退使用 Android debug 签名密钥，以便本地执行 `assembleRelease`。**该 APK 仅供本地测试，不适合正式发布；也不能覆盖由另一把正式密钥签名的已安装应用。** 正式发布必须配置并持续使用同一份正式 keystore。

### 5. 运行单元测试

```bash
./gradlew :app:testDebugUnitTest
```

当前包含 GitHub APK ABI 文件名匹配测试，以及 IPTV 线路选择相关单元测试。连接 Android 设备或模拟器后，可按需运行：

```bash
./gradlew :app:connectedDebugAndroidTest
```


---

## ▶️ Android TV 使用建议

首次安装后建议：

1. 保证电视能够正常访问互联网或你配置的 IPTV 源。
2. 进入设置检查当前直播源。
3. 首次使用先关闭“多源合并播放”，确认当前源本身能够稳定播放。
4. 确认单源稳定后，再开启“多源合并播放”。
5. 如果某个直播源经常失效，可以在源管理中删除或替换。
6. Android 9 老设备优先使用硬件解码能力正常的直播源，避免同时加载大量高码率 4K 线路。

---

## 🎮 遥控器使用思路

本项目按照 TV UI 设计，主要操作方式为：

| 按键 | 常见用途 |
|---|---|
| ↑ / ↓ | 频道或列表移动 |
| ← / → | 项目切换 / 播放控制（视当前界面而定） |
| OK / Enter | 确认、播放 |
| Back | 返回 / 关闭面板 |
| 数字键 | 数字选台 |
| Menu | 打开播放/设置相关界面（具体行为依当前页面而定） |

配合 [TV-LemonLnch](https://github.com/1921865594/TV-LemonLnch) 时，可进一步把高频操作集中到桌面快捷入口，实现更少操作步骤的电视使用体验。

---

## 🌐 局域网推送

项目内置 HTTP 服务用于局域网配置和直播源推送。

基本工作模式：

```text
手机 / PC
   │
   │ 同一局域网
   ▼
电视端 Lemon TV HTTP Server
   │
   ├── 获取配置
   ├── 推送直播源 URL
   └── 上传 M3U/TXT 文件
```

请注意：局域网 HTTP 服务默认面向可信家庭网络环境使用，不建议直接暴露到公网。

---

## 🔐 网络与安全说明

为了兼容部分老旧直播源，当前源码包含自定义 TLS 信任兼容逻辑，并存在对部分 HTTPS 证书进行宽松处理的代码路径。

这类机制可以改善部分历史直播源在老设备上的连接兼容性，但会降低 HTTPS 证书校验的安全性。

**不建议：**

- 将该功能用于处理银行、支付、账号登录等敏感业务。
- 将电视端 HTTP 服务直接暴露到公网。
- 在不可信 Wi-Fi 环境下长期使用未知直播源。

---

## 📂 主要源码目录

```text
app/src/main/java/top/yogiczy/mytv/
├── activities/                  # TV / 手机 / 平板 Activity 入口
├── data/
│   ├── entities/                # IPTV、EPG、Git Release 数据模型
│   ├── repositories/
│   │   ├── epg/                 # XML / XML.GZ EPG 获取、解析与缓存
│   │   ├── git/                 # GitHub / Gitee Release 解析
│   │   └── iptv/                # 直播源获取、缓存、探测、合并与解析
│   └── utils/                   # 应用常量与 URL / 网络配置
├── preview/                     # 伴随应用预览播放 Service / Activity
├── ui/
│   ├── screens/leanback/        # Android TV Compose 页面
│   │   ├── classicpanel/        # 经典直播面板
│   │   ├── main/                # 首页、频道与播放状态
│   │   ├── monitor/             # 运行监视界面
│   │   ├── panel/               # 辅助信息面板
│   │   ├── quickpanel/          # 快速面板
│   │   ├── settings/            # 设置页
│   │   ├── update/              # 应用更新
│   │   └── video/               # 播放器 UI / 错误状态
│   └── utils/                   # HTTP Server、GitHub 加速器、SharedPreferences
├── utils/                       # 下载、安装、ABI 识别、日志与崩溃报告
├── AppGlobal.kt                 # 进程级上下文和缓存目录
├── BootReceiver.kt              # 开机广播处理
└── lemonlnchApplication.kt       # Application 初始化入口

app/src/test/                    # JVM 单元测试
app/src/androidTest/              # Android 仪器测试
app/build.gradle.kts             # Android 构建、ABI split、签名配置
```

应用 `applicationId` 为 `com.lemoniptv.lite`，Kotlin namespace 为 `top.yogiczy.mytv`。


---

## 🧪 测试建议

### Android 9 TV 重点测试项目

建议至少覆盖：

```text
[✓] 冷启动
[✓] 开机自启动
[✓] 关联启动
[✓] 链式启动
[✓] 单源播放
[✓] 多源合并
[✓] 同名频道去重
[✓] 同频道备用线路切换
[✓] 快速连续换台
[✓] 播放失败自动换地址
[✓] HTTP / HTTPS 直播源
[✓] HLS
[✓] RTSP
[✓] EPG 后台更新
[✓] 局域网直播源推送
[✓] GitHub 更新检查与 ABI APK 匹配
[✓] 崩溃报告目录启动清理与新日志写入
[✓] 长时间播放
```

尤其建议在低性能 Android 9 TV Box 上测试：

- 连续快速换台。
- 直播源部分失效。
- 多源同时在线与同时离线。
- 冷启动后立即换台。
- 外部应用反复关联启动。
- 播放器后台进入/退出后继续播放。

---

## 📝 二次开发原则

如果继续在本项目上开发，建议保持以下原则：

### 1. 不阻塞首播

网络刷新、EPG、Release 检查、HTTP Server 等任务尽量不要成为首播硬依赖。

### 2. 播放器单实例

避免同一页面同时创建多个 ExoPlayer/Media3 实例，尤其是在 TV 的关联启动场景。

### 3. 所有异步播放任务必须可取消

切台时旧请求必须能够尽快取消，否则很容易出现“上一台一直加载，下一台出不来”的问题。

### 4. 多源逻辑与单源逻辑解耦

关闭多源合并时，不应该偷偷访问其它源，否则会增加启动和换台延迟。

### 5. 直播源是外部不可信输入

解析 M3U / JSON / XML 时应始终假设源内容可能为空、错误、格式异常或包含无效 URL。

---

### 赞赏
<img src="赞赏.png" alt="欢迎赞赏" width="480">

## ⚠️ 免责声明

本项目仅提供 **IPTV 直播播放器及相关技术实现**，不对任何第三方直播源、频道内容、节目版权、服务器稳定性或播放链接的合法性作保证。

### 关于直播源

项目能够加载用户自行配置的 M3U、M3U8、TvBox、TXT 等直播源。直播源属于外部数据，可能发生：

- 地址失效
- 频繁变更
- 地域限制
- 网络限制
- 鉴权过期
- 版权限制
- 服务器停止服务

本项目不保证任何第三方直播源长期可用。

### 关于版权

请仅使用你依法获得访问和播放权利的节目源，并遵守所在国家/地区的法律法规、版权法规和网络使用政策。

### 关于商业用途

未经相关权利人授权，不建议使用本项目从事未经许可的电视节目传播、商业直播分发、收费转播或其它侵犯版权的活动。

### 关于内容

本项目本身不生产第三方直播内容。应用显示的频道名称、EPG 信息、节目内容及播放数据可能全部来自用户配置或第三方服务器。

### 关于第三方项目

本项目基于 `jia070310/lemonTV` 二次开发。上游仓库当前公开页面标注为 Public template，使用 MIT License；上游 README 中描述了其 Android TV IPTV、M3U/TvBox、EPG、收藏、数字选台、局域网推送及 Media3/FFmpeg 等基础能力。

本项目的新增、修改和优化部分不应直接视为上游项目官方功能或官方承诺。

---

## 📄 开源协议与第三方依赖

本项目当前代码仓库保留原始 `LICENSE` 文件，并遵循相应开源许可要求。

主要第三方技术包括：

- Kotlin
- Jetpack Compose / Compose for TV
- AndroidX
- Media3 / ExoPlayer
- Jellyfin Media3 FFmpeg Decoder
- OkHttp
- kotlinx.serialization
- AndroidAsync
- Qrose

具体版本以：

```text
gradle/libs.versions.toml
```

为准。

---

## 🔗 相关项目

- 上游项目：[jia070310/lemonTV](https://github.com/jia070310/lemonTV)
- TV 桌面配套：**[TV-LemonLnch（柠檬桌面）](https://github.com/1921865594/TV-LemonLnch)**

---

## ❤️ 项目定位

> **不是追求功能越多越好，而是让电视真正做到“开机就能看、遥控器就能操作、频道坏了能自己换、老人也能用”。**

本项目更关注客厅电视场景下的稳定性、低操作成本和直播切换体验。

---

<a id="english"></a>

# 🇺🇸 English Documentation

## 📖 Introduction

This project is a **secondary development / customized fork** based on **[jia070310/lemonTV](https://github.com/jia070310/lemonTV)**.

The upstream project is an IPTV live-streaming player designed for **Android TV and TV boxes**, with support for M3U/TvBox sources, EPG, favorites, numeric channel selection, LAN source pushing, TV-oriented interfaces, and Media3/ExoPlayer playback. Its public repository currently identifies itself as a Public template and uses the MIT License. 

This project keeps the core IPTV playback capabilities while focusing on practical improvements for Android TV devices:

- Faster cold start and first-frame playback.
- More robust associated launch and chained launch behavior.
- Multi-source channel aggregation with duplicate-name merging.
- Multiple playback URLs per channel.
- Per-URL User-Agent and Referer handling.
- Faster channel switching with cancellable preparation tasks.
- Automatic fallback to alternative playback URLs.
- Background loading of additional IPTV sources without blocking first playback.
- A lightweight transparent startup/source-loading indicator in the top-right corner.

---

## 🎯 Target Use Cases

Designed primarily for:

- Android TV televisions.
- Android TV boxes / TV Box devices.
- Remote-control based living-room environments.
- Multiple IPTV source configurations.
- Fast channel switching and fault-tolerant playback.
- Integration with **[TV-LemonLnch (Lemon Desktop)](https://github.com/1921865594/TV-LemonLnch)** for desktop-level embedded playback and seamless TV navigation.
- Elderly-friendly household TV usage, where fewer operations and straightforward remote-control navigation are preferred.

---

## 🧩 Integration with [TV-LemonLnch](https://github.com/1921865594/TV-LemonLnch)

The player can be used together with **[TV-LemonLnch (Lemon Desktop)](https://github.com/1921865594/TV-LemonLnch)** as the IPTV playback component.

```text
TV-LemonLnch
     │
     │ Associated launch / chained launch
     ▼
 Lemon TV IPTV
     │
     ├── IPTV source parsing
     ├── Multi-source aggregation
     ├── Channel de-duplication
     ├── URL selection / fallback
     └── Media3 / ExoPlayer playback
```

This combination is intended to provide:

- Fast access from a TV desktop.
- Remote-friendly shortcuts.
- Fewer steps for channel playback.
- A living-room-oriented “turn on and watch” experience.

The exact behavior, version, and license of [TV-LemonLnch](https://github.com/1921865594/TV-LemonLnch) should be verified from that project itself.

---

## ✨ Main Features

### TV-oriented IPTV playback

- Android TV focused UI.
- Remote control navigation.
- Numeric channel selection.
- Favorites.
- Classic and modern playback panels.
- Picture-in-Picture related settings.

### IPTV source support

The current source tree contains parsers for:

- M3U / M3U8
- TvBox
- Simple text sources
- Built-in/default sources
- Local IPTV files

### Multi-source aggregation

With multi-source merging disabled:

```text
Current source only
        ↓
Current source channels
        ↓
Current source URLs
```

With multi-source merging enabled:

```text
Source A ─┐
Source B ─┤
Source C ─┼──► Normalize / merge channel names
Source D ─┘                 │
                           ▼
                    One logical channel
                           │
                           ▼
                 Multiple URL candidates
                           │
                           ▼
                Prefer reliable candidates
```

Channels with the same logical name are represented as one channel where possible, while their playback URLs are aggregated internally.

### Fast switching and fallback

- Cached current source first.
- Background loading of additional sources.
- Failed sources do not stop other sources.
- Old playback preparation is cancelled during channel changes.
- Shorter connection/read timeout limits are used to avoid long waits on broken URLs.
- Alternative URLs can be attempted.
- User-Agent and Referer can be stored per URL.
- Historical playback results can influence URL ordering.

### Cold-start stability

The startup design follows a “first playback first, background work later” strategy:

```text
Application startup
       │
       ▼
Read current IPTV cache
       │
       ├── Cached → parse immediately
       └── No cache → built-in fallback
       │
       ▼
Initialize player
       │
       ▼
Start current channel
       │
       └── Background: other sources / EPG / HTTP server
```

The goal is to avoid unrelated network tasks blocking the first playable frame.

### Transparent startup/source-loading indicator

A lightweight transparent status panel appears in the top-right corner during startup/source loading, for example:

```text
Loading, please wait…
```

or:

```text
Loading IPTV sources… (2/5)
```

After completion:

```text
All IPTV sources loaded. Enjoy watching.
```

The completion message is automatically hidden after a short delay and is designed not to take remote-control focus.

### EPG

- XML / XML.GZ support.
- Multiple fallback endpoints.
- M3U metadata based User-Agent / EPG extraction.
- Background EPG refresh to avoid blocking first playback.

### LAN source pushing

A built-in HTTP server can be used for local network configuration and source pushing, including:

- IPTV URL pushing.
- M3U/TXT file uploading.
- Source name management.
- Related IPTV / EPG configuration.

Keep the service inside a trusted local network and do not expose it directly to the public Internet.

### Companion-app preview playback interface

The manifest exposes a preview playback Service and full-screen preview Activity for companion launcher integration. The preview Service runs in the separate `:preview` process and declares the media-playback foreground-service type. Legacy component entry points are retained for compatibility. Binder interfaces are defined under `app/src/main/java/com/tv/player/`.

### In-app updates and ABI-aware GitHub APK selection

The update screen checks release metadata, displays download progress, and launches the Android package installer after the APK has been downloaded. The default release endpoint is the project's GitHub `releases/latest` API, with configurable GitHub proxy support and retry through proxy re-selection.

For GitHub releases, the parser identifies the ABI of the running ARM application and selects only an asset whose filename ends with the matching suffix:

| Running app process | Required GitHub asset suffix |
|---|---|
| 64-bit ARM | `-arm64-v8a-release.apk` |
| 32-bit ARM | `-armeabi-v7a-release.apk` |

For example, a 64-bit build selects `v1.2-arm64-v8a-release.apk`. Android 6.0+ uses `Process.is64Bit()`; Android 5.x uses runtime architecture information and compatibility fallbacks. If the latest GitHub release does not contain a matching APK, the parser fails explicitly instead of choosing another ABI or a universal APK.

Release maintainers must upload separately named ARM APKs using these suffixes. This project builds `arm64-v8a` and `armeabi-v7a` only; it does not produce universal, x86, or x86_64 APKs. The ABI selection is implemented by `GithubGitReleaseParser` and `GithubApkAssetMatcher`.

### Crash reports and private runtime logs

`CrashReporter` initializes from `Application.onCreate()` and writes to the app-private directory, without requesting shared-storage permission:

```text
<filesDir>/crash-reports/
/data/user/0/com.lemoniptv.lite/files/crash-reports/  # typical path for this applicationId
```

It records messages routed through the project's `Logger`, Application/Activity lifecycle markers, uncaught Java/Kotlin thread exceptions, and device/build/Android/ABI information. On Android 11 (API 30)+, the next startup also queries historical process-exit information; when Android supplies a trace, it is saved for investigating Java crashes, native crashes, or ANRs.

Typical files include `app-YYYY-MM-DD.log`, `crash-latest.txt`, timestamped `crash-*.txt`, and optional `system-trace-*.txt` files. Daily logs rotate at 2 MiB with a limited number of backups.

**At every new app-process startup, all files and subdirectories left in `crash-reports` by the previous run are deleted before fresh logging begins.** The process-exit timestamp cursor is stored separately in the parent `filesDir` so that cleanup does not reset it.

> Copy logs after reproducing an issue and before starting the app again, because the next startup intentionally clears the previous log directory. Native signal crashes do not always reach the Java uncaught-exception handler; diagnosis may require Android's historical exit records, an available system trace, or logcat. These files are not a complete copy of system logcat.

---

## 🏗️ Technical Architecture

```text
Jetpack Compose for TV
        │
        ▼
MainViewModel / UI State
        │
        ▼
IPTV Repository
  ├── Cache
  ├── Fetch
  ├── Parse
  └── Merge
        │
        ├── M3U / TvBox / Text Parser
        └── Local Source Repository
        │
        ▼
IptvGroupList
        │
        ▼
Multi-source Merge
Channel De-duplication
URL Candidate Pool
        │
        ▼
Media3 / ExoPlayer
  ├── HLS
  ├── RTSP
  └── Progressive Media
        │
        ▼
SurfaceView / TV Output
```

### Player stack

The current project uses:

- AndroidX Media3 / ExoPlayer 1.5.0
- HLS MediaSource
- RTSP MediaSource
- ProgressiveMediaSource
- Jellyfin Media3 FFmpeg Decoder

The player uses the AndroidX Media3 decoder stack and includes the Jellyfin FFmpeg extension as an additional decoder path for supported formats not handled by the device decoder stack.

---

## 💾 IPTV Cache Design

Remote IPTV sources use separate cache files derived from a SHA-256 digest of the source URL:

```text
source URL
   ↓
SHA-256(source URL)
   ↓
iptv_<hash>.txt
```

This prevents multiple sources from overwriting a single shared `iptv.txt` cache and allows startup logic to recover previously loaded sources independently.

---

## 🛠️ Development Environment

The following versions are read from the current project configuration:

| Component | Current configuration |
|---|---|
| IDE | Android Studio or a compatible Android IDE supporting the configured AGP |
| Gradle daemon JDK | **JDK 21** (`gradle/gradle-daemon-jvm.properties`) |
| Android Gradle Plugin | **9.5.0** |
| Gradle Wrapper | **9.6.0** |
| Kotlin | **2.2.10** |
| Android SDK Platform | **36** (`compileSdk`) |
| `targetSdk` | **34** |
| `minSdk` | **21** (Android 5.0+) |
| Android NDK | **29.0.14206865** |
| Java / Kotlin bytecode target | **JVM 17**; the Gradle daemon itself runs on JDK 21 |
| APK ABIs | `arm64-v8a` and `armeabi-v7a`; no universal APK |
| Compose for TV | TV Foundation `1.0.0-alpha10`, TV Material `1.0.0-beta01` |
| Media3 | **1.5.0** |
| Jellyfin FFmpeg decoder | **1.5.0+1** |
| Networking | OkHttp **4.12.0**, AndroidAsync **3.1.0** |
| Serialization | kotlinx.serialization **1.7.0** |
| Application ID | `com.lemoniptv.lite` |
| Kotlin namespace | `top.yogiczy.mytv` |
| Current source version | `versionName = 1.2`, `versionCode = 102` |

Install Android SDK Platform 36 and the pinned NDK in the SDK Manager. The application has no project-owned C/C++ sources or CMake project; do not add a CMake/Ninja build step. The full dependency version catalog is `gradle/libs.versions.toml`.

Key configuration files:

- `gradle/wrapper/gradle-wrapper.properties`: Gradle version.
- `gradle/gradle-daemon-jvm.properties`: Gradle daemon JDK version.
- `gradle/libs.versions.toml`: AGP, Kotlin and dependency versions.
- `app/build.gradle.kts`: application ID, SDK levels, ABI splits, signing and dependencies.


---

## 🚀 Build

### 1. Clone the repository

```bash
git clone https://github.com/1921865594/Lemon-IPTV-v2.git
cd Lemon-IPTV-v2
```

The first build needs network access to download the Gradle distribution, Android Gradle Plugin, SDK/NDK components and Maven dependencies. Configure JDK 21 and Android SDK Platform 36 before building.

### 2. Debug APKs

macOS / Linux / Android IDE terminal:

```bash
./gradlew :app:assembleDebug
```

Windows:

```bat
gradlew.bat :app:assembleDebug
```

The ABI split configuration creates two separate APKs and no universal APK:

```text
app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
```

### 3. Release APKs

```bash
./gradlew :app:assembleRelease
```

Release outputs are placed under `app/build/outputs/apk/release/`. The same two ARM ABIs are built. Before uploading APKs to GitHub Releases for in-app updates, name them with the required suffixes, for example:

```text
v1.2-arm64-v8a-release.apk
v1.2-armeabi-v7a-release.apk
```

### 4. Release signing

Signing values are read from environment variables first, then from `key.properties` in the project root. Supported environment variables:

```text
KEYSTORE
KEYSTORE_PASSWORD
KEY_ALIAS
KEY_PASSWORD
```

Alternatively, create `key.properties`:

```properties
storeFile=release-key.jks
storePassword=replace-with-keystore-password
keyAlias=replace-with-key-alias
keyPassword=replace-with-key-password
```

Relative `storeFile` paths are resolved from the project root. Do not commit a real keystore, passwords or `key.properties` to a public repository.

When no complete valid production signing configuration is found, the Gradle script falls back to the Android debug signing key so that local `assembleRelease` builds can still complete. **This fallback APK is for local testing only. It must not be published as a production release and cannot update an installation signed with a different production key.** Production distribution must use the same production keystore consistently.

### 5. Unit and instrumentation tests

Run JVM unit tests:

```bash
./gradlew :app:testDebugUnitTest
```

Current unit tests include GitHub APK ABI filename matching and IPTV line-selection behavior. With an Android device or emulator connected, instrumentation tests can be run with:

```bash
./gradlew :app:connectedDebugAndroidTest
```


---

## 🧪 Recommended Android 9 TV Test Matrix

At minimum, verify:

```text
[✓] Cold start
[✓] Boot launch
[✓] Associated launch
[✓] Chained launch
[✓] Single-source playback
[✓] Multi-source aggregation
[✓] Duplicate channel merging
[✓] Alternative URL fallback
[✓] Rapid channel switching
[✓] HTTP / HTTPS sources
[✓] HLS
[✓] RTSP
[✓] Background EPG refresh
[✓] LAN source pushing
[✓] GitHub update and ABI-specific APK selection
[✓] Crash-report cleanup and fresh log creation
[✓] Long-duration playback
```

Pay special attention to low-performance Android 9 TV boxes when testing rapid source switching and multiple high-bitrate streams.

---

## 🔐 Security Notes

For compatibility with legacy IPTV endpoints, the current source contains a relaxed TLS trust compatibility path. This can improve connectivity to broken/legacy HTTPS endpoints but weakens certificate validation.

Do not reuse this network trust configuration for banking, payment, authentication, or other security-sensitive traffic.

Likewise, the embedded LAN HTTP server should normally stay inside a trusted home network.

---

## ⚠️ Disclaimer

This project provides an **IPTV playback client and related technical implementation only**. It does not guarantee the availability, legality, copyright status, or long-term stability of any third-party IPTV source.

Users are responsible for the IPTV URLs and content they configure and should comply with applicable laws, regulations, and copyright requirements.

This project does not create or redistribute third-party live content by itself. Channel names, EPG metadata, URLs, and playback content may come from user-provided or third-party services.

The project is a secondary development based on `jia070310/lemonTV`; its additional features, modifications, and stability goals should not be interpreted as official features or guarantees from the upstream project. 

---

## 📄 License

The repository retains the original `LICENSE` file and the corresponding open-source licensing requirements.

See also:

- [Upstream lemonTV](https://github.com/jia070310/lemonTV)
- `LICENSE`
- `gradle/libs.versions.toml`

---

## ❤️ Project Philosophy

> **Turn on the TV, start watching, use the remote, and recover from bad streams automatically.**

The project prioritizes stability, low interaction cost, and practical IPTV switching behavior for real-world Android TV living-room environments.

---

<div align="center">

🍋 **Lemon TV IPTV — Simple TV, simple playback.**

</div>
