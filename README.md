# Mori Reader

安卓上的 Markdown / Mermaid 阅读器。只读、按文件夹浏览、记住每篇读到哪一段。

- 方案：[docs/technical-plan.md](docs/technical-plan.md)
- 术语：[GLOSSARY.md](GLOSSARY.md)
- 决策记录：[docs/adr/](docs/adr/)

当前进度：四步都已完成，两台手机上的完整测试还没做。

## 准备

需要 JDK 17、Node 22 以上和 Android SDK。SDK 路径写在根目录的 `local.properties`（Android Studio 打开工程时会自动生成）。

```powershell
cd reader-web; npm ci; cd ..
```

## 常用命令

| 目的 | 命令 |
|---|---|
| 安装调试版到手机 | `.\gradlew installDebug` |
| 构建正式版 | `.\gradlew assembleRelease`，APK 在 `app/build/outputs/apk/release/` |
| 原生单元测试 | `.\gradlew testDebugUnitTest` |
| 在浏览器里调正文 | `cd reader-web; npm run dev`，打开 <http://127.0.0.1:5173/> |
| 正文单元测试 | `cd reader-web; npm test` |
| 正文浏览器测试与截图 | `cd reader-web; npm run e2e`，截图在 `test-results/` |

adb 在 SDK 的 `platform-tools` 目录里。

## 正式版签名

密钥和密码在仓库之外：`C:\Users\<用户名>\.mori-reader\` 里的 `mori-reader.jks` 和 `keystore.properties`。**请备份整个文件夹**，丢失后新版本无法覆盖安装，只能卸载重装。没有这个文件夹时，构建出的正式版没有签名，不能安装。

发布新版本前，把 `app/build.gradle.kts` 里的 `versionCode` 加 1。

## 手机直接使用电脑上的正文网页

1. 运行 `npm run dev` 和 `adb reverse tcp:5173 tcp:5173`。
2. 在调试版的"设置"里打开"使用电脑上的正文网页"，再打开一篇文稿。

之后改 `reader-web/src` 会立即刷新。用电脑 Chrome 打开 `chrome://inspect` 可以检查手机里的页面。

## 改颜色

只改 `design/tokens.json`，再运行 `cd reader-web; npm run tokens`，会同时更新 CSS 和 Kotlin。
