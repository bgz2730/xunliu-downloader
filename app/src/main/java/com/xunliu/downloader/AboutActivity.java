package com.xunliu.downloader;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/** 软件介绍 + 系统更新。 */
public class AboutActivity extends AppCompatActivity {

    private static final int BTN_FROM = 0xFF5B93F8;
    private static final int BTN_TO = 0xFF3B7BF6;

    private DownloadEngine engine;
    private TextView updateStatus;
    private TextView updateBtn;
    private TextView checkBtn;
    private ScrollView scroll;
    private View content;
    private UpdateChecker.Info pending;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_about);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
        Ui.bars(this, Prefs.dark(this));

        engine = DownloadEngine.get(this);
        content = findViewById(R.id.content);
        scroll = findViewById(R.id.scroll);
        updateStatus = findViewById(R.id.updateStatus);
        updateBtn = findViewById(R.id.updateBtn);
        checkBtn = findViewById(R.id.checkBtn);

        // 卡片统一用轻玻璃（目标稿：#CCFFFFFF + 26dp 圆角 + 1dp 白色高光边）
        for (int id : new int[]{R.id.deviceCard, R.id.linksCard, R.id.updateCard,
                R.id.featureCard, R.id.infoCard}) {
            View v = findViewById(id);
            if (v != null) v.setBackground(Ui.auroraCard(this, 26f));
        }

        checkBtn.setBackground(Ui.gradient(this, 999f, BTN_FROM, BTN_TO));
        updateBtn.setBackground(Ui.gradient(this, 999f, 0xFF8CEBA1, 0xFF35C86E));

        // 品牌名用蓝→青的渐变字（目标稿里 HyperGO 那个渐变标题）
        final TextView brand = findViewById(R.id.brandName);
        if (brand != null) {
            brand.post(new Runnable() {
                @Override
                public void run() {
                    android.text.TextPaint p = brand.getPaint();
                    p.setShader(new android.graphics.LinearGradient(
                            0, 0, brand.getWidth() * 0.9f, brand.getHeight(),
                            new int[]{0xFF2E7FD6, 0xFF2FA98C},
                            null, android.graphics.Shader.TileMode.CLAMP));
                    brand.invalidate();
                }
            });
        }

        buildDeviceCard();
        buildLinksCard();

        ((TextView) findViewById(R.id.versionLine)).setText(
                "v" + AppConfig.VERSION_NAME + " (" + AppConfig.VERSION_CODE + ")");

        ((TextView) findViewById(R.id.infoText)).setText(
                "版本：" + AppConfig.VERSION_NAME + "（versionCode " + AppConfig.VERSION_CODE + "）\n"
                        + "构建日期：" + AppConfig.BUILD_DATE + "\n"
                        + "适应系统：Android 7.0 及以上（targetSdk " + Build.VERSION.SDK_INT + " 设备已适配）\n"
                        + "下载目录：" + engine.downloadDir().getAbsolutePath() + "\n"
                        + "加速线路：" + Mirrors.mirrorCount() + " 条国内镜像 + 直连兜底，启动后台实测 128KB 吞吐排序，缓存 30 分钟\n"
                        + "当前线路：" + Mirrors.topNames() + "\n"
                        + "助手名称：" + Brand.BOT_FULL + "（原「GitHub 机器人 / Copilot」统一改名）\n"
                        + "界面：" + "流动极光 · " + Theme.name(this) + "（自绘极光背景 + 分层玻璃卡片，6 套内置主题）\n"
                        + "更新通道：" + (UpdateChecker.repo(this).isEmpty() ? "未配置官方仓库"
                        : "GitHub 官方 Releases · " + UpdateChecker.repo(this))
                        + "\n备用地址：" + (UpdateChecker.url(this).isEmpty() ? "未配置" : UpdateChecker.url(this))
                        + "\n（长按上方「系统更新」卡片可改）");
        // 应用列表读到了多少个（2.16.6）：这一行直接回答「为什么有的应用不显示本机版本」
        appendAppListLine((TextView) findViewById(R.id.infoText));

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkUpdate();
            }
        });

        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startUpdate();
            }
        });

        findViewById(R.id.updateCard).setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                askUpdateUrl();
                return true;
            }
        });

        applyInsets();
    }

    /** 关于页顶部那行返回 + 全页里的设备信息卡：全部取真机真实值，不写死。 */
    private void buildDeviceCard() {
        LinearLayout card = findViewById(R.id.deviceCard);
        if (card == null) return;
        String name = "";
        try {
            name = android.provider.Settings.Global.getString(
                    getContentResolver(), "device_name");
        } catch (Throwable ignored) {
        }
        if (name == null || name.trim().isEmpty()) name = android.os.Build.MODEL;

        aboutRow(card, "设备名称", null, name, false, null);
        aboutRow(card, "设备型号", null, android.os.Build.MODEL, false, null);
        aboutRow(card, "Android 版本", null, android.os.Build.VERSION.RELEASE
                + "（API " + android.os.Build.VERSION.SDK_INT + "）", false, null);
        aboutRow(card, "OS 版本", null,
                emptyTo(android.os.Build.DISPLAY, android.os.Build.ID), false, null);
        aboutRow(card, "硬件代号", null,
                emptyTo(android.os.Build.DEVICE, "unknown") + " / "
                        + emptyTo(android.os.Build.BOARD, "unknown"), false, null);
    }

    private static String emptyTo(String v, String fallback) {
        return v == null || v.trim().isEmpty() ? fallback : v.trim();
    }

    /** 链接卡：仓库 / 反馈 / 建议 / 设备信息全量。行高与设置页一致。 */
    private void buildLinksCard() {
        LinearLayout card = findViewById(R.id.linksCard);
        if (card == null) return;
        final String repo = AppConfig.SELF_REPO;
        aboutRow(card, "GitHub 仓库", "查看源码、版本和进展，欢迎点个 Star", null, true,
                new Runnable() {
                    @Override
                    public void run() {
                        openUrl("https://github.com/" + repo);
                    }
                });
        aboutRow(card, "反馈问题", "把遇到的情况、系统日志贴到 issue 里", null, true,
                new Runnable() {
                    @Override
                    public void run() {
                        openUrl("https://github.com/" + repo + "/issues/new");
                    }
                });
        aboutRow(card, "提建议", "想要的功能，先记下来，作者排期时能看到", null, true,
                new Runnable() {
                    @Override
                    public void run() {
                        openUrl("https://github.com/" + repo + "/issues/new?labels=enhancement");
                    }
                });
        aboutRow(card, "设备信息 · 全量", "内核、分区、SELinux、应用列表都在里面", null, true,
                new Runnable() {
                    @Override
                    public void run() {
                        DeviceInfo.show(AboutActivity.this);
                    }
                });
    }

    /**
     * 一行：左标题（可带副文），右侧当前值或 ›。
     * 行间自动补 1dp 分割线，线从左侧 0 起（目标稿里分割线是整卡宽度）。
     */
    private void aboutRow(LinearLayout card, String title, String sub, String value,
                          boolean chevron, final Runnable click) {
        if (card.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(Ui.lineColor(this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
            card.addView(line, lp);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        row.setMinimumHeight(Ui.dp(this, 54));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16.5f);
        t.setTextColor(Ui.col(this, R.color.ink_card));
        t.getPaint().setFakeBoldText(true);
        col.addView(t);

        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextSize(13f);
            s.setTextColor(Ui.col(this, R.color.ink_note));
            s.setPadding(0, Ui.dp(this, 4), 0, 0);
            s.setLineSpacing(Ui.dp(this, 3), 1f);
            col.addView(s);
        }
        row.addView(col);

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextSize(14.5f);
            v.setTextColor(Ui.col(this, R.color.ink_value));
            v.setMaxLines(1);
            v.setEllipsize(android.text.TextUtils.TruncateAt.END);
            v.setPadding(Ui.dp(this, 10), 0, 0, Ui.dp(this, 1));
            row.addView(v);
        }
        if (chevron) {
            TextView arrow = new TextView(this);
            arrow.setText("›");
            arrow.setTextSize(17f);
            arrow.setTextColor(Ui.col(this, R.color.ink_value));
            arrow.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 2), Ui.dp(this, 1));
            row.addView(arrow);
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));

        if (click != null) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    click.run();
                }
            });
            Anim.press(row, 0.99f);
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            toast("打不开链接：" + url);
        }
    }

    /** 后台数一遍应用列表，回来补一行「已读到 N 个应用」；读不到就是权限没生效。 */
    private void appendAppListLine(final TextView tv) {
        if (tv == null) return;
        final String base = tv.getText().toString();
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                int all = 0, third = 0;
                try {
                    for (Detect.App a : Detect.apps(app)) {
                        all++;
                        if (!a.system) third++;
                    }
                } catch (Throwable ignored) {
                }
                final int fa = all, ft = third;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        tv.setText(base + "\n应用列表：" + (fa == 0
                                ? "读不到（系统设置 → 应用 → 本软件 → 权限，允许「所有应用」后重进）"
                                : "已读到 " + fa + " 个（第三方 " + ft
                                + "），用来判断本机版本是否低于 GitHub 发布版本"));
                    }
                });
            }
        }).start();
    }

    private void applyInsets() {
        View rootView = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(rootView, new OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat insets) {
                androidx.core.graphics.Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                content.setPadding(Ui.dp(AboutActivity.this, 20), bars.top + Ui.dp(AboutActivity.this, 12),
                        Ui.dp(AboutActivity.this, 20), Ui.dp(AboutActivity.this, 60));
                return insets;
            }
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    private void checkUpdate() {
        updateStatus.setText("正在检查…");
        updateBtn.setVisibility(View.GONE);
        UpdateChecker.check(this, new UpdateChecker.Callback() {
            @Override
            public void onResult(UpdateChecker.Info info, String error) {
                if (error != null) {
                    updateStatus.setText("检查失败：" + error);
                    return;
                }
                if (info == null) {
                    updateStatus.setText("检查失败，稍后再试");
                    return;
                }
                if (!UpdateChecker.isNewer(info)) {
                    pending = null;
                    updateStatus.setText("已是最新版本（v" + AppConfig.VERSION_NAME + "）");
                    updateBtn.setVisibility(View.GONE);
                    return;
                }
                pending = info;
                String note = info.note == null ? "" : info.note.trim();
                updateStatus.setText("发现新版本 v" + info.versionName
                        + (info.channel == null || info.channel.isEmpty() ? "" : "\n通道：" + info.channel)
                        + (note.isEmpty() ? "" : "\n" + note));
                updateBtn.setText("在线更新到 v" + info.versionName);
                updateBtn.setVisibility(View.VISIBLE);
            }
        });
    }

    // 版本比较统一走 UpdateChecker.isNewer（2.16.6）：
    // 官方通道按 tag 的语义化版本比，自建 update.json 按 versionCode 比，
    // 这里原本有一份同样的实现，弹窗和「软件介绍」各算一套容易漂，已合并。

    private void startUpdate() {
        if (pending == null || pending.url == null || pending.url.trim().isEmpty()) {
            toast("更新包地址为空，检查一下 update.json");
            return;
        }
        Task t = engine.addTask(pending.url);
        if (t == null) {
            toast("加不了任务");
            return;
        }
        toast("已开始下载新版本，完成后到「下载」页点安装");
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    private void askUpdateUrl() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setBackground(Ui.glass(this, 24f));
        int pad = Ui.dp(this, 22);
        box.setPadding(pad, pad, pad, Ui.dp(this, 14));

        TextView title = new TextView(this);
        title.setText("在线更新地址");
        title.setTextColor(Ui.textPrimary(this));
        title.setTextSize(17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        TextView tip = new TextView(this);
        tip.setText("官方通道填 GitHub 仓库：编译成功后机器人自动发布 Release，App 走官方接口取版本");
        tip.setTextColor(Ui.textSoft(this));
        tip.setTextSize(11);
        android.widget.LinearLayout.LayoutParams tp =
                new android.widget.LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = Ui.dp(this, 6);
        box.addView(tip, tp);

        final EditText repoInput = new EditText(this);
        repoInput.setText(UpdateChecker.repo(this));
        repoInput.setHint("owner/repo（官方 Releases 通道）");
        repoInput.setTextColor(Ui.textPrimary(this));
        repoInput.setHintTextColor(Ui.textHint(this));
        repoInput.setTextSize(12);
        repoInput.setSingleLine(true);
        repoInput.setBackground(Ui.subtle(this, 12f));
        repoInput.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        android.widget.LinearLayout.LayoutParams rp0 =
                new android.widget.LinearLayout.LayoutParams(-1, -2);
        rp0.topMargin = Ui.dp(this, 12);
        box.addView(repoInput, rp0);

        final EditText input = new EditText(this);
        input.setText(UpdateChecker.url(this));
        input.setHint("https://…/update.json（备用）");
        input.setTextColor(Ui.textPrimary(this));
        input.setHintTextColor(Ui.textHint(this));
        input.setTextSize(12);
        input.setSingleLine(true);
        input.setBackground(Ui.subtle(this, 12f));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        android.widget.LinearLayout.LayoutParams ip =
                new android.widget.LinearLayout.LayoutParams(-1, -2);
        ip.topMargin = Ui.dp(this, 14);
        box.addView(input, ip);

        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setGravity(Gravity.END);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextColor(Ui.textSecondary(this));
        cancel.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        TextView ok = new TextView(this);
        ok.setText("保存");
        ok.setTextColor(Ui.textPrimary(this));
        ok.setBackground(Ui.gradient(this, 13f, BTN_FROM, BTN_TO));
        ok.setPadding(Ui.dp(this, 20), Ui.dp(this, 11), Ui.dp(this, 20), Ui.dp(this, 11));
        android.widget.LinearLayout.LayoutParams okp =
                new android.widget.LinearLayout.LayoutParams(-2, -2);
        okp.leftMargin = Ui.dp(this, 10);
        row.addView(cancel);
        row.addView(ok, okp);
        android.widget.LinearLayout.LayoutParams rp =
                new android.widget.LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = Ui.dp(this, 12);
        box.addView(row, rp);

        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.setRepo(AboutActivity.this, repoInput.getText().toString());
                UpdateChecker.setUrl(AboutActivity.this, input.getText().toString());
                d.dismiss();
                toast("已保存更新通道");
                recreate();
            }
        });

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams p = w.getAttributes();
            p.dimAmount = 0.45f;
            p.gravity = Gravity.CENTER;
            p.width = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 40);
            p.height = WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(p);
        }
        d.show();
    }

    private void toast(String s) {
        Tip.show(this, s);
    }
}
