# 迅流下载 · 日志事件字典（LOG_EVENTS）

> 这份文档给两种人看：
> 1. **改代码的人** —— 埋点前查一下，别自己造事件名；事件名一律用 `log/LogEvents.java` 里的常量。
> 2. **看日志的人（作者自己）** —— 拿到用户的诊断包，按 `ev` 名对照本文，就知道这条日志在说什么。

---

## 一、日志行的公共字段（所有事件都有，结构不变）

| 字段 | 含义 | 例子 |
| --- | --- | --- |
| `t` | 时间（UTC，ISO8601 毫秒），界面上按中国时间显示 | `2026-12-27T09:56:58.189Z` |
| `ms` | 时间戳（毫秒） | `1766829418189` |
| `v` / `vc` | 版本名 / 版本代码 | `2.1.0` / `130` |
| `s` | 本次运行 session id（启动一次换一个） | `3f9a0c77` |
| `n` | 本条日志的序号（本次运行内递增） | `1288` |
| `cat` | 类别：`ux` 用户操作 / `net` 网络 / `perf` 性能 / `crash` 崩溃 | `ux` |
| `lvl` | 级别：`DEBUG` / `INFO` / `WARN` / `ERROR` | `INFO` |
| `ev` | **事件名**（就是本文表格第一列） | `ui.click` |
| `msg` | 给人看的一句话（已脱敏：手机号、邮箱、token、cookie 打码） | `点 下载 Vector-v2.2.zip` |
| `th` | 写这条日志的**真实线程名** | `main`、`pool-7-thread-2` |
| `pg` | 当时在哪个页面（`dl.*` 下载类事件留空，因为和页面无关） | `MainActivity` |
| `d` | 结构化字段（下面每个事件单独列） | `{"traceId":"3f9a0c77-7", …}` |

### 追踪字段的语义（2.2.0 起固定，不再混用）

| 字段 | 含义 | 什么时候有 |
| --- | --- | --- |
| `d.traceId` | **根会话 id**：本次 App 运行一个（如 `3f9a0c77`），从启动到退出**永远不变** | 每条日志都有 |
| `d.flowId` | **一次操作的 id**（如 `3f9a0c77-7`）：一次搜索 / 一次打开面板 / 一次下载各一个 | 只在该 flow 内的日志上出现 |

打点顺序必须遵守：

```
flow.xxx.start  →  flow 内业务日志（search.run / dl.pick / dl.route / dl.progress / fallback.* …）  →  flow.xxx.end
```

按 `flowId` 搜，第一条一定是 start、最后一条一定是 end。排查时 `grep '3f9a0c77-7'` 就能拿到「点下载 → 选线路 → 换镜像 → 下完 / 失败」的完整一条链。

> 2.1.0 的坑：`d.traceId` 在 flow 内会临时变成 flowId，同一个字段两种含义，于是日志里出现
> 「search.run 的 traceId 挂着上一个下载 flow 的 id、flow.search.start 却是新 id、end 又变回根会话」。
> 2.2.0 起 `traceId` 只表示根会话，操作维度一律用 `flowId`。

---

## 二、事件总表

| 事件名 | 级别 | 触发时机 | 字段（`d` 里的 key） | 字段含义 |
| --- | --- | --- | --- | --- |
| `ui.click` | INFO | 用户点关键按钮/条目时（搜索、下载、关注、设置开关、生成诊断包…） | `page`、`label`、`traceId` | `page` 所在页面名；`label` 控件文案或说明（脱敏、超 40 字截断）；`traceId` 追踪 id |
| `page.enter` | INFO | 每个页面 `onResume`（`App` 统一埋） | `page`、`kind`、`costMs`、`traceId` | `page` 页面类名；`kind` `open` 新建页面 / `resume` 从别处返回；`costMs` 进入耗时（毫秒，2.6.0 起**每个页面都有**：`open` 取 `onCreate→onResume`，`resume` 取 `onStart→onResume`） |
| `page.exit` | INFO | 每个页面 `onPause`（`App` 统一埋） | `page`、`stayMs`、`traceId` | `page` 页面类名；`stayMs` 这次停留多久（毫秒）——用来发现「卡在某页很久没动作」 |
| `page.resume` | WARN（≥300ms / 首帧没来）/ INFO（正常） | 页面 `onResume` 第一行起算，第一帧画出来时收工（目前 MainActivity；其他页加 3 行即可） | `page`、`total_ms`、`data_ms`、`kick_ms`、`frame_ms`、`bg_ms`、`cold_ms`、`why`、`hint`、`traceId` | `total_ms` onResume→首帧；`data_ms` 数据恢复；`kick_ms` 发起网络/轮询；`frame_ms` 等首帧（-1 = 3 秒没出帧）；`bg_ms` 这次回来之前在后台待了多久（-1 不是从后台回来）；`cold_ms` onCreate→onResume（-1 不是新建页面） |
| `state.install` | INFO | 打开仓库面板、算出本机已安装时 | `repo`、`pkg`、`ver`、`vc`、`traceId` | `repo` 仓库全名；`pkg` 包名；`ver` 本机版本名；`vc` 本机 versionCode（2.6.0 起；0 = 没查到） |
| `state.update` | INFO | 本机版本 < 作者最新版本（面板顶部显示「更新」） | `repo`、`pkg`、`from`、`to`、`traceId` | `from` 本机旧版本；`to` 远程新版本 |
| `state.search` | INFO | 搜索结果回来后 | `kw`、`count`、`costMs`、`traceId` | `kw` 关键词（脱敏）；`count` 结果条数；`costMs` 这次搜索耗时（毫秒） |
| `flow.search.start` | INFO | 点搜索 / 键盘搜索键、请求发出前 | `kw`、`src`、`flowId`（在 `traceId` 里） | `kw` 关键词；`src` 来源（`sheet` = 搜索面板） |
| `flow.search.end` | INFO（成功）/ WARN（失败） | **等首帧画完 + 补问收工之后**才打（2.6.0 起；以前是请求一回来就打） | `flowId`、`flowName`、`costMs`、`result`、`reason`、`kw`、`count`、`searchApiMs`、`processMs`、`renderMs`、`probeMs` | `flowId` 这次搜索的编号；`costMs` 从点搜索到收尾的总耗时（毫秒）；`kw` 关键词；`count` 结果条数；`searchApiMs` 接口段（排队+网络+解析）；`processMs` 处理段（分类/打标/排序/喂列表）；`renderMs` 渲染段（到首帧）；`probeMs` 补问段（-1 = 这轮没补问） |
| `flow.open.repo.start` | INFO | 点开一个仓库、开始取版本列表 | `repo`、`from`、`cacheHit` | `repo` 仓库全名；`from` 从哪个页面点开；`cacheHit` 是否命中版本缓存 |
| `flow.open.repo.end` | INFO（成功）/ WARN（失败） | 仓库面板真的显示出来 / 没显示出来 | `flowId`、`costMs`、`result`、`repo`、`rels`、`installed`、`buildMs`、`rows`、`indexMs`、`networkMs`、`detectMs`、`notesMs`、`dup`、`reason` | `rels` 版本条数；`installed` 本机是否已装；`buildMs` 建面板耗时（等于 inflate 部分）；`rows` 这次建了几行（2.6.0，首屏 3 行 + 每帧 3 行）；`indexMs` 补建本地索引；`networkMs` 取版本列表（0 = 缓存）；`detectMs` 算本机安装状态；`notesMs` 更新说明摘要累计（后四项 2.6.0 起）；`dup` true = 面板已开着、这次没重复 inflate |
| `flow.download.start` | INFO | 一次下载真正开跑（选好线路之后） | `task`、`name`、`repo`、`host`、`lines`、`resumeFrom`、`size`、`mode` | `task` 任务 id；`name` 文件名；`host` 首条线路域名；`lines` 候选线路数；`resumeFrom` 续传起点字节（0 = 全新）；`size` 总字节；`mode` `single`/`chunk` |
| `flow.download.end` | INFO（成功）/ WARN（失败、暂停） | 下载完成、失败、暂停 | `flowId`、`costMs`、`result`、`task`、`name`、`done`、`size`、`avg`、`avg_text`、`hops`、`host`、`mode`、`proxy`、`reason` | `done` 最终字节；`avg` 平均速度（字节/秒）；`avg_text` 平均速度文案（2.8.0 起，如 `4.5 MB/s`）；`hops` 换线路次数；`host` 最终域名；`mode` 单线程/分片；`proxy` 是否走加速镜像；`reason` 失败原因 |
| `dl.pick` | INFO | ① 选好候选线路时；② **首跳测速结束**时（2.8.0 起，2.9.0 补 `n_ok` / `probe_ms`） | `n`、`order`、`rel`、`src`、`done`、`speeds`、`chosen`、`best_kbps`、`n_ok`、`sample`、`probe_ms`、`flowId` | 一行汇总：`speeds` 按测速排名排好的成绩、`chosen` 选中的域名、`best_kbps` 选中线路速度、`n_ok` 真正读到字节的条数、`probe_ms` 整轮测速耗时（2.8.0 里看不见的那 5 秒） |
| `dl.speedtest` | INFO | **首跳测速**：每个候选镜像一条（2.9.0 起） | `task`、`host`、`order`、`rank`、`chosen`、`ok`、`http`、`ttfb_ms`、`kbps`、`bytes`、`ms`、`err`、`n`、`sample`、`probe_ms`、`flowId` | `order` 在 order 里排第几（1 = 原本首选）、`rank` 测速第几名、`chosen` 最终是否选中、`ok` 是否读到字节、`http` 状态码（0 = 连响应头都没拿到）、`ttfb_ms` 首字节延迟（-1 = 一个字节都没吐）、`kbps` 折算速度、`ms` 采样耗时（0 = 到点还没读完） |
| `dl.dup` | INFO | 同一文件的下载已存在，复用旧任务（2.10.0 起；2.16.4 起去重口径扩到 repo+name） | `task`、`name`、`state`、`done`、`size`、`pct`、`repo`、`why`、`key` | 第二次点同一份文件时只记这一条，不再建新任务；`task` 是**被复用**的那个 id；`why` = `same-repo-name`（同仓库同文件名，URL 可以不同）/ `same-source`（同源地址）；`key` = 命中的去重键（`owner/repo|文件名` 或 `url`） |
| `dl.queue` | INFO | 任务排队 / 出队（2.10.0 起，同一时刻只跑 1 条） | `task`、`name`、`action`、`ahead`、`by`、`wait_ms` | `action:wait` 入队（`ahead` 前面还有几个）、`action:start` 开跑（`wait_ms` 等了多久）、`by` 挡在前面的任务 id |
| `dl.hop` | WARN | 当前线路不可用、换下一条镜像 | `task`、`from`、`to`、`reason`、`elapsed_ms`、`task_ms`、`done`、`size`、`hops`、`mode`、`th`、`blind`、`probed`、`lines`、`stuck_ms`、`first_hop`、`hop_seq`、`probe_on` | `from`/`to` 切走和切到的域名；`stuck_ms` 这条线路卡了多久才决定换（毫秒）；`first_hop:1` 首跳；`probe_on:0` 本轮没测速；`blind` 目标线路没测过；`reason` 固定枚举：`zero_progress`（新连接宽限期内零字节）/ `idle` / `connect_fail` / `timeout` / `socket_closed` / `http_403`…；异常原文在 `detail`（2.10.0 统一）；`elapsed_ms` = `task_ms` = 从开始下载到现在共多少毫秒（2.16.4 把重复的 `ms` 换成了同名同值的 `task_ms`） |
| `dl.stall` | WARN | 下载卡住（长时间没新字节）；两种来源：① 15 秒没新字节的常规告警（`stall`/`conn_ms`/`task_ms`）② 换线路前的那一条（`line_ms`/`grace_ms`） | `task`、`done`、`size`、`host`、`stall`、`conn_ms`、`task_ms`、`line_ms`、`elapsed_ms`、`grace_ms`、`reconn`、`zero_progress`、`flowId` | **三个时长别混**：`stall`/`conn_ms` = 这条连接多久没收到数据（换连接就重算）；`line_ms` = 这条**线路**连续零进展多久（判「换镜像」用它）；`task_ms` = 任务总时长（与 `dl.hop` 同起点，前两个一定 ≤ 它）；`elapsed_ms` 是历史字段，等同 `conn_ms`；`zero_progress:true` = 这条新连接一个字节都没下 |
| `fallback.mirror` | WARN | 当前线路不可用、自动切下一条 | `from`、`to`、`reason`、`done`、`hop`、`lines`、`blind`、`stuck_ms`、`first_hop`、`probe_on` | `from`/`to` 切走和切到的域名；`reason` 触发原因（HTTP 403 / 超时…）；`done` 已下字节（续传用）；`hop` 第几次换线路；`lines` 线路总数 |
| `fallback.retry` | WARN | 同一条线路 10 秒没数据、主动断开重连 | `attempt`、`reason`、`done`、`host`、`conns` | `attempt` 第几次重试；`reason` 如 `idle 10432ms`；`done` 已下字节；`conns` 被掐掉的连接数 |
| `dl.state` | INFO（running/done/paused/queued）/ WARN（stalled/failed/orphan/zombie/none） | 进入下载页时（`DownloadsActivity.onResume`），**每个任务一条** | `task`、`name`、`state`、`status`、`done`、`size`、`pct`、`host`、`mode`、`stall_ms`、`thread`、`thread_alive`、`thread_stack`、`conns`、`retry`、`tick_on`、`entry`、`tasks`、`flowId`、`traceId` | `state` 真实状态（见下表）；`thread_alive` 下载线程是否还活着；`thread_stack` 线程栈顶 4 行；`stall_ms` 多久没新字节；`tick_on` 进度 ticker 还在跑吗；`entry` 从哪个入口打开的 |
| `crash.java`<br>（实际写作 `crash.<异常类名>`） | ERROR | Java 未捕获异常 | `thread`、`stack`、`breadcrumbs`、`page`、`traceId`、`flowId`、`uptime_ms`、`avail_mb`、`trim`、`low_mem`、`mem_total_kb`、`mem_used_kb`、`abi` | 崩在哪个线程；完整堆栈（截 8000 字）；崩溃前最近 40 条操作；当时页面；根会话 id；正在进行的操作（有才记）；开机到崩溃的毫秒数；系统可用内存（MB）；内存紧张等级；是否低内存；堆总量/已用（KB）；CPU 架构 |
| `crash.prev` | ERROR（前台死的）/ WARN（后台被回收） | 启动时发现上次运行标记未收尾（native crash / 被杀 / 强行停止） | `reason`、`last_fg`、`last_page`、`died_ago_ms`、`started_ago_ms`、`last_trim`、`last_avail_mb`、`last_pid`、`note` | 判定原因；死前是否前台；最后页面；距最后心跳多久（毫秒）；上次进程活了多久（毫秒）；最后的内存等级；最后的可用内存（MB）；上次进程号；补充说明 |
| `crash.anr` | ERROR | 主线程心跳停 ≥5 秒（真 ANR，已排除 nativePollOnce 空闲） | `stuck_ms`、`page`、`main`、`stack_from`、`trim`、`avail_mb`、`fg` | 卡了多少毫秒；当时页面；主线程堆栈；栈是谁抓的（`anr-watchdog`）；内存等级；可用内存（MB）；是否前台 |
| `mem.trim` | INFO（`TRIM_MEMORY_COMPLETE` / `RUNNING_CRITICAL` 升 WARN） | 系统 `onTrimMemory` 回调 | `level`、`level_cn`、`avail_mb`、`total_mb`、`system_low`、`page`、`trim` | 等级数字；等级中文含义；可用内存（MB）；总内存（MB）；系统是否判定内存低；当时页面；最近一次等级 |
| `mem.low` | WARN | 系统 `onLowMemory` 回调（往往紧接着被杀） | `avail_mb`、`total_mb`、`trim`、`page`、`heap_used_mb`、`heap_max_mb` | 可用/总内存（MB）；内存等级；当时页面；本进程堆已用/上限（MB） |
| `net.start` | INFO | 搜索/取版本等关键请求真正开始发之前（2.6.0 起） | `api`、`kw`、`wait_ms`、`queued`、`threads`、`flowId` | `api` 接口名；`kw` 关键词（脱敏）；`wait_ms` 提交到开跑等了多久（线程池排队）；`queued` 提交时队列长度；`threads` 线程数 |
| `net.done` | INFO（成功）/ WARN（失败） | 上面的请求结束时（2.6.0 起） | `api`、`kw`、`wait_ms`、`ms`、`bytes`、`count`、`httpCode`、`err`、`flowId` | `ms` 请求本身耗时（毫秒）；`bytes` 响应体积；`count` 解析出几条；`httpCode` 状态码（0 = 没拿到响应）；`err` 错误原文 |
| `env.snapshot` | INFO | App 启动时一次 | `ver`、`vcode`、`model`、`android`、`sdk`、`net`、`freeMB`、`abi`、`memTotalMB`、`memAvailMB`、`lowMem`、`powerSave`、`charging`、`perms`、`uptimeMin`、`screen`、`dpi` | `model` 机型；`android` 系统版本；`net` `wifi`/`5g`/`4g`/`3g`/`2g`/`none`；`freeMB` 可用存储（MB）；`memTotalMB`/`memAvailMB` 总/可用内存（MB）；`lowMem` 系统是否判定内存低；`powerSave` 省电模式；`charging` 是否充电；`perms` 关键权限 `notify/install/storage`（1 有 0 无 -1 查不到）；`uptimeMin` 开机多少分钟；`screen` 像素；`dpi` 密度 |
| `frame.stall` | WARN | 单帧隔了 ≥700ms，且不是「切后台造成的洞」 | `frame_ms`、`fg_ms`、`bg_ms`、`fg`、`msg_in_gap`、`main`、`stack_from`、`note`、`why` | `frame_ms` 这一帧隔了多久；`fg_ms` 其中前台时间（真正该渲染负责的部分）；`bg_ms` 其中后台时间；`msg_in_gap` 1 = 那会儿主线程在跑消息（去对 `main.msg`）、0 = 没跑任何消息；`stack_from` `frame-gap`（看门狗在帧间隔里主动抓的）/ `watchdog`（消息超时抓的）/ `none` |
| `jank.window` | WARN | 每 5 秒结算一次，慢帧占比 ≥20% 或最慢 ≥200ms | `frames`、`slow`、`ratio`、`worst_ms`、`avg_ms`、`frozen` | 帧数；超 32ms 帧数；占比（%）；最慢一帧（只算前台帧）；平均帧间隔；被排除的「跨后台间隔」次数 |
| `main.msg` | WARN | 主线程单条消息 ≥200ms（后台被冻结的降级成 DEBUG 的 `main.suspend`） | `ms`、`hint`、`main`、`stack_from`、`bg_ms`、`why`、`suspected_freeze` | 消息耗时；Handler/what 摘要；主线程堆栈；栈来源；这条消息里多少毫秒在后台；结论原因；是否疑似被冻结（仅后台） |
| `store.batch` | INFO（跟着「详细记录」开关） | 首页「随机推荐」一批真正上屏之后（含补量完成） | `got`、`shown`、`fill`、`page`、`max`、`max_total`、`batch_cap`、`pool_total`、`remaining`、`exhausted` | `got` 接口原始返回条数；`shown` 真正摆到屏幕上的条数；`fill` 补了几轮；`page` 随机页（1~12）；**`max` 是历史名，2.16.5 起同值另给 `max_total` = 累计上限**（不是每批）；`batch_cap` 每批目标条数（REC_BATCH=10）；`pool_total` 池里现有多少条（已去重）；`remaining` 离上限还剩几条；`exhausted:1` = 已经要不到新东西，滑到底不再请求 |
| `store.throttle` | INFO | 「换一批 / 加载更多」连点被节流丢弃（2.16.4） | `btn`、`gap_ms` | `btn` `refresh` = 换一批 / `more` = 加载更多；`gap_ms` 距上次点击多少毫秒（<600 才算连点）。记它的意义：点了 5 下只发 1 次请求时，日志能自证没丢请求 |
| `dl.retry` | WARN | 判失败后引擎自己退避重试（2.16.4） | `task`、`name`、`after_ms`、`why`、`n`、`done` | `after_ms` 判失败后等了多久才重试（30000）；`why` 哪条规则判的失败（`zero_progress`）；`n` 第几次自动重试（每个任务最多 1 次）；`done` 重试时已下字节 |

