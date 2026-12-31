# 绯月书阁 Scarletia Folio

> 轻卷长漫，一阁珍藏。

面向 Android 的轻小说与漫画资源收集应用。用于检索公开书目、管理单行本与连载馆藏、下载 EPUB / CBZ / PDF / TXT，并提供全局翻译与生肉漫画气泡 OCR 原位叠加。

- 应用 ID：`com.scarletia.folio`
- 版本：`1.0.0`（`versionCode = 1`）
- 系统要求：Android 8.0+（API 26），目标 SDK 35

## 下载安装包

完整安装包（arm64-v8a Debug APK，v1.0.0）：

**[下载 scarletia-folio-v1.0.0.apk](https://github.com/boyeliang86-ux/-scarletia-folio/raw/main/releases/scarletia-folio-v1.0.0.apk)**

直链：`https://github.com/boyeliang86-ux/-scarletia-folio/raw/main/releases/scarletia-folio-v1.0.0.apk`

## 核心特性

- **双轨内容管理**：区分「轻小说·单行本」「漫画·单行本」「漫画·连载」，卷次与话数分开保存。
- **公开书目聚合**：Bangumi 书籍检索与单行本关联卷，MangaDex 漫画检索、章节目录与公开章节图片打包。
- **开放资源接入**：OPDS 1.2 目录浏览、自定义 JSON 书源、HTTP/HTTPS 直链下载。
- **本机阅读**：内置轻小说阅读器（TXT / EPUB）与漫画阅读器（CBZ / 图片序列 / PDF 分页）。
- **全局翻译**：详情简介、章节与正文可日/英译中或双语对照；漫画页可离线 OCR 后把译文叠回气泡位置。
- **下载引擎**：默认 3 并发（可调 1–5）、进度节流、暂停/恢复/重试、Range 断点续传、`.part` 原子落盘与魔数校验。

## Apple Books 风格设计

界面按书店编辑感来排，而不是暗色液态玻璃：

- 浅色暖纸主题：背景 `#FAF8F5`、卡片 `#FFFFFF`、正文 `#1C1C1E`
- 深色纯黑 OLED 主题：背景 `#000000`、卡片 `#1C1C1E`、正文 `#F2F2F7`
- 跟随系统，也可在设置页一键切换
- 书名与页标题使用衬线字体，正文与元信息使用无衬线字体
- 竖版封面比例 `0.70`，圆角 8dp，带柔和投影与左侧书脊高光
- 底部四栏：`发现` / `书架` / `下载` / `书源`，半透明悬浮底栏，标签强制单行
- 详情页居中大封面、胶囊主按钮，漫画提供「单行本 / 连载版」分段切换

## 导航结构

- **发现**：Bangumi / MangaDex / 已启用自定义书源检索
- **书架**：收藏与本地导入（EPUB / CBZ / PDF / TXT）
- **下载**：队列、直链、暂停续传
- **书源**：自定义书源 JSON、OPDS、设置与日志导出

## 公开数据源与实测约定

应用本体只内置合法公开接口，不内置任何未授权站点地址。

### Bangumi

- 请求必须带可识别 `User-Agent`
- 轻小说检索使用 `filter.tag: ["轻小说"]`。实测 `meta_tags: ["轻小说"]` 搜索《无职转生》为 0 条
- `platform == "小说"` 再结合精确标签 `轻小说` 判定轻小说；`platform == "漫画"` 判定漫画
- 单行本列表来自 `/v0/subjects/{id}/subjects`，只保留 `relation == "单行本"`

### MangaDex

- 封面只使用 GET。封面 URL 的 HEAD 实测返回 405
- `externalUrl != null` 的章节只跳转外部浏览器，不请求 at-home
- `/at-home/server/{chapterId}` 返回的图片地址约 15 分钟失效，不做持久化缓存
- 兼容 feed 可见但 at-home 返回 404 的章节

### OPDS 1.2

解析 Atom XML 的 `entry`、获取链接、搜索与分页，可将 EPUB / PDF / CBZ 加入下载队列。拒绝 DTD / 外部实体。

## 自定义书源 JSON 协议

在「书源」页可粘贴 JSON、导入 `.json`、复制空白/示例模板，并执行连通性测试。统一字段：

- `schemaVersion`: 仅 `1`
- `parser`: `json` | `html` | `opds`
- `charset`: `UTF-8` | `GBK` | `GB18030` | `Big5`
- 三段规则：搜索列表 → 单行本/连载目录 → 正文或漫画 `imageList`
- HTML 使用 Jsoup CSS 选择器 + 受限正则；JSON 使用简化 JSONPath
- 漫画连载按图片列表在本地打包 `.cbz`

安全约束：

- 默认仅 HTTPS；自定义书源只能访问 `baseUrl` 主机与 `allowedHosts`
- 拒绝回环、链路本地、云元数据与默认内网地址
- 禁止执行书源内 JS / WebView 脚本
- 正则使用线性时间引擎，拒绝环视、反向引用与嵌套量词
- 示例模板只使用 `source.example.com` 这类占位域名，需替换成你有权访问的站点

完整示例见 `app/src/main/assets/custom_source_template.json`。

## 本地目录

默认写入应用外部文档目录下的 `library/`：

- 轻小说单行本：`library/light_novel/volumes/<作品名>/`
- 漫画单行本：`library/manga/volumes/<作品名>/`
- 漫画连载：`library/manga/serial/<作品名>/`

## 安装与构建

- JDK 17+、Android SDK 35
- 调试构建：`./gradlew testDebugUnitTest assembleDebug --no-daemon`
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`
- 发布副本：`releases/scarletia-folio-v1.0.0.apk`
- 直链下载：[https://github.com/boyeliang86-ux/-scarletia-folio/raw/main/releases/scarletia-folio-v1.0.0.apk](https://github.com/boyeliang86-ux/-scarletia-folio/raw/main/releases/scarletia-folio-v1.0.0.apk)

安装到真机：

```bash
adb install -r releases/scarletia-folio-v1.0.0.apk
```

## 数据来源与免责声明

- 本应用仅作为个人书目管理与资源下载工具，不内置、不托管任何受版权保护的书籍或漫画文件。
- 公开元数据来自 Bangumi 与 MangaDex；自定义书源、OPDS 及直链内容由用户自行配置，并自行确保来源合法、仅用于个人阅读。
- 公开 API 可访问不等于获得再分发权。请遵守各站点服务条款与版权规定。
