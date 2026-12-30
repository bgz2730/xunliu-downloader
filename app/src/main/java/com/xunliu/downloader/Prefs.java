package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/** 全局偏好：目前只有「白色 / 深色」主题。 */
public final class Prefs {

    private static final String FILE = "xunliu_prefs";
    private static final String KEY_DARK = "dark";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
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
     * 界面风格：aurora = 极光玻璃（默认，蓝绿流动底 + 玻璃卡）；
     * liquid = 液态玻璃（浅灰底 + 纯白大圆角卡 + 蓝胶囊）。
     * 只影响绘制层（背景 / 卡片 / 弹层），不动任何业务逻辑与布局层级。
     */
    public static String style(Context c) {
        // 2.30.53：默认就是液态玻璃。老数据一次性迁过来，保证装完就是这个风格，
        // 之后用户在设置里手选哪个就记哪个，不再强制。
        if (!sp(c).getBoolean("ui_style_53", false)) {
            sp(c).edit().putString("ui_style", "liquid").putBoolean("ui_style_53", true).apply();
        }
        String s = sp(c).getString("ui_style", "liquid");
        return "aurora".equals(s) ? "aurora" : "liquid";
    }

    public static void setStyle(Context c, String style) {
        sp(c).edit().putString("ui_style", "liquid".equals(style) ? "liquid" : "aurora").apply();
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

    /** 下载线程数：1~16，默认 4。大文件分段并发，代理站不稳时也更容易跑满。 */
    public static int threads(Context c) {
        // 2.30.16：默认对齐参考实现的 defaultConnections = 16
        // （downloader.dart:687）。上限放到 32（它 128，手机没必要且必被反代限流），
        // 设置里 1~32 手调，蜂窝网络由引擎封到 16。
        return Math.max(1, Math.min(32, sp(c).getInt("dl_threads", 16)));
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
    public static boolean accel(Context c) {
        return sp(c).getBoolean("gh_accel", true);
    }

    public static void setAccel(Context c, boolean on) {
        sp(c).edit().putBoolean("gh_accel", on).apply();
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
        return sp(c).getInt("theme", 0);
    }

    public static void setTheme(Context c, int id) {
        sp(c).edit().putInt("theme", id).apply();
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
}