> 说明：`d.flowId` 是每次 flow 内日志自动补的（不进 flow 就没有这个 key）；
> `d.flowName` / `d.costMs` / `d.result` 是结束事件额外补的三个字段。

---

## 二之二、ui.click 的覆盖范围（明确边界，别指望它覆盖全 App）

只埋「关键节点」，不做全量点击采集（全量会把日志刷爆，也会拖慢主线程）。当前覆盖：

| 页面 | 已埋的点击 | 说明 |
| --- | --- | --- |
| 首页 MainActivity | 搜索按钮、下载列表入口、助手入口、底部导航（商店 / 关注 / 消息） | 顶部输入框直接回车搜索不算点击，会由 `flow.search.start` 体现 |
| 搜索结果 Toast/面板 SearchSheet | 搜索键（含键盘搜索键） | 联想词点击会走同一个 `run[0].run()`，所以只记一次搜索点击 |
| 列表项（AsToreAdapter 统一） | 打开仓库、点作者头像 | 首页 / 搜索结果 / 关注列表 / 作者页共用这个适配器，所以这四处都覆盖 |
| 仓库面板 RepoSheet | 下载（资产行按钮）、关注 / 取关、关注类型 chip | — |
| 作者页 AuthorActivity | 粉丝列表、关注列表、作者讨论区、作者资料 | 头像类跳转由 StoreAdapter 覆盖 |
| 关注页 FollowActivity | 关注条目卡片、立即检查更新 | — |
| 粉丝/关注列表 FollowersActivity | 用户卡片 | — |
| 日志页 LogActivity | 生成诊断包、设置开关 | 其余日志行点击不记（避免自己刷自己） |

**不埋的地方（有意为之）**：返回键、暗区关闭、滚动、纯展示控件的点击、`MenuItem`、长按菜单项。
理由是这些动作要么没有诊断价值，要么会成倍放大日志量。

---

## 二之三、net 事件的 httpCode（区分 404 和「网不行」）

`net.fail` / `http.*` 的 `d` 里现在有两个码：

| 字段 | 含义 |
| --- | --- |
| `code` | 业务码（老字段，保留兼容）：`200` 成功 / `0` 失败 |
| `httpCode` | **真实 HTTP 状态码**：`404` 仓库或发布不存在 / `403` 限流或镜像拒绝 / `429` 太频繁 / `5xx` 服务端问题 / **`0` = 压根没拿到响应**（DNS 失败、超时、断网） |
| `kind` | 粗分类：`http` / `dns` / `timeout` / `net` |

> 判断口径：`httpCode=404` 是「这个仓库真的没有」，可以进无资源缓存；`httpCode=0 && kind=timeout` 是网不行，**绝不能**缓存成「无资源」。
> 实现：`GithubClient` 在 HTTP 层抛 `HttpError(code, msg)`，日志层用 `e instanceof HttpError` 取真实码；老调用方不传 httpCode 时，从错误文案里兜底猜（`403/404/429/5xx`）。

---

## 二之四、probe 的收工语义（一轮只有一条「收工」）

一轮补问（`RepoProbe`）只有两种收工方式，**互斥，只会出现一条**：

| 事件 | 什么时候 | 说明 |
| --- | --- | --- |
| `probe.done` | 所有请求都回来了（`inflight=0` 且队列空） | 正常收工；**会先 `removeCallbacks(EXPIRE)` 撤掉超时计时器** |
| `probe.expire` | 到 1.5 秒还没回完 | 兜底收工；此时把剩下没发出去的丢掉（`未发出`）、已有结果照常刷 UI |
| `probe.skip` | 本轮一个都不用问（都已知 / 已缓存） | DEBUG 级，默认不落盘 |

2.3.0 的「probe.done 之后 1 秒又一条 probe.expire、数字一模一样」是因为正常收工没撤计时器；2.4.0 起 `finished` 标志 + `removeCallbacks` 双保险，`EXPIRE` 也会先看 `finished`。

作者页 `AuthorActivity` 也走同一套：`prefetchTags()` 改为 `RepoProbe.run(...)`（最多 6 个、并发 4、120ms 合并刷新、1.5 秒总超时），所以作者页现在同样有 `probe.start / probe.done / probe.expire`，不再只有 `net.fail`。

---

## 二之五、切回前台慢不慢（page.resume）+ 冻帧到底卡在哪（frame.stall）

### 2.5.0 之前遇到的两个「看不见」

一次真实日志：`19:34:31.856 page.exit MainActivity` → `19:34:32.574 mem.trim level 20`（切后台）
→ `19:34:40.646 frame.stall 2862ms` + `page.enter MainActivity`，而 `stack_from:none`，
`note` 还写着「看同时段的 main.msg」，但整段日志里**根本没有对应的 main.msg**。

原因不是日志丢了，是两处设计漏了：

| 现象 | 真实原因 | 2.5.0 怎么改 |
| --- | --- | --- |
| `frame.stall` 的 `main` 是空（`stack_from:none`） | 看门狗只在「主线程有一条 Handler 消息在跑」时才抓栈（`msgStartUptime>0`）。切后台期间进程被冻结/不出帧，主线程**压根没在跑消息**，于是永远抓不到栈 | 看门狗新增一路「盯帧」：只要 ≥260ms 没出新帧就抓一次主线程栈（`stack_from:frame-gap`），不看消息边界 |
| 没有 `main.msg` 解释这 2.8 秒 | 同上：这段时间里没有消息在跑，所以没有消息结束事件可打；另外「≥8 秒的消息」以前无条件降级成 DEBUG 的 `main.suspend`，正式包直接不落盘 | ①`frame.stall` 新增 `msg_in_gap`：0 = 没有消息在跑（那就别去 main.msg 找）；②只有**后台**的 ≥8 秒消息才降级，前台的照样落盘并标 `why` |
| 2.8 秒的洞被算成「最慢一帧」 | 帧间隔跨了后台区间，`worst_ms` 被污染成 2862、`avg_ms` 被拉高 | 帧间隔先减去「后台区间」：前台部分 <300ms 的整段判定为「跨后台的洞」，只计 `frozen`，不进 `winFrames/winSlow/winWorst` |

### 怎么读这两条日志

1. 先看 `page.resume` 的 `bg_ms` 和 `total_ms`：
   - `bg_ms` 很大（几秒）、`total_ms` 很小 → **慢在后台**（进程被冻结、系统不给帧），切回代码本身没问题；
   - `total_ms` 很大，再看 `data_ms` / `kick_ms` / `frame_ms` 哪一段最大 → 就是那一段的锅。
2. 再看 `frame.stall`：
   - `fg_ms ≈ frame_ms` → 真的是前台卡了；
   - `bg_ms` 占大头 → 后台洞，不该算卡顿（2.5.0 起这种已经不会记 `frame.stall` 了，只在 `jank.window.frozen` 里计数）；
   - `msg_in_gap=1` → 去同一时间段找 `main.msg`，看是哪条 Handler 消息；
   - `msg_in_gap=0` → 卡顿不在消息里（native、等锁、或进程被冻结），看 `main` 里栈顶是不是 `nativePollOnce`。

### 加到一个新页面的写法（3 行）

```java
@Override protected void onResume() {
    ResumeTrace.begin("XxxActivity");   // ① 第一行
    super.onResume();
    ... 加载数据 ...
    ResumeTrace.dataDone();             // ② 数据恢复做完
    ... 发请求 ...
    ResumeTrace.kickDone();             // ② 请求发完
    ResumeTrace.firstFrame();           // ③ 等首帧，画出来自动落 page.resume
}
```

---

## 二之六、2.6.0：搜索 2 秒空窗、RepoSheet 225ms、三段耗时怎么读

### 为什么以前搜索会「2 秒没有任何日志」

成功的请求只走 `GithubClient.fetch()` 里那句 `Logx.net(url, ms, 200, null)`，而 `Logx.net` 内部是 `d()`，
**要同时开「调试」和「详细记录」才落盘** —— 正式包里等于没有。那 2 秒就成了纯空窗。

2.6.0 起搜索这条链上多了 `net.start` / `net.done`（`Logx.event`，永远落盘），并且都带 `flowId`：

```
flow.search.start  ← flow.begin → attach → start（顺序固定，start 一定是第一条）
search.run         ← 业务日志
net.start          ← 排队 wait_ms / 队列长度 queued / 线程数 threads
主线程处理         ← 结果回主线程：processMs 从这里开始算
net.done           ← ms / bytes / count / httpCode
flow.search.end    ← 等「首帧」和「补问」都收工才打，d 里带 searchApiMs/processMs/renderMs/probeMs
```

**按 flowId 一 grep，这五条就是一个完整故事**：接口慢看 `net.done.ms`、主线程处理慢看 `processMs`、
建行慢看 `renderMs`、补问慢看 `probeMs`。四个数加起来 ≈ `costMs`。

### 补问（probe）算不算搜索的一部分

**算**（2.6.0 明确）。理由：补问会把「可更新 vX」的标打回列表，用户看到的最终结果包含它。
所以 `probe.start` / `probe.done` / `probe.expire` 都带同一个 `flowId`，并且 `flow.search.end` 放在最后。
`SearchSheet` 里的 `Finish` 就是干这个的：`renderDone()` 和 `probeDone()` 两个都到才 `maybeEnd()`，
没东西可补问时直接 `probeDone(-1)`，不会卡住。

### RepoSheet 的 225ms 到底是谁

`main.msg 225ms`，栈是 `RepoSheet.build → LayoutInflater.inflate → addView → resolveLayoutParams`：
一次点击里把**所有版本行**一口气 inflate 完，`item_release` 每行 8 个 View、还带
`?android:attr/selectableItemBackground` 和 `ic_chevron` 的 tint，几十行叠起来就是两百多毫秒。

2.6.0 改成分帧：首屏同步建 `ROWS_PER_FRAME=3` 行，其余 `postDelayed(…,16)` 每帧再补 3 行；
每行的「链接」胶囊底和资产行圆角底改成**共享一份 Drawable**（以前每行 new 一个）。
现在 `main.msg` 里每条只剩建 3 行的成本，`flow.open.repo.end` 的 `rows` 能对上总行数。

### 打开仓库面板的四段耗时

`costMs - buildMs` 以前是个黑洞（473ms vs 23ms）。2.6.0 把它拆成：

| 字段 | 含义 | 慢说明什么 |
| --- | --- | --- |
| `indexMs` | 补建本地索引（`PkgIndex.build`） | 装的应用特别多 |
| `networkMs` | 取版本列表（0 = 缓存命中） | 网络/镜像问题 |
| `detectMs` | 算本机安装状态（`Detect.async`） | 扫描 + 拆词慢 |
| `notesMs` | 更新说明摘要累计 | 版本多、说明长 |
| `buildMs` | inflate + 建视图 | 行太多（看 `rows`） |

四段 + `buildMs` ≈ `costMs`，差的那点就是杂项。

---

## 二之七、2.7.0：下载「僵尸任务」怎么看（6 分钟一条日志都没有）

### 先解释「为什么 6 分钟什么都没有」

进度 ticker 只有在**存在 `status == RUNNING` 的任务**时才每 500ms 刷新自己、并调 `logStall()`：

```java
if (active) { ... logStall(t, now); main.postDelayed(this, 500); }   // active = 有 RUNNING 任务
else        { ... }                                                  // 不再 post → ticker 停了
```

所以只要任务的状态被改成非 RUNNING（哪怕线程还在跑），ticker 就停，`dl.progress` / `dl.stall` 全部消失，
日志里就出现「6 分钟真空」。真空本身是一个信号：**这一刻 status 已经不是 RUNNING 了**。

### `dl.state` 的 `state` 取值

| state | 含义 | 说明 |
| --- | --- | --- |
| `running` | 正常在跑 | 线程活着、15 秒内有新字节、ticker 在跑 |
| `stalled` | 活着但没数据 | 线程活着、`stall_ms ≥ 15000`；看 `thread_stack` 是不是停在 `read` |
| `failed` | 失败 | `status == ERROR`，去看 `dl.fail` / `flow.download.end` 的 `reason` |
| `done` | 完成 | `status == DONE` |
| `paused` | 已暂停 | 用户按的暂停，线程已退出 |
| `queued` | 排队中 | 还没开始 |
| `orphan` | **状态在跑、线程没了** | `status == RUNNING` 但 `jobs` 里没有 Job：线程抛异常退出/被杀，任务卡在「正在下载」 |
| `zombie` | **状态停了、线程还在跑** | `status` 是暂停/排队，但 Job 还活着：线程还在偷偷读写，UI 已经不管它 |

`orphan` 和 `zombie` 就是「僵尸下载」的两半，靠 `status` + `thread_alive` 两个字段就能定。

### 三种「卡住」怎么用 `thread_stack` 区分

| 栈顶长什么样 | 结论 | 下一步 |
| --- | --- | --- |
| `...SocketInputStream.read` / `readBytes` | 卡在 socket 读，等不到数据 | 看 `stall_ms`、换线路逻辑；`dl.reconnect` 有没有触发 |
| `...RandomAccessFile.write` / `FileOutputStream.write` | 在写盘 | 存储慢 / 空间问题，看 `env.snapshot.freeMB` |
| 空 / `"没有下载线程"` / `"线程已结束"` | 线程已退出 | 去 `crash.*` / `dl.fail` 找原因；没有就是被系统杀了（配合 `mem.trim`） |

### 复现时怎么看

