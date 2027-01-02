# Git.App

一个把 GitHub / Gitee 当软件源的 Android 下载器：**搜资源 → 看版本 → 走加速镜像下载 → 直接安装**，全程带一套「可自证」的运行日志。仓库名仍是 `xunliu-downloader`，包名仍是 `com.xunliu.downloader.xl`，只是对外名称统一成 Git.App。

> 当前版本 **2.30.462（versionCode 662）**，共存包名 `com.xunliu.downloader.xl`，minSdk 24 / targetSdk 33。

> 官网：<https://gitapp.dada.im/>（前端静态页 + `count/ping.php` 在线人数计数，同一台虚拟主机）。

---

## 功能

| 模块 | 说明 |
| --- | --- |
| GitHub 搜索 | 关键词 / 分类检索仓库，`owner/name`、星标、更新时间、简介一处看全 |
| 版本与资产 | 取 `releases/latest`（只有预发布时回落到 `releases` 列表），列出 APK 资产、体积、发布时间 |
| 加速下载 | 多镜像候选 + 首跳测速 + 分片/单线程自适应 + 断点续传；连续零进展自动换线（`zero_progress` / `idle` / `http_403` …） |
| 安装 | 下载完直接调系统安装器，`applicationId` 与本机已装版本比对给出「可更新」 |
| 商店首页 | 随机推荐 / 热门仓库，`换一批` + `加载更多`，失败保留上一批（stale-while-revalidate） |
| 关注 / 消息 / 作者页 | 关注作者与仓库、更新提醒、站内讨论区 |
| AI 面板 | 内置悬浮对话面板：站内搜资源（结果只出一张可交互卡，每页 10 条就地翻页）、站外联网、看图、多想一层再回答 |
| 本机应用识别 | 扫已装 GitHub 应用并比对最新 Release，分成「可更新 / 已是最新 / 未识别」三桶 |
| 在线人数 | 前台每 60s 向 `https://gitapp.dada.im/count/ping.php` 发一拍心跳（只传 androidId 的 sha256 前 32 位），关于页显示「当前在线」；拉不到显示 —，不挡任何功能 |
| 公告 | `notice.json` 广播，App 侧 5 分钟 raw 通道 + 25 分钟 API 备用通道，多条单卡轮播、读过的按 id 记账 |
| 界面 | 液态玻璃一套底（浅色 / 深色随系统），按钮全胶囊圆角、玻璃卡、M3 Shared Axis 动效、按压缩放、转圈等待态 |
| 日志 | `Logx`（异步落盘）+ `Trace`（traceId/flowId）+ `Track` + 20 余个 `log/*` 观测器，事件表见 [LOG_EVENTS.md](LOG_EVENTS.md) |

---

## 下载

到 [Releases](../../releases) 下最新一版的 `xunliu-<版本>-xl.apk`（共存版，可与原版同时安装）；Release 正文里的 `versionCode:` 是自更新比对的准绳，正文出现「强制更新」四个字时 App 内不可跳过。

> 所有 APK 用同一把签名密钥（SHA-256 `2a707b971ac3600f4572e5adcc7ee73df059085ce0b740700e84958053e85aea`），可直接覆盖升级。

---

## 构建

```bash
# 需要 JDK 17 + Android SDK（platform 33 / build-tools 33.0.2）
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk

./gradlew assembleRelease          # 产物：app/build/outputs/apk/release/app-release.apk
./gradlew compileReleaseJavaWithJavac   # 只编 Java，改逻辑时最快
```

依赖只有 `androidx.appcompat` 与 `androidx.recyclerview`，AGP 7.4.2 / Gradle 7.6，**不引入任何重型框架**（无 Compose、无 Lottie、无 ConstraintLayout）。

---

## 版本与发布流程（每个版本自动上传）

```
改代码 → 三处版本号（app/build.gradle / AppConfig.java / Changelog.java 首条）
      → tools/publish.sh "本次更新说明" --notes ../更新说明-X.Y.Z.md
      → 脚本自己：提交 + 打 tag vX.Y.Z + 推送 + 编 APK + 验签 + 建 Release 上传
```

- 脚本：[`tools/publish.sh`](tools/publish.sh)（`tag` 必须形如 `v2.30.72` == `versionName`，脚本会先校验三处版本号一致）
- 想改成云端 CI 出包：把 [`tools/ci/release.yml`](tools/ci/release.yml) 复制成 `.github/workflows/release.yml` 即可（推送 workflow 文件要求 token 带 `workflow` 权限，见 `tools/ci/README.txt`）

## 目录结构

```
.
├── app/
│   ├── build.gradle                 # 版本号 / 签名（可用环境变量注入）/ 依赖
│   └── src/main/
│       ├── java/com/xunliu/downloader/
│       │   ├── MainActivity.java    # 商店首页：搜索 / 推荐 / 下拉刷新 / Tab
│       │   ├── DownloadEngine.java  # 下载引擎：镜像候选、测速、分片、续传、换线
│       │   ├── StoreAdapter.java    # 资源列表（单层 RelativeLayout，压平绘制层级）
│       │   ├── GithubClient.java    # GitHub API（搜索 / releases / 用户）
│       │   ├── log/                 # 日志与观测：Logx / Trace / Track / ClickChain / RenderWatch …
│       │   └── …
│       └── res/                     # 布局、主题、动画、图标
├── keystore/xunliu.jks              # 共存版测试签名（见下方说明）
├── LOG_EVENTS.md                    # 日志事件总表 + 每版口径说明
└── tools/
    ├── publish.sh                   # 一键发版（提交 + tag + 编包 + 建 Release）
    └── ci/release.yml               # 可选：云端 CI 出包（复制到 .github/workflows/）
```

---

## 日志体系（排查问题的入口）

设置 → 系统日志里可以导出诊断包；事件名、字段含义、每版的「口径修正」都写在 [LOG_EVENTS.md](LOG_EVENTS.md)。几个约定：

- 公共字段 `t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d` 只增不改，新信息一律放进 `d`；
- 事件名只能来自 `log/LogEvents`，不允许字面量；
- 同一个指标只有一份数据源，并能用恒等式自证（例：`total_ms = first_frame_ms + draw_ms`、`slow = h16_32 + h32_50 + h50`）。

---

## 签名说明

`keystore/xunliu.jks`（alias `xunliu`，口令见 `app/build.gradle` 的环境变量回落值）是**共存版公开测试签名**，随源码一起分发，方便任何人自行编译出可直接覆盖升级的包。介意的话，构建时用环境变量换成你自己的：

```bash
XUNLIU_KEYSTORE=/abs/path/your.jks \
XUNLIU_STORE_PASSWORD=*** XUNLIU_KEY_ALIAS=*** XUNLIU_KEY_PASSWORD=*** \
./gradlew assembleRelease
```

---

## 免责声明

本项目只做「按 GitHub 公开 API 取信息 + 从作者发布的 Release 下载」，不托管、不分发任何第三方安装包；下载与安装由用户自行决定，风险自负。请遵守 GitHub 服务条款与所在地法律法规。

---

## 许可证

见 [LICENSE](LICENSE)。
