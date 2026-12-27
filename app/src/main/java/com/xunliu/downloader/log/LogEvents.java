package com.xunliu.downloader.log;

/**
 * 全部「使用性日志」的事件名。**任何地方都不许再手写事件名字符串**，一律用这里的常量。
 *
 * 命名规矩：常量名全大写，值统一是「类别.动作」格式（例如 flow.search.start）。
 * 值里的类别有 6 个：
 *   ui      用户点了什么
 *   page    进了 / 离开哪个页面
 *   state   关键状态变了（装了、更新了、搜了什么）
 *   flow    一次完整操作的开始 / 结束（带 flowId，能把同一次操作的日志串起来）
 *   fallback 降级 / 重试（镜像切换、断线重连）
 *   env     环境快照（版本、机型、系统、网络、存储）
 *
 * 级别约定（写日志时用对应的方法，别乱用）：
 *   INFO  → {@link Logx#event(String, String, String, org.json.JSONObject)}，正常流程
 *   WARN  → {@link Logx#eventWarn(String, String, String, org.json.JSONObject)}，降级 / 异常但能继续
 *   ERROR → {@link Logx#eventError(String, String, String, org.json.JSONObject)}，失败，功能没完成
 */
public final class LogEvents {

    private LogEvents() {
    }

    // ------------------------------------------------------------------ 一、用户点了什么（ui.*）

    /**
     * 用户点了某个按钮 / 条目。
     * 触发：所有「关键入口」的点击回调里（下载、关注、搜索、打开仓库、设置项…）。
     * 记录：所在页面、控件文案（已脱敏、截断）、控件 id（能取到就记）。
     * 级别：INFO。
     */
    public static final String UI_CLICK = "ui.click";

    // ------------------------------------------------------------------ 二、页面进出（page.*）

    /**
     * 进入一个页面（Activity onResume 时）。
     * 触发：{@code App} 的 ActivityLifecycleCallbacks.onActivityResumed。
     * 记录：页面名；页面从「点开」到「可见」的耗时（ms）。
     * 级别：INFO。
     */
    public static final String PAGE_ENTER = "page.enter";

    /**
     * 离开一个页面（Activity onPause 时）。
     * 触发：{@code App} 的 ActivityLifecycleCallbacks.onActivityPaused。
     * 记录：页面名、这次停留了多久（ms）——用来判断「用户在哪一页待了很久却没动作」。
     * 级别：INFO。
     */
    public static final String PAGE_EXIT = "page.exit";

    // ------------------------------------------------------------------ 三、关键状态（state.*）

    /**
     * 本机已安装某个资源（识别成功的那一刻）。
     * 触发：仓库面板算出「本机已装 vX」、或下载完成后回填安装信息时。
     * 记录：包名、本机版本、仓库全名。
     * 级别：INFO。
     */
    public static final String STATE_INSTALL = "state.install";

    /**
     * 发现「本机有旧版，作者发了新版」。
     * 触发：仓库面板比对本机版本与最新 tag 时，本机 < 远程。
     * 记录：包名、旧版本、新版本、仓库全名。
     * 级别：INFO。
     */
    public static final String STATE_UPDATE = "state.update";

    /**
     * 一次搜索有结果了。
     * 触发：搜索接口回调成功、结果列表填充后。
     * 记录：关键词、结果条数、耗时 ms、是否命中页面锚点。
     * 级别：INFO。
     */
    public static final String STATE_SEARCH = "state.search";

    // ------------------------------------------------------------------ 四、一次完整操作（flow.*）

    /**
     * 搜索流程开始。
     * 触发：用户按下搜索 / 选中联想词、真正发起请求之前。
     * 记录：关键词、flowId（同一次搜索的后续日志都带这个 id）。
     * 级别：INFO。
     */
    public static final String FLOW_SEARCH_START = "flow.search.start";

    /**
     * 搜索流程结束。
     * 触发：搜索请求回来（成功或失败）。
     * 记录：flowId、耗时 ms、结果 ok/fail、结果条数、失败原因。
     * 级别：INFO（成功）/ WARN（失败但页面还可用）。真正的失败另记 state/net 事件。
     */
    public static final String FLOW_SEARCH_END = "flow.search.end";

