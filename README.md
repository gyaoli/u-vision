<div align="center">
  <img src="app/src/main/res/drawable-nodpi/u_vision_icon.png" width="112" height="112" alt="U视界 Logo" />
  <h1>U视界 (U-Vision)</h1>
  <p><strong>专为 Android TV 打造的本地 U 盘离线私人影院</strong></p>
  <p>插上 U 盘即看 · 原生底层直读 FAT32 / exFAT / NTFS · 遥控器极简直操 · 无广告无后台</p>
  <p>
    <img src="https://img.shields.io/badge/Platform-Android%20TV-3DDC84?style=flat-square&logo=android" alt="Android TV" />
    <img src="https://img.shields.io/badge/API-24%2B%20(Android%207.0--16)-blue?style=flat-square" alt="API 24+" />
    <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat-square&logo=kotlin" alt="Kotlin" />
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Player-Media3%20ExoPlayer-FF6F00?style=flat-square" alt="Media3 ExoPlayer" />
  </p>
</div>

---

## 开发初衷

我女儿 2 岁，平时喜欢在电视上看 **SSS（Super Simple Songs）**、**《波西和皮普》** 等启蒙动画，但又不想让她看太久。平时控制着观看时间，每次在电视视频平台充了会员没看几次就过期了，实在不太划算；再加上在线平台经常有广告和推荐分流，于是干脆把动画拷贝进 U 盘，自己开发了这款纯净、无广告、插上 U 盘就能用的电视本地播放器 **U视界**，也希望分享给有同样需求的家庭使用。

---

## 项目简介

**U视界** 是一款面向智能电视与电视盒子（Android 7.0 及以上，已针对海信 VIDAA TV 等高版本受限 ROM 深度适配）的本地 U 盘影视播放器。

针对国产智能电视在 Android 11–16 下常见的「关闭全部文件访问权限开关」「不索引外接 U 盘媒体库」「`DocumentsUI` 遥控器无法选中目录」等痛点，U视界在常规系统读取之外，**内置了基于 USB Host 的只读 `exFAT` / `NTFS` / `FAT32` 底层直读驱动**，插上 U 盘并一次授权后即可直接扫描播放，彻底摆脱系统文件选择器限制。

---

## 核心特性

### 1. 多层级 U 盘直读（兼容 FAT32 / exFAT / NTFS）
- **四级兼容扫描策略**：优先尝试系统直读与 `MediaStore` / 已授权 `SAF` 目录；在受限电视系统上自动无缝切换至 **USB Host 底层直读**。
- **自研只读文件系统扩展**：在 `libaums`（FAT32）基础上扩展实现了只读 **exFAT**（`ExFatFileSystem`）与 **NTFS**（`NtfsFileSystem`，支持 Resident / Non-Resident Data Runs 与 `$INDEX_ALLOCATION`）驱动，支持 GPT / MBR 分区表与中文长文件名。
- **智能跳过引导分区**：自动识别并跳过双分区 U 盘中的 `EFI` / `ESP` 引导分区，直达主数据分区。
- **持久授权记忆**：通过 `USB_DEVICE_ATTACHED` 过滤器声明支持系统勾选「默认情况下用于该 USB 设备」，一次授权长期免弹窗。

### 2. 专为电视大屏设计的双栏片库
- **双栏遥控聚焦布局**：左侧目录树 + 右侧 `16:9` 横屏封面墙（自适应 3–5 列），方向键焦点导航清晰跟手，不跳焦、不遮挡。
- **按展示顺序分批生成封面**：后台使用 32 KB 预读缓冲 + 5 级独立容错抽帧，按当前界面展示顺序**每批 4 部（1 整行）**节流生成封面并原子写入缓存，播放期间自动暂停让路，片源再多也不卡顿。
- **智能片名与剧集识别**：自动清洗文件名中的分辨率/编码标签（`4K UHD`、`1080P`、`HEVC`、`DV / HDR` 等），识别剧集角标（如 `第 01 集`、`S01E01`），支持自然排序、片名及拼音首字母搜索。
- **6 套护眼暗调主题**：内置「幕夜银霜」「暖灰琥珀」「松烟墨绿」「暮光石板」「霓虹星海」「星耀紫霞」，实时切换并持久化保存。

### 3. 沉浸式全屏播放器
- **遥控器直操优先**：进入播放默认纯全屏，无需先呼出菜单：
  - **左右键**：直接快进 / 后退 `10 秒`，支持**连按或长按连续累加**，底部弹出轻量进度预览条。
  - **上下键**：直接切换 **上一集 / 下一集**。
  - **确认键 / 菜单键**：暂停并呼出底部控制 console。
- **无缝自动连播与防卡死**：整列剧集预加载实现快速切集，内置片尾 1.2 秒硬解停滞看门狗与尾帧容错，确保每集播完都能稳定自动续播下一集。
- **一键画质预设（自动记住）**：提供 `原画` / `影院柔和` / `护眼暖色` / `夜间低亮` 4 档一键调节，改善部分电视背光过亮刺眼问题，切换后自动记住无需重复设置。
- **断点续播与外挂字幕**：自动记录播放进度（首页支持一键继续观看），支持同目录同名字幕自动挂载（`.srt` / `.ass` / `.ssa` / `.vtt`）以及倍速、画面比例切换。

