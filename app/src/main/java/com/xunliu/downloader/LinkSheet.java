package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.30.219：照 ui-d.html 重做的「复制 / 打开链接」弹层。
 *
 * 原来的 MenuSheet 是一条扁平列表，看不出哪一项是页面、哪一项是文件，
 * 也没有大小、没有单独复制键。这一版按稿分成两组：
 *   快速前往   —— 仓库主页 / 本版本发布页 / 作者主页 / 最新版本下载页（紫色 <&gt; 图标）
 *   构建产物   —— Release 里的每个文件（APK 绿 / ZIP 蓝 / 其它琥珀）+ 按 tag 打的本版本源码（粉 SRC）
 * 每行点一下就把链接塞进剪贴板；文件行右侧挂真实大小；底部固定「关闭 + 浏览器打开」。
 *
 * 所有内容都来自当前这条资源（repo + rel）本身，不写死任何示例数据。
 */
public final class LinkSheet {

    private LinkSheet() {
    }

    /** 一行数据。icon 是色块里的字，badge 决定配色。 */
    private static final class Row {
        String icon;
        int badge;          // 0 紫 1 绿 2 蓝 3 琥珀 4 粉
        String title;
        String desc;
        String size;        // 只有文件行才填
        String value;       // 真实链接

        Row(String icon, int badge, String title, String desc, String size, String value) {
            this.icon = icon;
            this.badge = badge;
            this.title = title;
            this.desc = desc;
            this.size = size;
            this.value = value;
        }
    }

    static void show(final Activity a, final Repo repo, final Release rel) {
        if (a == null || a.isFinishing() || repo == null) return;
        final String full = TextUtils.isEmpty(repo.fullName) ? "" : repo.fullName;
        if (TextUtils.isEmpty(full)) return;
        final String owner = TextUtils.isEmpty(repo.owner) ? full.split("/")[0] : repo.owner;
        final String tag = rel == null ? "" : (TextUtils.isEmpty(rel.tag) ? rel.name : rel.tag);
        final String repoUrl = "https://github.com/" + full;
        final String latestUrl = repoUrl + "/releases/latest";

        // ---------------- 组装两组数据（全部来自这条资源本身）
        List<Row> quick = new ArrayList<>();
        quick.add(new Row("</>", 0, "仓库主页 · 看全部代码",
                "复制链接，或粘贴到浏览器", null, repoUrl));
        if (rel != null) {
            quick.add(new Row("🏷", 0,
                    TextUtils.isEmpty(tag) ? "本版本发布页 · latest" : "本版本发布页 · " + tag,
                    "这次的更新说明与全部文件", null,
                    TextUtils.isEmpty(tag) ? latestUrl : repoUrl + "/releases/tag/" + tag));
        }
        quick.add(new Row("👤", 0, "作者主页 · " + owner,
                "作者的其它资源", null, "https://github.com/" + owner));
        quick.add(new Row("↓", 0, "最新版本下载页 · releases/latest",
                "始终指向最新正式版", null, latestUrl));

        List<Row> files = new ArrayList<>();
        int fileNo = 0;
        if (rel != null && rel.assets != null) {
            for (Asset as : rel.assets) {
                if (as == null) continue;
                fileNo++;
                String url = as.url;
                if (TextUtils.isEmpty(url) && !TextUtils.isEmpty(tag)) {
                    url = repoUrl + "/archive/refs/tags/" + tag + ".zip";
                }
                String kind = as.isApk ? "APK" : as.kind();
                int badge;
                String icon;
                if ("APK".equalsIgnoreCase(kind)) {
                    badge = 1;
                    icon = "APK";
                } else if ("ZIP".equalsIgnoreCase(kind)) {
                    badge = 2;
                    icon = "ZIP";
                } else if (as.name != null && as.name.toLowerCase().endsWith(".json")) {
                    badge = 3;
                    icon = "{ }";
                } else {
                    badge = 2;
                    icon = TextUtils.isEmpty(kind) ? "FILE" : kind.toUpperCase();
                }
                files.add(new Row(icon, badge,
                        as.name == null ? ("文件 " + fileNo) : as.name,
                        "文件 " + fileNo + " · " + kindText(kind),
                        as.size > 0 ? Fmt.size(as.size) : null, url));
            }
        }
        if (!TextUtils.isEmpty(tag)) {
            files.add(new Row("SRC", 4, tag + ".zip",
                    "本版本源码归档 · 按 tag 打包", null,
                    repoUrl + "/archive/refs/tags/" + tag + ".zip"));
        }

        // ---------------- 弹层骨架
        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        // 稿：白卡，顶两角 30dp、直角落地，外面一圈 1px 淡紫
        float r30 = Ui.dp(a, 30);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadii(new float[]{r30, r30, r30, r30, 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), 0xFFECE6FF);
        card.setBackground(bg);

        // 把手
        View handle = new View(a);
        GradientDrawable hg = new GradientDrawable();
        hg.setShape(GradientDrawable.RECTANGLE);
        hg.setCornerRadius(Ui.dp(a, 99));
        hg.setColor(0xFFDDD5F5);
        handle.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = Ui.dp(a, 10);
        hlp.bottomMargin = Ui.dp(a, 4);
        card.addView(handle, hlp);

        // 标题行：19sp 标题 + 12sp 副行 + 30dp 圆 ✕
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.TOP);
        head.setPadding(Ui.dp(a, 20), Ui.dp(a, 6), Ui.dp(a, 20), Ui.dp(a, 12));
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(titles);