1. 打开下载页 → 拿到本次 `dl.state`：`state`、`thread_alive`、`tick_on`。
2. `tick_on:false` + `state:running` → ticker 已经停了但状态还在跑，就是「真空」的成因。
3. 把 `flowId` 拿去 grep，前面最后一条 `dl.*` 就是断点位置；`stall_ms` 是断点到现在的时长。

---

## 二之八、2.8.0：72 秒下载里前 59 秒在干什么（换镜像太慢）

### 日志还原的时间线

```
20:16:39.392  dl.add / flow.download.start   首条线路 gh-proxy.com
20:16:54.654  dl.stall  "下载卡住 15 秒"      done:0   host:hk.gh-proxy.com
20:17:00.698  dl.hop    换线路 3/13           hk.gh-proxy.com → gh-proxy.org   21.3 秒才换
20:17:10.771  dl.progress 0%  1.3 KB          换完 10 秒才收到第一个字节
20:17:38.827  dl.progress 11% 3.95 MB         ← 到这里已经 59.4 秒
20:17:43.828  dl.progress 29% 9.9 MB          1.4 MB/s
20:17:48.983  dl.progress 65% 21.8 MB         3.0 MB/s
20:17:51.421  dl.ok       100% 33.4 MB        72 秒
```

结论：**慢在三处，都是「等」**——

1. **首跳选错**：`hk.gh-proxy.com` 15 秒零字节。旧逻辑只看「谁先回报文件大小」，不比速度。
2. **切换太保守**：`stalled && sameLineRetry < 3` 会先同线路重连 3 次（每次 15 秒），所以 21 秒才换第一条；
   日志里更极端的例子是一条任务 `dl.stall 96 秒` 还在原地重连（20:16:29 那条）。
3. **没有「零进展」判据**：只有 `lastByteAt` 一个指标，服务器吊着吐几个字节就能一直拖。

### 改法一：新连接 10 秒零进展 → 立刻换镜像

判据不用 `lastByteAt`，而用「这次尝试开始时的 done」：

```java
if (t.status == Task.RUNNING && t.done == connDone
        && now - connAt >= NEW_CONN_GRACE_MS && !hopNow) {   // 10 秒
    hopNow = true; stalled = false; abort = true;            // 不原地重连，直接跳
    for (HttpURLConnection c : conns) c.disconnect();
    // dl.stall（WARN）：elapsed_ms + zero_progress:true
}
```

`run()` 里的 abort 分支优先看 `hopNow`：

```java
boolean jump = hopNow;  hopNow = false;
if (!jump && stalled && sameLineRetry < MAX_SAME_RETRY) { 同线路重连；continue; }
// 否则直接换下一条镜像（reason = "zero-progress 10s"）
```

`connAt / connDone` 在每轮循环开头重置，所以**每次换线路 / 每次重连都是独立计时**，
不会因为老线路曾经下过数据就被「宽限」。

### 改法二：首跳前给前 3 条线路测速

```java
// run() 里，选线路之前
boolean picked = lines.size() > 1 && speedProbe();
if (!picked && t.size <= 0 && !probeAny()) { ...失败... }
```

`speedProbe()`：并行用 chunkPool 跑 3 个 `Range: bytes=0-98303` 小请求，
各读最多 96KB，`字节数 / 耗时` 就是速度，取最快的那条；顺带从 `Content-Range` 拿文件总大小
（省掉一轮单独的 probe）。最多等 4 秒，三条都没测出来就回退到老的 `probeAny()`。
结果打一条 `dl.pick`：`speeds`（三家的 KB/s）、`chosen`、`best_kbps`。

### 改法三：`dl.hop` 字段补齐

`dl.hop` 现在带 `from` / `to` / `reason` / `elapsed_ms`：
reason 是 `zero-progress 10s`、`idle`、HTTP 码或异常原文；`elapsed_ms` 是「从开始下载到现在多久才换」。

### 首跳卡住时有没有 stall 打点

- `dl.stall`：**有**（20:16:54，15 秒那条，`done:0`）。
- `dl.reconnect`：**没有** —— 因为 `watchStall()` 开头 `if (conns.isEmpty()) return;`，
  探测阶段还没有连接可掐。2.8.0 起，零进展判定不看 `conns`，所以首跳卡住也会有 `dl.stall`（`zero_progress:true`）并直接触发换线路。

---

## 二之九、2.9.0：测速那 5 秒去哪了、失败路径卡在哪、没发版该不该报警

### 日志还原的时间线（一次「9 秒下完」的下载）

```
20:26:04.059  dl.add / flow.download.start   首条 ghproxy.net
20:26:08.062  dl.pick  "ghproxy.net:0KB/s gh-proxy.com:0KB/s hk.gh-proxy.com:0KB/s → 选 无"   n:3
20:26:09.269  dl.progress 0%  1.3 KB / 33.4 MB   ms:5207   host:gh-proxy.com
20:26:13.694  dl.ok    33.4 MB / 9s / 3.5 MB/s
```

`dl.add` 到第一条有效进度之间空了 **5.2 秒**，而 `dl.pick` 只留了一行「三条全 0KB/s」。

### 根因（两个叠在一起）

1. **采样用的是 Range 请求**（`Range: bytes=0-98303`）。gh-proxy 这类中转对 Range 会先向上游拉齐整段再回包，
   4 秒窗口里三条候选一个字节都没吐 → 三条全 0 → `chosen` 为空 → 再退回 `probeAny()` 花 1.2 秒探一轮。
   也就是说，**为了测速反而多花了 5 秒**，而且这 4 秒里没有任何一条日志。
2. **采样只在读完之后才回写成绩**（`got[idx] = n; ms[idx] = ...` 都在循环外面）。窗口一到点，
   哪怕已经读了 80KB 也读不到，日志里只剩 0 —— 于是「全 0」既看不出原因，也看不出到底读没读。

### 改法

1. **采样改用普通 GET**（和真实下载同一个请求形态，`open(t, url, -1, -1)`），读满 96KB 立刻断开。
   量到的就是下载时的真实速度，不再走中转最慢的那条 Range 路径。
2. **边读边回写**：`got / ms / ttfb` 每读到一块就在锁里更新，窗口到点也能拿到「已经读了多少、首字节多久来的」；
   没读完的按「已跑时长」折算速度（`kbps`），不会被当成 0。
3. **每个候选打一条 `dl.speedtest`**（见事件总表），另保留 `dl.pick` 一行汇总。
4. 排名规则写死，便于对照：① 读到过字节的按 `kbps` 降序；② 握手通了但没数据的按 `ttfb_ms` 升序；③ 连响应头都没拿到的垫底。
   `rank:1` 就是被选中的那条（`chosen:true`）。

### 怎么读

| 想看什么 | 看哪 |
| --- | --- |
| order 第一条为什么没选 | 比同一 `task` 下各条 `dl.speedtest` 的 `order` 和 `rank`：`order:1` 但 `rank:3`、`kbps` 低，就是它慢 |
| 到底卡在握手还是卡在传输 | `http:0` + `ttfb_ms:-1` = 连响应头都没拿到（DNS/连接/被墙）；`http:200` + `ttfb_ms:80` + `bytes:0` = 连上了但没数据 |
| 测速本身花了多久 | `probe_ms`；和 `dl.progress` 的 `ms` 对一下就知道首跳一共花了多少 |
| 有几个候选真的可用 | `dl.pick` 的 `n_ok`（0 = 全不可用，已回退 `probeAny`） |

> 注意：`dl.speedtest` 每条候选会真实读掉最多 96KB，三条最多 288KB。这是为了「首跳不选错」付的过路费，
> 比选错线路白等 15~21 秒便宜得多（2.8.0 之前 72 秒那趟就是这么亏的）。

### 失败路径的 phase（问题2）

成功路径有 `buildMs / networkMs / detectMs / notesMs / indexMs / rows`；
失败 / 预期分支现在统一带 `phase` + 已经算到的分阶段耗时 + `detail`：

| `phase` | 含义 | 同时带的字段 |
| --- | --- | --- |
| `network` | 取版本列表这一步失败（HTTP 错 / 超时 / 解析失败） | `networkMs`、`detail`（错误文案） |
| `no-release` | 请求成功，但这个仓库没发过 Release | `networkMs`、`result:no_release`、`detail` |
| `detect` | 面板要建时页面已经关了（卡在算本机安装状态） | `detectMs` |
| `build` | 建面板时抛异常 | `networkMs`、`detectMs`、`detail`（异常短名） |
| `show` | 版本列表拿到了，进 `show()` 就抛异常 | `networkMs` |

`costMs` 896 这种数以后能直接拆：`costMs ≈ networkMs + detectMs + buildMs`，差额就是主线程排队。

顺带修了个顺序 bug：老代码先判 `data` 空、后判 `error`，而网络失败时 `data` 也是 `null` ——
于是「请求失败」会被记成「这个仓库没有 Release」，还会把 no-res 缓存写进去（之后每次打开都显示「无资源」）。
现在先判 `error`。

### 「无 Release」为什么不是 WARN（问题3）

仓库作者没发过 Release 是用户可预期的正常结果（搜索结果里本来就标着「无资源 · 看主页」），
把它打成 WARN 只会让报警被预期分支稀释 —— 真出问题时反而看不见。

现在走 `Trace.endExpected(..., "no_release", ...)`：`result:"no_release"`、级别 **INFO**、`reason` 仍写「无 Release」方便人读。
想看「哪些仓库没发版」，查 `result:no_release` 即可，不用再和真失败混在一起。

---

## 二之十、2.10.0：同一份文件下成了两个任务、换镜像每次等 15~20 秒

### 日志还原的时间线（并发 + 反复换线路）

```
20:38:18.015  dl.add  928ff09023      gh-proxy.com
20:38:22.019  dl.speedtest ×3         测速正常（125 / 5 / 无数据）
20:38:30.500  dl.state  928ff09023 running 0%   ← 同时 4208c25002 也在 running 67%
20:39:00.100  dl.reconnect ×2（两个 task 同一秒各掐一次）
20:39:18.081  dl.hop  1/13  928ff09023  gh-proxy.com → ghproxy.net    60s 才换
20:39:28.159  dl.hop  2/13  928ff09023  ghproxy.net → hk.gh-proxy.com
20:39:44.619  dl.hop  3/13  928ff09023  hk.gh-proxy.com → gh-proxy.org
20:42:25.742  dl.progress 14% 5.0 MB     ← 这里已经 75 秒
20:42:37.114  dl.ok  33.4 MB / 86s / 336.7 KB/s   hops:3
```

结论：**两个任务抢同一条带宽，谁都跑不起来**；而每次换线路要等 10 秒宽限 + 建连时间，所以 `hops:3` 就吃掉 45~60 秒。

### 改法一：同一文件去重 + 并发上限 1

```java
// addTask() 最前面：同源 + 同目录 + 未完成 → 复用
Task dup = findActive(url);
if (dup != null) {
    // dl.dup（INFO）：task / state / done / pct / why=same-source
    if (dup.status == Task.PAUSED || dup.status == Task.ERROR) resume(dup);
    return dup;
}
```

```java
// start()：已经有任务在跑就排队，不并发
if (jobs.size() >= MAX_RUNNING) { queue(t, "已有任务在下载，排队等待"); return; }
...
// Job.run() 的 finally 里：这一条收工，把队列里最早那条放出来
jobs.remove(t.id); if (t.id.equals(runningId)) runningId = null; startNext();
```

`MAX_RUNNING = 1`。排队/出队各记一条 `dl.queue`（`action:wait` / `action:start` + `wait_ms`），
列表里排队任务显示「排队中 · x%」；「全部暂停」会把排队中的一起停下（否则前一条退出会自动放出下一条）。

### 改法二：换镜像后宽限期缩到 5 秒

```java
final long grace = hopFresh ? HOP_GRACE_MS : NEW_CONN_GRACE_MS;   // 5000 / 10000
if (t.done != connDone) hopFresh = false;                          // 有进展就不是「新换的」了
if (t.status == RUNNING && t.done == connDone && now - connAt >= grace && !hopNow) { ... }
```

换线路本身就是「上一条已经废了」，没必要再原地等 10 秒。`dl.stall` 里带 `grace_ms` / `hop_fresh`，能直接看出这次用的是 5 秒还是 10 秒。

### 改法三：reason 语义统一（Socket closed 是结果，不是原因）

`reasonOf(raw)` 把异常归成固定枚举，`dl.hop` 和 `fallback.mirror` 用同一套值：

| reason | 含义 | 典型 detail |
| --- | --- | --- |
| `zero_progress` | 新连接在宽限期内一个字节都没下 | —（触发者是我们自己的判据） |
| `idle` | 空闲超时后重连仍无进展 | — |
| `connect_fail` | DNS / 握手 / 拒绝连接 | `failed to connect to ghproxy.net/… after 9000ms` |
| `timeout` | 读超时 | `Read timed out` |
| `socket_closed` | 我们主动 `disconnect()` 踢出来的，或对端断流 | `Socket closed` / `unexpected end of stream` |
| `http_403` … | 服务器返回错误状态码 | `HTTP 403` |
| `error` | 其他 | 异常类名 |

> 之前的 `reason:"Socket closed"` 就是 `watchStall` 主动 `disconnect()` 导致的 —— 它是**结果**。
> 现在看到 `socket_closed` 就去 `detail` 找是谁先动的手，看同一时刻有没有 `dl.stall` / `dl.reconnect`。

### 改法四：speed 不写 0

`dl.progress` / `dl.stall` 里，速度没算出来就**不写 `speed` 字段**：

```java
if (t.speed > 0) d.put("speed", t.speed);   // 缺字段 = 这次没有有效采样
```

换线路时顺手 `rate.remove(t.id)`，不让上一条线路的旧速度（以及指数平滑衰减到 0 的值）带过来。

### 怎么读

| 想看什么 | 看哪 |
| --- | --- |
| 有没有被去重 | `dl.dup`：`task` 就是被复用的那个，后面没有新的 `dl.add` |
| 是不是在排队 | `dl.queue` 的 `action:wait` / `action:start`，`wait_ms` 是等了多久 |
| 换线路是不是变快了 | `dl.hop` 的 `elapsed_ms` 差值；`hops:3` 以前要 45~60 秒，现在应在 15~20 秒内 |
| 为什么换线路 | `reason` 看枚举，`detail` 看原文 |

---

## 二之十一、2.11.0：这次点击等了多久、测速为什么选它、dl.pick 与 dl.speedtest 的分工

这一版全部是「让日志更可核对」，没有改任何下载/渲染逻辑（除了测速样本大小和 progress 打点条件）。

### 一、`ui.click` 的 `click_to_render_ms`（问题1，本版优先项）

**原来缺什么**：`ui.click` 是**点的那一刻**就落盘，只能回答「点了几次」，回答不了「这次点完多久才有反应」。压测时想看响应延迟，只能去翻 `jank.window` / `frame.stall` —— 但那两个讲的是「某一帧卡了多久」，不是「这一次点击一共等了多久」，两件事。

**怎么量的**（`log/ClickTrace.java`，主线程）：

1. 点击发生记 `t0`，挂进待收队列；
2. `Choreographer.postFrameCallback` 连等 **2 帧**：第 1 帧 = 点击那条消息跑完、界面开始布局；第 2 帧 = 这一帧已经画出来了 → 到这一刻才算「渲染完成」，落一条 `ui.click`；
3. 如果是**打开新页面**，`page.enter` 会把最近那条点击就地收尾（Activity 启动比数帧更准），`render:"page.enter"`；
4. 兜底：1.2 秒没等到帧，照样落一条，`render:"timeout"`。

新增字段：

| 字段 | 含义 |
| --- | --- |
| `click_to_render_ms` | 点下去到首帧画出来的毫秒数 = 这次点击的响应延迟 |
| `render` | `frame` 数帧等到 / `page.enter` 开了新页面 / `timeout` 兜底 |
| `frames` | 等了几帧（正常 2；page.enter / timeout 不写） |
| `render_page` | 开新页面时落到哪个页面 |

**没有做点击去重**：连点是压测手段，每条点击各算各的，互不覆盖。待收队列只限制最多挂 16 条，超了把最老的按 `timeout` 收掉，避免无限堆积（不会吞掉新的）。

读法：`render:"frame"` + `click_to_render_ms` ≈ 16~50ms 是正常的一次切 Tab；`render:"timeout"` 说明点了之后 1.2 秒界面都没动过（要么真卡了，要么那次点击本来就没引起重绘，比如点了标题栏）。

### 二、`dl.pick` 与 `dl.speedtest` 的分工（问题4）

以前两条事件同名不同义，按 flowId 一查就分不清哪条是「候选清单」、哪条是「测速成绩」。现在：

