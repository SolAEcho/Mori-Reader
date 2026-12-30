# 原生外壳加 WebView 正文

文件树、底栏、设置和同步用 Kotlin 与 Jetpack Compose 编写，文稿正文由内置网页在 WebView 中渲染。Mermaid 只能在浏览器环境中运行，公式、代码高亮和复杂表格也以网页生态最成熟；正文页因此还能脱离手机，直接在电脑浏览器里开发。代价是要维护两套技术，并在原生与网页之间同步主题、进度和手势。

## Considered Options

- **整个 App 用网页编写（Capacitor）**：界面都能在浏览器中调试，但文件权限和同步仍需自写原生插件，列表与手势的手感较弱。
- **Flutter**：Mermaid 仍要嵌入 WebView，还会多引入一门语言。
