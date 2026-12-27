package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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

/**
 * 本软件自身的「系统更新」：仓库写死在 {@link AppConfig#SELF_REPO}，
 * GitHub 发了比本机新的 Release 就弹窗 —— 手动点「检查更新」和自动检查走同一条路。
 *
 * <p><b>为什么单独一个类</b>：{@link UpdateChecker} 只负责「查」，界面、节流、跳过版本、
 * 下载安装全在这里，改更新体验不用碰网络层。
 *
 * <p><b>节流</b>：自动检查最密 6 小时一次（无网络/失败不消耗额度，30 分钟后再试）。
 * 用户点「跳过这个版本」后，同一个版本不再自动弹窗（手动检查仍然会弹）。
 *
 * <p><b>走什么下载</b>：直接复用 {@link DownloadEngine} —— 进度条、镜像测速、断点续传、
 * 完成通知、装完自动弹系统安装器都是现成的，不需要另写一套下载器。
 */
public final class SelfUpdate {

    public interface Done {
        /** info 非空且 isNewer 才有意义；error 非空表示这次没查成。 */
        void onDone(UpdateChecker.Info info, String error);
    }

    private static final String PREF = "xunliu_self_update";
    /** 自动检查的最小间隔：6 小时。 */
    private static final long AUTO_GAP_MS = 6 * 3600_000L;
    /** 查失败后多久再试：30 分钟（避免每 6 小时一次全砸在断网点上）。 */
    private static final long FAIL_GAP_MS = 30 * 60_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 正在查 / 正在弹窗，防重入（连点设置项不会弹两个窗）。 */
    private static boolean checking = false;
    private static boolean showing = false;

    private SelfUpdate() {
    }

    // ------------------------------------------------------------ 偏好

    private static android.content.SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 自动检查开关（默认开）。关掉只在用户点「检查更新」时联网。 */
    public static boolean autoOn(Context c) {
        return sp(c).getBoolean("auto", true);
    }

    public static void setAutoOn(Context c, boolean on) {
        sp(c).edit().putBoolean("auto", on).apply();
    }

    /** 用户「跳过此版本」记住的版本号；同一个版本不再自动弹。 */
    public static String skipped(Context c) {
        return sp(c).getString("skip", "");
    }

    public static void setSkipped(Context c, String versionName) {
        sp(c).edit().putString("skip", versionName == null ? "" : versionName.trim()).apply();
    }

    private static long lastCheck(Context c) {
        return sp(c).getLong("last", 0);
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
        return now - lastCheck(c) >= AUTO_GAP_MS;
    }

    // ------------------------------------------------------------ 两个入口

    /** 自动检查：到点才查，有新版且没被跳过才弹窗；全程静默，不打扰。 */
    public static void auto(final Activity act) {
        if (act == null || act.isFinishing()) return;
        if (!due(act) || checking || showing) return;
        run(act, false, null);
    }