| 事件 | 语义 | 什么时候打 | 关键字段 |
| --- | --- | --- | --- |
| `dl.pick` | **候选线路清单**（还没测速） | 列出 Mirrors 给的可用镜像时 | `order` / `n` / `lines` / `done` |
| `dl.speedtest` + `phase:"line"` | 单个候选的测速成绩 | 每测完一条（并行，所以顺序不定） | `host` / `order` / `rank` / `chosen` / `ok` / `http` / `ttfb_ms` / `kbps` / `bytes` / `ms` / `usable` / `start_ms` / `sample_bytes` / `probe_ms` |
| `dl.speedtest` + `phase:"summary"` | 整轮测速的汇总 | 一轮测速结束 | `speeds` / `chosen` / `best_kbps` / `n` / `n_ok` / `n_usable` / `parallel` / `sum_ms` / `probe_ms` |

### 三、测速样本、可用门槛、排序规则（问题2）

- 样本从 96KB 加到 **320KB**（`SPEED_SAMPLE_BYTES = 320*1024`）。96KB 太短，中转的首包抖动就能让成绩差出一倍，也不足以反映真实吞吐。
- `sample` 仍是「KB」（兼容老日志），新增 **`sample_bytes`**（字节，明确单位）。日志正文固定写「样本 320KB（仅用于排序）」—— **它只用来排序，不等于真实下载速度**（真实下载是分片/续传，能跑到 6~7MB/s，采样只跑单连接 320KB）。
- 可用门槛 `SPEED_USABLE_KBPS = 50`：`usable:false` = 这条慢到 50KB/s 以下，排序时排到最后，实测中这种线路继续下也基本是卡住。
- 排序：先按**可用性**（有字节 > 只有握手 > 连不上）；速度差 **≥10%** 按速度；差 **<10%**（比如 158 vs 157KB/s）改用 `order` 索引决胜 —— `order` 是 Mirrors 按历史成功率排好的，1KB/s 的差不足以推翻它。

### 四、并行还是串行，看 `sum_ms` 和 `probe_ms`（问题3）

测速本来就是并行的（`chunkPool` 同时提交三条 + `CountDownLatch` 等齐）。判断依据：**串行时 `probe_ms` ≈ `sum_ms`（三条之和），并行时 `probe_ms` ≈ 最慢那条**。

- 2.10.0 的证据：三条 `ms` 785 / 1715 / 2091，`probe_ms:2195` —— 等于最慢的 2091，远小于和 4591，所以是并行。
- 现在汇总里直接给 `parallel:true` + `sum_ms` + `n_usable`，不用再手算。

`start_ms` 是每条请求**发起**的时刻（相对整轮起点）：三条都接近 0 = 并行发的；如果出现 0 / 800 / 1600 这种阶梯，才说明退化成串行了。

`ttfb_ms` 各自从自己那条请求的 `t0` 算起（`sampleSpeed` 里每条入口各自 `System.currentTimeMillis()`），没有任何共用起点。2.10.0 里两条 `ttfb_ms` 都是 1639 的现象，用 `start_ms` + 各自的 `ttfb_ms` 就能核对。

### 五、`dl.progress` 的打点规则（问题5）

`PROGRESS_MS` 5000 → **2000**，新增 `PROGRESS_PCT_STEP = 15`：

```java
boolean timeUp  = now - p[0] >= PROGRESS_MS;          // 每 2 秒
boolean pctJump = pctNow - p[2] >= PROGRESS_PCT_STEP; // 或涨了 15 个百分点
if (!timeUp && !pctJump) return;
```

快下载靠百分比触发（0/15/30/…），慢下载靠时间触发，短下载也不会只剩一条 `60%`。

「卡住判定」的状态从 `plog` 拆到独立的 `stlog`（`plog` 现在还要存上次百分比，两张表混用一个 `long[]` 会互相踩下标）。

### 怎么读（这一版新增）

| 想看什么 | 看哪 |
| --- | --- |
| 这次点击多快响应 | `ui.click` 的 `click_to_render_ms`（`render` 确认是怎么收尾的） |
| 点了没反应 | `render:"timeout"` + `click_to_render_ms≈1200` |
| 测速凭什么选这条 | `dl.speedtest phase:summary` 的 `speeds` + `chosen` + `best_kbps`；不满意再看 `phase:line` 的 `order` 和 `ttfb_ms` |
| 测速是不是并行的 | `sum_ms` vs `probe_ms`；或看三条 `start_ms` 是否都接近 0 |
| 采样速度可信吗 | 不信，看 `sample_bytes`：320KB 单连接采样只用于排序；真实速度看 `dl.progress` 的 `speed` |
| 短下载有没有过程 | `dl.progress` 现在至少每 2 秒 / 每 15% 一条 |

---

## 二之十二、2.12.0：stall 比任务还长、dl.stall 丢了 flowId、第一跳卡 47.5 秒

### 一、`stall:299663` vs `ms:52765`（问题1）

**日志事实**：任务 `30a20c9965` 的 `dl.stall` 依次报 157 / 177 / 198 / 218 / 238 / 259 / 279 / 299 秒，而同一时间段的 `flow.download.end` 是 `ms:52765`（52.7 秒），`dl.hop` 的 `elapsed_ms:47555`（47.5 秒）。三个数互相矛盾。

**根因**：卡住时长原来算的是「这个任务的 `done` 上次增长是什么时候」，那个时刻存在一张**按任务 id** 的表里（`stlog`）：

- 只在 `t.done` 增长时刷新；
- 换线路（`dl.hop`）不清；
- 任务重建 / 暂停再恢复也不清。

而这条任务的 `done` 从 21:10:57 起就卡在 `2441216` 一直没涨（正是连着换 12 条 mirror 的那一段），于是同一个「上次增长时刻」被一路沿用，冷冰冰地累加到 299 秒 —— 它早就跨过了 hop、跨过了 flow，甚至跨过了上一次任务生命周期。

**它答的也不是想问的问题**：真正要判断的是「**这条连接**多久没收到字节」（决定要不要换镜像），而不是「这个任务多久没涨过」。

**改法**（`logStall` 重写，表删掉）：

```java
Job j = jobs.get(t.id);
if (j == null) return;                       // 没有下载线程，交给 dl.state 报 orphan

long[] m = meta.get(t.id);
long taskStart = m == null ? j.connAt : m[0];
long taskMs = Math.max(0, now - taskStart);  // 任务跑了多久（与 dl.hop 的 elapsed_ms 同一起点）
long connMs = Math.max(0, now - j.connAt);   // 这条连接开了多久

long idleFrom = Math.max(j.lastByteAt, j.connAt);  // 本次连接最后一次收到数据的时刻
long idle = Math.max(0, now - idleFrom);
if (idle > taskMs) idle = taskMs;            // 护栏：卡住时长永远 ≤ 任务总时长
```

- `lastByteAt` / `connAt` 是下载线程自己的字段，每建一条新连接都会重置（`run()` 循环开头 `lastByteAt = connAt = now`），所以 `idle` 天然跟着连接走，不会再跨 hop 累积。
- 新增 `task_ms` 字段，`dl.stall` 现在同时给三个数，一眼能对上：

| 字段 | 含义 | 三者关系 |
| --- | --- | --- |
| `stall` | **本次连接**多久没收到新字节 | ≤ `conn_ms` ≤ `task_ms` |
| `conn_ms` | 这条连接开了多久 | ≤ `task_ms` |
| `task_ms` | 这次下载一共跑了多久（= `dl.hop` 的 `elapsed_ms` 基准） | 最大 |

判 `dl.stall` 是不是正常：`stall` 应该略小于 `conn_ms`（连接刚建就卡 = 两者几乎相等），而 `conn_ms` 一定小于 `task_ms`。若再看到 `stall > task_ms`，那就是又回到「跨连接累积」的老 bug 了。

### 二、`dl.stall` 只带 traceId、没有 flowId（问题2）

**原因**：这条日志是主线程 ticker 打的（`watchStall` 里那两条才在 `d` 里显式写了 `flowId`）。主线程没有 `Trace.attach`，`Logx.write()` 只能补上全局的 `traceId`，`flowId` 就空着。

**改法**：`logStall` 里显式带上，和另外两条保持一致：

```java
d.put("flowId", j.flow.id);   // 主线程没绑 flow，必须显式给
```

### 三、第一跳 47.5 秒才换镜像（问题3）

把 47.5 秒拆成两段，性质完全不同：

| 时间 | 事件 | 说明 |
| --- | --- | --- |
| 21:15:16.7 | 任务开跑 | 起点（`elapsed_ms` 的 0 点） |
| 21:15:30.7 | `dl.hop 1/13` gh-proxy.com → ghproxy.net | 第一条线路 10 秒零进展 + 首跳测速，**判定正确** |
| 21:15:35.7 | `dl.stall` 线路零进展 5 秒 | ghproxy.net 5 秒没数据，**判定也正确**（宽限 5s 生效） |
| 21:16:04.2 | `dl.hop 2/13` → hk.gh-proxy.com | 真正的换线路，比判定晚了 **28.5 秒** |

所以不是「10 秒判定没生效」，也不是「重连把计时清零累加」—— 判定在 5 秒就做出来了，**是掐不动**。

**根因**：连接原来要等 `getResponseCode()` 返回才登记进 `conns`，而握手 / 等响应头阶段主线程手里根本没有连接可 `disconnect()`，只能干等 9 秒连接超时（遇到 302 再重定向又是一轮）。日志上就表现为「判定很快、换线路 28 秒后才发生」。

**改法一：打开就登记，响应后立刻看 abort**

```java
HttpURLConnection c = open(t, t.url, pos, end);
job.conns.add(c);                       // 关键：握手阶段就登记，主线程才掐得动
job.lastByteAt = System.currentTimeMillis();
int code = c.getResponseCode();
if (job.abort || job.cancelled || job.paused) {
    job.conns.remove(c); c.disconnect();
    throw new IOException("aborted");    // 握手这几秒里已经判定要换线路：不再接着下载
}
```

**改法二：别让一条卡住的分片拖住整次换线路**

```java
long abortAt = 0;
while (!latch.await(200, TimeUnit.MILLISECONDS)) {
    if (cancelled) break;
    if (abort || hopNow) {
        if (abortAt == 0) abortAt = System.currentTimeMillis();
        else if (System.currentTimeMillis() - abortAt > 1500) break;   // 最多再等 1.5 秒
    }
}
```

单线程续传「跳过已下载字节」的循环里也加了 abort 检查（2.4MB 的 skip 也可能要几秒）。

**改法三：零进展用「线路锚点」，不被重连重置**

```java
volatile long lineAt = System.currentTimeMillis();  // 这条线路开始尝试 / 最后有进展的时刻
volatile long lineDone = 0;                          // 那一刻的 done

// watchStall：
if (t.done != lineDone) { lineDone = t.done; lineAt = now; hopFresh = false; }  // 有进展才刷新
if (t.status == Task.RUNNING && now - lineAt >= grace && !hopNow) { /* 换线路 */ }
```

`lineAt/lineDone` **只在换线路和真正有进展时更新**，同线路重连不动它 —— 于是「连续零进展累计 ≥ 宽限期」就直接换镜像，不会因为「重连一次、计时重来」而被无限推迟。新日志字段 `line_ms`（这条线路连续零进展多久）、`reconn`（这条线路重连了几次）可以直接核对。

### 怎么读（这一版新增）

| 想看什么 | 看哪 |
| --- | --- |
| 卡住时长对不对 | `stall` ≤ `conn_ms` ≤ `task_ms`；和 `dl.hop` 的 `elapsed_ms` 同一个 `task_ms` 基准 |
| 卡的是「连接」还是「整条线路」 | `stall`（连接）vs `line_ms`（线路，含重连） |
| 重连有没有在拖时间 | `reconn` > 0 且 `line_ms` 明显大于 `stall` |
| 为什么判定完很久才换 | 现在不该再出现；若仍出现，看 `dl.stall` 到 `dl.hop` 的时间差，> 2 秒说明还有掐不断的握手 |

---

## 二之十三、2.13.0：测速那 4 秒怎么缩到 1.5 秒、盲切怎么认、僵尸怎么收

### 一、测速收工条件（问题2）

2.12.0 的现场：`probe_ms:4001`，整次下载 `ms:11854` —— 测速占了 **36%**。三条候选里 `hk.gh-proxy.com` 是 `http:0 / ms:0 / ttfb_ms:-1`（连响应头都没拿到），但整轮还是老老实实等满了 4 秒窗口。

三个改法：

```java
// ① 单镜像首字节 1.5 秒：测速连接用短超时（不影响真实下载的 9s/15s）
c.setConnectTimeout((int) SPEED_TTFB_MS);   // 1500
c.setReadTimeout((int) SPEED_TTFB_MS);

// ② 读到首字节后至少再量 1.2 秒（或读满 320KB）就收
long deadline = t0 + SPEED_TTFB_MS;
while (n < SPEED_SAMPLE_BYTES) {
    int r = in.read(buf); ... n += r;
    if (deadline == t0 + SPEED_TTFB_MS) deadline = now + SPEED_MIN_WINDOW_MS;  // 首字节到了
    if (now >= deadline && n >= 32 * 1024) break;    // 量够 32KB 以上才有意义
}

// ③ 早收工：已有一条可用成绩后，其余最多再等 0.8 秒
if (fin[i] == 1 && got[i] > 0) graceAt = now;
else if (now - graceAt >= SPEED_GRACE_MS) { stop = "grace"; break; }
```

- 首字节超时的那条会被明确标成 `err:"ttfb_timeout"`，不再是「空 err 的 0 字节」；
- 汇总新增 `stop`：`all_done` 全测完 / `grace` 已有人可用、剩下的没再等 / `cap` 撞到 4 秒硬上限；
- 汇总新增 `ttfb_cap_ms`（门槛值），看日志时不用再猜这个 1.5 秒是哪来的；
- 预期 `probe_ms`：正常 1.3~1.6 秒（原来 4001ms），最坏仍由 4 秒上限兜底。

### 二、`blind`：换过去的是「测过速的」还是「盲切」（问题1）

先说结论：**fallback 会继续取 order 里其余线路**。`lines` 就是 `Mirrors.candidates()` 的全部候选（日志那条任务最后 hop 到了 `12/13`），测速只覆盖最前面几条，之后换过去的都没测过。

以前日志看不出这个区别，现在 `dl.hop` / `fallback.mirror` 都带两个字段：

| 字段 | 含义 |
| --- | --- |
| `blind` | `true` = 目标线路**没测过速**，切过去能跑不能跑全看运气 |
| `probed` | 这轮测速覆盖了前几条（配合 `lines` 就知道还剩多少条是盲区） |

`blind:true` 时文案也会写成「换线路 5/13 · a → b（未测速盲切）」，一眼能认。同时测速条数从 3 提到 4，盲区小一点（因为有了 1.5 秒超时 + 早收工，多测一条基本不加时间）。

读法：一次下载里如果 `blind:true` 的 hop 特别多，说明前几条测速结果都不行、后面全靠撞 —— 这种时候该考虑的是「候选池质量」而不是「再换快点」。

### 三、`click_to_render_ms` 再拆两半（问题3）

2.12.0 只有 `click_to_render_ms` 一个总数。70ms 这种毛刺只能猜是「主线程忙」还是「绘制重」。现在拆开：

| 字段 | 含义 | 大了说明什么 |
| --- | --- | --- |
| `first_ms` | 点下去到界面开始重绘（第 1 帧） | 主线程忙：输入分发、布局、数据绑定、`setAdapter` |
| `draw_ms` | 第 1 帧到这一帧画完 | 绘制重：GPU、过度绘制、大图缩放 |

日志那条 70ms 的实际情况：`render:"frame"`、`frames:2`、**没有**伴随 `page.enter` —— 说明它是在当前 Activity 内切 Tab，不涉及 Activity 重建、也不涉及 `page.resume` 的数据刷新，就是一次提交慢。以后再看到尖峰，直接看 `first_ms` / `draw_ms` 谁大即可。

### 四、僵尸任务第一批：`dl.cancel` + 孤儿回收

**为什么现在做**：`MAX_RUNNING=1` 的串行队列靠 `runningId` 放行下一条。只要有一条任务卡在 `RUNNING` 但线程已经没了（被系统杀 / 异常路径没走到 `finally`），`runningId` 就永远指着它 —— 队列后面所有任务再也起不来，表现是「点了下载没反应、进度条不动」，而且日志里一条线索都没有。

**1）统一出口 `cancel(task, why)`**

```java
j.cancelled = true; j.abort = true;
for (HttpURLConnection c : j.conns) c.disconnect();   // ① 先掐网络
tasks.remove(t); rate.remove(t.id); queuedAt.remove(t.id);  // ② 摘任务
deleteQuietly(new File(t.path)); deleteQuietly(new File(t.path + ".part"));  // ③ 删半截文件
if (t.id.equals(runningId)) { runningId = null; freed = true; }              // ④ 释放串行位
startNext();                                                                  // ⑤ 放行队列
// ⑥ dl.cancel：取消前状态 / 已下 / 线程是否还活着 / why
```

