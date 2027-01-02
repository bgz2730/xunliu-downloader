package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/** 全局偏好：目前只有「白色 / 深色」主题。 */
public final class Prefs {

    private static final String FILE = "xunliu_prefs";
    private static final String KEY_DARK = "dark";
    // 2.30.227：颜色模式第三态「跟随系统」只加一个标记位，原有 dark 键语义不变
    private static final String KEY_DARK_FOLLOW = "dark_follow";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /**
     * 2.30.145：SharedPreferences 体检 + 自愈。
     *
     * <p>换机（三星 SmartSwitch）、恢复备份、断电写坏，都可能让同一 key 的类型对不上：
     * 上次存的是 boolean，这次读 int —— 一读就 ClassCastException，直接崩在启动路径上，
     * 用户看到的就是「打开就闪退」，而且重装才恢复。这里在 Application.onCreate 最前面跑一遍，
     * 坏文件先备份到 files/prefs_broken_*.xml 再清空重建，功能回默认值，但软件能开。
     */
    public static void sanitize(Context c) {
        SharedPreferences p = sp(c);
        boolean bad = false;
        try {
            p.getAll();                 // XML 本身写坏时，解析在这一步抛
        } catch (Throwable e) {
            bad = true;
        }
        if (!bad) {
            try {
                // 抽查最容易类型错位的一组（boolean / int / string）
                p.getBoolean(KEY_DARK, false);
                p.getBoolean("pet_alpha", false);
                p.getBoolean("pet_couple", false);
                p.getBoolean("pet_quiet", false);
                p.getInt("pet_size", 60);
                p.getString("pet_style", "cat");
            } catch (Throwable e) {
                bad = true;
            }
        }
        if (!bad) {
            try {
                p.getFloat("ai_x", 0f);
                p.getFloat("ai_y", 0f);
            } catch (Throwable e) {
                // 只是 AI 小模型的位置丢了，不值得清全库：直接按默认值重写这两个键
                try {
                    p.edit().putFloat("ai_x", 0f).putFloat("ai_y", 0f).apply();
                } catch (Throwable ignored) {
                }
            }
        }
        if (bad) resetBroken(c);
    }

    /** 坏掉的那份先留个副本（出问题时还能看），再清空重建。 */
    private static void resetBroken(Context c) {
        try {
            String dir = c.getApplicationInfo().dataDir + "/shared_prefs";
            java.io.File src = new java.io.File(dir, FILE + ".xml");
            if (src.isFile()) {
                java.io.File dst = new java.io.File(c.getFilesDir(),
                        "prefs_broken_" + System.currentTimeMillis() + ".xml");
                java.io.FileInputStream in = new java.io.FileInputStream(src);
                java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
                out.close();
                in.close();
            }
        } catch (Throwable ignored) {
        }
        try {
            sp(c).edit().clear().commit();
        } catch (Throwable ignored) {
        }
    }

    /** 默认白色主题。 */
    /**
     * 下载完成后是否自动把这条任务从列表移除（文件保留）。
     * <p>
     * 2.23.5 起默认 **false**：完成后留在列表里，能回看这条下到哪、点了能打开/安装，
     * 想清掉用下载页右上角「清空完成」，别替用户做主把记录抹掉。
     */
    /**
     * 净化模式（2.30.26）：只把界面上的次要入口收起来，**不删任何代码、不改任何业务**。
     * 净化的东西：主页「消息」入口、GitHub（我的）入口、快捷入口里的上传源码/日志诊断、
     * 设置里的资源平台令牌、关于与更新里的反馈与 GitHub、首页副信息与悬浮搜索钮；
     * 品牌文字统一显示 git.app。关掉即原样回来。
     */
    public static boolean purify(Context c) {
        return sp(c).getBoolean("purify_mode", false);
    }

    public static void setPurify(Context c, boolean on) {
        sp(c).edit().putBoolean("purify_mode", on).apply();
    }

    // ---------------------------------------------------------------- AI 助手（2.30.27）
    /** 酷狗音乐个人 Cookie（2.30.379）：userid + token 等，空 = 未登录。 */
    public static String kugouCookie(Context c) {
        return sp(c).getString("kg_cookie", "");
    }

    public static void setKugouCookie(Context c, String v) {
        sp(c).edit().putString("kg_cookie", v == null ? "" : v.trim()).apply();
    }

