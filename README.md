# Mori Reader

**简体中文** | [English](README.en.md)

安卓上的 Markdown / Mermaid 阅读器。打开一个文件夹，按原有结构阅读，并记住每篇读到哪一段。

**[下载最新版 APK](https://github.com/SolAEcho/Mori-Reader/releases/latest)** · 需要 Android 11 或更高版本

## 功能

- **按文件夹浏览**：保留原有目录结构，支持 `.` 开头的隐藏文件夹，可以添加多个书库。
- **记住阅读位置**：以段落为准，文稿改名或移动后仍能接着读。
- **完整渲染**：表格、公式（KaTeX）、代码高亮、Mermaid 图，以及常用 Obsidian 语法（双链、嵌入、提示块、高亮、标签、脚注）。
- **查看器**：点开表格、图片、图表、代码或公式，全屏缩放、拖动、旋转。锁定竖屏时也能横着看宽表格。
- **WebDAV 同步**：把服务器上的文件夹单向同步到手机，断网也能读。
- **搜索**：同时查文件名和正文，点结果跳到对应位置。
- **阅读外观**：白、纸张、黑三套主题，字号、行距、页边距可调，内置思源宋体。
- **从其他应用打开**：在文件管理器等应用里用 Mori Reader 打开单个文件。

支持的格式：`.md` `.markdown` `.mmd` `.mermaid`，以及 `.txt` `.csv` `.tsv` `.svg` `.png` `.jpg` `.webp` `.gif`。后一组默认不列在文件树里，可在"设置"中打开。

## 安装和使用

1. 在 [Releases](https://github.com/SolAEcho/Mori-Reader/releases/latest) 下载 APK，在手机上打开并安装。系统可能会要求允许安装未知来源的应用。
2. 打开"书库"，添加手机上的文件夹，或填写 WebDAV 服务器的地址和账号。
3. 选一篇文稿开始阅读。点一下屏幕，可以显示或隐藏上下栏。

## 权限与隐私

- **只读**：不会修改你的文件，也不会向 WebDAV 服务器写入任何内容。
- **所有文件访问权限**：只用于读取手机上的文件夹，包括隐藏文件夹。只用 WebDAV 或从其他应用打开文件时，不需要这个权限。
- **网络**：用于 WebDAV 同步和加载文稿里的联网图片。联网图片可以在"设置"中关闭。
- **密码**：WebDAV 密码加密后保存在手机上，不参与系统备份。

阅读位置只保存在本机，不会在设备之间同步。

## 开发

- 方案：[docs/technical-plan.md](docs/technical-plan.md)
- 术语：[GLOSSARY.md](GLOSSARY.md)
- 决策记录：[docs/adr/](docs/adr/)

### 准备

需要 JDK 17、Node 22 以上和 Android SDK。SDK 路径写在根目录的 `local.properties`（Android Studio 打开工程时会自动生成）。

```powershell
cd reader-web; npm ci; cd ..
```

### 常用命令

| 目的 | 命令 |
|---|---|
| 安装调试版到手机 | `.\gradlew installDebug` |
| 构建正式版 | `.\gradlew assembleRelease`，APK 在 `app/build/outputs/apk/release/` |
| 原生单元测试 | `.\gradlew testDebugUnitTest` |
| 在浏览器里调正文 | `cd reader-web; npm run dev`，打开 <http://127.0.0.1:5173/> |
| 正文单元测试 | `cd reader-web; npm test` |
| 正文浏览器测试与截图 | `cd reader-web; npm run e2e`，截图在 `test-results/` |

adb 在 SDK 的 `platform-tools` 目录里。

### 正式版签名

密钥和密码在仓库之外：`C:\Users\<用户名>\.mori-reader\` 里的 `mori-reader.jks` 和 `keystore.properties`。**请备份整个文件夹**，丢失后新版本无法覆盖安装，只能卸载重装。没有这个文件夹时，构建出的正式版没有签名，不能安装。

发布新版本前，把 `app/build.gradle.kts` 里的 `versionCode` 加 1，并更新 `versionName`。

### 手机直接使用电脑上的正文网页

1. 运行 `npm run dev` 和 `adb reverse tcp:5173 tcp:5173`。
2. 在调试版的"设置"里打开"使用电脑上的正文网页"，再打开一篇文稿。

之后改 `reader-web/src` 会立即刷新。用电脑 Chrome 打开 `chrome://inspect` 可以检查手机里的页面。

### 改颜色

只改 `design/tokens.json`，再运行 `cd reader-web; npm run tokens`，会同时更新 CSS 和 Kotlin。

## 许可证

本项目使用 [MIT 许可证](LICENSE)。内置的第三方软件和字体遵循各自的许可证，可在应用的"设置"→"开源许可"中查看。