`remove()` 现在也走这个出口。以前它只做「字段清空 + 删文件」：不关连接（线程还在往删掉的文件里写）、不释放 `runningId`（队列堵死）、不写日志（任务凭空消失）。

**2）ticker 每轮回收孤儿**

```java
// ticker.run() 第一行
reclaimOrphans();
// 内部：status==RUNNING 但 jobs 里没有 → 改 PAUSED + 原因「下载线程已丢失，点继续可续传」
//       + 释放 runningId + dl.state(why=孤儿任务，已自动回收)
```

刻意保守：**不删任务、不删文件**，只暂停并写清原因，用户点继续就能从 `done` 续传；同时保证队列能继续跑。

### 怎么读（这一版新增）

| 想看什么 | 看哪 |
| --- | --- |
| 测速为什么还是慢 | `dl.speedtest phase:summary` 的 `probe_ms` + `stop`：`cap` 说明真有人慢到底，`grace` 说明已经开始省时间了 |
| 哪条镜像被判死 | `phase:line` 里 `usable:false` + `err:"ttfb_timeout"` |
| 换的是测过的还是盲的 | `dl.hop` 的 `blind` / `probed` |
| 点击尖峰卡在哪一段 | `first_ms`（主线程忙）vs `draw_ms`（绘制重） |
| 任务为什么凭空消失 | `dl.cancel`：`why`（remove / orphan）+ `state` + `pct` + `thread_alive` |
| 队列为什么不动 | 先看 `dl.state` 有没有 `why:"…孤儿任务，已自动回收…"`；再看 `dl.queue action:start` 是否出现 |

---

## 二之十四、2.14.0：门槛为什么不能再写死 32ms、帧率塌了跟单帧慢不是一回事、Tab 动画怎么验

这一版两条线各做第一步：日志侧「高帧率适配」，动效侧「Tab Fade Through + 按压缩放」。两者共用一个前提 ——
**「卡」的标准必须跟着屏幕刷新率走**。

### 一、`budget_ms` 从哪来，为什么慢帧门槛是 `2 × budget`

`budget_ms = 1000 / refresh_hz`：这块屏给一帧的预算。60Hz → 16.7ms，90Hz → 11.1ms，120Hz → 8.3ms。

以前 `jank.window` 写死 `SLOW_FRAME_MS = 32`，问题在两个方向都有：

| 屏幕 | 一帧 25ms 意味着 | 写死 32ms 的判定 |
| --- | --- | --- |
| 60Hz | 掉 1 帧多 | 不报（25 < 32）——漏 |
| 120Hz | 掉了整整 2 帧（预算 8.3） | 不报 —— 严重漏 |
| 30Hz（省电） | 还没到预算 | 报 —— 误报 |

所以门槛改成动态：

```java
private static long budgetMs() { return DisplayWatch.budgetMs(); }        // 1000 / refresh_hz
private static long slowMs()   { return Math.max(4, budgetMs() * 2); }    // 掉两帧以上才算慢
private static long stallMs()  { return Math.max(500, budgetMs() * 40); } // 冻帧：约 40 帧没出
```

`2 ×` 的理由：一帧偶尔晚一点是正常的（VSYNC 抖动、系统调度），但**连续漏掉一个 vsync 就是一个可感知的卡顿**，
按「超过两帧预算」算，正好把「轻微抖动」和「真的卡了」分开。`stallMs` 用 40 倍预算（60Hz ≈ 667ms），
因为冻帧的定义是「用户已经明显感觉到画面不动了」，不是「有点慢」。

**顺序有讲究**：`DisplayWatch.install()` 必须在 `PerfWatch.install()` 之前，否则第一批窗口会拿到默认 60Hz 的预算。

### 二、`frame.histogram` 和 `jank.window` 的 `slow` 是两件事

- `slow` / `slow_pct` 是**比例**：「这 5 秒 300 帧里 40 帧慢」。
- `frame.histogram` 是**形状**：「这 40 帧慢在 20ms 还是 200ms」。

同样是 13% 的慢帧率，全落在 16-32ms 桶 vs 全落在 >50ms 桶，是两种完全不同的病：前者多半是布局/绑定略重，
后者基本是主线程被 IO 或锁堵住。所以两个都留：

```
frame.histogram  h8 / h8_16 / h16_32 / h32_50 / h50   + refresh_hz / budget_ms / slow_ms / frozen
```

桶边界是绝对毫秒（8/16/32/50），**故意不跟着刷新率缩放** —— 它描述的是「帧间隔长什么样」这个客观分布，
缩放反而会让不同刷新率的日志没法横向比较。判定用的门槛在 `slow_ms` 里，两者分开。

`p95_ms` / `p99_ms` / `samples` 补的是平均值骗人的问题：avg 20ms 可能是「全是 20ms」，也可能是「290 帧 8ms + 10 帧 300ms」，
后者才是用户嘴里的「卡」。样本最多存 2048 个 int，排序在主线程只要几十微秒。

### 三、`fps.drop`：帧率整体塌了，和「某一帧慢」不是一回事

```
fps.drop  target_hz / actual_hz / ratio / reason(thermal|low_power|background|unknown) / window_ms / worst_ms
```

触发条件：`actual_hz / target_hz < 0.85`（`DROP_RATIO`）。典型场景是刷微博时系统热降频把 120Hz 压到 60Hz，
或者省电模式锁 30Hz —— 这时候 `jank.window` 只会看到一堆「都还行」的帧，因为每帧都在预算内，
但用户明显觉得「不跟手」。**这类问题改代码没用**，先看 `reason` 是不是 `thermal` / `low_power`，是就别在 App 里找了。

### 四、`display.mode` / `fps.request` / `thermal.state` 三件套

```
display.mode   refresh_hz / supported_hz / mode_id / mode_count / power_save / thermal / trigger(start|mode_change|power_save|thermal)
fps.request    requested_hz / actual_hz / way(preferred_display_mode|unsupported|fail) / mode_id
thermal.state  before_hz / after_hz / before_mode / after_mode / thermal / power_save / trigger
```

`fps.request` 用 `setPreferredDisplayModeId`（API 23+）而不是 `Window.setFrameRate`（API 30）—— minSdk 24，
用不了后者。代价是部分 ROM 会忽略这个请求，所以必须回读 `actual_hz`：**请求值不等于真实值**，
日志里两个都留着，被拒时一眼看得出来。

`thermal.state` 在 API 29+ 走 `addThermalStatusListener`；24~28 没有这个回调，退化成「显示模式指纹变了就重读一次」
（`refreshFromSystem()`），可能漏掉短暂的温度波动，但不会卡死。

### 五、Tab 切换的规格和 `anim.end` 怎么读

| 项 | 值 | 依据 |
| --- | --- | --- |
| 总时长 | 220ms | Material 3 短转场 200~300ms |
| 时间分配 | 出 35% / 进 65% | Fade Through 规范（先走，再进，中间极短交叠） |
| 旧内容 | alpha 1→0，scale 1→0.98 | 缩小暗示「退到后面去」 |
| 新内容 | alpha 0→1，scale 0.98→1 | 放大暗示「到前面来」 |
| 曲线 | FastOutSlowIn（`PathInterpolator(0.4,0,0.2,1)`） | Easing.standard |
| 列表按压 | scale 1→0.98，100ms | 只动 transform，不碰 margin/padding |

为什么不用平移：切 Tab 是同层级、无父子关系的视图互换，平移会暗示「空间上的前后关系」（那是页面转场该表达的）。
Tab 用 Fade Through，页面跳转才用 Shared Axis X（下一步做）。

```
anim.end  anim(tab|sheet|page) / ms / frames / expect_frames / dropped_frames / budget_ms / refresh_hz
```

读法：`expect_frames = round(ms / budget_ms)`（按当前刷新率本该有几帧），`dropped_frames = expect - frames`。
220ms 在 120Hz 上应该 26 帧，日志写 `frames:14 dropped_frames:12` 就是掉了一半 —— **光看 ms 是看不出来的**，
耗时永远准时报 220ms，因为动画时长是定时器，画不画得出来是另一回事。

### 怎么读（这一版新增）

| 想看什么 | 看哪 |
| --- | --- |
| 这块屏到底多少 Hz | `display.mode` 的 `refresh_hz` / `supported_hz`；后面所有判定都按它 |
| 高刷请求生效了吗 | `fps.request` 的 `requested_hz` vs `actual_hz`；`way:fail` 说明接口异常 |
| 卡是按什么门槛判的 | `jank.window` 的 `budget_ms` + `slow_ms`；和 `refresh_hz` 对得上就没错 |
| 是偶尔卡一下还是整体掉帧 | 偶尔 → `jank.window` 的 `p99_ms` / `worst_ms`；整体 → `fps.drop` 的 `ratio` + `reason` |
| 慢帧是「略慢」还是「卡死」 | `frame.histogram`：集中在 16-32 还是 >50 |
| 是不是系统压的 | `fps.drop reason:thermal|low_power`、`thermal.state` 的 `before_hz → after_hz` |
| Tab 切换掉帧多少 | `anim.end` 的 `dropped_frames`；连续几条都是 0 才算真的流畅 |
| 动画慢在哪个环节 | `anim.end ms` 稳定 220 但 `dropped_frames` 高 = 渲染跟不上；`ms` 本身超 300 = 主线程被堵 |

---

## 二之十五、2.15.0：四条「新代码自己造的假日志」怎么修

2.14.0 的新事件都能落盘了，但日志里出现了四类假数据。这版一条条拆，全是新代码的 bug，不是设计问题。

### 一、`fps.drop` 判出假掉帧（`73.6/120Hz · background`，但 `frames:368`）

现场：三条 `fps.drop` 全部 `reason:"background"`，同时 `frames:368`、`pg:MainActivity`。前台在 120Hz 屏幕上渲染了 368 帧，
不可能是后台。两个根因：

1. **分母用错**：结算时写死 `windowMs = 5000`。而那个窗口的真实经历是「前台渲染约 2 秒 → 切后台 10 秒 → 回前台第一帧才发现该结算」，
   368 帧 ÷ 5 秒 = 73.6fps，纯算术产物。
2. **归因取错时刻**：`dropReason()` 看的是「结算那一刻在不在前台」，而结算恰好发生在刚回前台的第一帧 → 必然判 `background`。

改法：

```java
// ① 逐帧累计「前台毫秒」（分母）
winFgMs += dt - bg;                       // bg = 这一帧间隔里落在后台的毫秒

// ② 结算：分母是 fgMs，不是常量 5000
long span = nowMs - winStart;
boolean partial = span > WINDOW_MS * 3 / 2;   // 窗口被后台/息屏拉长了
DisplayWatch.fpsDrop(frames, fgMs, span, worst);   // actual = frames * 1000 / fgMs

// ③ 归因按「后台占比」，不按「此刻在不在前台」
private static String dropReason(long fgMs, long spanMs) {
    if (spanMs > 0 && fgMs * 10 < spanMs * 9) return "background";   // 前台占不到 90%
    if (powerSave()) return "low_power";
    if (thermal() >= 2) return "thermal";
    return "system";
}

// ④ 残缺窗口只记形状，不下结论
if (partial) { /* 只发 frame.histogram(partial:1)，不判 fps.drop / jank.window */ }
```

`fps.drop` 里新增 `fg_ms`（算帧率用的前台毫秒）和 `window_ms`（改成窗口真实跨度）。两者一比就知道这个窗口是不是完整的 5 秒。

### 二、`thermal.state` 启动假事件（`120.0→120.0Hz`、`before_mode:-1`、WARN）

根因：`addThermalStatusListener` 注册时会**立刻回调一次当前状态**，代码把它当成了「变化」；`before_mode` 那时还没初始化，就是 -1。
而且这种事根本不该是 WARN。

```java
private static volatile int lastThermal = Integer.MIN_VALUE;   // MIN_VALUE = 还没建基线

public void onThermalStatusChanged(int status) {
    if (lastThermal == Integer.MIN_VALUE) { lastThermal = status; return; }  // 第一次只记不落盘
    if (status == lastThermal) return;                                      // 同状态重复回调
    lastThermal = status;
    thermalState("thermal_" + status);
}

// thermalState() 里再兜一道 + 降到 INFO
if (Math.abs(beforeHz - hz()) < 0.5f && beforeMode == modeId && beforePs == powerSave()) return;
Logx.event(Logx.PERF, LogEvents.THERMAL_STATE, ...);
```

### 三、`anim.end` 出现 `ms:1 · 0/1 帧` 的假动画

`fadeThrough(host, null)`（收面板）走的是「`in == null`」分支：代码既在那里立刻 `end(t)`，`out` 动画结束时的 `endAction` 又调一次
`end(t)`（被 `done` 挡住）。结果真动画（220ms）**没有日志**，留下的是一条 1ms 的假记录。

```java
boolean[] started = {false};
...
if (out 可见) { started[0] = true; out.animate()... }
if (in != null) { started[0] = true; in.animate()... }
else if (!started[0]) end(t);     // 只有真的什么都没启动，才当场收尾
```

### 四、`frame.histogram` 在 120Hz 上 `h8` 恒为 0

桶边界 8/16/32/50 是按 60Hz 写的。120Hz 的正常帧间隔是 8.3ms，全部落进 `8-16` 桶，于是日志长这样：
`<8:0 8-16:585 16-32:4` —— 看起来「没有一帧正常」，实际全是好帧。**这就是「阈值写死」在直方图上的翻版。**

> **现状（2.16.1 起）**：按预算的相对桶 `r1..r5` **已经删掉**。原因是它的区间 (2×,3×] 在 120Hz 上是 17~24ms，
> 而毫秒桶 `h16_32` 是 17~32ms —— 边界不同却长得像同一件事，日志里会出现「r3:2 但 h16_32:3」这种看着矛盾的数。
> 现在只留一套：`h8 / h8_16 / h16_32 / h32_50 / h50` 描述形状，`slow`（= 超 2×预算的帧数，
> 恒等于 `h16_32 + h32_50 + h50`）描述「掉了几帧」，`slow_ms` 给出本窗口的动态门槛，三者由同一份 dt 一次判完。
> 120Hz 上「正常」要看 `h8`（≤8ms）+ `h8_16`（9~16ms）两桶一起看，别再单独看 `h8`。

**2.16.4 起还有一条门槛**：全绿的窗口（`slow=0`、`frozen=0`、最差帧 <33ms、非残缺窗）不再每 5 秒落盘，
最多每 30 秒留一条快照。静置 1 分钟应该只剩 2 条左右；一旦真出现慢帧，当窗口立刻落盘。

### 五、顺带：`actual_hz:73.5999984741211`

代码写 `Math.round(x * 10) / 10f` 得到 float，而 `JSONObject` 只有 `put(String, double)`，float 被自动升成 double 打出了二进制真值。
改成 `/ 10.0`（double 除法）就是 73.6。所有类似的 `/10f` 一起改了。

### 怎么读（这一版变化）

| 想看什么 | 看哪 |
| --- | --- |
| 这条 fps.drop 是真的吗 | `window_ms` 是否 ≈ `fg_ms`；不等说明窗口跨了后台，本该被 `partial` 拦掉 |
| 掉帧是系统压的还是代码慢 | `reason:system` + `jank.window` 的 `slow_pct` 高 → 代码；`reason:thermal/low_power` → 环境 |
| 120Hz 上到底有没有掉帧 | 看 `frame.histogram` 的 `r1`/`r2`（别看 `h8`，那是 60Hz 口径） |
| 动画到底顺不顺 | `anim.end dropped_frames`；`ms:1`/`frames:0` 这种假记录已不会再有 |
| 刷新率变过吗 | `thermal.state` 只在真变化时出现；启动时不再有 `120→120` 噪声 |

---

## 二之十六、2.16.0：一次点击拆成几个阶段、渲染慢在主线程还是 GPU、12 项诊断补全

### 新事件（全部只往 `d` 加字段，公共字段没动）