        TextView title = new TextView(a);
        title.setText("复制 / 打开链接");
        title.setTextSize(19f);
        title.setLetterSpacing(-0.01f);
        title.setTextColor(0xFF1B1630);
        title.getPaint().setFakeBoldText(true);
        title.setIncludeFontPadding(false);
        titles.addView(title);

        TextView sub = new TextView(a);
        String namePart = TextUtils.isEmpty(repo.name) ? shortName(full) : repo.name;
        sub.setText(namePart + (TextUtils.isEmpty(tag) ? "" : " " + tag) + " · 选择资源操作");
        sub.setTextSize(12f);
        sub.setTextColor(0xFF7E7694);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(a, 3), 0, 0);
        titles.addView(sub);

        TextView closeX = new TextView(a);
        closeX.setText("✕");
        closeX.setTextSize(14f);
        closeX.setGravity(Gravity.CENTER);
        closeX.setIncludeFontPadding(false);
        closeX.setTextColor(0xFF6F6590);
        GradientDrawable cb = new GradientDrawable();
        cb.setShape(GradientDrawable.OVAL);
        cb.setColor(0xFFF4F1FF);
        closeX.setBackground(cb);
        LinearLayout.LayoutParams cxlp = new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30));
        cxlp.leftMargin = Ui.dp(a, 10);
        head.addView(closeX, cxlp);
        closeX.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 列表（可滚，最多撑到 86% 屏高再滚）
        ScrollView sc = new ScrollView(a);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 14), Ui.dp(a, 10));
        sc.addView(content, new ScrollView.LayoutParams(-1, -2));
        card.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        if (!quick.isEmpty()) {
            content.addView(groupLabel(a, "快速前往"));
            for (Row r : quick) content.addView(item(a, r, d, true));
        }
        if (!files.isEmpty()) {
            View gap = new View(a);
            gap.setLayoutParams(new LinearLayout.LayoutParams(1, Ui.dp(a, 2)));
            content.addView(gap);
            content.addView(groupLabel(a, "构建产物与文件"));
            for (Row r : files) content.addView(item(a, r, d, false));
        } else {
            // 只拿到仓库、还没取到 Release：说清楚，别让人以为丢了
            TextView none = new TextView(a);
            none.setText("这条资源还没读到版本文件，只能拿页面链接。点商店里那条资源刷新一下再进来看。");
            none.setTextSize(11.5f);
            none.setTextColor(0xFF7B7391);
            none.setLineSpacing(Ui.dp(a, 3), 1f);
            none.setPadding(Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 6));
            content.addView(none);
        }

        // 底部：关闭 96dp + 浏览器打开占满
        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 18));
        GradientDrawable fg = new GradientDrawable();
        fg.setShape(GradientDrawable.RECTANGLE);
        fg.setColor(0xFFFFFFFF);
        foot.setBackground(fg);
        card.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        TextView closeBtn = new TextView(a);
        closeBtn.setText("关闭");
        closeBtn.setTextSize(13.5f);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setIncludeFontPadding(false);
        closeBtn.setTextColor(0xFF6E6690);
        closeBtn.getPaint().setFakeBoldText(true);
        closeBtn.setBackground(round(14f, 0xFFF6F4FC, Math.max(1, Ui.dp(a, 1)), 0xFFE8E3F7));
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(Ui.dp(a, 96), Ui.dp(a, 44));
        cblp.rightMargin = Ui.dp(a, 10);
        foot.addView(closeBtn, cblp);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        TextView openBtn = new TextView(a);
        openBtn.setText("🌐 用浏览器打开资源页");
        openBtn.setTextSize(13.5f);
        openBtn.setGravity(Gravity.CENTER);
        openBtn.setIncludeFontPadding(false);
        openBtn.setTextColor(Color.WHITE);
        openBtn.getPaint().setFakeBoldText(true);
        openBtn.setBackground(Ui.gradient(a, 14f, 0xFF7C5CFF, 0xFF9C7DFF));
        Ui.elev(openBtn, 3);
        foot.addView(openBtn, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBrowser(a, repoUrl);
            }
        });

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            lp.gravity = Gravity.BOTTOM;
            int margin = Ui.dp(a, 10);
            lp.width = a.getResources().getDisplayMetrics().widthPixels - margin * 2;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    /** 组标题：11.5sp 粗灰，字距略松。 */
    private static View groupLabel(Activity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setLetterSpacing(0.04f);
        t.setTextColor(0xFF8F87A8);
        t.getPaint().setFakeBoldText(true);
        t.setIncludeFontPadding(false);
        t.setPadding(Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 2));
        return t;
    }

    /** 一行：色块图标 + 标题/副行 +（文件行：大小）/（快速前往：小复制键）+ › */
    private static View item(final Activity a, final Row r, final Dialog d, final boolean copyMini) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(16f, 0xFFFAF9FF, Math.max(1, Ui.dp(a, 1)), 0xFFECE7FC));
        row.setPadding(Ui.dp(a, 11), Ui.dp(a, 11), Ui.dp(a, 12), Ui.dp(a, 11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 8);
        row.setLayoutParams(lp);
        Anim.press(row, 0.99f);

        TextView icon = new TextView(a);
        icon.setText(r.icon);
        icon.setTextSize("APK".equals(r.icon) || "ZIP".equals(r.icon) || "SRC".equals(r.icon) ? 11f : 13f);
        icon.setGravity(Gravity.CENTER);
        icon.setIncludeFontPadding(false);
        icon.getPaint().setFakeBoldText(true);
        icon.setTextColor(badgeText(r.badge));
        GradientDrawable ig = new GradientDrawable();
        ig.setShape(GradientDrawable.RECTANGLE);
        ig.setCornerRadius(Ui.dp(a, 12));
        ig.setColor(badgeFill(r.badge));
        icon.setBackground(ig);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 38));
        ilp.rightMargin = Ui.dp(a, 12);
        row.addView(icon, ilp);

        LinearLayout textBox = new LinearLayout(a);
        textBox.setOrientation(LinearLayout.VERTICAL);
        textBox.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(textBox);

        TextView t = new TextView(a);
        t.setText(r.title);
        t.setTextSize(urlLike(r.title) ? 13.5f : 14.5f);
        t.setTextColor(urlLike(r.title) ? 0xFF241D3D : 0xFF1B1630);
        t.getPaint().setFakeBoldText(true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        textBox.addView(t);

        TextView desc = new TextView(a);
        desc.setText(r.desc == null ? "" : r.desc);
        desc.setTextSize(12f);
        desc.setTextColor(0xFF7B7391);
        desc.setSingleLine(true);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        desc.setPadding(0, Ui.dp(a, 2), 0, 0);
        textBox.addView(desc);

        // 文件行的大小胶囊
        if (!TextUtils.isEmpty(r.size)) {
            TextView size = new TextView(a);
            size.setText(r.size);
            size.setTextSize(11f);
            size.setSingleLine(true);
            size.setIncludeFontPadding(false);
            size.getPaint().setFakeBoldText(true);
            size.setTextColor(0xFF6C5E96);
            size.setBackground(round(6f, 0xFFEEE9FC, 0, 0));
            size.setPadding(Ui.dp(a, 7), Ui.dp(a, 2), Ui.dp(a, 7), Ui.dp(a, 2));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
            slp.leftMargin = Ui.dp(a, 6);
            row.addView(size, slp);
        }

        if (copyMini) {
            TextView cp = new TextView(a);
            cp.setText("复制");
            cp.setTextSize(12f);
            cp.setGravity(Gravity.CENTER);
            cp.setIncludeFontPadding(false);
            cp.getPaint().setFakeBoldText(true);
            cp.setTextColor(0xFF6C4DFF);
            cp.setBackground(round(9f, 0xFFF1EDFF, 0, 0));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28));
            plp.leftMargin = Ui.dp(a, 8);
            row.addView(cp, plp);
            cp.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    copy(a, r.value);
                }
            });
        }

        TextView arrow = new TextView(a);
        arrow.setText("›");
        arrow.setTextSize(15f);
        arrow.setGravity(Gravity.CENTER);
        arrow.setIncludeFontPadding(false);
        arrow.setTextColor(0xFFA49DBB);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.leftMargin = Ui.dp(a, 6);
        row.addView(arrow, alp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 整行点 = 复制这一条链接（文件行也一样，复制的是直链）
                copy(a, r.value);
            }
        });
        return row;
    }

    /** 标题像 URL / 文件名时用小一号字重（稿里的 .file-name 与 .item-title 是两种字号）。 */
    private static boolean urlLike(String s) {
        if (s == null) return false;
        String t = s.toLowerCase();
        return t.endsWith(".apk") || t.endsWith(".zip") || t.endsWith(".json")
                || t.endsWith(".ipa") || t.endsWith(".txt") || t.endsWith(".md");
    }

    private static int badgeFill(int b) {
        switch (b) {
            case 1:
                return 0xFFE7F8EE;
            case 2:
                return 0xFFE8F3FF;
            case 3:
                return 0xFFFFF4E2;
            case 4:
                return 0xFFFFEBF3;
            default:
                return 0xFFEFEAFF;
        }
    }

    private static int badgeText(int b) {
        switch (b) {
            case 1:
                return 0xFF16864A;
            case 2:
                return 0xFF1D6FD8;
            case 3:
                return 0xFFC47208;
            case 4:
                return 0xFFC83E7A;
            default:
                return 0xFF6C4DFF;
        }
    }

    /** 文件类型的中文说法（跟稿里「文件 1 · Android 安装包」同一口径）。 */
    private static String kindText(String kind) {
        if ("APK".equalsIgnoreCase(kind)) return "Android 安装包";
        if ("ZIP".equalsIgnoreCase(kind)) return "压缩包";
        if ("IPA".equalsIgnoreCase(kind)) return "iOS 安装包";
        if ("TXT".equalsIgnoreCase(kind) || "MD".equalsIgnoreCase(kind)) return "说明文档";
        if ("JSON".equalsIgnoreCase(kind)) return "更新清单文档";
        return TextUtils.isEmpty(kind) ? "附件" : kind + " 文件";
    }

    private static GradientDrawable round(float r, int fill, int strokeW, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(r);
        g.setColor(fill);
        if (strokeW > 0 && stroke != 0) g.setStroke(strokeW, stroke);
        return g;
    }

    private static void copy(Activity a, String text) {
        if (TextUtils.isEmpty(text)) {
            Tip.show(a, "这一项没有链接");
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("xunliu-link", text));
            Tip.show(a, "已复制 · " + brief(text));
        } catch (Throwable e) {
            Tip.show(a, "复制失败", true);
        }
    }

    private static String brief(String url) {
        String u = url.replace("https://", "").replace("http://", "");
        return u.length() > 42 ? u.substring(0, 42) + "…" : u;
    }

    private static void openBrowser(Activity a, String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable e) {
            Tip.show(a, "没有可用的浏览器", true);
        }
    }

    private static String shortName(String full) {
        if (full == null) return "";
        int i = full.indexOf('/');
        return i >= 0 && i + 1 < full.length() ? full.substring(i + 1) : full;
    }
}
