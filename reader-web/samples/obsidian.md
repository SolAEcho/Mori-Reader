---
tags: [示例]
---

# Obsidian 语法

链接到 [[wide-table]]、[[basic|另一篇的别名]]、[[basic#二、图片和代码]]，以及不存在的 [[没有这篇]]。本篇内跳转：[[#公式]]。

这里有 ==高亮的文字==、#标签 和 #设计/排版，但 #123 不是标签。%%这句注释不应该出现%%

%%
整段注释
也不应该出现
%%

> [!note] 自定义标题
> 提示块的内容，可以有 **加粗**。

> [!warning]
> 没有写标题时使用默认名称。

> [!tip]- 折叠的提示块
> 展开后才看得到。

![[hill.svg|200]]

![[wide-table]]

![[basic#三、小表格]]

一段可以被引用的文字。 ^mark1

跳到 [[#^mark1]]。

## 公式

行内公式 $e^{i\pi} + 1 = 0$，价格 $5 和 $10 不是公式。

$$
\int_{-\infty}^{\infty} e^{-x^2}\,dx = \sqrt{\pi}
$$

$$\sum_{n=1}^{\infty} \frac{1}{n^2} = \frac{\pi^2}{6} \quad\text{以及一个很长的式子}\quad a_1 + a_2 + a_3 + a_4 + a_5 + a_6 + a_7 + a_8 + a_9 + a_{10} = S$$

写错的公式：$\frac{1$

## 图表

```mermaid
flowchart LR
  A[打开书库] --> B{上次读到哪里}
  B -->|有记录| C[回到原来的段落]
  B -->|没有| D[从头开始]
```

```mermaid
sequenceDiagram
  手机->>服务器: 列出文件
  服务器-->>手机: 清单和 ETag
  Note over 手机: 只下载有变化的
```

写错的图：

```mermaid
flowchart LR
  A --> 
  ]]
```

```python
def read(path: str) -> str:
    """读取文件"""
    return open(path, encoding="utf-8").read()  # 一行比较长的注释，用来检查换行按钮是否有效
```