| 事件 | 级别 | 什么时候发 | `d` 里的关键字段 |
| --- | --- | --- | --- |
| `click.trace.start` | INFO | 手指按下、真正派发到 View 那一刻 | `clickId`、`page`、`x`、`y` |
| `click.trace.stage` | INFO | **慢点击才发**（2.16.5：总耗时 ≥120ms 或任一阶段 ≥60ms），在 `click.trace.end` 之前一次性补发 | `clickId`、`stage`、`ms`（该阶段）、`since_click_ms`、`batched` | 正常快点击不落这几条，只看 `ui.click` + `click.trace.end`（end 里有 `stages`/`stages_logged`/`slowest_stage` 说明有没有展开）；`batched:1` = 收尾时补发 |
| `click.trace.end` | INFO | 首帧画出且动画结束后 | `clickId`、`total_ms`、`first_frame_ms`、`visible_ms`、`anim_ms`、`slowest_stage`、`exit` |
| `window.visible` | INFO | 页面真正可见 | `page`、`from_click_ms`、`frames` |
| `render.thread` | PERF（INFO） | 每 **10 秒**（2.16.5：5s→10s） | `draw_ms`、`main_ms`、`gpu_ms`、`max_ms`、`max_total_ms`、`max_main_ms`、`max_gpu_ms`、`max_wait_ms`、`frames`、`dup_skipped`、`who`、`fps` | `max_ms`/`max_total_ms` = 最慢一帧的**总时长**（vsync→呈现完成）；`max_main_ms` 主线程、`max_gpu_ms` GPU、`max_wait_ms` = 总-主-GPU（等 VSYNC/交换缓冲）；三者相加等于总时长；`dup_skipped` 是被去重丢掉的重复回调数，约等于唯一帧数属正常 |
| `scroll.jank` | PERF | 一次滚动停下 | `page`、`distance_px`、`frames`、`slow`、`worst_ms` |
| `input.latency` | PERF | 有触摸的那一帧 | `down_to_draw_ms`、`dispatch_ms`、`handler_ms` |
| `app.ready` | PERF | 首帧提交后一条（**每个进程只一条**，转屏/重建不再刷） | `process_ms`、`app_ms`、`act_ms`、`inflate_ms`、`layout_ms`、`first_frame_ms`、`sum_ms`、`cold` | 五段首尾相接：`process_ms` 进程→App.onCreate 入口；`app_ms` App.onCreate 本体（2.16.4 起不含进程段）；`act_ms` onCreate 入口→setContentView 前；`inflate_ms` setContentView 本体；`first_frame_ms` 进程→首帧 vsync；`layout_ms` 首帧 vsync→第二帧 vsync（首帧的 measure/layout/draw）；`sum_ms`=前四段之和，用来对账 |
| `mem.sample` | PERF | 60 秒 | `java_kb`、`native_kb`、`pss_mb`、`trim` |
| `pool.state` | PERF | 10 秒（下载中） | `jobs`、`alive`、`conns`、`running`、`queued` |
| `log.health` | PERF | 5 分钟 | `queue`、`dropped`、`files`、`kb` |
| `redact.check` | PERF | 每次启动 | `ok`（5 = 五类都命中）、`phone`/`mail`/`token`/`bearer`/`jwt` |

`stage` 的取值固定这几个：`inflate`（建布局）、`data`（查/填数据）、`first_frame`（首帧提交）、`draw`（绘制完成）、`window_visible`（页面可见）、`anim_end`（转场动画结束）。

### 为什么要把 `click_to_render_ms` 拆成阶段链

`click_to_render_ms` 只说「这次点击 47ms 才画出来」。47ms 可能是三种完全不同的病：

1. **按下到派发就花了 30ms** —— 主线程在忙别的（`dispatch_ms` 大），跟这个页面无关；
2. **首帧很快，但内容是空的** —— `first_frame` 12ms、`data` 200ms，用户看到的是空列表闪一下；
3. **首帧好了，动画在拖** —— `first_frame` 13ms、`anim_end` 300ms，那是设计如此，不是卡。

拆开之后，`slowest_stage` 直接告诉你该去改哪一段。`clickId` 串起同一次点击的所有行，一次点击在日志里是一组而不是散落的几条。

一次点击还没走完又点了下一下：旧链按 `exit:superseded` 收掉（不丢日志），新链重新开始 —— 保证任何时刻只有一条活跃链，`stage` 不会串到别的点击上。3 秒还没到首帧的按 `exit:timeout` 收，避免链永远挂着。

### 渲染慢在主线程还是 GPU：`render.thread` 怎么读

数据来自 `Window.addOnFrameMetricsAvailableListener`（API 24+），是系统自己量的，不额外插桩：

- `draw_ms` = RenderThread 的绘制耗时（`DRAW_DURATION`），`gpu_ms` = GPU 完成耗时（`GPU_DURATION`，**API 31+ 才有，低版本是 -1**）；
- `main_ms` = 主线程处理这一帧的耗时（`UNKNOWN_DELAY + INPUT_HANDLING + ANIMATION + LAYOUT + MEASURE + SYNC` 那几段的总和）；
- `who` = `main` 还是 `gpu`，按两者谁大判。

`main 高 + draw 低` = 主线程在算（布局、数据、正则），去查代码；`draw/gpu 高 + main 低` = 画得太重（多层半透明、阴影、大图），去查视觉层。这两个方向的修法完全相反，以前只有「一帧 30ms」是分不出来的。

### 滚动单独记：`scroll.jank` 和 `jank.window` 的分工

`jank.window` 是时间窗口（每 5 秒），里面混着「点一下」「滚一段」「页面在切」。`scroll.jank` 只在 `DRAGGING/FLINGING → IDLE` 这一段数帧，且要求 `frames ≥ 8 && distance ≥ 200px` 才记（太短的滑一下没统计意义）。**「滚动卡」和「页面随便哪一帧卡」是两个问题，混在一个窗口里就查不出哪个。** 带 `page`，是因为同一个 App 里不同列表的滚动成本差别很大（有图的列表 vs 纯文字）。

### 12 项诊断：为什么要加这些

- `app.ready` 三段分解：`app_ms` 大 → 初始化里塞了重活（日志、预热线路、root 自检）；`act_ms` 大 → `onCreate` 里同步建布局；`first_frame_ms` 才是用户感知的「打开速度」。
- `mem.sample`：`pss_mb` 涨而 `java_kb` 不涨，通常是 Bitmap/Native；`trim` 变了说明系统已经压过内存，之后掉帧/被杀都能对上。
- `pool.state`：`alive > jobs` 说明有僵尸没回收；`conns` 远大于 `threads × 2` 说明连接泄漏。这两条是「速度 0 但状态 running」最常见的两个真因。
- `log.health`：`queue` 长期接近 4000 或 `dropped` 在涨，说明日志写盘跟不上 —— 那时候日志本身就在拖慢 App，得先修日志。
- `redact.check`：五类 PII 正则哪天被改坏，原文就会进日志。启动跑一次样本，`ok:5` 才敢说「日志可以外发」。
- `env.snapshot` 补的 `dns` / `proxy`：加速站「全线路失败」时，先看 DNS 是不是被换成了会污染的那个，再看系统代理是不是挂了个已经不通的地址。
- `schema`（值 3）：`d` 里的键会随版本变，解析脚本按它决定该有哪些字段，不靠猜。
- 动态日志级别：设置里开「详细记录」→ `minLevel=INFO`，关掉 → `WARN`。以前是硬写 `WARN`，用户遇到偶发问题只能装专用包。
- 崩溃前环形缓冲 40 → 120 条：40 条只够看「崩之前最后几下」，120 条能看到「崩之前做了什么操作链」。

### 怎么读（这一版变化）

| 想看什么 | 看哪 |
| --- | --- |
| 这次点击到底慢在哪 | `click.trace.end` 的 `slowest_stage`；再回看同 `clickId` 的 `stage` 明细 |
| 是主线程慢还是 GPU 慢 | `render.thread` 的 `who`，配合 `main_ms`/`draw_ms` |
| 滚动卡还是页面卡 | 滚动卡看 `scroll.jank`，其它看 `jank.window` |
| 下不动但状态是 running | 先看 `pool.state`（`conns`/`alive`），再看 `dl.fail` 的 `zero_ms`/`hops` |
| 打开 App 慢 | `app.ready` 的三个数，看是哪一段 |
| 日志能不能外发 | `redact.check` 的 `ok` 是不是 5 |

---

## 二之十七、2.16.1：三个数必须能对上、「≤8ms」到底算哪一桶、动画掉帧到底是谁抢的那一帧

### 1. `click.trace.end` 的口径（这版改了定义，读法也变了）

| 字段 | 定义（写死，不再变） |
| --- | --- |
| `total_ms` | 按下 → 这一帧画完。**等于** `ui.click` 的 `click_to_render_ms` |
| `first_frame_ms` | 按下 → 第 1 帧（界面开始重绘）。等于 `ui.click` 的 `first_ms` |
| `draw_ms` | 第 1 帧 → 画完。等于 `ui.click` 的 `draw_ms` |
| 恒等式 | `first_frame_ms + draw_ms == total_ms` |

以前 `draw_ms` 写的是「按下 → 画完」的累计值，而 `ui.click` 的 `draw_ms` 是差值 —— 同一个名字两种口径，于是出现 `total 10 / first 7 / draw 9`（7+9≠10）。
现在由 `ClickTrace` 在收尾时把三个数一起交给链路（`ClickChain.frames(total, first, draw)`），`end` 不再自己按打点时刻重算。`d.draw_src` 标明这份数是 `ui.click`（正常）还是 `stage`（兜底，拿不到帧时）。

`click.trace.stage` 里两个字段也明确了：`ms` = **本阶段耗时**（上一阶段 → 这一刻），`since_click_ms` = 按下 → 这一刻（累计）。`slowest_stage` / `slowest_ms` 按**阶段耗时**评（以前按累计值评，永远是最后一段"最慢"，没有意义）。

`click.trace.end` 新增：`budget_ms`、`slow`（`total_ms > 2 × budget_ms`，和 `jank.window` 同一把尺）。

### 2. `frame.histogram` 的桶边界

毫秒桶改成**闭区间上界**：

| 桶 | 区间 |
| --- | --- |
| `h8` | ≤ 8ms |
| `h8_16` | 9 ~ 16ms |
| `h16_32` | 17 ~ 32ms |
| `h32_50` | 33 ~ 50ms |
| `h50` | > 50ms |

倍数桶 `r1..r5`：`r1` = ≤1×budget、`r2` = 1~2×、`r3` = 2~3×、`r4` = 3~6×、`r5` = >6×，同一个 dt、同一套闭区间，所以 **budget 是整数毫秒时 `r1` 恒等于 `h8`**。

以前 `h8` 用严格小于，而 dt 是整数毫秒：120Hz 的正常帧间隔 8.33ms 被截断成 8，永远不满足 `<8`，于是 `h8` 恒为 0、597 帧全堆进 `h8_16`，看着像满屏掉帧。现在 8ms 落 `h8`，和 `r1` 对上。

msg 也改成写数值：「帧分布（预算 8ms）≤8ms:407 ≤16ms:194 ≤32ms:0 ≤50ms:0 >50ms:0」——不用再心算「1× 是多少毫秒」。

### 3. `anim.end` 的级别

`Logx` 新增 `perf(level, ev, msg, d)`：可以给 INFO/WARN，且**不受当前日志级别影响，永远落盘**（低频汇总不该因为关了「详细记录」就丢）。

`anim.end` 现在：掉帧 `≥ 2` 或掉帧率 `> 5%` → WARN，其余 → INFO。120Hz 上 220ms 动画满帧 26 帧，掉 1 帧是常态，不该一屏 WARN。

### 4. Tab 动画那 1-2 帧是谁抢的（改法）

日志里 300ms 掉 2 帧、225ms 掉 1 帧，对应 `h16_32:2`。两处主线程活都在动画首帧上：

1. `setNavTab()`：每次切换 `findViewById ×12` + `new GradientDrawable` + 4×`setColorFilter` + 4×`setTextColor/setFakeBoldText/invalidate`，`invalidate` 会把导航栏在动画第一帧整条重绘；
2. `HomePanel.show()` 无条件 `rebuild()` → `buildFollow()` → 全量检测 + 排序（大量 PackageManager IPC）。

改法：

- 导航的视图 / 选中背景 / 颜色全部缓存一次；`navSel == which` 直接返回；只改真变了的那一项；
- 面板已有内容时，动画期间不动它（内容本来就在，淡入即可），动画结束后再 `refreshIfChanged()`（数据没变就什么都不做）；
- GH 拉取、`Msgs.markAllRead`（写 prefs）、`paintMsgDot` 一并挪到 `D_TAB` 之后；
- 面板还是空的（第一次打开）仍然当场建 —— 否则淡入的是一片空白，那比掉 2 帧严重。

**验法**：同一台 120Hz 机器连点三个 Tab 各 3 次，`anim.end` 应该稳定在 `dropped_frames:0`，最多 1；`click.trace.end` 的 `first_frame_ms + draw_ms` 必须等于 `total_ms`；`frame.histogram` 的 `h8 + h8_16 + h16_32 + h32_50 + h50 == frames` 且 `h8 == r1`。

---

## 二之十八、2.16.2：`input.latency` 该不该报警、`render.thread` 的 frames 到底是什么、`frozen` 为什么不在桶里

### 1. `input.latency` 的级别（这版按阈值给）

| `down_to_draw_ms` | 级别 | 意思 |
| --- | --- | --- |
| ≤ 16 | INFO | 一帧之内画出来了，正常 |
| 17 ~ 50 | WARN | 已经掉帧，用户能感到一点点迟 |
| > 50 | ERROR | 「点了没反应」 |

以前走的是 `perf()`（一律 WARN），所以 0ms/2ms/4ms 全在报警 —— 一次会话 56 条 WARN，等于没有告警。

### 2. `render.thread` 每个字段的确切含义

| 字段 | 含义 |
| --- | --- |
| `frames` | 窗口内**唯一帧**数（已按 `INTENDED_VSYNC_TIMESTAMP` 去重）。120Hz×5s 的上限是 600 |
| `dup` | 被去重掉的重复回调数。0 = 这台 ROM 一帧只回调一次；非 0 说明系统对同一帧回调了多次 |
| `span_ms` | 窗口实际跨度。`frames / span_ms` 就是 `fps`，可自证 |
| `fps` | 实际帧率（唯一帧 / 跨度），直接和 `refresh_hz` 比 |
| `draw_ms` | 主线程把这一帧录进 DisplayList 的**平均值**（一位小数，微秒累加后除） |
| `main_ms` | 主线程 布局+测量+录制的**平均值** |
| `gpu_ms` | GPU 执行的**平均值**（API 31 以下 -1） |
| `max_ms` | **最慢那一帧**从 vsync 到画完的总时长（不是平均值！） |
| `max_main_ms` / `max_gpu_ms` | 最慢那一帧里主线程 / GPU 各占多少 |
| `who` | 按**最慢那一帧**判：`max_gpu_ms > max_main_ms` → `gpu`，否则 `main` |

以前的问题：

- `frames:1124`（120Hz/5s 不可能超过 600）—— 同一帧被回调两次就 `n++` 两次。现在用 vsync 时间戳去重；
- `draw_ms:0 / main_ms:0` 却 `max_ms:48` —— 不是矛盾，是**截断**：每帧先 `/1000000` 变成整数毫秒再累加，0.6ms 全被截成 0。现在用微秒累加、最后除；
- `who` 以前按**平均**判（GPU 平均 3ms < 半个预算 → 判 `main`），可平均 3ms 跟峰值 48ms 没关系。现在按峰值帧判。

**读法**：`max_ms:48` + `max_main_ms:41` → 主线程那一帧真的干了 41ms 的活；`max_gpu_ms:40` → 是画得重（过度绘制/大图），跟代码逻辑无关。

### 3. `frame.histogram`：只剩毫秒桶，`slow` 可对账

删掉了 `r1..r5`（预算倍数桶）。原因：倍数桶的 `(2×,3×]` 是 17~24ms，而 `h16_32` 是 17~32ms —— 两套边界不同却长得像同一件事，日志里就出现「r3:2 但 h16_32:3」这种看着矛盾的数。现在：

| 字段 | 含义 |
| --- | --- |
| `h8` / `h8_16` / `h16_32` / `h32_50` / `h50` | 闭区间帧数：≤8 / 9~16 / 17~32 / 33~50 / >50ms |
| `slow` | 超 `2×budget` 的帧数。**恒等于** `h16_32 + h32_50 + h50`（同一份 dt 一次判完） |
| `frozen` / `frozen_ms` | 跨后台被**排除**的间隔次数 / 合计毫秒。它们不进任何分桶 |

`frozen:27` 但 `h50:0` 不是矛盾：跨后台的间隔被单独拎出来了（切出去 10 秒回来，第一帧才发现该结算，那段 10 秒不是渲染慢）。`frozen_ms` 就是这些间隔的总毫秒，>700ms 基本可以确认进程被冻过。

### 4. `anim.end` 的 `expect_frames` 按真实帧周期算

| 字段 | 含义 |
| --- | --- |
| `period_ms` | 真实帧周期 = 1000 / refresh_hz（120Hz = 8.3ms） |
| `expect_frames` | `round(ms / period_ms)`，即这段时间**物理上**能出多少帧 |
| `dropped_frames` | `expect_frames - frames` |

以前 `expect = round(ms / budget_ms)`，budget 是整数 8ms，而 120Hz 的真实周期是 8.33ms：230ms 的动画物理上只有 27 帧，却按 8ms 算出 29 —— 每次「掉 2 帧」都是取整误差。现在 230ms → 28，300ms → 36，和实际帧数对得上。

级别：`dropped ≥ 2` 或掉帧率 > 5% 才 WARN（2.16.1 起）。

---

## 二之十九、2.16.3：黑块不是图片占位、只有 3 条是两处真 bug