    /**
     * 打开仓库面板开始。
     * 触发：{@code RepoSheet.open()} 入口。
     * 记录：仓库全名、flowId、是否命中版本缓存。
     * 级别：INFO。
     */
    public static final String FLOW_OPEN_REPO_START = "flow.open.repo.start";

    /**
     * 打开仓库面板结束。
     * 触发：面板真正 show() 出来之后。
     * 记录：flowId、耗时 ms、版本数、是否已安装。
     * 级别：INFO。
     */
    public static final String FLOW_OPEN_REPO_END = "flow.open.repo.end";

    /**
     * 一次下载流程开始。
     * 触发：{@code DownloadEngine} 的任务真正开跑（探测完、确定线路之后）。
     * 记录：任务 id、文件名、源地址域名、flowId、续传起点字节。
     * 级别：INFO。
     */
    public static final String FLOW_DOWNLOAD_START = "flow.download.start";

    /**
     * 一次下载流程结束。
     * 触发：任务完成、失败或被取消。
     * 记录：flowId、耗时 ms、最终字节、平均速度、结果 ok/fail、失败原因。
     * 级别：INFO（成功）/ ERROR（失败）。
     */
    public static final String FLOW_DOWNLOAD_END = "flow.download.end";

    // ------------------------------------------------------------------ 五、降级与重试（fallback.*）

    /**
     * 换了一条下载线路（镜像 / 中转 / 直连）。
     * 触发：当前线路 403 / 404 / 5xx / 超时，自动切下一条时。
     * 记录：从哪个域名切到哪个、为什么切（HTTP 码或异常）、已下字节、第几次切换。
     * 级别：WARN。
     */
    public static final String FALLBACK_MIRROR = "fallback.mirror";

    /**
     * 同一条线路重试（断线重连、续传）。
     * 触发：10 秒没有新数据主动掐断后重连、或读超时后重试。
     * 记录：第几次重试、原因、空闲多少毫秒、已下字节、当前域名。
     * 级别：WARN。
     */
    public static final String FALLBACK_RETRY = "fallback.retry";

    // ------------------------------------------------------------------ 六、崩溃现场（crash.*）
    //
    // 说明：Java 崩溃沿用旧事件名 crash.<异常类名>（如 crash.NullPointerException），这里只补三种
    // 「进程根本没机会写日志」或「卡死」的被动证据，事件名固定。

    /**
     * 上一次进程没有正常结束（疑似 native crash / 被系统杀掉 / 强制停止）。
     * 触发：本次启动时发现上次的运行标记还是「未收尾」状态。
     * 记录：上次最后所在页面、最后一次心跳距今多久、内存、存储、trim 等级、进程存活时长。
     * 级别：ERROR（这是「用户说闪退但日志里没崩溃」时唯一的证据）。
     */
    public static final String CRASH_PREV = "crash.prev";

    /**
     * 真 ANR：主线程超过 5 秒没处理完一条消息（不是空闲、不是被冻结）。
     * 触发：{@code AnrWatch} 的看门狗发现「主线程心跳」停了 ≥5 秒。
     * 记录：卡了多少毫秒、当前页面、主线程堆栈（已排除 nativePollOnce 空闲态）。
     * 级别：ERROR。
     */
    public static final String CRASH_ANR = "crash.anr";

    // ------------------------------------------------------------------ 七、内存压力（mem.*）

    /**
     * 系统通知「内存紧张」，进程随时可能被杀。
     * 触发：{@code MemWatch} 的 onTrimMemory 回调（每个等级都会记一条，等级用数字区分）。
     * 记录：等级数字 + 中文含义、可用内存、是否低内存、当前页面。
     * 级别：INFO（TRIM_MEMORY_COMPLETE / LOW 这类临界值升级为 WARN，见实现）。
     */
    public static final String MEM_TRIM = "mem.trim";

    /**
     * 系统回调 onLowMemory（比 onTrimMemory 更紧急，通常紧接着就被杀）。
     * 触发：{@code MemWatch.onLowMemory}。
     * 记录：可用内存、堆上限、当前页面、trim 等级。
     * 级别：WARN。
     */
    public static final String MEM_LOW = "mem.low";

