package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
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
 * 「手动指定本机已安装的应用」选择器：带搜索框，能按应用名 / 包名快速筛。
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
     * @param repoName 仓库名（标题里用）
     * @param boundPkg 当前已绑定的包名（空 = 没绑定）；非空时给一个「恢复自动识别」
     * @param onPick    选中的应用包名（已写入绑定，调用方只需刷新列表）
     * @param onUnbind  解绑（null = 不显示该入口）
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

        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(a, Ui.R_CARD));
        int p = Ui.dp(a, 16);
        wrap.setPadding(p, Ui.dp(a, 14), p, Ui.dp(a, 12));

        // ---------- 标题
        TextView title = new TextView(a);
        title.setText("选择本机的 " + repoName);
        title.setTextSize(15f);
        title.setTextColor(Ui.textPrimary(a));
        title.getPaint().setFakeBoldText(true);
        wrap.addView(title);

        TextView sub = new TextView(a);
        sub.setText("自动识别没对上时用这个：输入应用名或包名找人，选完以后都按这个包名比版本");
        sub.setTextSize(11.5f);
        sub.setTextColor(Ui.textSecondary(a));
        sub.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 10));
        wrap.addView(sub);

        // ---------- 搜索框
        final EditText search = new EditText(a);
        search.setHint("搜索应用名 / 包名");
        search.setHintTextColor(Ui.textHint(a));
        search.setTextColor(Ui.textPrimary(a));
        search.setTextSize(13f);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setBackground(Ui.subtle(a, Ui.R_BTN));
        search.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        wrap.addView(search, new LinearLayout.LayoutParams(-1, -2));

        // ---------- 计数
        final TextView count = new TextView(a);
        count.setTextSize(10.5f);
        count.setTextColor(Ui.textHint(a));
        count.setPadding(Ui.dp(a, 2), Ui.dp(a, 8), 0, Ui.dp(a, 4));
        wrap.addView(count);

        // ---------- 列表
        final ScrollView scroll = new ScrollView(a);
        final LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1f);
        wrap.addView(scroll, slp);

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
                    rows.addView(row(a, app, boundPkg, new View.OnClickListener() {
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
                    empty.setTextColor(Ui.textSecondary(a));
                    empty.setPadding(Ui.dp(a, 4), Ui.dp(a, 16), 0, 0);
                    rows.addView(empty);
                }
                count.setText(matched > shown
                        ? "匹配 " + matched + " 个，只列前 " + shown + " 个，输入关键词继续缩小"
                        : "匹配 " + matched + " 个");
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

        // ---------- 底部动作：恢复自动识别 / 取消关注 / 关闭
        LinearLayout acts = new LinearLayout(a);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setGravity(Gravity.CENTER_VERTICAL);
        acts.setPadding(0, Ui.dp(a, 10), 0, 0);

        if (!TextUtils.isEmpty(boundPkg) && onUnbind != null) {
            TextView un = pill(a, "恢复自动识别", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        PkgIndex.remove(a, full);
                        Detect.invalidate();
                    } catch (Throwable ignored) {
                    }
                    d.dismiss();
                    onUnbind.run();
                }
            });
            acts.addView(un);
        }
        if (onUnfollow != null) {
            TextView off = pill(a, "取消关注", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    onUnfollow.run();
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
            olp.leftMargin = Ui.dp(a, 8);
            acts.addView(off, olp);
        }

        View spacer = new View(a);
        acts.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        acts.addView(pill(a, "关闭", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        }));
        wrap.addView(acts);

        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int w = Math.min(Ui.dp(a, 380),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 40));
            d.getWindow().setLayout(w, (int) (a.getResources().getDisplayMetrics().heightPixels * 0.72f));
        }
        Ui.showSafe(d);
    }

    /** 一行应用：名字 + 版本，第二行包名；已绑定的那条右侧标「当前绑定」。 */
    private static View row(Activity a, final Detect.App app, String boundPkg,
                            View.OnClickListener click) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        r.setOnClickListener(click);
        Anim.press(r, 0.99f);

        TextView letter = new TextView(a);
        String label = TextUtils.isEmpty(app.label) ? app.pkg : app.label;
        letter.setText(label.substring(0, 1).toUpperCase(Locale.US));
        letter.setTextSize(13f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        int sz = Ui.dp(a, 34);
        letter.setBackground(Ui.gradient(a, Ui.R_BTN, 0xFF7BA7F5, 0xFF5B8DEF));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(sz, sz);
        llp.rightMargin = Ui.dp(a, 10);
        r.addView(letter, llp);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));

        TextView name = new TextView(a);
        name.setText(label + (TextUtils.isEmpty(app.ver) ? "" : "  v" + app.ver));
        name.setTextSize(13f);
        name.setTextColor(Ui.textPrimary(a));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        TextView pkg = new TextView(a);
        pkg.setText(app.pkg);
        pkg.setTextSize(10.5f);
        pkg.setTextColor(Ui.textHint(a));
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(pkg);

        r.addView(col);

        if (!TextUtils.isEmpty(boundPkg) && boundPkg.equals(app.pkg)) {
            TextView cur = new TextView(a);
            cur.setText("当前绑定");
            cur.setTextSize(10f);
            cur.setTextColor(0xFF16803C);
            cur.setPadding(Ui.dp(a, 8), Ui.dp(a, 3), Ui.dp(a, 8), Ui.dp(a, 3));
            cur.setBackground(Ui.solid(a, Ui.R_BTN, 0x1422C55E));
            r.addView(cur);
        }
        return r;
    }

    /** 底部胶囊按钮。 */
    private static TextView pill(Activity a, String text, boolean primary, View.OnClickListener click) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(12f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
        t.setTextColor(primary ? 0xFFFFFFFF : Ui.textSecondary(a));
        t.setBackground(primary
                ? Ui.solid(a, Ui.R_BTN, 0xFF3B7BF6)
                : Ui.subtle(a, Ui.R_BTN));
        t.setOnClickListener(click);
        return t;
    }

}
