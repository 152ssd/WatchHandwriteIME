# 腕上手写 · WatchHandwriteIME

> 专为 **Android / Wear OS 智能手表** 打造的系统级 **云端神经网络 + 本地离线双引擎** 中文手写输入法，原生提供 **圆屏版（Round）** 与 **方屏版（Square）** 双版本。纯 Java 原生编写（全架构通用，无 SO 兼容问题），免谷歌框架（GMS），安装包不到 1 MB。

[![Platform](https://img.shields.io/badge/Android-5.0%20~%2015-3DDC84?logo=android)](#)
[![Wear OS](https://img.shields.io/badge/Watch-圆屏%20%2F%20方屏全适配-4F8BFF)](#)
[![Engine](https://img.shields.io/badge/Recognition-云端%20%2B%20离线双引擎-10B981)](#)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

---

## 📦 下载安装（圆屏版 / 方屏版）

请前往右侧 **[Releases](https://github.com/152ssd/WatchHandwriteIME/releases)** 按你的手表屏幕形状选择对应安装包：

| 版本 | 文件名 | 适用设备 | 界面特点 |
| :--- | :--- | :--- | :--- |
| **圆屏专用版** | `WatchHandwriteIME-v1.2.0-round.apk` | OPPO Watch 圆形系列、Wear OS 圆表、三星 Galaxy Watch、小米圆表、TicWatch 等 | 4 段式圆屏弦长安全排布（预览条 + 候选条 + 大手写板 + 底部四键），边缘防裁切 |
| **方屏专用版** | `WatchHandwriteIME-v1.2.0-square.apk` | OPPO Watch 方形系列、Redmi / 各类方形安卓手表、安卓手机/平板 | 智能匹配方表高度与全宽画板，书写面积更大，手机端自动收拢为半屏输入法 |

---

## ✨ 核心功能

- **云端 + 离线双引擎汉字识别**
  - **本地离线毫秒级出字**：内置 MakeMeAHanzi（9,500+ 汉字）与 HanziLookup（15,600+ 变体）双笔画库，完全断网也能离线写字。
  - **联网云端深度学习识别（可一键开关）**：支持连笔草书、倒插笔、多字连写与上下文纠错；自动优选并记住最快线路（中国大陆直连 `www.google.cn` / 海外自动切换 `inputtools.google.com`），免 GMS、免 API Key。
  - 左上角点 **`云✓ / 离线`** 可随时切换联网或纯离线模式，断网自动无缝回退离线识别。
- **手表小屏防断笔触控优化**
  - 屏蔽 Android 10+ 边缘左滑返回手势（`setSystemGestureExclusionRects`），横笔画从最左侧起笔不断触、不误退。
  - 完整采集触控屏硬件历史采样点（`MotionEvent.getHistorySize()`），锁定主触控指防止边缘误触，曲线顺滑跟手。
- **顺手的高效输入体验**
  - **停顿自动上屏**（0.6s / 0.85s / 1.25s / 手动四档可调）+ 写完后智能联想常用后续字与标点。
  - **表冠左右选字**：支持旋转表冠左右滚动候选栏。
  - **单笔撤回**：有笔画时点 `⌫` 撤回上一笔，无笔画时删字、长按批量删除。
  - **内置紧凑键盘**：点左下角 **`英数`** 一键切换 `123 / 数学符号` 与 `ABC 英文` 键盘；**长按 `英数 / 手写`** 可直接弹出系统输入法切换器。
  - **确认键精准行为**：点右下角蓝色 **`完成 / 发送 / 搜索`** 直接确认提交并收起键盘，不会在多行输入框里误输出空格或换行。

---

## 🛠️ 安装与启用方法

### 方式一：ADB 一键安装并设为默认输入法（推荐）
部分智能手表系统隐藏了“管理输入法”设置页，用以下 3 条命令可直接安装、启用并设为默认（以圆屏版为例，方屏手表请换 `-square.apk`）：

```powershell
adb install -r WatchHandwriteIME-v1.2.0-round.apk
adb shell ime enable com.watchhw.ime/.WatchHandwriteService
adb shell ime set com.watchhw.ime/.WatchHandwriteService
```

> 随时切回系统原输入法：在键盘左下角 **长按「英数 / 手写」** 弹出切换框，或打开桌面上的「腕上手写」图标点「切换当前输入法」。

### 方式二：手机推送安装
使用 **Wear Installer 2** / **Bugjaeger** / **甲壳虫 ADB 助手** 推送安装 APK，并在手表「设置 → 系统 → 输入法」或通过 ADB 启用即可。

---

## 🔨 从源码编译

需要 JDK 17+ 与 Android SDK（设置 `JAVA_HOME`、`ANDROID_HOME`）：

```powershell
# 自动自适应版（默认）
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1

# 编译圆屏专用版 / 方屏专用版
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1 -ScreenVariant round
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1 -ScreenVariant square
```

---

## ⌚ 同系列智能手表开源应用

- 📖 **[WatchTxtReader（表阅 TXT）](https://github.com/152ssd/WatchTxtReader)** — 本地 TXT/EPUB/MD 阅读器与文件管理
- 🤖 **[WatchDeepSeek（腕上 DS）](https://github.com/152ssd/WatchDeepSeek)** — 手表端通用 AI 客户端
- ✍️ **[WatchHandwriteIME（腕上手写）](https://github.com/152ssd/WatchHandwriteIME)** — 手表端云端+离线双引擎中文手写输入法

## 📄 开源协议与致谢

- 本项目原创输入法源码基于 [MIT License](LICENSE) 开源。
- 内置离线汉字笔画数据源自开源项目 MakeMeAHanzi 与 HanziLookup，详细协议说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