    // ------------------------------------------------------------------ 八、环境快照（env.*）

    /**
     * 启动时记一次设备和环境，用来还原「用户是在什么机器 / 什么网络下出的问题」。
     * 触发：{@code App.onCreate()}，只记一次。
     * 记录：版本号、版本代码、机型、系统版本、网络类型、可用存储、可用内存、省电模式、
     *      关键权限（通知 / 安装未知应用 / 存储）、屏幕尺寸、ABI、进程存活时长。
     * 级别：INFO。
     */
    public static final String ENV_SNAPSHOT = "env.snapshot";

    // ------------------------------------------------------------------ 九、性能（perf 类别，2.5.0 起也收进常量）

    /**
     * 切回前台（或冷启动）这一段的耗时分解。
     * 触发：{@link ResumeTrace#begin} 起算，第一帧画出来时（或 3 秒仍没出帧）收工，
     *      由页面自己的 onResume 埋（目前是 MainActivity）。
     * 记录：onResume→首帧总耗时、数据恢复、发请求、等首帧各段毫秒；后台待了多久、是否新建页面。
     * 级别：总耗时 ≥300ms（或首帧没来）→ WARN，永远落盘；正常切回 → INFO，需开「详细记录」。
     */
    public static final String PAGE_RESUME = "page.resume";

    /**
     * 单帧卡了 ≥700ms（冻帧）。
     * 触发：{@link PerfWatch} 的帧回调发现这一帧隔了太久，且不是「切后台造成的洞」。
     * 记录：帧间隔、其中前台/后台各多少毫秒、主线程堆栈及堆栈来源、卡的那会儿有没有消息在跑。
     * 级别：WARN（永远落盘）。
     */
    public static final String FRAME_STALL = "frame.stall";

    /**
     * 5 秒窗口内的掉帧汇总（多少帧、几帧超 32ms、最慢一帧）。
     * 触发：{@link PerfWatch} 每 5 秒结算一次，掉帧比例 ≥20% 或最慢 ≥200ms 才记。
     * 记录：帧数、慢帧数、比例、最慢帧、平均帧间隔、窗口里被排除的「跨后台间隔」次数。
     * 级别：WARN（永远落盘）。
     */
    public static final String JANK_WINDOW = "jank.window";
    /** 屏幕刷新率档位（启动 + 变化时）：refresh_hz / supported_hz / mode_id / power_save。2.14.0 */
    public static final String DISPLAY_MODE = "display.mode";
    /** App 请求的帧率 vs 系统实际给的：requested_hz / actual_hz / way。2.14.0 */
    public static final String FPS_REQUEST = "fps.request";
    /** 窗口内实际帧率明显低于屏幕刷新率：target_hz / actual_hz / ratio / reason。2.14.0 */
    public static final String FPS_DROP = "fps.drop";
    /** 帧间隔分布直方图（<8/8-16/16-32/32-50/>50ms），每 5 秒窗口一条。2.14.0 */
    public static final String FRAME_HISTOGRAM = "frame.histogram";
    /** 热降频 / 省电导致刷新率变化：before_hz / after_hz / thermal / power_save。2.14.0 */
    public static final String THERMAL_STATE = "thermal.state";
    /** 一次动画结束：anim 类型 / ms / frames / dropped_frames。2.14.0 */
    public static final String ANIM_END = "anim.end";
    /** 一次点击链路的开始（2.16.0）：clickId / page / label。 */
    public static final String CLICK_TRACE_START = "click.trace.start";
    /** 点击链路中的一个阶段：clickId / stage / ms。2.16.0 */
    public static final String CLICK_TRACE_STAGE = "click.trace.stage";
    /** 点击链路收尾：total_ms / slowest_stage / visible_ms / anim_ms。2.16.0 */
    public static final String CLICK_TRACE_END = "click.trace.end";
    /** 窗口真的可见了：page / from_click_ms / frames。2.16.0 */
    public static final String WINDOW_VISIBLE = "window.visible";
    /** 渲染线程 / GPU 每 5 秒汇总：draw_ms / gpu_ms / main_ms / max_ms。2.16.0 */
    public static final String RENDER_THREAD = "render.thread";
    /** 一次滚动过程的掉帧：distance_px / frames / slow / worst_ms。2.16.0 */
    public static final String SCROLL_JANK = "scroll.jank";
    /** 一次触摸的端到端延迟：down_to_draw_ms / dispatch_ms / handler_ms。2.16.0 */
    public static final String INPUT_LATENCY = "input.latency";
    /** 周期性内存/GC 采样：java/native 堆、GC 次数、可用内存。2.16.0 */
    public static final String MEM_SAMPLE = "mem.sample";
    /** 线程池/连接池水位：下载并发、排队、HTTP 连接占用。2.16.0 */
    public static final String POOL_STATE = "pool.state";
    /** 日志自身健康度：队列积压、丢弃数、文件数、总大小。2.16.0 */
    public static final String LOG_HEALTH = "log.health";
    /** App 首次可交互：启动耗时分解（App / Activity / 首帧）。2.16.0 */
    public static final String APP_READY = "app.ready";
    /** 脱敏自检：几类 PII 正则是否都还能命中。2.16.0 */
    public static final String REDACT_CHECK = "redact.check";