### 1. 先定位：那 3 个深灰块就是骨架屏，不是图片占位

现象：浅色冰蓝主题、点「换一批」，随机推荐位置闪出 3 个深灰/黑色圆角块，一闪就消失。

定位依据（不用猜，尺寸就能对上）：

| 观察 | 结论 |
| --- | --- |
| 正好 3 块 | `SkeletonView` 默认 `rows = 3`，一张 View 一次画 3 行 |
| 块高约 93dp、间隔 11dp、圆角 22dp | 和 `SkeletonView.onDraw` 里的 `h/gap/rad` 完全一致 |
| 块里没有任何文字/图标 | 骨架行才有这种「纯色块」；真实卡片一定有标题、作者、按钮 |
| 新数据一到就消失 | `showSkeleton(false)` 把它 `GONE` 了 |

同一位置的 `repoList` 卡片背景是 `Ui.cardFlat()`（浅色 `0xEFFFFFFF` 单层不透明圆角），头像位以前不设背景（修复见第 4 条）。所以黑块 = 骨架屏。

### 2. 骨架屏为什么会画成黑块（三个原因叠在一起）

| 原因 | 细节 | 改法 |
| --- | --- | --- |
| 底色本身就是深色 | 旧代码 `base.setColor(dark ? 0x14FFFFFF : 0x0D0B1220)` —— 浅色主题用的是**深色 `#0B1220`**，只靠 5% alpha 让它看起来淡。alpha 一旦被抬高（下面 `setAlpha(200)` / `setAlpha(255)` 就改了同一个 Paint），整块立刻变近黑 | 底色改成真正的浅色：浅色主题 `#EEF4FA`（卡片）/ `#E2ECF5`（文字条），深色主题 `#1B2027` / `#242A33` |
| 高光用了 Shader | `LinearGradient` 起点在控件外（`x = -band + ...`，负坐标）+ `CLAMP`，部分 GPU 驱动会直接把整块填黑 | 删掉 Shader，呼吸只改 Paint 的 alpha（0.62~1.0） |
| View 级 alpha 动画 | `animate().alpha(0→1)` 会给骨架挂一层硬件层；半透明内容进硬件层再合成，是黑块的第三个来源 | 显隐改 `setVisibility`，不做视图级 alpha 动画 |

### 3. 只有 3 条推荐：两处真原因

| 原因 | 为什么会停在 3 条 | 改法 |
| --- | --- | --- |
| 补量分支提前上屏 | 第一页只回来 3 条时，代码先 `showRepos(reset=true)` 把 3 条摆上去；后面补量走 `showRepos(false)`，`from = shownRepos.size()` 已经等于 `repos.size()`，插入区间为空 —— 补了也显示不出来 | 换一批时**攒够 `REC_MIN`(6) 条才上屏**，最多补 `REC_FILL`(3) 轮；只有「加载更多」允许边补边看 |
| 失败兜底取错缓存 | `ApiCache.any("…/search/repositories?q=")` 是**前缀匹配、取最新一条**，可能拿到用户上一次窄搜索（比如搜「九号调试」只出 3 个）的响应，和当前关键词毫无关系 | 兜底只认**同一个关键词**的旧响应（不同页也算）；没有就照实报错，界面保留上一批 |

数量配置（都在 `MainActivity`）：`REC_BATCH=10`（目标）、`REC_MIN=6`（最少）、`REC_FILL=3`（最多补几轮）、`REC_MAX=30`（累计上限）、`SHOW_CHUNK=10`（首屏一次铺几条）。「加载更多」按钮恢复可用：接下一页、不清空、不闪骨架。

### 4. 卡片/图片占位：头像位必须有底

`item_repo.xml` 里的 `avatar`（ImageView）以前不设背景，图片没来之前整块**完全透明**：浅色页面上看着像破洞，深色设备层上直接发黑。现在在 `onCreateViewHolder` 里垫一层浅色圆底（`Ui.cardFlat(ctx, 25f)`），加载失败也还是浅色圆底，不会出现黑洞。

### 5. 怎么用 `store.batch` 判断「又只剩 N 条」

```
事件：store.batch（首页随机推荐上了一批）
· got = 100    接口原始返回 100 条
· shown = 10   屏幕上有 10 条（正常）
· fill = 0     没补量
```

- `got` 很小（3~5）→ 是接口给得少（关键词太窄 / 被限流），不是显示问题；
- `got` 大、`shown` 小 → 是我们自己截断了（看 `fill`、`max`）；
- `fill` 接近 3 还凑不够 → 这个关键词池真的没货，下一版该换池子。

## 三、级别怎么定（照这个来，别随手改）

| 级别 | 什么时候用 | 举例 |
| --- | --- | --- |
| INFO | 正常流程走完了 | 进页面、选中结果、下载完成、**仓库没发版（`result:no_release`）** |
| WARN | 出了岔子但还能继续 | 换镜像、断线重连、取版本列表失败 |
| ERROR | 这次操作彻底没成 | 下载失败且所有线路都试过、崩溃 |

实现上对应的四个方法（都在 `log/Logx.java`）：

- `Logx.event(...)` → INFO，**不看「详细记录」开关，永远落盘**；
- `Logx.eventWarn(...)` → WARN，永远落盘；
- `Logx.eventError(...)` → ERROR，永远落盘；
- `Logx.i(...)` → INFO，只在开了「详细记录」时落盘（旧的 `search.run`、`page.open` 用它）。

---

## 四、埋点位置清单（改代码时照着找）

| 事件 | 代码位置 | 调用 |
| --- | --- | --- |
| `env.snapshot` | `App.onCreate()`（`Logx.init` 之后） | `Track.envSnapshot(this)` |
| `page.enter` | `App.onActivityResumed` | `Track.pageEnter(name, costMs)` |
| `page.exit` | `App.onActivityPaused` | `Track.pageExit(name, stayMs)` |
| `ui.click`（搜索） | `SearchSheet` 搜索按钮 `goClick` | `Track.click("SearchSheet", "搜索 " + q)` |
| `ui.click`（结果条目 / 作者头像） | `StoreAdapter` 的 `open` / 头像 `onClick` | `Track.click("打开 " + r.fullName)` |
| `ui.click`（下载 / 关注 / 关注类型） | `RepoSheet` 资产行按钮、关注按钮、类型 chip | `Track.click("RepoSheet", ...)` |
| `ui.click`（设置开关 / 生成诊断包） | `LogActivity` 开关行、诊断包按钮 | `Track.click("LogActivity", ...)` |
| `state.search` + `flow.search.*` | `SearchSheet.run[0]` / `GithubClient.search` 回调 | `Trace.begin(...)`、`flow.end(...)`、`Track.search(...)` |
| `state.install` / `state.update` | `RepoSheet.build()`（`Detect.Result ins` 之后） | `Track.install(...)` / `Track.update(...)` |
| `flow.open.repo.*` | `RepoSheet.open()` → `show()` → `build()` 结束 | `Trace.begin(...)`、`flow.end(...)` |
| `flow.download.*` | `DownloadEngine.Job` 构造末尾 / `logOk()` / `fail()` / 暂停与全线路失败分支 | `Trace.begin(...)`、`flow.end(...)` |
| `fallback.mirror` | `DownloadEngine` 的 `dl.hop` 分支 | `Logx.eventWarn(..., LogEvents.FALLBACK_MIRROR, ...)` |
| `fallback.retry` | `DownloadEngine.Job.watchStall()`（`dl.reconnect` 之后） | `Logx.eventWarn(..., LogEvents.FALLBACK_RETRY, ...)` |
| `store.batch` | `MainActivity.logBatch()`（`loadRecommend` / `loadRecommendMore` 上屏之后） | `Logx.event(Logx.UX, LogEvents.STORE_BATCH, "随机推荐取到 N 个", d)` |

---

## 三之二、崩溃与内存：进程「没机会写日志」时靠什么留证据

| 场景 | 谁抓 | 事件 | 说明 |
| --- | --- | --- | --- |
| Java 未捕获异常 | `CrashLog`（默认 UncaughtExceptionHandler） | `crash.<异常类名>` | 同步落盘（不走队列），含堆栈、页面、traceId、最近 40 条面包屑、内存 |
| native crash / 被系统杀 / 强行停止 | `LastRun`（运行标记 + 心跳） | `crash.prev` | 下次启动时发现「上次没收尾」就记一条：死前页面、距最后心跳多久、内存、trim 等级；前台死的记 ERROR，后台被回收记 WARN |
| 真 ANR | `AnrWatch`（1 秒心跳 + 独立看门狗） | `crash.anr` | 心跳停 ≥5 秒 → 抓主线程栈；含 `nativePollOnce` 直接丢弃（那是空闲，不是 ANR）；后台不判定（系统冻结会造假） |
| 内存紧张 / 低内存 | `MemWatch`（ComponentCallbacks2） | `mem.trim` / `mem.low` | 被杀的最后一刻：等级 + 可用内存 + 当时页面 |
| 卡顿（非 ANR） | `PerfWatch`（需开「卡顿监测」） | `frame.stall` / `main.msg` / `jank.window` / `anr.suspect` | 老事件，行为不变 |

运行标记文件：`files/last_run.json`，5 秒一次心跳、15 秒落一次盘；正常退出（最后一个页面 finish）时写 `clean:true`。

---

## 四之二、日志详情页的中文翻译（`log/LogExplain.java`）

设置 →「系统日志」列表里每条日志后面会跟一句中文（如「… · 一次下载结束（完成 / 失败 / 暂停）」）；
点开详情，上半部分是**人话说明**：

```
时间：12-27 19:07:39.315
级别：INFO（正常流程）
类别：ux（用户操作 / 页面 / 流程）
事件：flow.search.end（一次搜索结束（成功 / 失败））
页面：MainActivity
线程：main（主线程：卡这里就会掉帧）
说明：完成 搜索 投屏 · 66ms
traceId：ce087b（本次启动的唯一编号，同一次运行的所有日志都一样）
flowId：ce087b-7（这一次操作的编号，搜它就能看到这次操作的完整过程）

字段：
· kw = 投屏   搜索关键词（已脱敏）
· count = 8   结果条数
· costMs = 66 耗时（毫秒）
· result = ok 结果：ok 成功 / fail 失败
```

下半部分才是原始 JSON。新事件只要在 `LogExplain` 里补一行，详情页就自动能翻译。

---

## 五、怎么用这些日志还原现场（作者视角）

1. **一次搜索慢了**：`grep '"ev":"flow.search.start"'` 找 flowId → 同一 id 的 `flow.search.end` 看 `costMs`，中间夹的 `net.*` 就是每条 `releases/latest` 的耗时。
2. **用户说「点了没反应」**：看 `ui.click` 后面有没有对应的 `flow.*.start`；有 click 没 flow = 点击被拦住了（比如关键词为空），有 flow 没 end = 卡在那个操作里。
3. **用户说「下不完」**：找到 `flow.download.start` 的 id，往后看 `dl.progress` / `fallback.retry` / `fallback.mirror` / `dl.ok` / `flow.download.end`，链路一目了然。
4. **用户说「一直提示我可更新」**：翻 `state.install` / `state.update`，比对 `pkg`、`ver`、`to`，能立刻分清是识别错版本，还是用户真的装了旧版。
5. **不知道用户在什么环境**：看本次 `s` 对应的第一条 `env.snapshot`。

---

## 六、约定（改代码前必读）

1. **事件名只能来自 `LogEvents`**：不许再写 `"ui.click"` 这种字面量。
2. **不改结构**：公共字段（`t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d`）一个都不加不减；新信息一律放进 `d`。
3. **`d` 的 key 用完整单词**，别用 `a/b/c`；调用处每行都写中文注释说明含义和单位。
4. **只埋关键节点**：一次搜索一条 start/end、一次下载一条 start/end，别给每个函数都加。
5. **敏感信息**：脱敏统一由 `log/Redact` 做，但调用方也不要主动把密码、Cookie、完整 URL 的 query 拼进 `msg` 或 `d`。
6. **线程**：`Track.*` 只允许主线程调用（要读 View / Activity）；下载线程里直接用 `Logx.eventWarn`。

---

## 二之十九、2.16.4：去重口径、三个时长、自动重试、启动五段、日志门槛

这版是「体检报告阶段1（P0）」，只改实现与口径，**公共字段没动**（`t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d` 原样）。

### 1. `dl.dup` 的去重口径变了

以前只比「源地址」，同一个文件从两条镜像点进来会有两个不同 URL → 建两个任务、下两遍。
现在先比 `repo + name`（都小写），再退回比 URL：

```
dl.dup  why:same-repo-name  key:bgz2730/xunliu-downloader|迅流下载.apk
dl.dup  why:same-source     key:url
```

看 `why` 就知道这次是「同仓库同文件名」还是「同一个 URL」被判成同一份文件。

### 2. 下载里有三个「多久」，以前两个都叫 elapsed_ms

| 字段 | 出现在 | 含义 |
| --- | --- | --- |
| `stall` / `conn_ms` | `dl.stall` | 这条**连接**多久没收到新字节（换连接就重算） |
| `line_ms` | `dl.stall`（换线路那条） | 这条**线路**连续零进展多久（同线路重连不重置，判「换镜像」用它） |
| `task_ms` | `dl.stall` / `dl.hop` | 任务总时长，和 `dl.hop` 的 `elapsed_ms` 同一起点 |

恒等式：`stall ≤ conn_ms ≤ task_ms`。看到 `stall` 比 `task_ms` 大，就是又踩了历史上那个「按任务累计」的坑。

### 3. `dl.retry`：失败后引擎自己再试一次

`dl.fail` 现在带 `retryable:true`（60 秒零进展那种）。30 秒后如果任务仍是失败、且没被用户动过，
引擎自动再跑一次并记 `dl.retry`（`n:1`、`after_ms:30000`、`why:zero_progress`）。
每个任务最多自动重试一次 —— 再多就该用户自己决定换时间/换线路了。

### 4. `app.ready` 五段（口径有变，注意）

```
process_ms  →  app_ms  →  act_ms  →  inflate_ms  →  first_frame_ms
                                      └─ layout_ms：首帧 vsync → 第二帧 vsync（首帧自己的 measure/layout/draw）
```

- `app_ms` **不再包含进程段**（以前 `app_ms = APP_READY_AT - T0` 是个合并值），进程段单独给 `process_ms`；
- `sum_ms` = 前四段之和，和 `first_frame_ms` 的差值就是「建完 View 树到第一帧」的排队时间；
- 每个进程只落一条：转屏、Activity 重建都不会再刷。

### 5. 级别修正（不改字段，只改 lvl）

| 事件 | 以前 | 现在 | 为什么 |
| --- | --- | --- | --- |
| `frame.histogram` | WARN（默认） | INFO | 它是形状快照，不是告警；告警由 `jank.window` / `frame.stall` 出 |
| `task.*`（>300ms） | WARN | INFO | 多数是等网络，不代表卡 UI；真卡有 `main.msg` |
| `mem.sample` | WARN | INFO | 周期采样 |
| `render.thread` | WARN | INFO | 每 5 秒一条的常态汇总 |
| `pool.state` | WARN | INFO | 下载中的池水位 |
| `page.open` | INFO（每次进页面） | 只有 >400ms 才有一条（PERF） | 和 `page.enter` 重复；慢页面仍单独冒头 |

> 约定补充：`Logx.perf(ev, msg, d)` 不带级别的重载**默认就是 WARN**，正常流水请一定用 `Logx.perf(Logx.INFO, …)`。

---

## 二之二十、2.16.5：六个「字段说法」的修正与降噪

这版不加功能，只把「同一个词在两处含义不同」和「日志比变化还频」这两类问题收掉。公共字段依旧没动。

### 1. `frozen` 拆成两组（终于不会自相矛盾了）

以前 `frozen` = **被排除的跨后台间隔段数**，`frozen_ms` = 这些段的毫秒和。于是出现过 `frozen:27` 配 `h50:0`
—— 看起来像「27 帧卡死却一帧都没进 >50ms 桶」。原因是这 27 段根本不进桶（它们发生在切后台期间）。

现在：

```
bg_gap_segments / bg_gap_ms   跨后台间隔段数与毫秒（不计入任何分桶）
frozen_frames                 前台单帧 ≥700ms 的冻帧数（计入 h50，和 frame.stall 同门槛）
frozen / frozen_ms            旧名保留一版别名（值 = bg_gap_segments / bg_gap_ms），2.17 删
```

自查：`frozen_frames ≤ h50` 必须成立；`bg_gap_segments` 与分桶无关，不参与任何恒等式。

### 2. `render.thread`：`dup` 与 `max_ms`

- `dup` → **`dup_skipped`**（旧名保留）：被去重丢掉的重复回调数。窗口和子 Surface 各回调一次时，
  它就约等于 `frames` —— 这是定制 ROM 的正常现象，**不代表帧数翻倍**；判断真实帧率看 `fps = frames / span_ms`。
