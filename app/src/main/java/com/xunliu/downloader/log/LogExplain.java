package com.xunliu.downloader.log;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 把一行原始 JSON 日志翻译成「小白也看得懂」的中文说明。
 *
 * 谁调用：设置 →「系统日志」里点开任意一条日志时的详情页（{@code LogActivity}）。
 * 线程：主线程（纯字符串处理，几毫秒，不碰 IO）。
 * 不脱敏：进来的是已经落盘的日志（写盘前已脱敏），这里只做翻译，不改内容。
 *
 * 为什么要有它：日志是给排查用的，但没人愿意读一长串 {"cat":"ux","ev":"flow.search.end",...}。
 * 这里把「什么时候 / 谁干的 / 干了什么 / 结果如何 / 每个字段什么意思」用人话讲一遍，
 * 原始 JSON 仍然完整保留在下面，需要抠细节时照样能看。
 */
public final class LogExplain {

    private static final SimpleDateFormat UTC_IN =
            new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
    private static final SimpleDateFormat CST_OUT =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    static {
        UTC_IN.setTimeZone(TimeZone.getTimeZone("UTC"));
        CST_OUT.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
    }

    private LogExplain() {
    }

    /**
     * 一行极简中文说明（给日志列表用，比如「一次下载结束（完成 / 失败 / 暂停）」）。
     * 解析不出来就返回空串，列表照常显示原始 ev。
     */
    public static String brief(String line) {
        try {
            return eventCn(new JSONObject(line).optString("ev"));
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 把一条日志翻译成中文说明。
     *
     * @param line 一行原始日志（JSON 字符串）；解析失败就原样返回空说明
     * @return 多行中文说明（不含原始 JSON）
     */
    public static String explain(String line) {
        JSONObject o;
        try {
            o = new JSONObject(line);
        } catch (Throwable t) {
            return "";
        }
        StringBuilder sb = new StringBuilder();

        // ① 一句话：什么时间、什么级别、哪个事件
        String ev = o.optString("ev");
        String lvl = o.optString("lvl");
        String cat = o.optString("cat");
        sb.append("时间：").append(cst(o.optString("t"))).append('\n');
        sb.append("级别：").append(lvl).append("（").append(levelCn(lvl)).append("）\n");
        sb.append("类别：").append(cat).append("（").append(catCn(cat)).append("）\n");
        sb.append("事件：").append(ev).append("（").append(eventCn(ev)).append("）\n");

        // ② 现场：哪一页、哪条线程、属于哪次操作
        String pg = o.optString("pg");
        sb.append("页面：").append(pg.isEmpty() ? "不涉及页面（后台线程事件）" : pg).append('\n');
        String th = o.optString("th");
        if (!th.isEmpty()) {
            sb.append("线程：").append(th)
                    .append(th.equals("main") ? "（主线程：卡这里就会掉帧）" : "（后台线程：不占界面）")
                    .append('\n');
        }

        // ③ 说明文字
        String msg = o.optString("msg");
        if (!msg.isEmpty()) sb.append("说明：").append(msg).append('\n');

        // ④ 追踪链：traceId 是本次运行，flowId 是一次操作
        JSONObject d = o.optJSONObject("d");
        String traceId = d == null ? "" : d.optString("traceId");
        String flowId = d == null ? "" : d.optString("flowId");
        if (!traceId.isEmpty()) {
            sb.append("traceId：").append(traceId)
                    .append("（本次启动的唯一编号，同一次运行的所有日志都一样）\n");
        }
        if (!flowId.isEmpty()) {
            sb.append("flowId：").append(flowId)
                    .append("（这一次操作的编号，搜它就能看到这次操作的完整过程）\n");
        }

        // ⑤ 字段逐条翻译
        if (d != null && d.length() > 0) {
            sb.append("\n字段：\n");
            Iterator<String> it = d.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = String.valueOf(d.opt(k));
                String mean = keyCn(k);
                sb.append("· ").append(k).append(" = ").append(v);
                if (!mean.isEmpty()) sb.append("   ").append(mean);
                sb.append('\n');
            }
        }
        return sb.toString().trim();
    }

    /** 级别的中文解释。 */
    /** 级别中文；日志详情弹层也用。 */
    public static String levelCn(String lvl) {
        if ("DEBUG".equals(lvl)) return "调试细节，默认不落盘";
        if ("INFO".equals(lvl)) return "正常流程";
        if ("WARN".equals(lvl)) return "出了岔子但还能继续";
        if ("ERROR".equals(lvl)) return "这次操作失败了";
        return "";
    }

    /** 类别的中文解释。 */
    /** 类别中文；日志详情弹层也用。 */
    public static String catCn(String cat) {
        if ("ux".equals(cat)) return "用户操作 / 页面 / 流程";
        if ("net".equals(cat)) return "网络与下载";
        if ("perf".equals(cat)) return "性能（耗时、掉帧）";
        if ("crash".equals(cat)) return "崩溃";
        return "";
    }

    /**
     * 事件名的中文说明：这个事件是什么时候打出来的。
     * 新增事件时在这里补一行，日志详情页就自动能看懂了。
     */
    /** 事件中文；日志详情弹层也用。 */
    public static String eventCn(String ev) {
        if (ev == null) return "";
        if (ev.equals("ui.click")) return "用户点了一个按钮 / 条目（click_to_render_ms = 点下去到首帧画出来的延迟）";
        if (ev.equals("page.enter")) return "进入了一个页面";
        if (ev.equals("page.exit")) return "离开了一个页面，带停留时长";
        if (ev.equals("page.open")) return "页面打开耗时（旧事件，超 400ms 才记）";
        if (ev.equals("state.install")) return "本机已安装这个资源";
        if (ev.equals("state.update")) return "本机是旧版，作者发了新版";
        if (ev.equals("state.search")) return "搜索有了结果";
        if (ev.equals("flow.search.start")) return "一次搜索开始";
        if (ev.equals("flow.search.end")) return "一次搜索结束（成功 / 失败）";
        if (ev.equals("flow.open.repo.start")) return "开始打开仓库面板";
        if (ev.equals("flow.open.repo.end")) return "仓库面板已显示（或没显示出来）";
        if (ev.equals("flow.download.start")) return "一次下载开始";
        if (ev.equals("flow.download.end")) return "一次下载结束（完成 / 失败 / 暂停）";
        if (ev.equals("fallback.mirror")) return "下载线路不可用，自动换下一条镜像";
        if (ev.equals("fallback.retry")) return "同一条线路没数据，断开重连续传";
        if (ev.equals("env.snapshot")) return "启动时记录的环境快照";
        if (ev.equals("search.run")) return "发起搜索请求（业务日志，跟 flow.search.start 同一个 flowId）";
        if (ev.equals("net.start")) return "开始发一个网络请求（排队等了多久、线程池多忙，都在这里）";
        if (ev.equals("net.done")) return "一个网络请求结束：成功/失败、状态码、字节数、耗时";
        if (ev.equals("search.fail")) return "搜索请求失败";
        if (ev.equals("repo.dup")) return "面板已经开着，跳过重复构建";
        if (ev.equals("probe.start")) return "开始补问各仓库的最新版本";
        if (ev.equals("probe.skip")) return "本轮不用补问（命中了「没有 Release」缓存）";
        if (ev.equals("probe.done")) return "补问结束";
        if (ev.equals("probe.expire")) return "补问总超时，用已有结果先返回";
        if (ev.equals("dl.pick")) return "候选线路清单（还没测速，只是把可用的镜像按历史成功率列出来）";
        if (ev.equals("dl.dup")) return "同一文件的下载已经存在，复用了旧任务（没有新建）";
        if (ev.equals("dl.queue")) return "任务排队 / 出队（同一时刻只跑 1 条下载）";
        if (ev.equals("dl.cancel")) return "取消 / 清理一条下载：谁取消的、取消前什么状态、下到哪、线程还在不在";
        if (ev.equals("dl.speedtest")) return "首跳测速：phase=line 时每个候选镜像一条（首字节延迟、有没有数据、排第几、是否选中）；phase=summary 时整轮一条汇总（选了谁、并行、总耗时）";
        if (ev.equals("dl.route")) return "这次下载的模式（单线程 / 分片）";
        if (ev.equals("dl.progress")) return "下载进度（每 5 秒一条，下载线程打）";
        if (ev.equals("dl.stall")) return "下载卡住了（一段时间没新数据）";
        if (ev.equals("dl.hop")) return "换了一条下载线路";
        if (ev.equals("dl.reconnect")) return "连接被主动掐断后重连";
        if (ev.equals("dl.state")) return "打开下载页时，每个任务的当前状态快照（线程还在不在、卡在哪一行）";
        if (ev.equals("dl.ok")) return "下载完成";
        if (ev.equals("dl.fail")) return "下载失败";
        if (ev.equals("crash.prev")) return "上次进程没正常结束（疑似 native crash / 被杀）";
        if (ev.equals("crash.anr")) return "主线程 5 秒没响应（真 ANR）";
        if (ev.equals("page.resume")) return "切回前台（或冷启动）这段花了多久，拆成数据/请求/等首帧三段";
        if (ev.equals("frame.stall")) return "单帧卡了很久（冻帧），带主线程堆栈和「卡的时候有没有消息在跑」";
        if (ev.equals("jank.window")) return "5 秒内的掉帧汇总：几帧超过「2×帧预算」、最慢一帧、p95/p99，判定门槛随刷新率变";
        if (ev.equals("display.mode")) return "屏幕刷新率档位（当前多少 Hz、支持哪些档、省电模式、温度状态）";
        if (ev.equals("fps.request")) return "App 向系统申请高刷新率：要了多少 Hz、实际给了多少、用什么方式要的";
        if (ev.equals("fps.drop")) return "窗口内实际帧率明显低于屏幕刷新率（帧率以「窗口内前台毫秒」为分母；看 reason 是热降频 / 省电 / 后台 / 系统限帧）";
        if (ev.equals("frame.histogram")) return "帧间隔分布（只用绝对毫秒桶 h8≤8 / h8_16 / h16_32 / h32_50 / h50>50；slow = 超 2×预算的帧数，恒等于后三桶之和）";
        if (ev.equals("thermal.state")) return "温度或省电模式变化引起的刷新率变化（改之前 vs 改之后）";
        if (ev.equals("anim.end")) return "一次动画结束：类型（tab/sheet/page）、实际耗时、实际帧数、掉帧数";
        if (ev.equals("main.msg")) return "主线程某一条消息跑了很久（Handler 被堵）";
        if (ev.equals("main.suspend")) return "主线程一条消息疑似被系统冻结（后台才会出现，默认不落盘）";
        if (ev.equals("anr.suspect")) return "主线程几秒没处理完一条消息（疑似 ANR，需开卡顿监测）";
        if (ev.equals("mem.trim")) return "系统通知内存紧张（进程随时可能被杀）";
        if (ev.equals("mem.low")) return "系统回调低内存（往往紧接着被杀）";
        if (ev.equals("store.batch")) return "首页随机推荐上了一批：接口原始返回几条（got）、屏幕上真正摆出几条（shown）、为了凑够条数补了几轮（fill）";
        if (ev.startsWith("http.")) return "HTTP 请求返回了这个状态码";
        if (ev.startsWith("net.")) return "一次网络请求（成功或失败）";
        if (ev.startsWith("crash.")) return "崩溃记录";
        return "";
    }

    /** d 里字段的中文含义（单位也写清楚）。 */
    /** 字段中文释义；日志详情弹层的「字段明细」直接用。 */
    public static String keyCn(String k) {
        if (k == null) return "";
        if (k.equals("traceId")) return "本次启动的唯一编号";
        if (k.equals("flowId")) return "这一次操作的编号";
        if (k.equals("flowName")) return "这次操作叫什么";
        if (k.equals("costMs")) return "耗时（毫秒）";
        if (k.equals("result")) return "结果：ok 成功 / fail 失败 / no_release 仓库没发版（预期分支）";
        if (k.equals("reason")) return "原因（换线路用固定枚举：zero_progress / idle / connect_fail / timeout / socket_closed / http_403 / error）";
        if (k.equals("detail")) return "异常原文（reason 的补充说明，给人看）";
        if (k.equals("action")) return "排队动作：wait 入队 / start 开跑";
        if (k.equals("ahead")) return "前面还有几个任务在执行";
        if (k.equals("by")) return "挡在前面的任务 id";
        if (k.equals("wait_ms")) return "在队列里等了多久（毫秒）";
        if (k.equals("grace_ms")) return "本次零进展判定的宽限期（换镜像后 5000，首跳 10000）";
        if (k.equals("hop_fresh")) return "true = 这条连接是刚换镜像建的（宽限期 5 秒）";
        if (k.equals("page")) return "页面名";
        if (k.equals("label")) return "点的控件文案（已脱敏）";
        if (k.equals("click_to_render_ms")) return "从点下去到这一帧真正画出来的耗时（毫秒）——这就是这次点击的响应延迟";
        if (k.equals("render")) return "收尾方式：frame 数帧等到（正常）/ page.enter 开了新页面 / timeout 1.2 秒没等到帧";
        if (k.equals("frames")) return "等了几帧才收到（2 = 一帧开始布局 + 一帧画出来，正常值）";
        if (k.equals("render_page")) return "开了新页面时，落到了哪个页面";
        if (k.equals("first_ms")) return "点下去到界面开始重绘（第 1 帧）的毫秒数；大 → 主线程忙（输入/布局/数据绑定）";
        if (k.equals("draw_ms")) return "第 1 帧到这一帧画完的毫秒数；大 → 绘制本身重（GPU/过度绘制）";
        if (k.equals("stayMs")) return "在这一页待了多久（毫秒）";
        if (k.equals("refresh_hz")) return "当前屏幕刷新率（Hz）；jank.window 的慢帧门槛就按它算";
        if (k.equals("budget_ms")) return "一帧的预算（毫秒）= 1000/refresh_hz。120Hz 约 8ms，60Hz 约 17ms";
        if (k.equals("slow_ms")) return "慢帧门槛（毫秒）= 2×budget_ms，超过就算「掉了两帧以上」；不再是固定 32ms";
        if (k.equals("slow_pct")) return "本窗口里超过 slow_ms 的帧占百分比（保留一位小数）";
        if (k.equals("p95_ms")) return "95% 的帧都在这个时长以内（毫秒）；比 avg 更能看出「偶尔卡一下」";
        if (k.equals("p99_ms")) return "99% 的帧都在这个时长以内（毫秒）；长尾有多长看它";
        if (k.equals("samples")) return "算 p95/p99 用了多少个帧样本（窗口内前台帧数）";
        if (k.equals("fg_ms")) return "窗口里真正在前台的毫秒（算实际帧率的分母；后台时间不算）";
        if (k.equals("span_ms")) return "窗口总跨度（含后台/息屏；远大于 5000 说明这个窗口跨了后台）";
        if (k.equals("partial")) return "1 = 这个窗口跨了后台/息屏，帧率和掉帧结论不可当整窗结论，只看分布形状";
        if (k.equals("r1")) return "帧间隔 ≤1×预算（正常帧）。120Hz 预算 8ms，一帧 8~9ms 落这里";
        if (k.equals("got")) return "这一批接口原始返回的条数（还没去重 / 没截断）";
        if (k.equals("shown")) return "真正摆到屏幕上的推荐条数（下方「共 N 个」就是这个数）";
        if (k.equals("fill")) return "为了凑够条数，这一批换了几个关键词补取";
        if (k.equals("max")) return "换一批 + 加载更多的累计上限（REC_MAX）";
        if (k.equals("r2")) return "帧间隔 1~2×预算（刚开始掉）";
        if (k.equals("r3")) return "帧间隔 2~3×预算（掉 1-2 帧）";
        if (k.equals("r4")) return "帧间隔 3~6×预算（掉 2-5 帧）";
        if (k.equals("r5")) return "帧间隔 >6×预算（严重掉帧，多半主线程被堵）";
        if (k.equals("h8")) return "间隔 <8ms 的帧数（120Hz 上的正常帧会落在这里）";
        if (k.equals("h8_16")) return "间隔 8-16ms 的帧数（60Hz 上的正常帧）";
        if (k.equals("h16_32")) return "间隔 16-32ms 的帧数（大约掉了 1 帧）";
        if (k.equals("h32_50")) return "间隔 32-50ms 的帧数（掉了 2-3 帧）";
        if (k.equals("h50")) return "间隔 >50ms 的帧数（严重掉帧，往往是主线程被堵）";
        if (k.equals("supported_hz")) return "这块屏支持的所有刷新率档位（逗号分隔，如 60,90,120）";
        if (k.equals("mode_id")) return "系统当前的显示模式 id（同一块屏不同刷新率是不同的 mode）";
        if (k.equals("mode_count")) return "这块屏一共几个显示模式";
        if (k.equals("power_save")) return "是否处于系统省电模式（省电模式通常会锁 60Hz 甚至 30Hz）";
        if (k.equals("thermal")) return "系统热状态码：0 正常 / 1 light / 2 moderate / 3 severe / 4 critical / 5 emergency / 6 shutdown（≥2 算已降频）";
        if (k.equals("requested_hz")) return "App 请求的刷新率（Hz）";
        if (k.equals("actual_hz")) return "系统实际给的刷新率（Hz）——请求被拒时这里会低于 requested_hz";
        if (k.equals("way")) return "设置方式：preferredDisplayModeId = 挑系统支持档位里刷新率最高那档设进去（API 23+）";
        if (k.equals("target_hz")) return "目标帧率（= 屏幕刷新率）";
        if (k.equals("ratio")) return "fps.drop 里 = 实际帧率/目标帧率百分比（<85 才记）；jank.window 里 = 慢帧占比百分比（老字段，含义不同，注意区分）";
        if (k.equals("window_ms")) return "统计窗口长度（毫秒）";
        if (k.equals("trigger")) return "什么触发了这次重新读取刷新率：mode_change / power_save / thermal / start";
        if (k.equals("before_hz")) return "变化前的刷新率（Hz）";
        if (k.equals("after_hz")) return "变化后的刷新率（Hz）";
        if (k.equals("before_mode")) return "变化前的显示模式 id";
        if (k.equals("after_mode")) return "变化后的显示模式 id";
        if (k.equals("resolution")) return "显示分辨率（宽x高），切模式时一起记下来便于对照";
        if (k.equals("anim")) return "动画类型：tab 底部导航切换 / sheet 面板进出 / page 页面转场";
        if (k.equals("expect_frames")) return "按当前刷新率，这段时间本该画出多少帧";
        if (k.equals("dropped_frames")) return "动画期间掉了多少帧（expect_frames - frames；0 = 全程满帧）";
        if (k.equals("task")) return "下载任务 id";
        if (k.equals("name")) return "文件名";
        if (k.equals("repo")) return "仓库全名 owner/name";
        if (k.equals("pkg")) return "包名";
        if (k.equals("ver")) return "本机安装的版本";
        if (k.equals("from")) return "切换前（旧版本 / 旧域名）";
        if (k.equals("to")) return "切换后（新版本 / 新域名）";
        if (k.equals("kw")) return "搜索关键词（已脱敏）";
        if (k.equals("state")) return "任务状态：running 在跑 / stalled 卡住 / failed 失败 / done 完成 / paused 已暂停 / queued 排队 / orphan 状态在跑但线程没了 / zombie 状态停了但线程还在跑";
        if (k.equals("status")) return "原始状态数字：0 排队 / 1 运行 / 2 暂停 / 3 完成 / 4 失败";
        if (k.equals("stall_ms")) return "多久没收到新字节（毫秒，-1 = 没有下载线程可算）";
        if (k.equals("stall")) return "**本次连接**多久没收到新字节（毫秒）——不是任务总时长，换过一次连接就重新算";
        if (k.equals("conn_ms")) return "这条连接开了多久（毫秒）；卡住时它和 stall 应该很接近（都没收到数据）";
        if (k.equals("task_ms")) return "这次下载一共跑了多久（毫秒），和 dl.hop 的 elapsed_ms 同一起点；stall 一定 ≤ 它";
        if (k.equals("line_ms")) return "这条**线路**连续零进展多久（毫秒）；同线路重连不会重置它，判「该换镜像了」用的就是它";
        if (k.equals("retryable")) return "true = 这种失败重试有意义：界面给「重试」，引擎还会在 30 秒后自动重试一次";
        if (k.equals("after_ms")) return "判失败之后等了多久才自动重试（毫秒）";
        if (k.equals("n")) return "第几次（自动重试从 1 开始）";
        if (k.equals("btn")) return "哪个按钮：refresh = 换一批；more = 加载更多";
        if (k.equals("gap_ms")) return "距上一次点击过了多少毫秒（小于 600 才算「连点」被节流）";
        if (k.equals("process_ms")) return "启动第 1 段：进程起来到 Application.onCreate 入口（类加载、静态初始化、读设置）";
        if (k.equals("app_ms")) return "启动第 2 段：Application.onCreate 本体（2.16.4 起不再含进程段，进程段见 process_ms）";
        if (k.equals("act_ms")) return "启动第 3 段：Activity.onCreate 入口到调 setContentView 前（主题、系统栏）";
        if (k.equals("inflate_ms")) return "启动第 4 段：setContentView 本体（解析布局、建 View 树）";
        if (k.equals("layout_ms")) return "启动第 5 段：第一帧 vsync 到第二帧 vsync —— 首帧自己的 measure + layout + draw";
        if (k.equals("first_frame_ms")) return "进程起来到第一帧真正上屏（用户感知的打开速度），等于前几段加起来再加排队时间";
        if (k.equals("sum_ms")) return "process + app + act + inflate 的和，用来和 first_frame_ms 对账：差值就是建完树到第一帧的排队时间";
        if (k.equals("bg_gap_segments")) return "跨后台（切走/息屏）造成的帧间隔段数：这些段被排除、不进任何分桶，所以它不等于「卡了这么多帧」";
        if (k.equals("bg_gap_ms")) return "上面这些跨后台间隔合计多少毫秒";
        if (k.equals("frozen_frames")) return "真正的冻帧数：前台单帧间隔 ≥700ms 的帧数（会计入 h50，和 frame.stall 同一门槛）";
        if (k.equals("max_total_ms")) return "最慢那一帧的总时长（vsync → 这一帧呈现完成），等于历史字段 max_ms";
        if (k.equals("max_wait_ms")) return "最慢那一帧里「等 VSYNC / 等交换缓冲」占的毫秒数 = 总时长 - 主线程 - GPU；max_ms 就是这三段之和";
        if (k.equals("fg_ms")) return "窗口内真正在前台的毫秒数：fps 的分母。切后台不累计，所以不会把「后台没帧」算成低帧率";
        if (k.equals("partial")) return "1 = 这个窗口跨了后台/息屏（span 远大于窗口时长），只代表前台那几秒，别当整窗结论";
        if (k.equals("who")) return "最慢那一帧主要耗在谁身上：main 主线程 / gpu GPU 执行 / wait 等 VSYNC 与交换缓冲";
        if (k.equals("dup_skipped")) return "被去重丢掉的重复帧回调数；窗口和子 Surface 各回调一次时它就约等于唯一帧数，0 表示这台 ROM 一帧只回调一次";
        if (k.equals("max_total")) return "候选池累计上限：换一批 + 加载更多一共最多养这么多条";
        if (k.equals("batch_cap")) return "每批目标条数：一次请求想要几条（不是上限）";
        if (k.equals("pool_total")) return "候选池现有条数（已按仓库全名去重）";
        if (k.equals("remaining")) return "距离累计上限还能再加几条";
        if (k.equals("exhausted")) return "1 = 已经要不到新东西了（滑到底不再发请求，换一批会复位）";
        if (k.equals("stuck_ms")) return "这条线路最后一次有进展到「判定该换」过了多少毫秒（就是 hop 前卡了多久）";
        if (k.equals("first_hop")) return "1 = 这是首跳（还没换过线路）；首跳就卡住通常说明测速没覆盖到目标线路";
        if (k.equals("hop_seq")) return "这是第几次换线路（从 1 开始）";
        if (k.equals("probe_on")) return "1 = 这轮跑过测速；0 = 根本没测速，换哪条都是盲选";
        if (k.equals("stages")) return "这次点击缓冲了几个阶段";
        if (k.equals("stages_logged")) return "1 = 慢点击，逐阶段日志已展开；0 = 快点击，只留 ui.click + click.trace.end";
        if (k.equals("batched")) return "1 = 这条 stage 是收尾时补发的（不是实时打的），时间戳仍是当时的时刻";
        if (k.equals("reconn")) return "同一条线路上已经重连过几次（>0 说明重连也没救回来）";
        if (k.equals("thread_alive")) return "下载线程还活着吗（false = 已退出 / 被系统杀了）";
        if (k.equals("thread_stack")) return "下载线程栈顶 4 行：停在 read = 在等数据，停在 write = 在写盘，空 = 线程已没";
        if (k.equals("tick_on")) return "进度 ticker 还在跑吗（false + running = 这条任务已经没人管了）";
        if (k.equals("conns")) return "当前开着的连接数";
        if (k.equals("entry")) return "从哪个入口打开的页面（downloads / notify 等）";
        if (k.equals("tasks")) return "当前一共几个下载任务";
        if (k.equals("searchApiMs")) return "接口段：从点搜索到结果回到主线程（含排队 + 网络 + 解析，毫秒）";
        if (k.equals("processMs")) return "处理段：分类 + 打标 + 排序 + 喂列表（主线程，毫秒）";
        if (k.equals("renderMs")) return "渲染段：处理完到第一帧真正画出来（毫秒，-1 没测到）";
        if (k.equals("probeMs")) return "补问段：问各仓库最新版本花了多久（毫秒，-1 这轮没补问）";
        if (k.equals("probeInFlow")) return "1 = 补问属于这次搜索（flow.search.end 会等它）；0 = 不属于";
        if (k.equals("indexMs")) return "补建本地索引耗时（毫秒）";
        if (k.equals("networkMs")) return "取版本列表耗时（毫秒，0 = 命中缓存）";
        if (k.equals("detectMs")) return "算本机安装状态耗时（毫秒，后台线程）";
        if (k.equals("notesMs")) return "更新说明摘要累计耗时（毫秒）";
        if (k.equals("rows")) return "这次建了几个版本行";
        if (k.equals("kind")) return "类型：open 新建页面 / resume 从别处返回";
        if (k.equals("vc")) return "版本代码 versionCode（0 = 没查到）";
        if (k.equals("wait_ms")) return "从提交到真正开始发请求等了多久（线程池排队，毫秒）";
        if (k.equals("queued")) return "提交时线程池里还排着几个任务";
        if (k.equals("threads")) return "线程池当前线程数";
        if (k.equals("bytes")) return "响应体积（字节）";
        if (k.equals("api")) return "接口名：search / releases / tags 等";
        if (k.equals("httpCode")) return "HTTP 状态码（404 没找到 / 403 限流 / 0 没拿到响应）";
        if (k.equals("count")) return "结果条数";
        if (k.equals("done")) return "已下载字节";
        if (k.equals("size")) return "文件总大小（字节）";
        if (k.equals("pct")) return "进度百分比 0-100";
        if (k.equals("speed")) return "当前速度（字节/秒）";
        if (k.equals("avg")) return "平均速度（字节/秒）";
        if (k.equals("ms")) return "耗时（毫秒）";
        if (k.equals("hops")) return "中途换了几次线路";
        if (k.equals("hop")) return "第几次换线路";
        if (k.equals("host")) return "域名";
        if (k.equals("zero_progress")) return "true = 这条新连接一个字节都没下（2.8.0 起，首跳卡住也会判）";
        if (k.equals("speeds")) return "首跳测速时各线路的采样速度，如 a:120KB/s b:8KB/s";
        if (k.equals("chosen")) return "首跳测速选中的域名";
        if (k.equals("best_kbps")) return "选中线路的采样速度（KB/s）";
        if (k.equals("sample")) return "测速时每条线路采样多少 KB（= sample_bytes/1024，老字段，看新字段更清楚）";
        if (k.equals("sample_bytes")) return "测速时每条线路采样多少**字节**（2.11.0 起 327680 = 320KB，只用来排序，不代表真实下载速度）";
        if (k.equals("usable")) return "true = 这条线路采样速度达到可用门槛（≥50KB/s），慢于门槛的不会入选";
        if (k.equals("start_ms")) return "这条镜像**发出请求**的时刻（相对整轮测速起点，毫秒）；三条都接近 0 说明是并行测的，ttfb 各自从这一刻算";
        if (k.equals("parallel")) return "true = 多条候选同时测速（不是排队一条条测）";
        if (k.equals("sum_ms")) return "各条采样耗时之和；明显大于 probe_ms 就说明是并行的（串行时两者应该几乎相等）";
        if (k.equals("n_usable")) return "达到可用门槛（≥50KB/s）的候选条数";
        if (k.equals("order")) return "在 order 里排第几（1 = Mirrors 原本的首选）";
        if (k.equals("rank")) return "测速排名（1 = 最快）";
        if (k.equals("kbps")) return "折算速度（KB/s；到点还没读完的按已跑时长折算）";
        if (k.equals("ttfb_ms")) return "首字节延迟（毫秒；-1 = 一个字节都没吐）";
        if (k.equals("ms")) return "本项耗时（毫秒；测速里 0 = 到点还没读完）";
        if (k.equals("err")) return "异常短名或 HTTP 状态（超时 / 拒绝连接 / HTTP 403…）";
        if (k.equals("n_ok")) return "真正读到字节的候选条数";
        if (k.equals("probe_ms")) return "整轮首跳测速花了多久（毫秒）";
        if (k.equals("stop")) return "测速怎么收工的：all_done 全测完 / grace 已有人可用、剩下的没再等 / cap 撞到 4 秒硬上限";
        if (k.equals("ttfb_cap_ms")) return "单镜像首字节超时（毫秒）：1.5 秒还没响应头就判这条不可用";
        if (k.equals("blind")) return "true = 换到一条**没测过速**的线路（盲切），能不能跑全看运气";
        if (k.equals("probed")) return "这轮测速覆盖了前几条线路（超出的都是没测过的）";
        if (k.equals("phase")) return "阶段：开仓库失败时是 network 取版本列表 / no-release 没发版 / detect 算安装状态 / build 建面板 / show 展示；测速里 line 单条明细 / summary 整轮汇总";
        if (k.equals("elapsed_ms")) return "从这次下载开始到现在过了多久（毫秒）";
        if (k.equals("to")) return "要切到的域名";
        if (k.equals("proxy")) return "是否走加速镜像（true = 经过 gh-proxy 之类）";
        if (k.equals("avg_text")) return "平均速度的展示文案，如 4.5 MB/s";
        if (k.equals("mode")) return "下载模式：single 单线程 / chunk 分片";
        if (k.equals("lines")) return "候选线路条数";
        if (k.equals("resumeFrom")) return "续传起点（字节，0 表示全新下载）";
        if (k.equals("attempt")) return "第几次重试";
        if (k.equals("idle")) return "多久没收到数据（毫秒）";
        if (k.equals("conns")) return "连接数";
        if (k.equals("rel")) return "是不是 Release 资产";
        if (k.equals("src")) return "来源地址域名";
        if (k.equals("cacheHit")) return "是否命中缓存";
        if (k.equals("rels")) return "版本（Release）条数";
        if (k.equals("installed")) return "本机是否已安装";
        if (k.equals("buildMs")) return "构建面板耗时（毫秒）";
        if (k.equals("dup")) return "true 表示面板已开着、这次没重建";
        if (k.equals("th")) return "真实线程名";
        if (k.equals("net")) return "网络类型：wifi/5g/4g/3g/2g/none";
        if (k.equals("freeMB")) return "可用存储（MB）";
        if (k.equals("model")) return "机型";
        if (k.equals("android")) return "系统版本";
        if (k.equals("sdk")) return "系统 SDK 等级";
        if (k.equals("abi")) return "CPU 架构";
        if (k.equals("screen")) return "屏幕像素";
        if (k.equals("dpi")) return "屏幕密度";
        if (k.equals("vcode")) return "版本代码";
        if (k.equals("host")) return "域名";
        if (k.equals("path")) return "请求路径（不含参数，保护隐私）";
        if (k.equals("code")) return "HTTP 状态码";
        if (k.equals("err")) return "错误原文";
        if (k.equals("ui_caller")) return "是否在主线程调用（true 会掉帧）";
        if (k.equals("stack")) return "异常堆栈";
        if (k.equals("level")) return "内存紧张等级（数字）";
        if (k.equals("level_cn")) return "等级的中文含义";
        if (k.equals("avail_mb")) return "可用内存（MB）";
        if (k.equals("total_mb")) return "系统总内存（MB）";
        if (k.equals("system_low")) return "系统是否已判定内存低";
        if (k.equals("trim")) return "最近一次内存紧张等级";
        if (k.equals("low_mem")) return "是否处于低内存状态";
        if (k.equals("heap_used_mb")) return "本进程堆已用（MB）";
        if (k.equals("heap_max_mb")) return "本进程堆上限（MB）";
        if (k.equals("stuck_ms")) return "主线程卡了多少毫秒";
        if (k.equals("frame_ms")) return "这一帧隔了多久 / 等首帧用了多久（毫秒；-1 表示首帧 3 秒没来）";
        if (k.equals("fg_ms")) return "其中落在前台的时间（毫秒）——真正该由渲染负责的部分";
        if (k.equals("bg_ms")) return "其中落在后台的时间（毫秒；切回前台事件里表示之前在后台待了多久，-1 不是从后台回来）";
        if (k.equals("total_ms")) return "onResume 开始到第一帧画出来，共多少毫秒";
        if (k.equals("data_ms")) return "数据恢复（刷列表）用了多少毫秒（-1 没打这个点）";
        if (k.equals("kick_ms")) return "发起网络/轮询用了多少毫秒（-1 没打这个点）";
        if (k.equals("cold_ms")) return "onCreate 到 onResume 用了多少毫秒（-1 不是新建页面）";
        if (k.equals("msg_in_gap")) return "1 = 卡的那段时间主线程在跑 Handler 消息（可对照 main.msg）；0 = 没跑任何消息";
        if (k.equals("fg")) return "1 = 出问题时在前台，0 = 在后台";
        if (k.equals("frozen")) return "这个统计窗口里被排除掉的「跨后台间隔」次数（后台不出帧，不算卡顿）";
        if (k.equals("suspected_freeze")) return "true = 这条时长是进程被冻结造成的，不是真卡";
        if (k.equals("frames")) return "统计窗口内的帧数";
        if (k.equals("slow")) return "其中超过 32ms 的帧数";
        if (k.equals("ratio")) return "慢帧占比（百分比）";
        if (k.equals("worst_ms")) return "最慢一帧（毫秒，只算前台帧）";
        if (k.equals("avg_ms")) return "平均帧间隔（毫秒，60fps ≈ 16）";
        if (k.equals("why")) return "为什么是这个结论（人话说明）";
        if (k.equals("hint")) return "补充线索";
        if (k.equals("ui_caller")) return "是否在主线程调用（true 会掉帧）";
        if (k.equals("main")) return "主线程堆栈（栈顶是罪魁祸首）";
        if (k.equals("stack_from")) return "堆栈是谁抓的（watchdog / anr-watchdog）";
        if (k.equals("last_page")) return "上次最后所在的页面";
        if (k.equals("last_fg")) return "上次死之前是否在前台";
        if (k.equals("died_ago_ms")) return "距最后一次心跳多久（毫秒）";
        if (k.equals("started_ago_ms")) return "上次进程活了多久（毫秒）";
        if (k.equals("last_trim")) return "上次最后的内存紧张等级";
        if (k.equals("last_avail_mb")) return "上次最后的可用内存（MB）";
        if (k.equals("last_pid")) return "上次的进程号";
        if (k.equals("note")) return "补充说明";
        if (k.equals("memTotalMB")) return "系统总内存（MB）";
        if (k.equals("memAvailMB")) return "系统可用内存（MB）";
        if (k.equals("lowMem")) return "系统是否判定内存低";
        if (k.equals("powerSave")) return "是否开启省电模式";
        if (k.equals("charging")) return "是否在充电";
        if (k.equals("perms")) return "关键权限：notify 通知 / install 装 APK / storage 存储（1 有 0 无 -1 查不到）";
        if (k.equals("uptimeMin")) return "开机多少分钟";
        if (k.equals("breadcrumbs")) return "崩溃前最近 40 条操作";
        if (k.equals("uptime_ms")) return "开机到崩溃的毫秒数";
        if (k.equals("mem_total_kb")) return "堆当前总量（KB）";
        if (k.equals("mem_used_kb")) return "堆已用（KB）";
        if (k.equals("thread")) return "崩在哪个线程";
        if (k.equals("abi")) return "CPU 架构";
        if (k.equals("freeMB")) return "可用存储（MB）";
        if (k.equals("dpi")) return "屏幕密度";
        if (k.equals("page")) return "页面名";
        return "";
    }

    /** UTC 时间转中国时间显示。 */
    private static String cst(String iso) {
        try {
            Date dt = UTC_IN.parse(iso);
            return dt == null ? iso : CST_OUT.format(dt);
        } catch (Throwable t) {
            return iso == null ? "" : iso;
        }
    }
}