---

## 电视遥控器按键说明

| 界面 | 按键 | 功能 |
| :--- | :--- | :--- |
| **片库首页** | `上 / 下 / 左 / 右` | 在左侧目录、顶部搜索框、右侧封面墙之间移动焦点 |
| **片库首页** | `确认 (OK)` | 进入目录 / 播放影片 |
| **片库首页** | `返回` | 从右侧封面墙快速回到左侧当前选中目录 |
| **全屏播放** | `左 / 右`（支持连按/长按） | 快退 / 快进 10 秒（连续累加目标进度） |
| **全屏播放** | `上 / 下` | 切换 上一集 / 下一集 |
| **全屏播放** | `确认 (OK)` | 暂停 / 继续播放（暂停时呼出控制栏：画质预设、倍速、画面比例） |
| **全屏播放** | `菜单` | 手动显隐播放控制栏 |
| **全屏播放** | `返回` | 保存当前观看进度并退出播放 |

---

## 技术栈

- **语言与架构**：Kotlin + MVVM + Coroutines / Flow
- **UI 框架**：Jetpack Compose + Material 3（TV 焦点与 `BringIntoViewSpec` 定制）
- **视频播放**：AndroidX Media3 (`media3-exoplayer` / `media3-ui` `1.6.1`) + 自定义 `UsbRawDataSourceFactory`
- **USB 底层存储**：`me.jahnen.libaums:core:0.10.0` + 自研只读 `ExFatFileSystem` / `NtfsFileSystem`
- **数据持久化**：Room (`2.7.0`) + DataStore Preferences (`1.1.7`)
- **图片加载**：Coil Compose (`2.7.0`)

---

## 目录结构

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # 沉浸式边到边入口 Activity
├── data/
│   ├── local/                       # Room 数据库、DAO、断点记忆与偏好存储
│   ├── model/                       # 媒体文件、U 盘信息、画质预设等数据模型
│   ├── repository/                  # MediaRepository（多级扫描调度与分批抓帧）
│   └── usb/
│       ├── fs/                      # 自研只读 ExFatFileSystem / NtfsFileSystem / UsbBlockReader
│       ├── UsbRawHostManager.kt     # USB Host 设备管理、分区解析与视频抽帧
│       ├── LibaumsUsbDataSource.kt  # 面向 Media3 的 usbraw:// 自定义 DataSource
│       ├── UsbStorageMonitor.kt     # 热插拔与挂载状态监听
│       ├── UsbMediaScanner.kt       # 文件/SAF/MediaStore 扫描与封面解析
│       └── MediaFilenameParser.kt   # 片名清洗、分辨率/编码/剧集解析
└── ui/
    ├── CinemaViewModel.kt           # 片库状态管理与播放会话控制
    ├── StarCineTvApp.kt             # 应用根容器、权限弹窗与悬浮胶囊提示
    ├── components/                  # 海报卡片、骨架屏与焦点组件
    ├── screens/                     # TvLibraryScreen（双栏片库）与 VideoPlayerScreen（播放器）
    └── theme/                       # 6 套暗调电视主题配色与字体排版
```

---

## 构建与安装

### 环境要求
- **JDK**：JDK 21
- **Android SDK**：`compileSdk = 36`（minor `1`），`minSdk = 24`，`targetSdk = 36`
- **Gradle**：9.3.1 / AGP 9.1.1

### 方式一：使用 Android Studio
1. 克隆仓库并在 Android Studio 中打开项目根目录。
2. 如需配置局部环境变量，可参考 `.env.example`（常规本地 USB 播放无需 API Key）。
3. 在 `Build -> Build Bundle(s) / APK(s)` 中选择构建 Debug 或 Release APK。

### 方式二：使用本地打包脚本（Windows）
项目根目录附带了 [`build_apk.ps1`](build_apk.ps1) 与 [`build_apk.bat`](build_apk.bat)，默认输出开启 R8 混淆瘦身的 Release APK：

```powershell
# 默认构建 Release APK（app/build/outputs/apk/release/app-release.apk）
powershell -NoProfile -ExecutionPolicy Bypass -File .\build_apk.ps1

# 构建 Debug APK
powershell -NoProfile -ExecutionPolicy Bypass -File .\build_apk.ps1 -DebugBuild
```

> **提示**：首次将 APK 安装到电视并插上 U 盘后，在系统弹出的 USB 权限确认框中勾选 **「默认情况下用于该 USB 设备」** 并点击确定，后续启动与插拔均会自动读取，无需再次授权。

---

## 致谢

- [AndroidX Media3](https://github.com/androidx/media)
- [libaums](https://github.com/magnusja/libaums)
- [Jetpack Compose](https://developer.android.com/jetpack/compose) & [Coil](https://github.com/coil-kt/coil)
