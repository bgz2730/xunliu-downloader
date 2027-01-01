package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import com.xunliu.downloader.log.LogEvents;
import com.xunliu.downloader.log.Logx;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本软件自身的「系统更新」：仓库写死在 {@link AppConfig#SELF_REPO}，
 * 只认 GitHub Releases，不需要任何自建服务器。
 *
 * <p><b>链路</b>：{@link UpdateChecker} 查（走 {@link GithubClient}，带缓存/限流/镜像竞速）
 * → 本类管节流、弹窗、跳过版本 → {@link DownloadEngine} 下（镜像测速/断点/换线/通知）
 * → 本类校验（大小/sha256/包名/versionCode/签名）→ {@link Installer} 拉安装。
 *
 * <p><b>节流</b>：自动检查 12 小时一次（失败 30 分钟后再试）；「跳过此版本」只压自动弹窗，
 * 手动点「检查更新」仍然会弹。
 */
public final class SelfUpdate {

    public interface Done {
        /** info 非空且 isNewer 才有意义；error 非空表示这次没查成。 */
        void onDone(UpdateChecker.Info info, String error);
    }

    private static final String PREF = "xunliu_self_update";
    /**
     * 后台静默检查的最小间隔：12 小时。**只用于「不想打扰」的场景**（due()），
     * 前台自动弹窗不再受它限制 —— 见 {@link #QUICK_GAP_MS}。
     */
    private static final long AUTO_GAP_MS = 12 * 3600_000L;
    /**
     * 前台自动检查的短冷却：60 秒（2.16.11）。
     * 启动 / 切回前台都会真查一次；查到新版就弹。用户没勾「忽略」就关掉时，
     * 60 秒后再进前台还会继续弹，直到他勾了忽略或装了新版。
     */
    private static final long QUICK_GAP_MS = 60_000L;
    /** 查失败后多久再试：30 分钟（避免每 12 小时一次全砸在断网点上）。 */
    private static final long FAIL_GAP_MS = 30 * 60_000L;
    /** 手动检查的最短间隔：800ms（连点合并，不弹一串 toast）。 */
    private static final long MANUAL_GAP_MS = 800;
    /** 下载进度日志的步长：每 10% 一条，5MB 的包也就 10 来条。 */
    private static final int PROGRESS_STEP = 10;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 正在查 / 正在弹窗，防重入（连点设置项不会弹两个窗）。 */
    private static boolean checking = false;
    private static boolean showing = false;
    private static long manualAt = 0;
    /** 上一次前台自动检查的时间（只用内存，杀进程后重新开始，正好符合「重进必弹」）。 */
    private static long autoAt = 0;

    /**
     * 查到的「有新版」结果缓存。作用只有一个：**未勾忽略时，切回前台立刻重弹，不再等网络**。
     * 网络冷却（QUICK_GAP_MS）只限制「再发一次请求」，不参与「要不要弹窗」的判断 ——
     * 以前这两件事共用 autoAt，导致关掉弹窗后 60 秒内回前台什么都不发生。
     * 装了新版 / 查到不是新版 / 勾了忽略都会把它清掉或让它失效。
     */
    private static UpdateChecker.Info pending = null;
    private static long pendingAt = 0;

    /** 正在盯的那条更新下载任务（同一个包不会盯两条）。 */
    private static String watchTaskId = "";
    private static Runnable watchRun = null;

    /**
     * 2.30.367：强制更新卡上的状态控件。下载跑到哪儿由 {@link #watch} 往这里回写（它跑在主线程）。
     * 弹窗销毁时清空，不留旧 Activity 的控件引用。
     */
    private static TextView liveBtn = null;
    private static android.widget.ProgressBar liveBar = null;
    /** 0 = 空闲 / 下载中，1 = 已锁按钮（校验中、拉起安装中），2 = 安装包已就绪可重试安装，-1 = 失败可重下。 */
    private static int liveState = 0;
    private static File liveApk = null;

    private SelfUpdate() {
    }

    // ------------------------------------------------------------ 偏好

    private static android.content.SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 自动检查开关（默认开）。关掉只在用户点「检查更新」时联网。 */
    public static boolean autoOn(Context c) {
        // 2.30.53：设置里不再有这个开关，自动检查恒开。老版本关过的一次性迁回来，
        // 否则删了开关用户就永远等不到自动提醒。
        if (!sp(c).getBoolean("auto_forced", false)) {
            sp(c).edit().putBoolean("auto", true).putBoolean("auto_forced", true).apply();
        }
        return sp(c).getBoolean("auto", true);
    }

    public static void setAutoOn(Context c, boolean on) {
        sp(c).edit().putBoolean("auto", on).apply();
    }

    /** 用户「跳过此版本」记住的版本名（旧字段，保留兼容；新逻辑只看 skip_vc）。 */
    public static String skipped(Context c) {
        return sp(c).getString("skip", "");
    }

    public static void setSkipped(Context c, String versionName) {
        sp(c).edit().putString("skip", versionName == null ? "" : versionName.trim()).apply();
    }

    /** 被忽略的 versionCode（0 = 没忽略任何版本）。 */
    public static int ignoredVersionCode(Context c) {
        return sp(c).getInt("skip_vc", 0);
    }

    /** 勾了「忽略本次更新」：同时记 versionCode 与版本名，旧字段也写，兼容上一版数据。 */
    public static void setIgnored(Context c, int versionCode, String versionName) {
        sp(c).edit()
                .putInt("skip_vc", Math.max(0, versionCode))
                .putString("skip", versionName == null ? "" : versionName.trim())
                .apply();
    }

    public static void clearIgnored(Context c) {
        sp(c).edit().remove("skip_vc").putString("skip", "").apply();
    }

    /** 这个版本是不是已经被「忽略本次更新」挡掉了（远端 ≤ 被忽略的 versionCode 就算同版本或更旧）。 */
    private static boolean ignored(Context c, UpdateChecker.Info info) {
        if (info == null) return false;
        int vc = ignoredVersionCode(c);
        if (vc > 0 && info.versionCode > 0) return info.versionCode <= vc;
        String name = sp(c).getString("skip", "");
        return info.versionName != null && !name.isEmpty()
                && info.versionName.equalsIgnoreCase(name);
    }

    /** 上次检查的时间戳（成功/失败都记，给 due() 判节流）。 */
    public static long lastCheckMs(Context c) {
        return sp(c).getLong("last", 0);
    }

    /** 上次自动弹过窗的版本；同一版本不重复弹（跳过版本另有 skip）。 */
    public static String lastPromptedVersion(Context c) {
        return sp(c).getString("prompted", "");
    }

    private static long retryAt(Context c) {
        return sp(c).getLong("retry", 0);
    }

    private static void stamp(Context c, boolean ok) {
        long now = System.currentTimeMillis();
        sp(c).edit()
                .putLong("last", now)
                .putLong("retry", ok ? 0 : now + FAIL_GAP_MS)
                .apply();
    }

    /** 到点没有？只看本地状态，不联网。 */
    public static boolean due(Context c) {
        if (!autoOn(c)) return false;
        long now = System.currentTimeMillis();
        if (now < retryAt(c)) return false;
        return now - lastCheckMs(c) >= AUTO_GAP_MS;
    }

    // ------------------------------------------------------------ 两个入口

    /**
     * 前台自动检查（启动 / 切回前台）：**不受 12 小时节流限制**，只受 60 秒短冷却。
     * 查到新版就弹窗 —— 这正是「发布新版后旧版本一进前台就提醒」的那条路。
     * 开关关掉（autoOn=false）时整条静默，手动「检查更新」仍可用。
     */
    public static void auto(final Activity act) {
        if (!resumed(act)) return;
        if (!autoOn(act)) return;
        if (checking || showing) return;            // 正在查 / 正在弹：不叠窗
        // ① 手里已经有「有新版本」的结论：直接重弹，不受网络冷却限制。
        //    这就是「关掉弹窗 → 切后台 → 再回来仍然弹」的那条路（只要用户没勾忽略）。
        // 2.30.53：强制更新口径 —— 只要有更新就弹，用户以前勾过的「忽略本次更新」不再有效
        if (pending != null && UpdateChecker.isNewer(pending)) {
            show(act, pending);
            return;
        }
        // ② 没有缓存才联网，且受 60 秒短冷却约束（只防重复请求）
        long now = System.currentTimeMillis();
        if (now - autoAt < QUICK_GAP_MS) return;
        autoAt = now;
        run(act, false, null);
    }

    /** 弹窗/重弹前的硬条件：Activity 还在、没销毁、已经 resumed（不在动画/销毁中途弹）。 */
    private static boolean resumed(Activity a) {
        if (a == null) return false;
        try {
            if (a.isFinishing()) return false;
            if (Build.VERSION.SDK_INT >= 17 && a.isDestroyed()) return false;
            if (a instanceof androidx.lifecycle.LifecycleOwner) {
                return ((androidx.lifecycle.LifecycleOwner) a).getLifecycle()
                        .getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED);
            }
        } catch (Throwable ignored) {
            return true;   // 生命周期查不到时退回「只要没 finishing 就弹」
        }
        return true;
    }

    /** 手动检查：无视节流和跳过，一定联网；连点按 800ms 合并，不会弹一串 toast。 */
    public static void manual(final Activity act, final Done done) {
        if (act == null || act.isFinishing()) return;
        if (checking) {
            if (done != null) done.onDone(null, "正在检查，稍等");
            return;
        }
        long now = System.currentTimeMillis();
        if (now - manualAt < MANUAL_GAP_MS) {
            if (done != null) done.onDone(null, "刚查过，稍等一秒");
            return;
        }
        manualAt = now;
        run(act, true, done);
    }

    private static void run(final Activity act, final boolean manual, final Done done) {
        checking = true;
        final Context app = act.getApplicationContext();
        final String repo = UpdateChecker.repo(app);
        final long t0 = System.currentTimeMillis();
        logCheckStart(app, repo, manual);
        if (!manual) logAutoCheck(app, repo);
        UpdateChecker.check(app, new UpdateChecker.Callback() {
            @Override
            public void onResult(final UpdateChecker.Info info, final String error) {
                checking = false;
                boolean newer = UpdateChecker.isNewer(info);
                stamp(app, error == null && info != null);
                long ms = System.currentTimeMillis() - t0;
                logCheckEnd(app, repo, ms, info, error, newer, manual);
                if (error != null) {
                    logFail(app, repo, ms, error, manual);
                } else if (newer) {
                    logFound(app, repo, info, ms);
                } else {
                    logNone(app, repo, info, ms, manual);
                }
                if (act.isFinishing()) return;
                if (error != null) {
                    // 失败静默：不动 pending（上一轮查到的新版仍然可以重弹）
                    if (manual) {
                        Tip.show(act, "检查失败：" + shortMsg(error));
                        if (done != null) done.onDone(info, error);
                    }
                    return;
                }
                if (done != null) done.onDone(info, null);
                if (!newer) {
                    if (!manual) pending = null;      // 远端已经不新了：缓存的结论作废
                    if (manual) Tip.show(act, "已是最新版本 v" + AppConfig.VERSION_NAME);
                    return;
                }
                if (!manual) {
                    // 更高的版本出现 → 自动解禁（忽略只针对那一个版本）
                    int vc = ignoredVersionCode(app);
                    if (vc > 0 && info.versionCode > vc) clearIgnored(app);
                    // 缓存结论：即使这次被忽略/没弹，也留着，下次回前台按最新策略再判
                    pending = info;
                    pendingAt = System.currentTimeMillis();
                    // 强制更新不看「忽略本次更新」：跳过的那张票对强制版无效
                    if (!info.force && ignored(app, info)) return;
                }
                // 手动检查不受忽略/冷却限制：一定弹
                if (resumed(act)) show(act, info);
            }
        });
    }

    // ------------------------------------------------------------ 弹窗

    /**
     * 发现新版本。强制更新卡：屏幕居中、不可关、无「稍后」、无「忽略本次更新」，只有「立即更新」一条路。
     *
     * <p>2.30.367：重做整张卡 —— 顶部主题色渐变头图（版本号 + ↑ 圆标）、胶囊标签行、更新说明块、
     * 下载进度条、渐变胶囊主钮、底部小字提示。
     *
     * <p>2.30.367 修「点旁边就没了」：以前 new SheetDialog() 的 onStart 会走 {@link Sheet#shell}，
     * 那里一句 {@code d.setCanceledOnTouchOutside(true)} 把这里设的 false 盖回去了，
     * 于是点卡片外任意位置/返回键都能把强制更新弹窗点掉。现在 {@code d.locked = true}，
     * 壳一步都不碰这张卡。
     */
    public static void show(final Activity act, final UpdateChecker.Info info) {
        if (info == null) return;
        // 一律回主线程再弹：调用点可能是网络回调线程，也可能是 onResume
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final Activity a = act;
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    show(a, info);
                }
            });
            return;
        }
        if (!resumed(act) || showing) return;
        showing = true;
        // 一律强制：不看 Release 里有没有 force 标记，也不给任何取消/忽略出口
        final boolean force = true;
        final boolean dark = Ui.isDark(act);
        final int accent = Ui.col(act, R.color.accent);
        final int aFrom = Theme.accentFrom(act);
        final int aTo = Theme.accentTo(act);

        final SheetDialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.locked = force;                 // 壳不接管：不改卡面、不装下滑关、不打开「点外关闭」
        d.setCancelable(!force);
        d.setCanceledOnTouchOutside(false);
        if (force) {
            // 双保险：少数 ROM（含 MIUI 手势返回）对 setCancelable(false) 的 Dialog 仍会透传 BACK，
            // 这里显式吞掉返回键 / ESC。
            d.setOnKeyListener(new DialogInterface.OnKeyListener() {
                @Override
                public boolean onKey(DialogInterface dialog, int keyCode, android.view.KeyEvent event) {
                    return keyCode == android.view.KeyEvent.KEYCODE_BACK
                            || keyCode == android.view.KeyEvent.KEYCODE_ESCAPE;
                }
            });
        }

        final LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipToOutline(true);
        android.graphics.drawable.GradientDrawable cardBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{0xFF1A2130, 0xFF11141B} : new int[]{0xFFFFFFFF, 0xFFF6F7FE});
        cardBg.setCornerRadius(Ui.dp(act, 24));
        cardBg.setStroke(Math.max(1, Ui.dp(act, 1)),
                dark ? Ui.withAlpha(accent, 0x40) : 0x14000000);
        card.setBackground(cardBg);
        Ui.elev(card, 8);

        // ---- 顶部渐变头图：左「发现新版本 / 版本号」，右「↑」圆标 ----
        LinearLayout hero = new LinearLayout(act);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        int hp = Ui.dp(act, 18);
        hero.setPadding(hp, Ui.dp(act, 18), hp, Ui.dp(act, 16));
        android.graphics.drawable.GradientDrawable hbg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{aFrom, aTo});
        float hr = Ui.dp(act, 24);
        hbg.setCornerRadii(new float[]{hr, hr, hr, hr, 0, 0, 0, 0});
        hero.setBackground(hbg);
        card.addView(hero, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout hl = new LinearLayout(act);
        hl.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(act);
        kicker.setText("发现新版本");
        kicker.setTextSize(11.5f);
        kicker.setTextColor(0xD9FFFFFF);
        kicker.setLetterSpacing(0.08f);
        hl.addView(kicker);

        TextView ver = new TextView(act);
        ver.setText(Ver.pretty(info.versionName));
        ver.setTextSize(25f);
        ver.setTextColor(0xFFFFFFFF);
        ver.getPaint().setFakeBoldText(true);
        ver.setPadding(0, Ui.dp(act, 2), 0, 0);
        hl.addView(ver);
        hero.addView(hl, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView arrow = new TextView(act);
        arrow.setText("↑");
        arrow.setTextSize(22f);
        arrow.setGravity(Gravity.CENTER);
        arrow.setTextColor(0xFFFFFFFF);
        arrow.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable abg = new android.graphics.drawable.GradientDrawable();
        abg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        abg.setColor(0x33FFFFFF);
        abg.setStroke(Math.max(1, Ui.dp(act, 1)), 0x4DFFFFFF);
        arrow.setBackground(abg);
        hero.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(act, 46), Ui.dp(act, 46)));

        // ---- 内容区 ----
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        int bp = Ui.dp(act, 18);
        body.setPadding(bp, Ui.dp(act, 14), bp, Ui.dp(act, 16));
        card.addView(body, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout chips = new LinearLayout(act);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.addView(chip(act, "强制更新", Ui.withAlpha(accent, dark ? 0x33 : 0x1F), accent));
        if (info.size > 0) {
            chips.addView(chip(act, sizeStr(info.size),
                    dark ? 0x1AFFFFFF : 0xFFEDF0F8, Ui.textSecondary(act)));
        }
        body.addView(chips);

        TextView sub = new TextView(act);
        sub.setTextSize(11.5f);
        sub.setTextColor(Ui.textTertiary(act));
        sub.setPadding(0, Ui.dp(act, 10), 0, 0);
        StringBuilder sb = new StringBuilder();
        sb.append("当前 ").append(Ver.show(AppConfig.VERSION_NAME, "?"));
        sb.append("（vc").append(AppConfig.VERSION_CODE).append("）");
        sb.append("  →  最新 ").append(Ver.pretty(info.versionName));
        if (info.codeFromBody && info.versionCode > 0) {
            sb.append("（vc").append(info.versionCode).append("）");
        }
        sub.setText(sb.toString());
        body.addView(sub);

        String note = info.note == null ? "" : info.note.trim();
        if (!note.isEmpty()) {
            LinearLayout quote = new LinearLayout(act);
            quote.setOrientation(LinearLayout.HORIZONTAL);
            android.graphics.drawable.GradientDrawable qbg = new android.graphics.drawable.GradientDrawable();
            qbg.setCornerRadius(Ui.dp(act, 14));
            qbg.setColor(dark ? 0xFF1F2534 : 0xFFF3F5FC);
            quote.setBackground(qbg);
            quote.setClipToOutline(true);

            View bar = new View(act);
            android.graphics.drawable.GradientDrawable bbg = new android.graphics.drawable.GradientDrawable();
            bbg.setColor(accent);
            bar.setBackground(bbg);
            quote.addView(bar, new LinearLayout.LayoutParams(Math.max(2, Ui.dp(act, 3)),
                    ViewGroup.LayoutParams.MATCH_PARENT));

            TextView bodyText = new TextView(act);
            bodyText.setText(note);
            bodyText.setTextSize(12.5f);
            bodyText.setTextColor(Ui.textSecondary(act));
            bodyText.setLineSpacing(Ui.dp(act, 4), 1.08f);
            bodyText.setMaxLines(9);
            bodyText.setEllipsize(TextUtils.TruncateAt.END);
            bodyText.setPadding(Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12));
            quote.addView(bodyText, new LinearLayout.LayoutParams(0, -2, 1f));

            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
            qlp.topMargin = Ui.dp(act, 12);
            body.addView(quote, qlp);
        }

        // 下载进度条：点「立即更新」之后才露出来，进度由 watch() 回写
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(
                act, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                dark ? 0x24FFFFFF : 0xFFE3E7F2));
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 6));
        plp.topMargin = Ui.dp(act, 14);
        body.addView(bar, plp);

        final TextView go = new TextView(act);
        go.setText("立即更新");
        go.setTextSize(14.5f);
        go.setGravity(Gravity.CENTER);
        go.setTextColor(0xFFFFFFFF);
        go.getPaint().setFakeBoldText(true);
        go.setBackground(Ui.gradient(act, 16f, aFrom, aTo));
        Ui.elev(go, 4);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 48));
        glp.topMargin = Ui.dp(act, 16);
        body.addView(go, glp);

        TextView foot = new TextView(act);
        foot.setText("更新包会自动校验，装好即可使用");
        foot.setTextSize(10.5f);
        foot.setTextColor(Ui.textHint(act));
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, Ui.dp(act, 10), 0, 0);
        body.addView(foot);

        // 进度回写入口：watch() 每 500ms 看一次下载任务，直接改这两个控件
        liveBtn = go;
        liveBar = bar;
        liveState = 0;
        liveApk = null;

        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (liveState == 1) return;                        // 正在校验 / 正在拉起安装：点不动
                if (liveState == 2 && liveApk != null && liveApk.exists()) {
                    install(act, info, liveApk);                   // 安装包已就绪：直接再拉一次安装
                    return;
                }
                liveState = 0;
                go.setText("准备下载更新包…");
                go.setEnabled(false);
                go.setAlpha(0.75f);
                try {
                    bar.setVisibility(View.VISIBLE);
                    bar.setProgress(0);
                } catch (Throwable ignored) {
                }
                if (info.url == null || info.url.isEmpty()) {
                    // 没有 APK 资产只能去 Release 页：按钮改成去 Release 页，弹窗留着
                    logDownloadFail(act, info, "", "no_asset", 0);
                    openRelease(act, info);
                    liveReset("去 Release 页下载更新包");
                } else {
                    startDownload(act, info);
                }
            }
        });

        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                showing = false;
                if (liveBtn == go) {        // 不让静态引用拽着旧 Activity 的控件
                    liveBtn = null;
                    liveBar = null;
                    liveState = 0;
                    liveApk = null;
                }
            }
        });
        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(R.style.DialogAnim);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = dark ? 0.62f : 0.46f;
            lp.gravity = Gravity.CENTER;
            int screen = act.getResources().getDisplayMetrics().widthPixels;
            int want = Math.min(Ui.dp(act, 348), screen - Ui.dp(act, 56));
            lp.width = Math.max(Ui.dp(act, 260), Math.min(screen - Ui.dp(act, 24), want));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
            // 窗口参数落定后再钉一次关闭规则
            d.setCancelable(!force);
            d.setCanceledOnTouchOutside(false);
        }
        try {
            Ui.showSafe(d);
            sp(act).edit().putString("prompted",
                    info.versionName == null ? "" : info.versionName).apply();
            logPopupShow(act, info);
        } catch (Throwable e) {
            showing = false;
            if (liveBtn == go) {
                liveBtn = null;
                liveBar = null;
                liveState = 0;
                liveApk = null;
            }
        }
    }

    /** 小胶囊标签（强制更新 / 包大小）。 */
    private static TextView chip(Activity act, String text, int bg, int fg) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(11f);
        t.setTextColor(fg);
        t.getPaint().setFakeBoldText(true);
        t.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 999));
        g.setColor(bg);
        t.setBackground(g);
        int px = Ui.dp(act, 10), py = Ui.dp(act, 5);
        t.setPadding(px, py, px, py);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.dp(act, 8);
        t.setLayoutParams(lp);
        return t;
    }

    // ---- 强制更新卡上的状态回写（全部在主线程调） ----

    /** 下载中：进度条露出并按百分比走，按钮写「正在下载更新包 NN%」。 */
    private static void liveProgress(int pct) {
        if (liveBtn == null || liveState != 0) return;
        try {
            int p = Math.max(0, Math.min(100, pct));
            if (liveBar != null) {
                liveBar.setVisibility(View.VISIBLE);
                liveBar.setProgress(p);
            }
            liveBtn.setText(p > 0 ? "正在下载更新包 " + p + "%" : "正在下载更新包…");
        } catch (Throwable ignored) {
        }
    }

    /** 下载完了在忙（校验 / 拉起安装）：按钮锁住，不给连点。 */
    private static void liveLock(String text) {
        liveState = 1;
        if (liveBtn == null) return;
        try {
            if (liveBar != null) {
                liveBar.setVisibility(View.VISIBLE);
                liveBar.setProgress(100);
            }
            liveBtn.setText(text);
            liveBtn.setEnabled(false);
            liveBtn.setAlpha(0.75f);
        } catch (Throwable ignored) {
        }
    }

    /** 安装包已就绪：按钮恢复可点，点了直接再拉一次安装（不重新下）。 */
    private static void liveReady(File apk, String text) {
        liveState = 2;
        liveApk = apk;
        if (liveBtn == null) return;
        try {
            if (liveBar != null) liveBar.setVisibility(View.GONE);
            liveBtn.setText(text);
            liveBtn.setEnabled(true);
            liveBtn.setAlpha(1f);
        } catch (Throwable ignored) {
        }
    }

    /** 失败 / 需要重来：按钮恢复可点，点了重新下载。 */
    private static void liveReset(String text) {
        liveState = 0;
        liveApk = null;
        if (liveBtn == null) return;
        try {
            if (liveBar != null) liveBar.setVisibility(View.GONE);
            liveBtn.setText(text);
            liveBtn.setEnabled(true);
            liveBtn.setAlpha(1f);
        } catch (Throwable ignored) {
        }
    }

    /** 打开 Release 页（没有 APK 资产、或用户想自己看说明时的兜底出口）。 */
    private static void openRelease(Activity act, UpdateChecker.Info info) {
        String html = info == null || info.htmlUrl == null ? "" : info.htmlUrl.trim();
        if (html.isEmpty()) html = "https://github.com/" + UpdateChecker.repo(act) + "/releases";
        try {
            Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(html));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(it);
            logInstall(act, info, "release_page", "");
        } catch (Throwable e) {
            Tip.show(act, "打不开浏览器：" + shortMsg(e.getMessage()));
            logInstall(act, info, "release_page_fail", shortMsg(e.getMessage()));
        }
    }

    // ------------------------------------------------------------ 下载 → 校验 → 安装

    /** 立即更新：交给下载引擎（镜像测速/断点/换线/通知现成），下完自己校验再拉安装。 */
    private static void startDownload(final Activity act, final UpdateChecker.Info info) {
        String url = info.url == null ? "" : info.url.trim();
        if (url.isEmpty()) {
            logDownloadFail(act, info, "", "no_asset", 0);
            openRelease(act, info);
            liveReset("去 Release 页下载更新包");
            return;
        }
        final Context app = act.getApplicationContext();
        final long t0 = System.currentTimeMillis();
        try {
            DownloadEngine engine = DownloadEngine.get(act);
            Task t = engine.addTask(url, UpdateChecker.repo(act));
            if (t == null) {
                logDownloadFail(app, info, "", "add_failed", 0);
                Tip.show(act, "加不了下载任务");
                liveReset("重新下载更新");
                return;
            }
            // 自己校验/安装：别让引擎「下完就自动弹安装」抢先（那样没校验就装了）
            t.skipAutoInstall = true;
            try {
                JSONObject d = new JSONObject();
                d.put("task", t.id);                                        // 下载任务 id
                d.put("asset", info.apkName == null ? "" : info.apkName);     // 选中的 APK 资产名
                d.put("size", info.size);                                    // 资产声明大小（字节，0=未知）
                d.put("url", url);                                           // 实际下载地址（走镜像时是代理地址，脱敏后仍可看域名）
                d.put("repo", UpdateChecker.repo(app));                      // 绑定仓库
                d.put("remote", info.versionName == null ? "" : info.versionName);   // 远端版本名
                Logx.event(Logx.UX, LogEvents.UPDATE_DOWNLOAD_START, "开始下载更新包", d);
            } catch (Throwable ignored) {
            }
            Tip.show(act, "已开始下载 v" + Ver.pretty(info.versionName) + "，完成后自动校验并弹安装");
            watch(act, t.id, info, t0);
        } catch (Throwable e) {
            logDownloadFail(app, info, "", shortMsg(e.getMessage()), 0);
            Tip.show(act, "下载启动失败：" + shortMsg(e.getMessage()));
            liveReset("重新下载更新");
        }
    }

    /**
     * 盯住这条下载任务：每 500ms 看一次状态。
     * 进度只在跨 10% 时记一条（update.download.progress），完成/失败各一条。
     */
    private static void watch(final Activity act, final String taskId, final UpdateChecker.Info info,
                              final long t0) {
        stopWatch();
        watchTaskId = taskId;
        final Context app = act.getApplicationContext();
        watchRun = new Runnable() {
            int lastPct = -PROGRESS_STEP;

            @Override
            public void run() {
                if (!taskId.equals(watchTaskId)) return;
                Task t = find(app, taskId);
                if (t == null) {   // 任务被用户删了：停止盯
                    stopWatch();
                    liveReset("重新下载更新");
                    return;
                }
                if (t.status == Task.DONE) {
                    stopWatch();
                    logDownloadOk(app, info, t, System.currentTimeMillis() - t0);
                    liveLock("正在校验更新包…");
                    verifyAndInstall(app, info, new File(t.path));
                    return;
                }
                if (t.status == Task.ERROR) {
                    stopWatch();
                    logDownloadFail(app, info, taskId, t.error == null ? "error" : t.error,
                            System.currentTimeMillis() - t0);
                    if (App.isForeground()) Tip.show(app, "更新包下载失败，可在下载页重试", true);
                    liveReset("重新下载更新");
                    return;
                }
                int pct = t.progress();
                liveProgress(pct);          // 卡片上的进度条 + 按钮百分比，每 500ms 一次
                if (pct - lastPct >= PROGRESS_STEP || pct >= 99 && lastPct < 99) {
                    lastPct = pct;
                    try {
                        JSONObject d = new JSONObject();
                        d.put("task", taskId);                                // 下载任务 id
                        d.put("pct", pct);                                    // 进度百分比
                        d.put("done", t.done);                                // 已下字节
                        d.put("size", t.size);                                // 总字节
                        d.put("speed", t.speed);                              // 当前速度 B/s（0 = 正在换线/停滞）
                        Logx.event(Logx.UX, LogEvents.UPDATE_DOWNLOAD_PROGRESS, "更新包下载进度", d);
                    } catch (Throwable ignored) {
                    }
                }
                MAIN.postDelayed(this, 500);
            }
        };
        MAIN.postDelayed(watchRun, 500);
    }

    private static void stopWatch() {
        if (watchRun != null) MAIN.removeCallbacks(watchRun);
        watchRun = null;
        watchTaskId = "";
    }

    private static Task find(Context c, String id) {
        try {
            List<Task> all = DownloadEngine.get(c).getTasks();
            for (int i = 0; i < all.size(); i++) {
                if (id.equals(all.get(i).id)) return all.get(i);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 下载完的校验，五项：文件大小、可选 sha256、APK 包名、APK versionCode、签名一致性。
     * 任何一项不过 → 删文件 + 报错 + 记 update.verify(ok:0)。全过才拉安装。
     */
    private static void verifyAndInstall(final Context app, final UpdateChecker.Info info, final File f) {
        final String path = f == null ? "" : f.getAbsolutePath();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean sizeOk;
                boolean hashOk = true;
                boolean pkgOk = false;
                boolean vcOk = false;
                boolean sigOk = false;
                long realSize = 0;
                String pkg = "";
                long vc = 0;
                String hash = "";
                String expectHash = sha256In(info.note);
                try {
                    realSize = f.length();
                    if (info.size > 0) sizeOk = realSize == info.size;
                    else sizeOk = realSize > 0;
                } catch (Throwable ignored) {
                    sizeOk = false;
                }
                if (expectHash != null) {
                    try {
                        hash = sha256(f);
                        hashOk = expectHash.equalsIgnoreCase(hash);
                    } catch (Throwable e) {
                        hashOk = false;
                    }
                }
                try {
                    PackageManager pm = app.getPackageManager();
                    PackageInfo pi = pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES);
                    if (pi != null) {
                        pkg = pi.packageName == null ? "" : pi.packageName;
                        vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                        pkgOk = app.getPackageName().equals(pkg);
                        vcOk = vc > AppConfig.VERSION_CODE;
                        sigOk = sameSigner(app, pi);
                    }
                } catch (Throwable ignored) {
                }
                final boolean ok = sizeOk && hashOk && pkgOk && vcOk && sigOk;
                try {
                    JSONObject d = new JSONObject();
                    d.put("file", path);                                        // 落盘路径
                    d.put("size", realSize);                                    // 实际字节
                    d.put("expect", info.size);                                 // 资产声明字节（0=未声明，跳过大小断言）
                    d.put("size_ok", sizeOk ? 1 : 0);                            // 大小一致
                    d.put("hash", hash);                                        // 算出来的 sha256（空 = 正文没约定，未校验）
                    d.put("hash_expect", expectHash == null ? "" : expectHash);   // 正文里约定的 sha256
                    d.put("hash_ok", hashOk ? 1 : 0);                            // sha256 一致（未约定时恒 1）
                    d.put("pkg", pkg);                                          // APK 里的包名
                    d.put("pkg_ok", pkgOk ? 1 : 0);                              // 与本机包名一致
                    d.put("vc", vc);                                            // APK 里的 versionCode
                    d.put("local_vc", AppConfig.VERSION_CODE);                   // 本机 versionCode
                    d.put("vc_ok", vcOk ? 1 : 0);                                // 严格大于本机
                    d.put("sig_ok", sigOk ? 1 : 0);                              // 与已装版本同签名（不同签名系统装不上，提前拦）
                    d.put("ok", ok ? 1 : 0);                                    // 五项全过
                    Logx.event(Logx.UX, LogEvents.UPDATE_VERIFY,
                            ok ? "更新包校验通过" : "更新包校验失败", d);
                } catch (Throwable ignored) {
                }
                if (!ok) {
                    try {
                        if (f != null && f.exists()) f.delete();
                    } catch (Throwable ignored) {
                    }
                    final String why = !sizeOk ? "文件大小不符（" + realSize + "≠" + info.size + "）"
                            : !hashOk ? "sha256 不一致"
                            : !pkgOk ? "包名不是本应用（" + pkg + "）"
                            : !vcOk ? "versionCode 不比本机大（" + vc + "≤" + AppConfig.VERSION_CODE + "）"
                            : "签名与本机版本不一致";
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            Tip.show(app, "更新包校验失败：" + why + "，已删除", true);
                            liveReset("重新下载更新");
                        }
                    });
                    return;
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        install(app, info, f);
                    }
                });
            }
        }, "xunliu-update-verify").start();
    }

    /** 拉起安装；没有「安装未知应用」权限就先引导去设置页。 */
    private static void install(Context c, UpdateChecker.Info info, File apk) {
        boolean can = Installer.canInstall(c);
        logInstall(c, info, can ? "open" : "need_perm", "");
        if (!can) {
            Tip.show(c, "请先允许「安装未知应用」，回来后从通知或下载页点安装", true);
            try {
                c.startActivity(Installer.settingsIntent(c));
            } catch (Throwable ignored) {
            }
            liveReady(apk, "开启安装权限后点此安装");
            return;
        }
        try {
            if (Installer.open(c, apk)) {
                clearPending();   // 拉起安装成功：这次的「待弹」作废，装完就是最新版
                liveReady(apk, "已拉起安装器 · 点此重试");
                return;
            }
            Tip.show(c, "拉起安装失败，已打开设置页", true);
            try {
                c.startActivity(Installer.settingsIntent(c));
            } catch (Throwable ignored) {
            }
            liveReady(apk, "重新安装");
        } catch (Throwable e) {
            logInstall(c, info, "error", shortMsg(e.getMessage()));
            liveReady(apk, "重新安装");
        }
    }

    // ------------------------------------------------------------ 签名 / hash 工具

    /** APK 与「本机已装版本」签名是否一致（不一致系统必然装不上，提前拦住省一次失败）。 */
    private static boolean sameSigner(Context c, PackageInfo apk) {
        try {
            PackageInfo self = c.getPackageManager().getPackageInfo(c.getPackageName(),
                    PackageManager.GET_SIGNATURES);
            if (self == null || self.signatures == null || self.signatures.length == 0) return true;
            if (apk.signatures == null || apk.signatures.length == 0) return false;
            return self.signatures[0].equals(apk.signatures[0]);
        } catch (Throwable e) {
            return true;   // 取不到就放行，交给系统判定
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    /** Release 正文里若写了 "sha256: <64位hex>" 就用它校验；没写返回 null（跳过该项）。 */
    private static String sha256In(String note) {
        if (note == null || note.isEmpty()) return null;
        Matcher m = Pattern.compile("(?i)sha256\\s*[:=：]\\s*([0-9a-f]{64})").matcher(note);
        return m.find() ? m.group(1).toLowerCase(Locale.US) : null;
    }

    private static String sizeStr(long bytes) {
        if (bytes <= 0) return "大小未知";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format(Locale.US, "%.1f MB", bytes / 1048576f);
    }

    private static String shortMsg(String s) {
        if (s == null || s.isEmpty()) return "未知错误";
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    // ------------------------------------------------------------ 日志

    private static void logCheckStart(Context c, String repo, boolean manual) {
        try {
            JSONObject d = new JSONObject();
            d.put("manual", manual ? 1 : 0);            // 1=用户点「检查更新」，0=自动（启动/回前台）
            d.put("repo", repo);                        // 绑定的仓库 owner/repo
            d.put("local", AppConfig.VERSION_NAME);      // 本机版本名
            d.put("local_vc", AppConfig.VERSION_CODE);   // 本机 versionCode
            Logx.event(Logx.UX, LogEvents.UPDATE_CHECK_START, "开始检查更新", d);
        } catch (Throwable ignored) {
        }
    }

    /** 前台自动检查单独一条：能一眼看出「是启动/切回前台触发的」，与后台 12 小时心跳区分。 */
    private static void logAutoCheck(Context c, String repo) {
        try {
            JSONObject d = new JSONObject();
            d.put("repo", repo);                        // 绑定仓库
            d.put("local", AppConfig.VERSION_NAME);      // 本机版本名
            d.put("local_vc", AppConfig.VERSION_CODE);   // 本机 versionCode
            d.put("gap_ms", QUICK_GAP_MS);               // 前台短冷却（毫秒）
            d.put("auto_on", autoOn(c) ? 1 : 0);          // 自动检查开关（关掉时这条不会出现）
            Logx.event(Logx.UX, LogEvents.UPDATE_AUTO_CHECK, "前台自动检查更新", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logCheckEnd(Context c, String repo, long ms, UpdateChecker.Info info,
                                    String error, boolean newer, boolean manual) {
        try {
            JSONObject d = new JSONObject();
            d.put("ms", ms);                                              // 本次检查耗时（命中缓存约几毫秒）
            d.put("manual", manual ? 1 : 0);                               // 同 start
            d.put("repo", repo);                                          // 绑定仓库
            d.put("local", AppConfig.VERSION_NAME);                        // 本机版本名
            d.put("local_vc", AppConfig.VERSION_CODE);                     // 本机 versionCode
            d.put("remote", info == null || info.versionName == null ? "" : info.versionName);   // 远端 tag
            d.put("remote_vc", info == null ? 0 : info.versionCode);       // 远端 versionCode（正文约定优先，否则 tag 折算）
            d.put("vc_src", info != null && info.codeFromBody ? "body" : "tag");   // versionCode 从哪来
            d.put("newer", newer ? 1 : 0);                                 // 1=远端严格更新
            d.put("result", error != null ? "fail" : newer ? "found" : "none");   // 归一结果：fail/found/none
            d.put("err", error == null ? "" : shortMsg(error));            // 失败原因（静默，不弹窗）
            Logx.event(Logx.UX, LogEvents.UPDATE_CHECK_END, "检查更新结束", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logFound(Context c, String repo, UpdateChecker.Info info, long ms) {
        try {
            JSONObject d = new JSONObject();
            d.put("repo", repo);                                                 // 绑定仓库
            d.put("remote", info.versionName == null ? "" : info.versionName);    // 远端 tag
            d.put("remote_vc", info.versionCode);                                // 远端 versionCode
            d.put("local_vc", AppConfig.VERSION_CODE);                            // 本机 versionCode
            d.put("asset", info.apkName == null ? "" : info.apkName);              // 选中的 APK 资产名（空=没带包）
            d.put("size", info.size);                                            // 资产字节（0=未知）
            d.put("has_apk", info.url == null || info.url.isEmpty() ? 0 : 1);      // 有没有可直接下载的 APK
            d.put("ms", ms);                                                     // 本次检查耗时
            Logx.event(Logx.UX, LogEvents.UPDATE_FOUND, "发现新版本 v" + Ver.pretty(info.versionName), d);
        } catch (Throwable ignored) {
        }
    }

    private static void logNone(Context c, String repo, UpdateChecker.Info info, long ms, boolean manual) {
        try {
            JSONObject d = new JSONObject();
            d.put("repo", repo);                                                 // 绑定仓库
            d.put("remote", info == null || info.versionName == null ? "" : info.versionName);   // 远端 tag
            d.put("remote_vc", info == null ? 0 : info.versionCode);              // 远端 versionCode
            d.put("local", AppConfig.VERSION_NAME);                              // 本机版本名
            d.put("local_vc", AppConfig.VERSION_CODE);                            // 本机 versionCode
            d.put("manual", manual ? 1 : 0);                                      // 0 = 自动检查（每 12h 一条）
            d.put("ms", ms);                                                     // 本次检查耗时
            Logx.event(Logx.UX, LogEvents.UPDATE_NONE, "已是最新版本", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logFail(Context c, String repo, long ms, String err, boolean manual) {
        try {
            JSONObject d = new JSONObject();
            d.put("repo", repo);                                 // 绑定仓库
            d.put("ms", ms);                                     // 失败前耗了多久
            d.put("manual", manual ? 1 : 0);                      // 0 = 静默失败，不给用户弹任何东西
            d.put("err", shortMsg(err));                          // 短原因（超时/限流/解析失败…）
            Logx.event(Logx.UX, LogEvents.UPDATE_FAIL, "检查更新失败（静默）", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logPopupShow(Context c, UpdateChecker.Info info) {
        try {
            JSONObject d = new JSONObject();
            d.put("remote", info.versionName == null ? "" : info.versionName);   // 弹窗里的版本
            d.put("local", AppConfig.VERSION_NAME);                              // 本机版本名
            d.put("local_vc", AppConfig.VERSION_CODE);                            // 本机 versionCode
            d.put("remote_vc", info.versionCode);                                // 远端 versionCode
            d.put("size", info.size);                                            // APK 字节
            d.put("skipped_before", info.versionName != null
                    && info.versionName.equalsIgnoreCase(skipped(c)) ? 1 : 0);   // 曾被跳过（手动检查会再弹）
            Logx.event(Logx.UX, LogEvents.UPDATE_POPUP_SHOW, "展示更新弹窗", d);
        } catch (Throwable ignored) {
        }
    }

    /** 装上/放弃某版本后清缓存（安装完成路径调用，避免「已经装了还一直弹」）。 */
    public static void clearPending() {
        pending = null;
        pendingAt = 0;
    }

    /** 缓存里待弹的版本（只读，给日志/调试用）。 */
    public static String pendingVersion() {
        return pending == null ? "" : Ver.pretty(pending.versionName);
    }

    private static void logPopupIgnore(Context c, UpdateChecker.Info info, String how) {
        try {
            JSONObject d = new JSONObject();
            d.put("remote", info.versionName == null ? "" : info.versionName);   // 被忽略的版本名
            d.put("remote_vc", info.versionCode);                                // 被忽略的 versionCode（下次靠它比）
            d.put("how", how);                                                   // update / later / github
            d.put("persist", 1);                                                 // 1=写进偏好，重启后仍然不弹
            Logx.event(Logx.UX, LogEvents.UPDATE_POPUP_IGNORE, "已忽略此版本更新", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logSkip(Context c, UpdateChecker.Info info, String how) {
        try {
            JSONObject d = new JSONObject();
            d.put("version", info.versionName == null ? "" : info.versionName);   // 被跳过的版本
            d.put("how", how);                                                   // 触发方式：button
            Logx.event(Logx.UX, LogEvents.UPDATE_SKIP, "跳过此版本", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logDownloadOk(Context c, UpdateChecker.Info info, Task t, long ms) {
        try {
            JSONObject d = new JSONObject();
            d.put("task", t.id);                                                 // 下载任务 id
            d.put("file", t.path == null ? "" : t.path);                          // 落盘路径
            d.put("bytes", t.size);                                              // 总字节
            d.put("ms", ms);                                                     // 从点「立即更新」到下载完成
            d.put("remote", info.versionName == null ? "" : info.versionName);     // 下载的是哪个版本
            Logx.event(Logx.UX, LogEvents.UPDATE_DOWNLOAD_OK, "更新包下载完成", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logDownloadFail(Context c, UpdateChecker.Info info, String taskId,
                                        String why, long ms) {
        try {
            JSONObject d = new JSONObject();
            d.put("task", taskId);                                              // 任务 id（no_asset/add_failed 时为空）
            d.put("why", shortMsg(why));                                         // no_asset / add_failed / 引擎错误原因
            d.put("ms", ms);                                                     // 从开始到失败
            d.put("remote", info == null || info.versionName == null ? "" : info.versionName);   // 目标版本
            d.put("retryable", "no_asset".equals(why) ? 0 : 1);                    // 0 = 得去 Release 页手动下
            Logx.event(Logx.UX, LogEvents.UPDATE_DOWNLOAD_FAIL, "更新包下载失败", d);
        } catch (Throwable ignored) {
        }
    }

    private static void logInstall(Context c, UpdateChecker.Info info, String how, String err) {
        try {
            JSONObject d = new JSONObject();
            d.put("how", how);                                                   // open / need_perm / release_page / error
            d.put("remote", info == null || info.versionName == null ? "" : info.versionName);   // 装的哪个版本
            d.put("err", err == null ? "" : shortMsg(err));                        // 失败原因（成功为空）
            d.put("can", Installer.canInstall(c) ? 1 : 0);                         // 是否有「安装未知应用」权限
            Logx.event(Logx.UX, LogEvents.UPDATE_INSTALL,
                    "open".equals(how) ? "拉起系统安装"
                            : "need_perm".equals(how) ? "缺少安装权限，引导设置"
                            : "release_page".equals(how) ? "打开了 Release 页" : "安装流程异常", d);
        } catch (Throwable ignored) {
        }
    }
}
