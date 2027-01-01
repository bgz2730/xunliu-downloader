package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 「手动指定本机已安装的应用」选择器。
 *
 * 2.30.220 照稿重做：底部弹层，顶两角 28dp，头部 18sp 标题 + 12sp 说明 + 1px 分隔；
 * 42dp 搜索框；行改 14dp 圆角小卡（选中的那条浅紫底 + 紫边 + 右侧 ✓）；
 * 底部两枚 44dp 按钮（浅紫副钮 + 蓝紫渐变主钮）。
 *
 * 为什么要有它：关注列表里常出现「作者仓库叫 X，本机装的应用叫 Y」的情况，自动识别对不上，
 * 以前只能在长按菜单里翻一长串应用（几十上百个，只按名字排），找起来很费劲。
 * 现在长按没匹配上的仓库直接弹这个，输入两个字就能定位；选完按包名精确比版本。
 *
 * 只列第三方应用（系统应用对不上号），按名字排；一行显示「应用名 v版本 / 包名」。
 */
final class PickAppSheet {

    /** 一次最多铺多少行：几百个应用全塞进来会卡，超出的用搜索继续缩小。 */
    private static final int MAX_ROWS = 60;

    private PickAppSheet() {
    }

    /**
     * @param repoName   仓库名（标题里用）
     * @param boundPkg   当前已绑定的包名（空 = 没绑定）
     * @param onPicked   选中的应用包名（已写入绑定，调用方只需刷新列表）
     * @param onUnbind   解绑（null = 不显示该入口）
     * @param onUnfollow 取消关注（null = 不显示该入口）
     */
    static void show(final Activity a, final String full, String repoName, final String boundPkg,
                     final Runnable onPicked, final Runnable onUnbind, final Runnable onUnfollow) {
        if (a == null || a.isFinishing()) return;

        List<Detect.App> all = new ArrayList<>();
        try {
            for (Detect.App app : Detect.apps(a)) {
                if (app == null || app.system) continue;
                all.add(app);
            }
        } catch (Throwable ignored) {
        }
        if (all.isEmpty()) {
            Tip.show(a, "读不到已安装应用，请先给「查询已安装应用」权限", true);
            return;
        }
        Collections.sort(all, new Comparator<Detect.App>() {
            @Override
            public int compare(Detect.App x, Detect.App y) {
                String lx = TextUtils.isEmpty(x.label) ? x.pkg : x.label;
                String ly = TextUtils.isEmpty(y.label) ? y.pkg : y.label;
                return lx.compareToIgnoreCase(ly);
            }
        });
        final List<Detect.App> apps = all;

        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        // 稿 .picker-sheet：白底，顶两角 28dp、直角落地，外面一圈 1px 淡紫
        float r28 = Ui.dp(a, 28);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadii(new float[]{r28, r28, r28, r28, 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), 0xFFECE6FF);
        sheet.setBackground(bg);
        sheet.setClipToOutline(true);

        // ---------- 头部（稿 .picker-header：8/18/10 + 1px 分隔）
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(Ui.dp(a, 18), Ui.dp(a, 8), Ui.dp(a, 18), Ui.dp(a, 10));
        sheet.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.TOP);
        head.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(a);
        title.setText("选择本机的 " + (TextUtils.isEmpty(repoName) ? "应用" : repoName));
        title.setTextSize(18f);
        title.setTextColor(0xFF1B1630);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(14f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.setTextColor(0xFF6E6590);
        GradientDrawable xb = new GradientDrawable();
        xb.setShape(GradientDrawable.OVAL);
        xb.setColor(0xFFF4F1FF);
        x.setBackground(xb);
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30));
        xlp.leftMargin = Ui.dp(a, 8);
        titleRow.addView(x, xlp);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        TextView sub = new TextView(a);
        sub.setText("自动识别没对上时用这个：输入应用名或包名找人，选完以后都按这个包名比版本");
        sub.setTextSize(12f);
        sub.setTextColor(0xFF7D7594);
        sub.setLineSpacing(Ui.dp(a, 1), 1.45f);
        sub.setPadding(0, Ui.dp(a, 4), 0, 0);
        head.addView(sub);

        View headLine = new View(a);
        headLine.setBackgroundColor(0xFFF2EFFA);
        sheet.addView(headLine, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));

        // ---------- 搜索框（稿 .search-box：42dp、14dp 圆角、#F5F3FB、1.5px #E4DDF8）
        LinearLayout searchBox = new LinearLayout(a);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setShape(GradientDrawable.RECTANGLE);
        sbg.setCornerRadius(Ui.dp(a, 14));
        sbg.setColor(0xFFF5F3FB);
        sbg.setStroke(Math.max(1, Ui.dp(a, 1.5f)), 0xFFE4DDF8);
        searchBox.setBackground(sbg);
        searchBox.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 42));
        sblp.topMargin = Ui.dp(a, 12);
        sblp.leftMargin = Ui.dp(a, 16);
        sblp.rightMargin = Ui.dp(a, 16);
        sheet.addView(searchBox, sblp);

        TextView icon = new TextView(a);
        icon.setText("🔍");
        icon.setTextSize(13f);
        icon.setIncludeFontPadding(false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, -2);
        ilp.rightMargin = Ui.dp(a, 8);
        searchBox.addView(icon, ilp);

        final EditText search = new EditText(a);
        search.setHint("搜索应用名 / 包名");
        search.setHintTextColor(0xFF7A7292);
        search.setTextColor(0xFF1B1630);
        search.setTextSize(13.5f);
        search.setSingleLine(true);
        search.setIncludeFontPadding(false);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setBackgroundColor(0x00000000);
        search.setPadding(0, 0, 0, 0);
        searchBox.addView(search, new LinearLayout.LayoutParams(0, -2, 1f));

        // ---------- 计数（稿 .match-tip）
        final TextView count = new TextView(a);
        count.setTextSize(11.5f);
        count.setTextColor(0xFF928AAB);
        count.setPadding(Ui.dp(a, 18), Ui.dp(a, 2), Ui.dp(a, 18), Ui.dp(a, 8));
        sheet.addView(count);

        // ---------- 列表（稿 .app-list：0/14/10，gap 6）
        final ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 14), Ui.dp(a, 10));
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        final Runnable paint = new Runnable() {
            @Override
            public void run() {
                String kw = search.getText() == null ? "" : search.getText().toString()
                        .trim().toLowerCase(Locale.US);
                rows.removeAllViews();
                int shown = 0, matched = 0;
                for (final Detect.App app : apps) {
                    String label = TextUtils.isEmpty(app.label) ? app.pkg : app.label;
                    if (!kw.isEmpty()
                            && !label.toLowerCase(Locale.US).contains(kw)
                            && !app.pkg.toLowerCase(Locale.US).contains(kw)) {
                        continue;
                    }
                    matched++;
                    if (shown >= MAX_ROWS) continue;
                    shown++;
                    rows.addView(row(a, app, boundPkg, shown, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            try {
                                Follows.bind(a, full, app.pkg);
                            } catch (Throwable ignored) {
                            }
                            Tip.show(a, "已绑定 " + (TextUtils.isEmpty(app.label) ? app.pkg : app.label)
                                    + "，以后按这个包名检查");
                            d.dismiss();
                            if (onPicked != null) onPicked.run();
                        }
                    }));
                }
                if (matched == 0) {
                    TextView empty = new TextView(a);
                    empty.setText("没有匹配的应用。换个关键词，或者确认这是别的手机上的包。");
                    empty.setTextSize(12f);
                    empty.setTextColor(0xFF7D7594);
                    empty.setPadding(Ui.dp(a, 4), Ui.dp(a, 16), 0, 0);
                    rows.addView(empty);
                }
                count.setText(matched > shown
                        ? "匹配 " + matched + " 个，只列前 " + shown + " 个，输入关键词继续缩小"
                        : "匹配 " + matched + " 个 · 点一行就绑这个包名");
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a2) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                paint.run();
            }
        });
        paint.run();

        // ---------- 底部（稿 .picker-footer：浅紫副钮 104dp + 渐变主钮）
        View footLine = new View(a);
        footLine.setBackgroundColor(0xFFF2EFFA);
        sheet.addView(footLine, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));

        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 16));
        sheet.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        TextView ghost = new TextView(a);
        ghost.setText("关闭");
        ghost.setTextSize(13.5f);
        ghost.setGravity(Gravity.CENTER);
        ghost.setIncludeFontPadding(false);
        ghost.getPaint().setFakeBoldText(true);
        ghost.setTextColor(0xFF655D82);
        GradientDrawable gbg = new GradientDrawable();
        gbg.setShape(GradientDrawable.RECTANGLE);
        gbg.setCornerRadius(Ui.dp(a, 14));
        gbg.setColor(0xFFF5F3FC);
        gbg.setStroke(Math.max(1, Ui.dp(a, 1)), 0xFFE5DFF7);
        ghost.setBackground(gbg);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.dp(a, 104), Ui.dp(a, 44));
        glp.rightMargin = Ui.dp(a, 10);
        foot.addView(ghost, glp);
        ghost.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 主钮：有绑定就「恢复自动识别」，否则有关注动作就「取消关注」，都没有就重新扫一次
        String mainText;
        int mainKind;   // 0 解绑 1 取消关注 2 重新扫描
        if (!TextUtils.isEmpty(boundPkg) && onUnbind != null) {
            mainText = "恢复自动识别";
            mainKind = 0;
        } else if (onUnfollow != null) {
            mainText = "取消关注";
            mainKind = 1;
        } else {
            mainText = "重新扫描本机";
            mainKind = 2;
        }
        final int kind = mainKind;
        TextView main = new TextView(a);
        main.setText(mainText);
        main.setTextSize(14f);
        main.setGravity(Gravity.CENTER);
        main.setIncludeFontPadding(false);
        main.getPaint().setFakeBoldText(true);
        main.setTextColor(0xFFFFFFFF);
        main.setBackground(Ui.gradient(a, 14f, 0xFF5A8CFF, 0xFF7C5CFF));
        Ui.elev(main, 3);
        foot.addView(main, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));
        main.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (kind == 0) {
                    try {
                        PkgIndex.remove(a, full);
                        Detect.invalidate();
                    } catch (Throwable ignored) {
                    }
                    d.dismiss();
                    if (onUnbind != null) onUnbind.run();
                } else if (kind == 1) {
                    d.dismiss();
                    if (onUnfollow != null) onUnfollow.run();
                } else {
                    try {
                        Detect.invalidate();
                    } catch (Throwable ignored) {
                    }
                    d.dismiss();
                    Tip.show(a, "已重新扫描本机应用");
                }
            }
        });

        d.setContentView(sheet);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.5f;
            lp.gravity = Gravity.BOTTOM;
            int m = Ui.dp(a, 10);
            lp.width = a.getResources().getDisplayMetrics().widthPixels - m * 2;
            lp.height = (int) (Ui.usableHeight(a) * 0.82f);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    /**
     * 一行应用（稿 .app-row）：36dp 渐变方角图标 + 名字 + 版本胶囊，第二行包名。
     * 已绑定的那条走 selected 样式：浅紫底 + 紫边 + 右侧 ✓。
     */
    private static View row(Activity a, final Detect.App app, String boundPkg, int index,
                            View.OnClickListener click) {
        boolean selected = !TextUtils.isEmpty(boundPkg) && boundPkg.equals(app.pkg);

        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, 14));
        bg.setColor(selected ? 0xFFF1ECFF : 0xFFFAF9FF);
        bg.setStroke(Math.max(1, Ui.dp(a, 1)),
                selected ? 0xFFCFC1FF : 0x00000000);
        r.setBackground(bg);
        r.setPadding(Ui.dp(a, 10), Ui.dp(a, 9), Ui.dp(a, 10), Ui.dp(a, 9));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.dp(a, 6);
        r.setLayoutParams(rlp);
        r.setOnClickListener(click);
        Anim.press(r, 0.99f);

        TextView ico = new TextView(a);
        String label = TextUtils.isEmpty(app.label) ? app.pkg : app.label;
        ico.setText(label.substring(0, 1).toUpperCase(Locale.US));
        ico.setTextSize(15f);
        ico.setIncludeFontPadding(false);
        ico.setTextColor(0xFFFFFFFF);
        ico.getPaint().setFakeBoldText(true);
        ico.setGravity(Gravity.CENTER);
        // 稿里三套渐变轮流上色（蓝 / 紫 / 绿）
        int from, to;
        int mod = index % 3;
        if (mod == 1) {
            from = 0xFF9B7EFF;
            to = 0xFF7C5CFF;
        } else if (mod == 2) {
            from = 0xFF42C98B;
            to = 0xFF1EA86B;
        } else {
            from = 0xFF6FA8FF;
            to = 0xFF4D7FFF;
        }
        ico.setBackground(Ui.gradient(a, 11f, from, to));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36));
        ilp.rightMargin = Ui.dp(a, 11);
        r.addView(ico, ilp);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(col);

        LinearLayout nameLine = new LinearLayout(a);
        nameLine.setOrientation(LinearLayout.HORIZONTAL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(nameLine, new LinearLayout.LayoutParams(-1, -2));

        TextView name = new TextView(a);
        name.setText(label);
        name.setTextSize(14f);
        name.setIncludeFontPadding(false);
        name.setTextColor(0xFF1B1630);
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        nameLine.addView(name, nlp);

        if (!TextUtils.isEmpty(app.ver)) {
            TextView ver = new TextView(a);
            ver.setText("v" + app.ver);
            ver.setTextSize(11f);
            ver.setIncludeFontPadding(false);
            ver.setSingleLine(true);
            ver.getPaint().setFakeBoldText(true);
            ver.setTextColor(0xFF6C4DFF);
            GradientDrawable vbg = new GradientDrawable();
            vbg.setShape(GradientDrawable.RECTANGLE);
            vbg.setCornerRadius(Ui.dp(a, 6));
            vbg.setColor(0xFFEFEAFF);
            ver.setBackground(vbg);
            ver.setPadding(Ui.dp(a, 6), Ui.dp(a, 1), Ui.dp(a, 6), Ui.dp(a, 1));
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
            vlp.leftMargin = Ui.dp(a, 6);
            nameLine.addView(ver, vlp);
        }

        TextView pkg = new TextView(a);
        pkg.setText(app.pkg);
        pkg.setTextSize(11.5f);
        pkg.setTextColor(0xFF877F9D);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.END);
        pkg.setPadding(0, Ui.dp(a, 2), 0, 0);
        col.addView(pkg);

        if (selected) {
            TextView tick = new TextView(a);
            tick.setText("✓");
            tick.setTextSize(16f);
            tick.setIncludeFontPadding(false);
            tick.getPaint().setFakeBoldText(true);
            tick.setTextColor(0xFF6C4DFF);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = Ui.dp(a, 8);
            r.addView(tick, tlp);
        }
        return r;
    }
}
