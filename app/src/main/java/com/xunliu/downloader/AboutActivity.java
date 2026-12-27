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

    private static final int BTN_FROM = 0xFF7CD3FF;
    private static final int BTN_TO = 0xFF2C9AF0;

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
        Backdrop.install(this);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
        Ui.bars(this, Prefs.dark(this));

        engine = DownloadEngine.get(this);
        content = findViewById(R.id.content);
        scroll = findViewById(R.id.scroll);
        updateStatus = findViewById(R.id.updateStatus);
        updateBtn = findViewById(R.id.updateBtn);
        checkBtn = findViewById(R.id.checkBtn);

        // 卡片统一用毛玻璃：0 头部 1 标题 2 版本行 3 引言 4 更新 5 功能 6 信息
        ViewGroup box = findViewById(R.id.content);
        for (int i = 3; i < box.getChildCount(); i++) {
            box.getChildAt(i).setBackground(Ui.glass(this, 22f));
        }

        checkBtn.setBackground(Ui.gradient(this, 14f, BTN_FROM, BTN_TO));
        updateBtn.setBackground(Ui.gradient(this, 16f, 0xFF8CEBA1, 0xFF35C86E));

        ((TextView) findViewById(R.id.versionLine)).setText(
                "v" + AppConfig.VERSION_NAME + " · 构建于 " + AppConfig.BUILD_DATE
                        + " · 包名 " + getPackageName());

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