    /**
     * 本软件检查「自己有没有新版本」（2.16.6）。
     *
     * 触发：自动检查（启动后到点）或用户在设置里点「检查更新」。
     * 记录：{@code ms}（这次检查耗时）、{@code manual}（1=手动/0=自动）、{@code repo}（绑定的仓库）、
     *      {@code local}/{@code local_vc}（本机版本名与 versionCode）、{@code remote}（远端 tag）、
     *      {@code newer}（1=远端更新）、{@code err}（失败短名，空=成功）。
     * 级别：INFO（跟着「详细记录」开关）。用来回答「为什么没弹更新提示」。
     */
    public static final String UPDATE_CHECK = "update.check";

    // ------------------------------------------------ 自更新（2.16.9 细分为一套）
    /** 前台自动检查（启动 / 切回前台触发；60 秒短冷却，不受 12 小时节流限制）。 */
    public static final String UPDATE_AUTO_CHECK = "update.auto.check";
    /** 真正把弹窗摆出来了（区分「查到但被忽略」与「弹了」）。 */
    public static final String UPDATE_POPUP_SHOW = "update.popup.show";
    /** 用户在弹窗里勾了「忽略本次更新」并关闭。 */
    public static final String UPDATE_POPUP_IGNORE = "update.popup.ignore";

    /** 开始查一次更新（本地时间戳、manual、绑定仓库）。 */
    public static final String UPDATE_CHECK_START = "update.check.start";
    /** 查完：耗时、远端/本地版本、versionCode、结果（found/none/fail）。 */
    public static final String UPDATE_CHECK_END = "update.check.end";
    /** 远端确实更新（带 tag、versionCode、APK 资产名/大小/来源）。 */
    public static final String UPDATE_FOUND = "update.found";
    /** 已是最新（本地 ≥ 远端）。 */
    public static final String UPDATE_NONE = "update.none";
    /** 检查失败（静默）：原因短名、耗时。 */
    public static final String UPDATE_FAIL = "update.fail";
    /** 弹窗展示（远端版本、是否自动、是否曾被跳过）。 */
    public static final String UPDATE_PROMPT = "update.prompt";
    /** 用户跳过此版本（记录 skippedVersion）。 */
    public static final String UPDATE_SKIP = "update.skip";
    /** 开始下载更新包（任务 id、资产名、大小、html_url 兜底与否）。 */
    public static final String UPDATE_DOWNLOAD_START = "update.download.start";
    /** 更新包下载进度（每 10% 一条，避免刷屏）。 */
    public static final String UPDATE_DOWNLOAD_PROGRESS = "update.download.progress";
    /** 更新包下载完成（文件路径、字节、耗时）。 */
    public static final String UPDATE_DOWNLOAD_OK = "update.download.ok";
    /** 更新包下载失败（原因、可否重试）。 */
    public static final String UPDATE_DOWNLOAD_FAIL = "update.download.fail";
    /** 安装包校验（大小 / sha256 / 包名 / versionCode 四项结果）。 */
    public static final String UPDATE_VERIFY = "update.verify";
    /** 拉起安装（以及权限缺失时的引导）。 */
    public static final String UPDATE_INSTALL = "update.install";