    /** 手动检查的最短间隔：800ms（0652 日志里 3 秒点了 4 次，弹了 4 次 toast）。 */
    private static final long MANUAL_GAP_MS = 800;
    private static long manualAt = 0;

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
        final long t0 = System.currentTimeMillis();
        UpdateChecker.check(app, new UpdateChecker.Callback() {
            @Override
            public void onResult(final UpdateChecker.Info info, final String error) {
                checking = false;
                boolean newer = UpdateChecker.isNewer(info);
                stamp(app, error == null && info != null);
                logCheck(app, t0, info, error, newer, manual);
                if (act.isFinishing()) return;
                if (error != null) {
                    if (manual) {
                        Tip.show(act, "检查失败：" + shortMsg(error));
                        if (done != null) done.onDone(info, error);
                    }
                    return;
                }
                if (done != null) done.onDone(info, null);
                if (!newer) {
                    if (manual) Tip.show(act, "已是最新版本 v" + AppConfig.VERSION_NAME);
                    return;
                }
                if (!manual && info.versionName != null
                        && info.versionName.equalsIgnoreCase(skipped(app))) {
                    return;   // 用户主动跳过过这个版本
                }
                show(act, info);
            }
        });
    }

    // ------------------------------------------------------------ 弹窗

    /** 发现新版本。冰蓝玻璃卡：标题 + 当前→最新 + 更新内容（可滚） + 立即更新/稍后/跳过此版本。 */
    public static void show(final Activity act, final UpdateChecker.Info info) {
        if (act == null || act.isFinishing() || showing) return;
        showing = true;
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(true);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 20);
        card.setPadding(p, Ui.dp(act, 22), p, Ui.dp(act, 16));
        card.setBackground(Ui.sheetBg(act, 28f));

        TextView title = new TextView(act);
        title.setText("发现新版本 " + Ver.pretty(info.versionName));
        title.setTextSize(17f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        card.addView(title);

        TextView sub = new TextView(act);
        sub.setTextSize(11.5f);
        sub.setTextColor(Ui.textTertiary(act));
        sub.setPadding(0, Ui.dp(act, 6), 0, 0);
        sub.setText("本机 v" + AppConfig.VERSION_NAME + "（" + AppConfig.VERSION_CODE + "） → 最新 "
                + Ver.pretty(info.versionName) + " · " + (TextUtils.isEmpty(info.channel) ? "GitHub" : info.channel));
        card.addView(sub);

        String note = info.note == null ? "" : info.note.trim();
        if (!note.isEmpty()) {
            // 更新说明可能很长（Release 正文），这里限 12 行 + 末尾省略：
            // 弹窗高度可控，也不会因为一段 Markdown 把「立即更新」顶出屏幕。
            TextView body = new TextView(act);
            body.setText(note);
            body.setTextSize(12f);
            body.setTextColor(Ui.textSecondary(act));
            body.setLineSpacing(Ui.dp(act, 4), 1.06f);
            body.setMaxLines(12);
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            body.setPadding(Ui.dp(act, 14), Ui.dp(act, 12), Ui.dp(act, 14), Ui.dp(act, 12));
            body.setBackground(Ui.subtle(act, 16f));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = Ui.dp(act, 14);
            card.addView(body, blp);
        }

        final TextView go = new TextView(act);
        go.setText("立即更新");
        go.setTextSize(13.5f);
        go.setGravity(Gravity.CENTER);
        go.setTextColor(0xFFFFFFFF);
        go.getPaint().setFakeBoldText(true);
        go.setBackground(Ui.gradient(act, 16f, 0xFF7CD3FF, 0xFF2C9AF0));
        go.setPadding(0, Ui.dp(act, 13), 0, Ui.dp(act, 13));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = Ui.dp(act, 16);
        card.addView(go, glp);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(act, 10), 0, 0);
        card.addView(row);

        TextView later = new TextView(act);
        later.setText("稍后提醒");
        later.setTextSize(12f);
        later.setGravity(Gravity.CENTER);
        later.setTextColor(Ui.textSecondary(act));
        later.setBackground(Ui.subtle(act, 14f));
        later.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = Ui.dp(act, 10);
        row.addView(later, lp1);

        TextView skip = new TextView(act);
        skip.setText("跳过 " + Ver.pretty(info.versionName));
        skip.setTextSize(12f);
        skip.setGravity(Gravity.CENTER);
        skip.setTextColor(Ui.textSecondary(act));
        skip.setBackground(Ui.subtle(act, 14f));
        skip.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
        row.addView(skip, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                startDownload(act, info);
            }
        });
        later.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                actLog(act, "later", info, "");
            }
        });
        skip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                setSkipped(act, info.versionName);
                actLog(act, "skip", info, "");
                Tip.show(act, "已跳过 " + Ver.pretty(info.versionName) + "，下个版本再提醒");
            }
        });

        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                showing = false;
            }
        });
        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.45f;
            lp.gravity = Gravity.BOTTOM;
            int margin = Ui.dp(act, 14);
            lp.width = act.getResources().getDisplayMetrics().widthPixels - margin * 2;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        try {
            d.show();
            actLog(act, "show", info, "");
        } catch (Throwable e) {
            showing = false;
        }
    }

    /**
     * 立即更新：交给下载引擎（0127 版起 ghProxy 自动走镜像+测速+断点续传），
     * 下完由 {@link DownloadEngine} 的通知 + 自动安装接管，不用在这里再写一套。
     */
    private static void startDownload(Activity act, UpdateChecker.Info info) {
        String url = info.url == null ? "" : info.url.trim();
        if (url.isEmpty()) {
            Tip.show(act, "这个版本没带 APK 资产，去 Release 页手动下");
            actLog(act, "no_asset", info, "");
            return;
        }
        try {
            DownloadEngine engine = DownloadEngine.get(act);
            Task t = engine.addTask(url, UpdateChecker.repo(act));
            if (t == null) {
                Tip.show(act, "加不了下载任务");
                actLog(act, "add_failed", info, "");
                return;
            }
            actLog(act, "download", info, t.id);
            Tip.show(act, "已开始下载 " + Ver.pretty(info.versionName) + "，完成后会弹安装");
        } catch (Throwable e) {
            Tip.show(act, "下载启动失败：" + shortMsg(e.getMessage()));
            actLog(act, "error", info, shortMsg(e.getMessage()));
        }
    }

    // ------------------------------------------------------------ 日志

    private static void logCheck(Context c, long t0, UpdateChecker.Info info, String error,
                                 boolean newer, boolean manual) {
        try {
            JSONObject d = new JSONObject();
            d.put("ms", System.currentTimeMillis() - t0);              // 这次检查花了多少毫秒
            d.put("manual", manual ? 1 : 0);                            // 1 = 用户点的，0 = 自动
            d.put("repo", UpdateChecker.repo(c));                       // 绑定的仓库（owner/repo）
            d.put("local", AppConfig.VERSION_NAME);                     // 本机版本名
            d.put("local_vc", AppConfig.VERSION_CODE);                  // 本机 versionCode
            d.put("remote", info == null ? "" : String.valueOf(info.versionName)); // 远端 tag 版本
            d.put("newer", newer ? 1 : 0);                              // 1 = 远端比本机新
            d.put("err", error == null ? "" : shortMsg(error));         // 失败原因短名，空 = 成功
            Logx.event(Logx.UX, LogEvents.UPDATE_CHECK,
                    newer ? "发现新版本 " + Ver.pretty(info.versionName)
                            : (error != null ? "检查更新失败" : "已是最新"), d);
        } catch (Throwable ignored) {
        }
    }

    private static void actLog(Context c, String action, UpdateChecker.Info info, String task) {
        try {
            JSONObject d = new JSONObject();
            d.put("action", action);                                    // show/later/skip/download/no_asset/add_failed/error
            d.put("remote", info == null ? "" : String.valueOf(info.versionName)); // 弹窗针对的版本
            d.put("local", AppConfig.VERSION_NAME);                     // 本机版本
            if (!TextUtils.isEmpty(task)) d.put("task", task);          // 下载任务 id（action=download 时）
            Logx.event(Logx.UX, LogEvents.UPDATE_ACTION,
                    "更新弹窗 · " + action, d);
        } catch (Throwable ignored) {
        }
    }

    private static String shortMsg(String m) {
        if (m == null) return "";
        String s = m.replace('\n', ' ').trim();
        return s.length() > 80 ? s.substring(0, 80) : s;
    }
}
