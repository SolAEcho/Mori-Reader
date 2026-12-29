# 不可信内容

<script>window.__pwned = 1</script>
<img src="x" onerror="window.__pwned = 2">
<a href="javascript:window.__pwned=3">点我</a>
<iframe src="https://example.com"></iframe>
<div style="position:fixed;inset:0;background:red">覆盖全屏</div>

正文应该照常显示。