    /**
     * 更新弹窗上用户做了什么（2.16.6）。
     *
     * 触发：弹窗展示 / 点稍后 / 点跳过此版本 / 点立即更新（起下载）/ 没有 APK 资产 / 起下载失败。
     * 记录：{@code action}（show/later/skip/download/no_asset/add_failed/error）、
     *      {@code remote}（针对哪个版本）、{@code local}、{@code task}（起下载时的任务 id）。
     * 级别：INFO（跟着「详细记录」开关）。
     */
    public static final String UPDATE_ACTION = "update.action";

    /**
     * 首页「随机推荐」这一批到底取到几条（2.16.3）。
     * 触发：一批推荐上屏之后（含补量完成）。
     * 记录：{@code got}（本批原始返回条数）、{@code shown}（真正摆到屏幕上的条数）、
     *      {@code fill}（为凑够条数补了几轮）、{@code page}/{@code query}（这一批用的随机页/关键词）。
     * 级别：INFO（跟着「详细记录」开关）。用来回答「为什么只看到 3 条」这类问题。
     */
    public static final String STORE_BATCH = "store.batch";

    /**
     * 「换一批 / 加载更多」连点被节流丢弃（2.16.4）。
     *
     * 触发：600ms 内第二次点同一个按钮。
     * 记录：btn（refresh / more）、gap_ms（距上次点击多少毫秒，恒 <600）。
     * 级别：INFO —— 这不是错误，只是解释「为什么只发了一次请求」。
     */
    public static final String STORE_THROTTLE = "store.throttle";


    /**
     * 一个接口请求真正发出去了（排队结束、开始读写）。
     * 触发：{@code GithubClient} 的搜索请求（以及后续接入的其它关键接口）。
     * 记录：接口名、关键词（脱敏）、排队等了多久、线程池当前排队数、所属 flowId。
     * 级别：INFO（永远落盘）—— 以前成功的请求只记 DEBUG 的 net.ok，正式包看不到，
     *      于是「搜索花了 2 秒」这段时间日志里一片空白，分不清在排队还是网络慢。
     */
    public static final String NET_START = "net.start";

    /**
     * 一个接口请求结束了（拿到响应或失败）。
     * 触发：与 {@link #NET_START} 成对，同一次请求只记一条。
     * 记录：耗时、字节数、HTTP 状态码、解析出几条、所属 flowId。
     * 级别：INFO（成功）/ WARN（失败），永远落盘。
     */
    public static final String NET_DONE = "net.done";

    /**
     * 主线程单条消息跑了 ≥200ms。
     * 触发：{@link PerfWatch} 的 Looper 消息钩子在这条消息结束时。
     * 记录：消息耗时、Handler / what 摘要、主线程堆栈、这条消息里多少毫秒在后台。
     * 级别：WARN（永远落盘）；后台被冻结的那条降级成 main.suspend（DEBUG）。
     */
    public static final String MAIN_MSG = "main.msg";

    /**
     * 下载任务的当前状态快照（打开下载页时，每个任务一条）。
     *
     * 触发：进入「下载任务」页（DownloadsActivity.onResume）时，对**每个任务**记一条。
     * 记录：state（running / stalled / failed / done / paused / queued / orphan / zombie）、
     *      已下字节、总大小、百分比、当前域名、多久没新字节（stall_ms）、
     *      下载线程名与是否活着、线程栈顶几行、ticker 是否还在跑、traceId、flowId。
     * 级别：正常（running / done / queued / paused）INFO；卡住 / 失败 / 孤儿 / 僵尸 → WARN。
     *
     * 为什么要有它：任务卡了 6 分钟、日志里一条 dl.* 都没有时，用户进一次下载页
     * 就能把「现在到底什么状态、线程还在不在、卡在哪一行」钉进日志，
     * 不用再靠猜「是线程死了还是状态错了」。
     */
    public static final String DL_STATE = "dl.state";

