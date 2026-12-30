# 各种图表

```mermaid
sequenceDiagram
  autonumber
  手机->>服务器: 列出文件
  loop 每个文件
    服务器-->>手机: 内容
  end
```

```mermaid
classDiagram
  class 书库 { +名称 +路径 }
  class 文稿 { +标题 +位置 }
  书库 "1" --> "*" 文稿
```

```mermaid
stateDiagram-v2
  [*] --> 未读
  未读 --> 在读
  在读 --> 读完
  读完 --> [*]
```

```mermaid
gantt
  title 计划
  dateFormat YYYY-MM-DD
  section 开发
  能读 :a, 2026-12-01, 5d
  好读 :b, after a, 6d
```

```mermaid
pie title 文件类型
  "md" : 359
  "png" : 502
  "mmd" : 13
```

```mermaid
mindmap
  root((阅读))
    书库
      本地
      WebDAV
    查看器
```

```mermaid
erDiagram
  LIBRARY ||--o{ DOCUMENT : 包含
  DOCUMENT ||--o| STATE : 位置
```
