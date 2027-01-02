package com.xunliu.downloader;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

        // 2.30.445：关于页三张卡换成和设置弹窗同一套的标准白卡（24dp 圆角、白→#F9FBFF、1dp 白边、elev 8）
        for (int id : new int[]{R.id.deviceCard, R.id.linksCard, R.id.updateCard}) {
            View v = findViewById(id);
            if (v != null) {
                boolean dk = Ui.isDark(this);
                android.graphics.drawable.GradientDrawable cg =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                                dk ? new int[]{0xFF1D2229, 0xFF171C24}
                                        : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
                cg.setCornerRadius(Ui.dp(this, 24));
                cg.setStroke(Math.max(1, Ui.dp(this, 1)), dk ? 0x26FFFFFF : 0xEBFFFFFF);
                v.setBackground(cg);
                Ui.elev(v, 8);
            }
        }

        checkBtn.setBackground(Ui.gradient(this, Ui.R_BTN, BTN_FROM, BTN_TO));
        updateBtn.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF8CEBA1, 0xFF35C86E));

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
        // 2.30.425：在线人数 / 累计使用搬到首页 onlineChip，这里不再显示
    }

    private static String emptyTo(String v, String fallback) {
        return v == null || v.trim().isEmpty() ? fallback : v.trim();
    }

    /** 链接卡：设备信息全量。行高与设置页一致。 */
    private void buildLinksCard() {
        LinearLayout card = findViewById(R.id.linksCard);
        if (card == null) return;
        aboutRow(card, "设备信息 · 全量", "内核、分区、SELinux 等本机参数", null, true,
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

    /** 2.30.445：长按更新卡改更新地址 —— 换成标准居中大圆角白卡（CenterSheet）。 */
    private void askUpdateUrl() {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(this, d, "在线更新地址",
                "官方通道填 GitHub 仓库：编译成功后机器人自动发布 Release，App 走官方接口取版本");

        final EditText repoInput = CenterSheet.input(this, "owner/repo（官方 Releases 通道）",
                UpdateChecker.repo(this), false);
        card.addView(repoInput, new LinearLayout.LayoutParams(-1, -2));

        final EditText input = CenterSheet.input(this, "https://…/update.json（备用）",
                UpdateChecker.url(this), false);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, -2);
        ip.topMargin = Ui.dp(this, 10);
        card.addView(input, ip);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp =
                new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = Ui.dp(this, 14);
        card.addView(row, rp);

        TextView cancel = CenterSheet.ghostBtn(this, "取消");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f);
        clp.rightMargin = Ui.dp(this, 9);
        row.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        TextView ok = CenterSheet.primaryBtn(this, "保存");
        row.addView(ok, new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1.45f));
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

        d.setContentView(card);
        CenterSheet.show(this, d, card);
    }

    private void toast(String s) {
        Tip.show(this, s);
    }
}