    /** 网易云 Cookie（2.30.392）：核心是 MUSIC_U，空 = 未登录。 */
    public static String neeCookie(Context c) {
        return sp(c).getString("nee_cookie", "");
    }

    public static void setNeeCookie(Context c, String v) {
        sp(c).edit().putString("nee_cookie", v == null ? "" : v.trim()).apply();
    }

    /** 内置账号池地址（2.30.393）：放一份 Cookie 文本，启动时拉下来，换 Cookie 不用发版。 */
    public static String neePoolUrl(Context c) {
        return sp(c).getString("nee_pool_url", "");
    }

    public static void setNeePoolUrl(Context c, String v) {
        sp(c).edit().putString("nee_pool_url", v == null ? "" : v.trim()).apply();
    }

    /** 池子拉下来的 Cookie 缓存。 */
    public static String neePoolCookie(Context c) {
        return sp(c).getString("nee_pool_cookie", "");
    }

    public static void setNeePoolCookie(Context c, String v) {
        sp(c).edit().putString("nee_pool_cookie", v == null ? "" : v.trim()).apply();
    }

    /** 网易云昵称缓存，只用来在设置页显示「已连接：xxx」。 */
    public static String neeNick(Context c) {
        return sp(c).getString("nee_nick", "");
    }

    public static void setNeeNick(Context c, String v) {
        sp(c).edit().putString("nee_nick", v == null ? "" : v.trim()).apply();
    }

    /** AI 接口地址（OpenAI 兼容，含 /v1）。空 = 用 AiClient.DEFAULT_BASE。 */
    public static String aiBase(Context c) {
        return sp(c).getString("ai_base", "");
    }

    public static void setAiBase(Context c, String v) {
        sp(c).edit().putString("ai_base", v == null ? "" : v.trim()).apply();
    }