    /**
     * 首跳测速：**每个候选镜像一条**（打开下载 → 选线路之前）。
     *
     * 触发：{@code DownloadEngine.Job.speedProbe()} 跑完后，对参与测速的每条候选各记一条。
     * 记录：host（域名）、order（在 dl.pick 给的 order 里排第几）、rank（测速第几名）、
     *      chosen（最终是不是选了它）、ok（是否读到过字节）、http（HTTP 状态码，0 = 连响应头都没拿到）、
     *      ttfb_ms（首字节延迟，-1 = 一个字节都没吐）、kbps（折算速度）、bytes（实际读到的字节）、
     *      ms（采样耗时，0 = 到点还没读完）、err（异常短名）、n / sample / probe_ms / flowId。
     * 级别：INFO（永远落盘）。
     *
     * 为什么要有它：2.8.0 的 dl.pick 只有一行 "a:0KB/s b:0KB/s c:0KB/s → 选 无"，
     * 既看不出「三条为什么都是 0」，也看不出「order 第一条是 ghproxy.net，凭什么最后选了 gh-proxy.com」。
     * 拆成每候选一条之后，延迟、可用性、排名、最终选择全都能直接查。
     */
    public static final String DL_SPEEDTEST = "dl.speedtest";

    // ------------------------------------------------ 下载链路其余事件（2.9.0 统一常量化，字符串与原值一致）
    /** 新建下载任务。 */
    public static final String DL_ADD = "dl.add";
    /** 下载完成。 */
    public static final String DL_OK = "dl.ok";
    /** 下载失败（带原因）。d 里带 retryable=true 时，界面给「重试」按钮，引擎也会自动退避重试一次。 */
    public static final String DL_FAIL = "dl.fail";

    /**
     * 失败后的自动重试（2.16.4）。
     *
     * 触发：判失败（{@code dl.fail}）且该任务本次运行还没自动重试过，30 秒后任务仍是 ERROR 且没人动过。
     * 记录：task、name、after_ms（等了多久才重试）、why（哪条规则判的失败）、n（第几次自动重试，从 1 开始）。
     * 级别：WARN（用户没在界面上点，这是引擎自己做的决定，值得留痕）。
     */
    public static final String DL_RETRY = "dl.retry";
    /** 下载进度（5 秒一条）。 */
    public static final String DL_PROGRESS = "dl.progress";
    /** 卡住告警（多久没新字节 / 零进展）。 */
    public static final String DL_STALL = "dl.stall";
    /** 换线路（from → to + reason + elapsed_ms）。 */
    public static final String DL_HOP = "dl.hop";
    /** 同线路重连。 */
    public static final String DL_RECONNECT = "dl.reconnect";
    /** 当前线路与候选清单。 */
    public static final String DL_ROUTE = "dl.route";
    /** 首跳测速汇总（一行）。 */
    public static final String DL_PICK = "dl.pick";

    /**
     * 同一文件的下载已经存在，复用旧任务、不新建（2.10.0）。
     *
     * 触发：{@code DownloadEngine.addTask()} 里发现「同源地址 + 同下载目录 + 未完成」的任务时。
     * 记录：task（被复用的任务 id）、name、state、done/size/pct、repo、why（去重依据）。
     * 级别：INFO。
     *
     * 为什么要有它：同一份 zip 被点两次就会建两个任务并发下（日志 20:38 的 928ff09023 / 4208c25002），
     * 两个线程互抢带宽还各切 3 次镜像。现在第二次点击只复用，不新建。
     */
    public static final String DL_DUP = "dl.dup";
    /** 取消 / 清理一条下载（用户删除、僵尸回收共用）。2.13.0 起。 */
    public static final String DL_CANCEL = "dl.cancel";

    /**
     * 任务排队 / 出队（2.10.0，同一时刻只跑 1 条下载）。
     *
     * 触发：{@code start()} 发现已有任务在跑 → 排队；前一条收工 → {@code startNext()} 放行。
     * 记录：task、name、action（wait 入队 / start 开跑）、ahead（前面还有几个）、by（挡在前面的任务 id）、
     *      wait_ms（只在 action:start 时有：在队列里等了多久）。
     * 级别：INFO。
     */
    public static final String DL_QUEUE = "dl.queue";
}