- `max_ms` 与 `max_main_ms/max_gpu_ms` 不是矛盾：`max_ms`（= 新增的 `max_total_ms`）是**总时长**，
  `max_main_ms` 只有主线程 layout+draw，`max_gpu_ms` 只有 GPU 执行。差额是新字段 **`max_wait_ms`**：
  等 VSYNC + 等交换缓冲（dequeueBuffer / queueBuffer / present）。恒等式：`max_total ≈ max_main + max_gpu + max_wait`。
- msg 同步写成：`峰值 12ms 总（主 1 / GPU 4 / 等vsync与交换 7）`，不用再猜 12 是谁的。

### 3. `store.batch`：`max` 是累计上限，不是每批

补上三个水位字段，回答「翻几批之后会不会变少」：

```
max / max_total  累计上限（REC_MAX=30）        batch_cap  每批目标条数（REC_BATCH=10）
pool_total       池里现有多少条（已去重）       remaining  离上限还剩几条
exhausted        1 = 已经要不到新东西（滑到底不再请求，换一批复位）
```

判定「会不会越翻越少」：看 `remaining` 是否被 `max` 压住，以及 `exhausted` 是否变成 1。

### 4. `dl.hop` / `fallback.mirror`：卡了多久、新镜像测过速没有

```
stuck_ms    这条线路最后一次有进展 → 判定该换，过了多少毫秒（= hop 前卡了多久）
first_hop   1 = 首跳（还没换过线路）
hop_seq     第几次换线路
probe_on    1 = 这轮跑过测速；0 = 没测速，换哪条都是盲选
blind / probed    目标线路是否在测速覆盖范围内
```

「25 秒才换、还慢」的典型读法：`stuck_ms ≈ 10000`（首跳宽限）+ `first_hop:1` + `blind:true`
→ 说明首跳没测到速、换过去那条也是盲切，慢是盲选的结果，不是新镜像本身的问题。

### 5. 降噪

| 项 | 以前 | 现在 |
| --- | --- | --- |
| `click.trace.stage` | 每阶段一条，一次点击 3~5 条 | **只有慢点击才发**（总耗时 ≥120ms 或任一阶段 ≥60ms）。快点击只留 `ui.click` + `click.trace.end`；end 里 `stages_logged:0` 说明没展开，`slowest_stage` 仍给出慢在哪 |
| `render.thread` | 每 5 秒 | 每 **10 秒**（帧数翻倍，avg/max 更稳） |
| `frame.histogram` 全绿快照 | 每 30 秒 | 每 **60 秒**（异常窗口仍然立刻落盘） |

### 6. 黑块若再出现

`ui.placeholder` **没有加**：2.16.3 之后没再复现，加一条只在骨架显隐时触发的事件与这版「降噪」方向相反。
真再出现时再加，字段计划是 `page / action(show|hide|swap) / color / reason`。

---

## 二之二十一、2.16.6：软件自己的更新（`update.check` / `update.action`）

这版新增两条事件，只回答一个老问题：**「为什么没弹更新提示」**。

### `update.check`（INFO，跟着「详细记录」开关）

触发：自动检查到点（启动后 2.5 秒，之后最少 6 小时一次）或用户点「检查更新」。

| 字段 | 含义 |
| --- | --- |
| `ms` | 这次检查花了多少毫秒（含备用接口竞速、翻译） |
| `manual` | 1 = 用户点的；0 = 自动 |
| `repo` | 绑定的仓库（默认 `bgz2730/xunliu-downloader`） |
| `local` / `local_vc` | 本机版本名与 versionCode |
| `remote` | 远端 tag（拿不到就是空串） |
| `newer` | 1 = 远端比本机新 |
| `err` | 失败短名（≤80 字），空 = 成功 |

排查口径：
- 一直不弹、`newer:0` → 仓库里 latest 就是这个版本，或者本地已经是最新；
- 一直不弹、`err` 非空 → 直连与 `api.kkgithub.com` 都没通（限流/断网），30 分钟后自动再试；
- 弹了但很快就消失、`manual:0` + 同一 `remote` 只出现一次 → 用户点过「跳过这个版本」（`xunliu_self_update` 里的 `skip`）。

### `update.action`（INFO）

触发：弹窗展示、点稍后、点跳过、点立即更新（起下载）、没有 APK 资产、起下载失败。

| 字段 | 含义 |
| --- | --- |
| `action` | `show` / `later` / `skip` / `download` / `no_asset` / `add_failed` / `error` |
| `remote` | 弹窗针对的版本 |
| `local` | 本机版本 |
| `task` | 起下载时的任务 id（接 `dl.*` 那套看进度） |

`action:download` 之后的进度、换线路、失败重试全部落在既有的 `dl.add` / `dl.progress` / `dl.hop` / `dl.fail` 上，
不需要另设一套下载日志。

### 顺带

- `UpdateChecker` 官方通道改走 `GithubClient.api`（`api.github.com` 与 `api.kkgithub.com` 竞速 + 5 分钟缓存 + 限流保护 + Token 优先），
  不再自己直连 —— 表面上只是「换了个取数的地方」，实际决定了国内能不能查到更新。
- `UpdateChecker.isNewer` 变成公共方法，`AboutActivity` 与 `SelfUpdate` 共用一套比较口径（以前各算一份，容易漂）。

---

## 二之二十二、2.16.7：照 1652 日志修的三处误报与两处口径

### 1. `anim.end` 改成按掉帧率判级

| | |
| --- | --- |
| 以前 | `dropped >= 2` 或 `>5%` 就 WARN |
| 现在 | **掉帧率 ≥15%** 或 **掉 ≥6 帧** 才 WARN，其余 INFO（照样落盘） |

理由：120Hz 上 230ms 的 Tab 动画本该 28 帧，正常抖动会出 24–26（掉 2–4，7%~14%）——以前每次切 Tab 都报警；
1652 日志 36 条 `anim.end` 里 16 条 WARN 全是这种。真卡的是 27/38（掉 11）、24/40（掉 14）、24/40（掉 16），依旧 WARN。

### 2. `frame.histogram` 门槛与窗口

- 窗口 **5000ms → 10000ms**（和 `render.thread` 对齐）；
- 「值得落盘」的条件从 `slow>0` 改成：`慢帧 ≥2% 且 ≥4 帧`，或 `最差帧 ≥50ms`，或 `frozen_frames>0`，或 `partial`。
  原因：120Hz 上「慢帧」是 >16ms，每 5 秒总会有 5–10 帧（0.9%~1.8%），旧条件等于没门槛 —— 260 行日志里 25 条 histogram。
- 全绿窗口仍是 60 秒一条快照；`jank.window` 的 msg 也改成按 `WINDOW_MS` 输出「10 秒内」，不再写死「5 秒内」。

### 3. `crash.prev` 不再把「后台被回收」当崩溃

`LastRun.setFg()` 由 `App` 的 onStart/onStop **立刻**调用并落盘（原来是等 15 秒心跳顺带写）。
于是：

- 切后台后被系统清掉 → `last_fg:false` → WARN「上次进程在后台被回收」；
- 前台真的死掉 → `last_fg:true` → ERROR「上次进程在前台时异常结束」。

1652 那份里那次 ERROR 就是误报：前一次进程 22:18:27 有 `page.exit` + `mem.trim`，是正常切后台。

### 4. `render.thread`：`fps` 的分母与 `who` 的第三档

| 字段 | 含义 |
| --- | --- |
| `fg_ms`（新） | 窗口内真正在前台的毫秒数，`fps = frames / fg_ms` 的分母 |
| `partial`（新） | 1 = 窗口跨了后台/息屏（span ≫ 窗口时长），fps 只代表前台那几秒 |
| `who` | `main` 主线程 / `gpu` GPU 执行 / **`wait`（新）等 VSYNC 与交换缓冲** |

以前 `fps` 用 `span_ms` 当分母，切后台期间没有帧回调但 span 还在走，
于是出现 `span 32s / 579 帧 → 18.1fps` 这种假低帧率；现在 32 秒窗口里前台那 10 秒会报真实帧率，并标 `partial:1`。
`who` 以前只有 main/gpu 两档，`max_gpu_ms:3` + `max_wait_ms:34` 的条目会被写成 `who:gpu`，误导成「GPU 慢」。

### 5. 接口超时与手动检查节流

- `GithubApi` 接口请求：connect 12s→**8s**，read 25s→**12s**。1652 里一个关注仓库在 `api.github.com` 上卡 27.1 秒才 `net.fail`，整轮被拖住。
- `SelfUpdate.manual()`：**800ms 合并**（3 秒点 4 次不再弹 4 次 toast，`update.check` 也只留一条）。

## 二之二十三、2.16.8：三处判级纠正（字段零变化）

同一份日志包（13 会话，2.16.0→2.16.6）横读后，只剩三处「内容正常、级别 WARN」。本版只动级别，不动字段。

| 事件 | 改前 | 改后 | 为什么 |
| --- | --- | --- | --- |
| `page.resume` | `total≥300 \|\| noFrame \|\| bg_ms≥3000` → WARN | `total≥300 \|\| noFrame` → WARN | `bg_ms` 大表示「在后台待得久」，与「切回这一段慢不慢」无关；后台冻两小时、切回 19ms 是好结果 |
| `redact.check` | 恒 WARN（内容「脱敏自检 5/5」） | `ok==5` → INFO；`ok<5` → WARN | 自检通过不该报警；报警要留给「有 PII 没被替换」 |
| `dl.route` | `单线程` → WARN，`分片` → INFO | 两条分支都 INFO | 单线程是设置里的排障开关，用户主动选的，不是异常 |

`page.resume` 的 `bg_ms` 与 `hint`（"从后台回来：total 很小但 bg_ms 很大 = 慢在后台，不在切回这一段"）仍然保留，
只是不再参与判级；`redact.check` 的 msg 在通过时改为「脱敏自检 5/5（全部命中）」，不通过时写「N/5（有 PII 没被替换）」。

## 二之二十四、2.16.9：自更新一套 `update.*`（字段只增不改）

自更新从原来的 `update.check` + `update.action` 两条粗粒度事件，拆成一条链路一整套。
**公共字段 `t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d` 一个没动**，新信息全部落在 `d` 里；
`update.check` / `update.action` 两个常量仍保留（老日志、老脚本照旧能查），只是本版起不再写入。

一次完整链路大致是：`update.check.start` → `update.check.end` → `update.found|none|fail`
→（有新版）`update.prompt` → 用户点「立即更新」`update.download.start` → `update.download.progress`×N
→ `update.download.ok` → `update.verify` → `update.install`；点「跳过」则是 `update.skip`。

### 1. 检查

| 事件 | msg | d 字段 |
| --- | --- | --- |
| `update.check.start` | 开始检查更新 | `manual`（1=手动）、`repo`（绑定仓库）、`local`（本机版本名）、`local_vc` |
| `update.check.end` | 检查更新结束 | `ms`（耗时）、`manual`、`repo`、`local`、`local_vc`、`remote`（远端 tag）、`remote_vc`、`vc_src`（`body`/`tag`）、`newer`（1=远端严格更新）、`result`（`found`/`none`/`fail`）、`err`（短原因，静默不弹窗） |
| `update.found` | 发现新版本 vX | `repo`、`remote`、`remote_vc`、`local_vc`、`asset`（选中的 APK 资产名）、`size`（资产字节）、`has_apk`（0=这个 Release 没带 APK）、`ms` |
| `update.none` | 已是最新版本 | `repo`、`remote`、`remote_vc`、`local`、`local_vc`、`manual`（0=12 小时心跳）、`ms` |
| `update.fail` | 检查更新失败（静默） | `repo`、`ms`、`manual`、`err` |

`vc_src` 是这版新增的关键字段：`body` = Release 正文里写了 `versionCode: 154`，用的是它；
`tag` = 正文没写，用 tag 折算（`2.16.9` → `21609`）。

### 2. 弹窗与跳过

| 事件 | msg | d 字段 |
| --- | --- | --- |
| `update.prompt` | 展示更新弹窗 | `remote`、`local`、`local_vc`、`remote_vc`、`size`、`skipped_before`（1=这个版本被跳过过，手动检查才会再弹） |
| `update.skip` | 跳过此版本 | `version`（被跳过的版本）、`how`（`button`） |

### 3. 下载 / 校验 / 安装

| 事件 | msg | d 字段 |
| --- | --- | --- |
| `update.download.start` | 开始下载更新包 | `task`（下载任务 id）、`asset`、`size`（资产声明字节）、`url`（实际地址，走镜像时是代理域名）、`repo`、`remote` |
| `update.download.progress` | 更新包下载进度 | `task`、`pct`、`done`（已下字节）、`size`（总字节）、`speed`（B/s，0=正在换线/停滞）；**每 10% 一条** |
| `update.download.ok` | 更新包下载完成 | `task`、`file`（落盘路径）、`bytes`、`ms`（点「立即更新」到完成）、`remote` |
| `update.download.fail` | 更新包下载失败 | `task`（`no_asset`/`add_failed` 时为空）、`why`、`ms`、`remote`、`retryable`（0=只能去 Release 页手动下） |
| `update.verify` | 更新包校验通过 / 失败 | `file`、`size`（实际字节）、`expect`（资产声明字节，0=未声明）、`size_ok`、`hash`（实算 sha256）、`hash_expect`（正文约定）、`hash_ok`、`pkg`、`pkg_ok`、`vc`（APK 里）、`local_vc`、`vc_ok`、`sig_ok`（与本机已装版本同签名）、`ok`（五项全过） |
| `update.install` | 拉起系统安装 / 缺少安装权限，引导设置 / 打开了 Release 页 | `how`（`open`/`need_perm`/`release_page`/`error`）、`remote`、`err`、`can`（当前是否有「安装未知应用」权限） |

### 4. 口径说明

- `update.download.*` 与引擎自己的 `dl.*` 是两条线：`dl.*` 看**下载机制**（换线、断点、停顿），
  `update.download.*` 看**这次更新**（哪个资产、几个百分点、最后落到哪个文件）。两者共存，不互相替代。
- 校验失败会先删文件再报错，`update.verify.ok:0` 配 `update.download.fail` 不出现（下载本身是成功的，失败在校验）。
- `update.verify` 的 `hash_ok` 在「正文没写 sha256」时恒为 `1`，但 `hash` 与 `hash_expect` 都是空串 —— 一看就知道没校验过，不是校验通过。
- 自动检查失败（超时/限流/离线）只落 `update.fail`，**不弹任何界面**，30 分钟后再试。

## 二之二十五、2.16.11：自更新「叫醒」与弹窗自证（在二之二十四之上只加 3 个事件）

2.16.9 那套有个坑：自动检查被 `12 小时` 节流挡着，`update.prompt` 又只在「真正弹了」时记，
结果日志里分不清「没查」「查了没新版」「查了有新版但被节流/被跳过吞掉」。这一版把链路拆开记账：

### 1. 新增事件

| 事件 | msg | d 字段 |
| --- | --- | --- |
| `update.auto.check` | 自动检查触发（启动 / 切回前台） | `repo`、`local`、`local_vc`、`gap_ms`（距上次成功检查多少毫秒）、`auto_on`（1=设置里开着自动检查） |
| `update.popup.show` | 更新弹窗已展示 | `remote`、`local`、`local_vc`、`remote_vc`、`size`、`has_asset`（1=有 APK 资产，0=只能去 Release 页）、`how`（`auto`/`manual`） |
| `update.popup.ignore` | 用户勾了「忽略本次更新」 | `remote`、`remote_vc`、`how`（`later`/`install`/`github`：从哪个出口写的忽略） |

### 2. 与旧事件的关系（兼容约定）

- `update.prompt` 仍然保留、仍然会写（值是同一时刻的同一批字段），`update.popup.show` 是它的**同义加强版**：
  多了 `how` 与 `has_asset`。老脚本读 `update.prompt` 不受影响；新脚本建议读 `update.popup.show`。
- `update.skip` 仍表示「用户点了跳过此版本」；`update.popup.ignore` 表示「勾了复选框后从任意出口离开」。
  两者都会写 `skip_vc`，但语义不同：前者是一次点击，后者是一次「以后别再提」的承诺。
- 判定「这个版本还要不要弹」的口径：`remote.versionCode <= skip_vc` → 不弹；`> skip_vc` → 自动清掉忽略并重新弹。

### 3. 怎么用这三条自证「为什么没弹」

1. 有 `update.auto.check`、无 `update.check.start` → 被 60 秒冷却挡住（连着切前后台），不是网络问题。
2. 有 `update.check.end` 且 `newer:0` → 真的没有新版（看 `remote`/`remote_vc` 对不对）。
3. 有 `update.check.end` 且 `newer:1`、无 `update.popup.show` → 被 `skip_vc` 忽略（对照最近一条 `update.popup.ignore`）。
4. 有 `update.popup.show` → 弹窗确实出现了；此后没下载就说明用户在界面上没点。