    /**
     * AI 的 Key —— **存的是密文**（AndroidKeyStore AES/GCM，见 AiVault），这里返回解出来的明文。
     * 解不开（换机 / 清数据 / 老的明文值）返回空串，AiClient 会回落到内置 key。
     */
    public static String aiKey(Context c) {
        String raw = sp(c).getString("ai_key", "");
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith("v1:")) {
            String plain = AiVault.open(raw);
            if (!plain.isEmpty()) return plain;
            // 解不开：把这段废密文清掉，别每次读都白试一遍
            sp(c).edit().remove("ai_key").apply();
            return "";
        }
        // 老版本存的是明文：读出来顺手加密迁移（一次性）
        String plain = raw.trim();
        String sealed = AiVault.seal(plain);
        if (!sealed.isEmpty()) sp(c).edit().putString("ai_key", sealed).apply();
        return plain;
    }

    public static void setAiKey(Context c, String v) {
        String plain = v == null ? "" : v.trim();
        if (plain.isEmpty()) {
            sp(c).edit().remove("ai_key").apply();
            return;
        }
        String sealed = AiVault.seal(plain);
        // 加密失败（极少数 ROM 的 Keystore 抽风）：宁可存明文也别丢用户填的 key
        sp(c).edit().putString("ai_key", sealed.isEmpty() ? plain : sealed).apply();
    }

    /** 设置页显示用：只说「有没有」，不吐明文、也不吐尾巴。 */
    public static String aiKeyState(Context c) {
        String raw = sp(c).getString("ai_key", "");
        return (raw == null || raw.isEmpty()) ? "内置（混淆）" : "已填（加密存储）";
    }

    /** 模型名。空 = 用 AiClient.DEFAULT_MODEL。 */
    public static String aiModel(Context c) {
        return sp(c).getString("ai_model", "");
    }

    public static void setAiModel(Context c, String v) {
        sp(c).edit().putString("ai_model", v == null ? "" : v.trim()).apply();
    }

    /** 界面上显示的产品名：净化时叫 git.app（只改展示文字，包名 / 仓库 / 自更新地址一律不动）。 */
    public static String brand(Context c) {
        return purify(c) ? "git.app" : "迅流下载";
    }

    public static boolean autoClearDone(Context c) {
        return sp(c).getBoolean("auto_clear_done", false);
    }

    public static void setAutoClearDone(Context c, boolean on) {
        sp(c).edit().putBoolean("auto_clear_done", on).apply();
    }

    /**
     * 界面风格：2.30.71 起只剩「液态玻璃」一档，极光玻璃下线。
     * 老数据里存的 aurora 一次性改写成 liquid，用户升级上来就是新底，不会停在旧风格。
     * 方法留着是因为备份恢复（ConfigIO）还在往里写，写进来也只会落成 liquid。
     */
    public static String style(Context c) {
        if (!sp(c).getBoolean("ui_style_71", false)) {
            sp(c).edit().putString("ui_style", "liquid").putBoolean("ui_style_71", true).apply();
        }
        return "liquid";
    }

    public static void setStyle(Context c, String style) {
        sp(c).edit().putString("ui_style", "liquid").apply();
    }

    /**
     * 首页「发现」的排序方式（Discover.SORT_*）：综合 / 星标最多 / 最近更新 / 新项目。
     * 只在「全部」分类下生效；默认综合（三榜合并）。
     */
    public static String recSort(Context c) {
        return sp(c).getString("rec_sort", "mix");
    }

    public static void setRecSort(Context c, String mode) {
        sp(c).edit().putString("rec_sort", mode == null ? "mix" : mode).apply();
    }

    /**
     * 全局自动翻译（默认开）：卡片描述、更新说明、README 摘要里只要是英文，自动转中文。
     * 关掉就全部显示原文。
     */
    public static boolean autoTr(Context c) {
        return sp(c).getBoolean("auto_tr", true);
    }

    public static void setAutoTr(Context c, boolean on) {
        sp(c).edit().putBoolean("auto_tr", on).apply();
    }

    // ------------------------------------------------------------ 翻译引擎池（2.30.171）
    // 照 GitApps 1.8 的「Translation engine (tap to move up, switch to start and stop)」：
    // 每条引擎可单独开关，关到只剩一条时禁止再关（Keep at least one translation engine open）。

    public static boolean trOn(Context c, String id) {
        // 2.30.172：默认开哪些，按「现在真能用」定，不是全都开。
        //   edge   —— edge.microsoft.com/translate/auth 实测 404，微软把这条免费口关了；
        //   google / gtx5 —— 国内长期不通，开着只是每次白等超时；
        //   simply —— 公共实例上游 upstream connect error。
        // 只留必应、有道、MyMemory 三条默认开，够用且不拖。
        return sp(c).getBoolean("tr_on_" + id, defaultOn(id));
    }

    private static boolean defaultOn(String id) {
        if ("edge".equals(id) || "google".equals(id) || "gtx5".equals(id) || "simply".equals(id)) return false;
        return true;   // ai / bing / youdao / mymemory 默认开
    }

    public static void setTrOn(Context c, String id, boolean on) {
        sp(c).edit().putBoolean("tr_on_" + id, on).apply();
    }

    /** 用户手动置顶过的引擎，逗号分隔，靠前优先。 */
    public static String trTop(Context c) {
        return sp(c).getString("tr_top", "");
    }

    public static void setTrTop(Context c, String v) {
        sp(c).edit().putString("tr_top", v == null ? "" : v).apply();
    }

    /** "成功率(0~100),平均毫秒" 两段；没测过返回 null。 */
    public static String trStat(Context c, String id) {
        return sp(c).getString("tr_stat_" + id, null);
    }

    public static void setTrStat(Context c, String id, String v) {
        sp(c).edit().putString("tr_stat_" + id, v == null ? "" : v).apply();
    }

    /** 下完安装包是否自动弹系统安装器（默认开；后台时不弹，交给完成通知）。 */
    public static boolean autoInstall(Context c) {
        return sp(c).getBoolean("auto_install", true);
    }

    public static void setAutoInstall(Context c, boolean on) {
        sp(c).edit().putBoolean("auto_install", on).apply();
    }

    public static boolean dark(Context c) {
        return sp(c).getBoolean(KEY_DARK, false);
    }

    public static void apply(Context c) {
        try {
            applyInner(c);
        } catch (Throwable ignored) {
        }
    }

    private static void applyInner(Context c) {
        AppCompatDelegate.setDefaultNightMode(dark(c)
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);
    }

    // ------------------------------------------------------------ 搜索历史

    public static java.util.List<String> history(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String raw = sp(c).getString("search_history", "");
        if (raw == null || raw.isEmpty()) return out;
        for (String x : raw.split("\n")) {
            if (!x.trim().isEmpty()) out.add(x.trim());
        }
        return out;
    }

    public static void addHistory(Context c, String q) {
        if (q == null || q.trim().isEmpty()) return;
        String k = q.trim();
        java.util.List<String> list = history(c);
        list.remove(k);
        list.add(0, k);
        while (list.size() > 10) list.remove(list.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String x : list) sb.append(x).append('\n');
        sp(c).edit().putString("search_history", sb.toString()).apply();
    }

    public static void removeHistory(Context c, String q) {
        if (q == null) return;
        java.util.List<String> list = history(c);
        list.remove(q.trim());
        StringBuilder sb = new StringBuilder();
        for (String x : list) sb.append(x).append('\n');
        sp(c).edit().putString("search_history", sb.toString()).apply();
    }

    public static void clearHistory(Context c) {
        sp(c).edit().remove("search_history").apply();
    }


    // ------------------------------------------------------------ 首页时间 / 天气

    /** 天气城市，默认南宁。 */
    public static String city(Context c) {
        String v = sp(c).getString("weather_city", "");
        return v == null || v.trim().isEmpty() ? "南宁" : v.trim();
    }

    public static void setCity(Context c, String city) {
        sp(c).edit().putString("weather_city", city).apply();
    }

    /** 上次成功的天气文案，弱网时先显示旧的，不闪「加载中」。 */
    public static String weatherCache(Context c) {
        String v = sp(c).getString("weather_cache", "");
        return v == null ? "" : v;
    }

    public static void setWeatherCache(Context c, String text) {
        sp(c).edit().putString("weather_cache", text).apply();
    }

    // ------------------------------------------------------------ root 增强检测

    /** 是否用 root 做更全面的已安装应用检查（默认开，授权失败也不会影响普通检查）。 */
    /**
     * 2.19.6 起 root 能力已整体移除，但 key 保留不改（老用户的 SP 里仍有这个字段）。
     * 保留读写方法只为兼容，界面上不再任何地方读取它。
     */
    public static boolean rootEnabled(Context c) {
        return sp(c).getBoolean("root_enabled", true);
    }

    public static void setRootEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean("root_enabled", on).apply();
    }

    // ------------------------------------------------ 运行节奏 / 下载行为（v1.60）

    /** 自动检查更新（关掉后只有手动点「检查」才联网）。 */
    public static boolean autoCheck(Context c) {
        return sp(c).getBoolean("auto_check", true);
    }

    public static void setAutoCheck(Context c, boolean on) {
        sp(c).edit().putBoolean("auto_check", on).apply();
    }

    /** 关注到新版本 / 作者动态时发系统通知。 */
    public static boolean notifyFollow(Context c) {
        return sp(c).getBoolean("notify_follow", true);
    }

    public static void setNotifyFollow(Context c, boolean on) {
        sp(c).edit().putBoolean("notify_follow", on).apply();
    }

    /** 缓存自动治理（2.28.0）：超过 24MB 就按最后使用时间清到 70%，只清能重建的东西。 */
    public static boolean autoCache(Context c) {
        return sp(c).getBoolean("auto_cache", true);
    }

    public static void setAutoCache(Context c, boolean on) {
        sp(c).edit().putBoolean("auto_cache", on).apply();
    }

    /** 只在 Wi-Fi 下开下载（移动网络时任务先挂起）。 */
    public static boolean wifiOnly(Context c) {
        return sp(c).getBoolean("wifi_only", false);
    }

    public static void setWifiOnly(Context c, boolean on) {
        sp(c).edit().putBoolean("wifi_only", on).apply();
    }

    /** 下载完成时短震一下。 */
    public static boolean vibrateDone(Context c) {
        return sp(c).getBoolean("vibrate_done", true);
    }

    public static void setVibrateDone(Context c, boolean on) {
        sp(c).edit().putBoolean("vibrate_done", on).apply();
    }

    /** 关注页把「可更新」的排到最前面。 */
    public static boolean followFirstUpdate(Context c) {
        return sp(c).getBoolean("follow_first_update", true);
    }

    public static void setFollowFirstUpdate(Context c, boolean on) {
        sp(c).edit().putBoolean("follow_first_update", on).apply();
    }

    /** 关注页隐藏本机已经装着的资源。 */
    public static boolean followHideInstalled(Context c) {
        return sp(c).getBoolean("follow_hide_installed", false);
    }

    public static void setFollowHideInstalled(Context c, boolean on) {
        sp(c).edit().putBoolean("follow_hide_installed", on).apply();
    }

    /** 界面动效（关掉后进场、按压、骨架这些都直接跳过，低端机和 120Hz 更稳）。 */
    public static boolean animOn(Context c) {
        return sp(c).getBoolean("anim_on", true);
    }

    public static void setAnimOn(Context c, boolean on) {
        sp(c).edit().putBoolean("anim_on", on).apply();
    }

    /** 下载线程数：1~32，默认 8。大文件分段并发，代理站不稳时也更容易跑满。 */
    public static int threads(Context c) {
        // 2.30.16：默认对齐参考实现的 defaultConnections = 16
        // （downloader.dart:687）。上限放到 32（它 128，手机没必要且必被反代限流），
        // 设置里 1~32 手调，蜂窝网络由引擎封到 16。
        // 2.30.150：默认值从 16 降到 8。16 路在 4G / 弱 Wi-Fi 上跑大文件实测反而更慢
        // （分片互相挤，握手/重试开销翻倍，日志里单分片速度忽高忽低到 63B/s~7MB/s）。
        // 8 路是「带宽能吃满、请求开销不炸」的折中；引擎还会按文件大小再动态封顶，
        // 用户手动设的值一律尊重（老装机用户存的 16 不会被改）。
        return Math.max(1, Math.min(32, sp(c).getInt("dl_threads", 8)));
    }

    public static void setThreads(Context c, int n) {
        sp(c).edit().putInt("dl_threads", Math.max(1, Math.min(32, n))).apply();
    }

    /** 最多同时下载的任务数：1~3，默认 1（串行最稳）。key 新增，老字段一律不动。 */
    public static int dlMax(Context c) {
        return Math.max(1, Math.min(3, sp(c).getInt("dl_max", 1)));
    }

    public static void setDlMax(Context c, int n) {
        sp(c).edit().putInt("dl_max", Math.max(1, Math.min(3, n))).apply();
    }

    /** 内置 GitHub 加速器：走代理站拉 github 文件，失败自动切下一条 / 直连。 */
    /**
     * 2.30.419：安全模式。连续两次崩溃后自动打开 —— 启动时省掉花哨的东西（动效、宠物、
     * 公告自动弹），先把界面救起来让用户能进设置。用户可以在设置里一键关掉。
     */
    public static boolean safeMode(Context c) {
        return sp(c).getBoolean("safe_mode", false);
    }

    public static void setSafeMode(Context c, boolean on) {
        sp(c).edit().putBoolean("safe_mode", on).apply();
    }

    public static boolean accel(Context c) {
        return sp(c).getBoolean("gh_accel", true);
    }

    public static void setAccel(Context c, boolean on) {
        sp(c).edit().putBoolean("gh_accel", on).apply();
    }

    /**
     * 2.30.418：国内自建镜像前缀（OSS / 七牛 / 腾讯 COS / 自建反代）。
     * 一行一个，也吃逗号、分号、空格分隔；支持「前缀 + 原始地址」和「{url} 占位」两种写法。
     * 填了就排到公共中转前面，下载时优先从它拉。
     */
    public static String dlMirror(Context c) {
        return sp(c).getString("dl_mirror", "");
    }

    public static void setDlMirror(Context c, String v) {
        sp(c).edit().putString("dl_mirror", v == null ? "" : v.trim()).apply();
    }

    /** 诊断日志：详细记录（把操作步骤也落盘）。生产默认关闭，只留 WARN/ERROR。 */
    public static boolean logDetail(Context c) {
        return sp(c).getBoolean("log_detail", false);
    }

    public static void setLogDetail(Context c, boolean on) {
        sp(c).edit().putBoolean("log_detail", on).apply();
    }

    /** 卡顿监测（帧耗时 / 疑似 ANR），默认开，开销很小。 */
    public static boolean jankWatch(Context c) {
        return sp(c).getBoolean("jank_watch", true);
    }

    public static void setJankWatch(Context c, boolean on) {
        sp(c).edit().putBoolean("jank_watch", on).apply();
    }

    /**
     * 单线程降级开关（排障用）：强制单连接、不带 Range 的普通 GET。
     * 用来区分「403 是并发分片特有」还是「链接/网络本身就不让下」。
     */
    public static boolean dlSingle(Context c) {
        // 2.30.53：一次性迁移 —— 以前开过排障单线程的，统一还回关，别让用户背着一个「下载慢」的旧设置
        if (!sp(c).getBoolean("dl_single_migrated", false)) {
            sp(c).edit().putBoolean("dl_single", false)
                    .putBoolean("dl_single_migrated", true).apply();
        }
        return sp(c).getBoolean("dl_single", false);
    }

    public static void setDlSingle(Context c, boolean on) {
        sp(c).edit().putBoolean("dl_single", on).apply();
    }

    /** 日志总开关：关掉后一条都不写（排查完想彻底静默时用）。 */
    public static boolean logsOn(Context c) {
        return sp(c).getBoolean("logs_on", true);
    }

    public static void setLogsOn(Context c, boolean on) {
        sp(c).edit().putBoolean("logs_on", on).apply();
    }

    public static boolean followDark(Context c) {
        return sp(c).getBoolean(KEY_DARK_FOLLOW, false);
    }

    public static void setFollowDark(Context c, boolean follow) {
        sp(c).edit().putBoolean(KEY_DARK_FOLLOW, follow).apply();
    }

    public static void setDark(Context c, boolean dark) {
        sp(c).edit().putBoolean(KEY_DARK, dark).apply();
        apply(c);
    }

    /** 当前登录账号（拿到 /user 后缓存，用于判断「自己发的」）。 */
    public static String loginOf(Context c) {
        return sp(c).getString("my_login", "");
    }

    public static void setLoginOf(Context c, String login) {
        sp(c).edit().putString("my_login", login == null ? "" : login).apply();
    }

    /** 内置主题编号（见 Theme.NAMES）。 */
    public static int theme(Context c) {
        // 2.30.212：整套改成樱雾粉，首次安装默认 4；原来停在霓虹紫(1)的老用户跟一次。
        // 只跟一次（themePink 标记），以后他自己切回去就不再动。
        android.content.SharedPreferences p = sp(c);
        int t = p.getInt("theme", -1);
        if (t < 0) return 4;
        if (t == 1 && !p.getBoolean("themePink", false)) {
            p.edit().putInt("theme", 4).putBoolean("themePink", true).apply();
            return 4;
        }
        return t;
    }

    public static void setTheme(Context c, int id) {
        sp(c).edit().putInt("theme", id).apply();
    }

    /** 2.30.472：底栏外观编号（见 DockView.STYLE_NAMES）。 */
    public static int navStyle(Context c) {
        try {
            return Math.max(0, Math.min(DockView.STYLE_NAMES.length - 1,
                    sp(c).getInt("nav_style", 0)));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setNavStyle(Context c, int id) {
        sp(c).edit().putInt("nav_style",
                Math.max(0, Math.min(DockView.STYLE_NAMES.length - 1, id))).apply();
    }

    /**
     * 首页列表容器：true = 新版（整页唯一 RecyclerView），false = 旧版（ScrollView + 手写行）。
     *
     * <p>2.30.5 起默认 false：2.30.0～2.30.4 的整页 RecyclerView 在部分机型启动即崩
     * （`View.getVisibility() on null`，绑行阶段），旧版一路上没问题，先回退保证能开。
     * 升级时强制重置一次，避免沿用旧版本写进去的 true。
     */
    public static boolean homeRv(Context c) {
        android.content.SharedPreferences p = sp(c);
        if (p.getInt("home_rv_v", 0) < 2) {
            p.edit().putBoolean("home_rv", false).putInt("home_rv_v", 2).apply();
            return false;
        }
        return p.getBoolean("home_rv", false);
    }

    public static void setHomeRv(Context c, boolean v) {
        // 手动切过的写 v=2，免得下次启动又被上面的迁移重置回 false
        sp(c).edit().putBoolean("home_rv", v).putInt("home_rv_v", 2).apply();
    }

    // ---------------------------------------------------------------- 公告栏宠物（2.30.122）
    /** 公告栏上挂哪只：cat / dog / bunny / fox / panda（旧值 pink / blue / purple 仍兼容）/ none。 */
    public static String petStyle(Context c) {
        String v = sp(c).getString("pet_style", "cat");
        return v == null ? "cat" : v;
    }

    public static void setPetStyle(Context c, String v) {
        sp(c).edit().putString("pet_style", v == null ? "none" : v).apply();
    }

    /** 宠物高度（dp）：46 小 / 60 标准 / 78 大。 */
    public static int petSizeDp(Context c) {
        return sp(c).getInt("pet_size", 60);
    }

    public static void setPetSizeDp(Context c, int v) {
        sp(c).edit().putInt("pet_size", v < 16 ? 16 : (v > 64 ? 64 : v)).apply();
    }

    /** 安静模式：只做动作，不冒气泡。 */
    public static boolean petQuiet(Context c) {
        return sp(c).getBoolean("pet_quiet", false);
    }

    public static void setPetQuiet(Context c, boolean on) {
        sp(c).edit().putBoolean("pet_quiet", on).apply();
    }

    /** 2.30.408：上一次成功播过的直链。开机先试它，秒出声。 */
    public static String lastMusicUrl(Context c) {
        return sp(c).getString("last_music_url", "");
    }

    public static void setLastMusicUrl(Context c, String u) {
        sp(c).edit().putString("last_music_url", u == null ? "" : u).apply();
    }

    public static String lastMusicTitle(Context c) {
        return sp(c).getString("last_music_title", "");
    }

    public static void setLastMusicTitle(Context c, String t) {
        sp(c).edit().putString("last_music_title", t == null ? "" : t).apply();
    }

    /** 宠物半透明：true 时整体透出卡底，false 完全不透明。 */
    public static boolean petAlpha(Context c) {
        return sp(c).getBoolean("pet_alpha", false);
    }

    public static void setPetAlpha(Context c, boolean on) {
        sp(c).edit().putBoolean("pet_alpha", on).apply();
    }

    /**
     * 2.30.134：尺寸从「小/标准/大 = 46/60/78」换成真正的角色高度 dp
     * （极小 26 / 小 34 / 标准 44 / 大 56）。老数据搬一次，避免升级后忽然变大变小。
     */
    public static void migratePetSize(Context c) {
        android.content.SharedPreferences p = sp(c);
        if (p.getBoolean("pet_size_v2", false)) return;
        int v = p.getInt("pet_size", 60);
        int nv;
        if (v >= 70) nv = 56;
        else if (v >= 52) nv = 44;
        else if (v >= 40) nv = 34;
        else nv = 44;
        p.edit().putInt("pet_size", nv).putBoolean("pet_size_v2", true).apply();
    }

    /**
     * 2.30.163 预加载档位（照 GitApps 1.8 的六档压成四档 —— 他那六档里 Turbo/Ultra/Max
     * 的区别只是页数和头像数，手机上拉到 12 页纯烧流量，压缩成 3 档有意义的分水岭）：
     * 0 = 关（什么都不预热，打开才拉）· 1 = 省流（只预取下一页 JSON）
     * 2 = 均衡（默认：下一页 + 首屏 12 头像 + 20 条描述预翻译）
     * 3 = 极速（再两页 + 24 头像 + 48 条预翻译）
     *
     * <p>计费网络/弱网自动降一档，有下载在跑就直接不做 —— 这两条都是他明文写的
     * `Metered/weak networks drop one tier automatically, downloads and sign-in pause prefetching`。
     */
    public static int preloadTier(Context c) {
        // 2.30.173：默认从「均衡」提到「极速」。入口已撤，这条默认值就是唯一入口。
        return sp(c).getInt("preload_tier", 3);
    }

    public static void setPreloadTier(Context c, int v) {
        sp(c).edit().putInt("preload_tier", Math.max(0, Math.min(3, v))).apply();
    }

    /** 情侣模式：开着一只是两只（一公一母），会牵手、抱一下、你追我赶。 */
    public static boolean petCouple(Context c) {
        return sp(c).getBoolean("pet_couple", false);
    }

    public static void setPetCouple(Context c, boolean on) {
        sp(c).edit().putBoolean("pet_couple", on).apply();
    }
}
