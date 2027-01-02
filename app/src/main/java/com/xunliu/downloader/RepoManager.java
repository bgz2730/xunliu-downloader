package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * 「我的 GitHub」里那些要动手的事：建仓库、翻文件、新建 / 上传 / 查看 / 删除文件、删仓库。
 * 全用官方 Contents API，一次点击直达，不跳浏览器。
 */
final class RepoManager {

    private RepoManager() {
    }

    /**
     * 通用弹窗外壳（2.30.442 统一成标准居中大圆角白卡，跟切换账号 / 新建仓库 / 文件管理同款）：
     * 居中 324dp、24dp 圆角、顶白→底 #F9FBFF 渐变、1dp 白描边、elev 10、padding 12/16/14，
     * 顶部 36×4 #DBE3EF 把手，locked=true 自己钉 Gravity.CENTER、压暗 0.42，160ms 轻弹入场。
     * 新建文件、删仓库确认、权限说明、文件查看都走这里。
     */
    private static Dialog dialog(final Activity a, View content) {
        final boolean dark = Ui.isDark(a);
        final SheetDialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.locked = true;
        d.setCanceledOnTouchOutside(true);

        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 14));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{0xFF1D2229, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
        bg.setCornerRadius(Ui.dp(a, 24));
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x26FFFFFF : 0xEBFFFFFF);
        wrap.setBackground(bg);
        wrap.setClipToOutline(true);
        Ui.elev(wrap, 10);

        View handle = new View(a);
        android.graphics.drawable.GradientDrawable hb = new android.graphics.drawable.GradientDrawable();
        hb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(a, 99));
        hb.setColor(dark ? 0xFF2E3846 : 0xFFDBE3EF);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 10);
        wrap.addView(handle, hlp);

        wrap.addView(content);

        wrap.setAlpha(0f);
        wrap.setScaleX(0.94f);
        wrap.setScaleY(0.94f);
        wrap.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();

        d.setContentView(wrap);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(a, 324),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 24));
            lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dd) {
                openedFor = null;
            }
        });
        Ui.showSafe(d);
        return d;
    }

    private static TextView head(Activity a, String text, String sub) {
        boolean dark = Ui.isDark(a);
        TextView t = new TextView(a);
        if (TextUtils.isEmpty(sub)) {
            t.setText(text);
            t.setTextSize(16f);
            t.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        } else {
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            int a0 = sb.length();
            sb.append(text);
            sb.append("\n");
            int a1 = sb.length();
            sb.append(sub);
            sb.setSpan(new android.text.style.AbsoluteSizeSpan(16, true), a0, a1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), a0, a1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.ForegroundColorSpan(
                            dark ? 0xFFF1F5F9 : 0xFF0F172A), a0, a1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.AbsoluteSizeSpan(11, true), a1, sb.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.ForegroundColorSpan(
                            dark ? 0xFF9BA7B8 : 0xFF64748B), a1, sb.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setText(sb);
        }
        t.getPaint().setFakeBoldText(true);
        t.setLineSpacing(Ui.dp(a, 3), 1.1f);
        t.setPadding(0, 0, 0, Ui.dp(a, 10));
        return t;
    }

    static EditText input(final Activity a, String hint, String value, boolean multiline) {
        final boolean dark = Ui.isDark(a);
        final EditText e = new EditText(a);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setTextSize(12.5f);
        e.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        e.setHintTextColor(dark ? 0xFF6E7A8A : 0xFF94A3B8);
        e.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        e.setMinHeight(Ui.dp(a, multiline ? 96 : 38));
        e.setBackground(editBg(a, dark, false));
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                e.setBackground(editBg(a, dark, has));
            }
        });
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(5);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    /** 2.30.442：输入框底——圆角 12、#F8FAFC 底、#DBE4F0 边；聚焦白底 + #3B82F6 2dp 边。 */
    private static android.graphics.drawable.GradientDrawable editBg(Activity a, boolean dark, boolean focused) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 12));
        g.setColor(focused
                ? (dark ? 0xFF1B2027 : 0xFFFFFFFF)
                : (dark ? 0xFF20252E : 0xFFF8FAFC));
        g.setStroke(Math.max(1, Ui.dp(a, focused ? 2 : 1)),
                focused ? 0xFF3B82F6 : (dark ? 0xFF2E3846 : 0xFFDBE4F0));
        return g;
    }

    static TextView btn(Activity a, String text, boolean primary, View.OnClickListener l) {
        boolean dark = Ui.isDark(a);
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(13.5f);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.getPaint().setFakeBoldText(true);
        b.setMinHeight(Ui.dp(a, 40));
        b.setPadding(Ui.dp(a, 18), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 10));
        if (primary) {
            b.setTextColor(Color.WHITE);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF3B82F6, 0xFF2563EB});
            g.setCornerRadius(Ui.dp(a, 13));
            b.setBackground(g);
            Ui.elev(b, 4);
        } else {
            b.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(Ui.dp(a, 13));
            g.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
            b.setBackground(g);
        }
        Anim.press(b, 0.98f);
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout rowLine(Activity a) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(a, 6), 0, 0);
        return r;
    }

    // ---------------------------------------------------------------- 新建仓库

    /**
     * 新建仓库弹窗（2.30.440 照「新建仓库弹窗设计预览」稿重做，并和切换账号一样改成居中弹窗）：
     * 居中 322dp 白卡 24dp 圆角（padding 12/16/14），顶部 36×4 #DBE3EF 把手；
     * 头部 30dp 浅蓝图标框（书+加号描边图标，stroke 2.2）+「新建仓库」16sp 粗体 + 28dp 圆形 ✕，
     * 副行「名字随意，建好就能直接传文件；描述可留空。」11sp #64748B；
     * 两个字段：标签行（12sp 粗体 #334155 + 必填/选填 10sp #94A3B8）+ 38dp 圆角 12 输入框
     * （#F8FAFC 底、#DBE4F0 边、12.5sp，聚焦白底 + #3B82F6 边）；
     * 私有仓库卡（14dp 圆角 #F8FAFC/#E6EDF7、32dp 锁徽章、42×24 自绘开关 #CBD5E1↔#2563EB）；
     * 底部 40dp 圆角 13 按钮：取消（#F1F5F9 权重 0.85）/ 创建仓库（#3B82F6→#2563EB 渐变权重 1.45）。
     * 窗口 locked=true 自己居中、压暗 0.42，不入实时模糊；动作回调逻辑原样保留。
     */
    static void createRepo(final Activity a) {
        createRepo(a, null);
    }

    /** 2.30.467：补 onCreated 回调 —— 建完仓库「我的 GitHub」页要立刻强刷列表与仓库数。 */
    static void createRepo(final Activity a, final Runnable onCreated) {
        final boolean dark = Ui.isDark(a);
        final SheetDialog d = new SheetDialog(a);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.locked = true;
        d.setCanceledOnTouchOutside(true);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 14));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, 24));
        bg.setColor(dark ? 0xFF1D2229 : 0xFFFFFFFF);
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x26FFFFFF : 0xEBFFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        Ui.elev(card, 10);

        // ---- 顶部拖条 36×4 #DBE3EF ----
        View handle = new View(a);
        android.graphics.drawable.GradientDrawable hb = new android.graphics.drawable.GradientDrawable();
        hb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(a, 99));
        hb.setColor(dark ? 0xFF2E3846 : 0xFFDBE3EF);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 10);
        card.addView(handle, hlp);

        // ---- 头部：图标框 + 标题/副行 + ✕ ----
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(-1, -2);
        hdLp.bottomMargin = Ui.dp(a, 10);
        card.addView(header, hdLp);

        LinearLayout hLeft = new LinearLayout(a);
        hLeft.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(0, -2, 1f);
        header.addView(hLeft, hlLp);

        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        hLeft.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        android.widget.FrameLayout tIcon = new android.widget.FrameLayout(a);
        android.graphics.drawable.GradientDrawable tbg = new android.graphics.drawable.GradientDrawable();
        tbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        tbg.setCornerRadius(Ui.dp(a, 10));
        tbg.setColor(dark ? 0xFF1E3252 : 0xFFEAF2FF);
        tIcon.setBackground(tbg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30));
        ilp.rightMargin = Ui.dp(a, 8);
        titleRow.addView(tIcon, ilp);

        LineIcon bookIcon = new LineIcon(a, LineIcon.BOOK_PLUS, dark ? 0xFF93C5FD : 0xFF2563EB);
        android.widget.FrameLayout.LayoutParams blp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 16), Ui.dp(a, 16));
        blp.gravity = Gravity.CENTER;
        tIcon.addView(bookIcon, blp);

        TextView title = new TextView(a);
        title.setText("新建仓库");
        title.setTextSize(16f);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        titleRow.addView(title);

        TextView sub = new TextView(a);
        sub.setText("名字随意，建好就能直接传文件；描述可留空。");
        sub.setTextSize(11f);
        sub.setIncludeFontPadding(false);
        sub.setLineSpacing(Ui.dp(a, 2), 1.15f);
        sub.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(a, 4);
        hLeft.addView(sub, slp);

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(12f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.getPaint().setFakeBoldText(true);
        x.setTextColor(dark ? 0xFFA8B3C4 : 0xFF64748B);
        android.graphics.drawable.GradientDrawable xb = new android.graphics.drawable.GradientDrawable();
        xb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        xb.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        x.setBackground(xb);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28));
        xlp.leftMargin = Ui.dp(a, 10);
        header.addView(x, xlp);

        // ---- 字段一：仓库名称（必填） ----
        card.addView(labelRow(a, "仓库名称", "必填", dark));
        final EditText name = newInput(a, "仓库名，例如 XunLiu-Test", dark);
        card.addView(name, new LinearLayout.LayoutParams(-1, Ui.dp(a, 38)));

        // ---- 字段二：一句话说明（选填） ----
        LinearLayout.LayoutParams f2 = new LinearLayout.LayoutParams(-1, -2);
        f2.topMargin = Ui.dp(a, 9);
        card.addView(labelRow(a, "一句话说明", "选填", dark), f2);
        final EditText desc = newInput(a, "一句话说明这个仓库装什么", dark);
        card.addView(desc, new LinearLayout.LayoutParams(-1, Ui.dp(a, 38)));

        // ---- 私有仓库卡 + 42×24 自绘开关 ----
        final boolean[] privOn = {false};
        LinearLayout priv = new LinearLayout(a);
        priv.setOrientation(LinearLayout.HORIZONTAL);
        priv.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable pbg =
                new android.graphics.drawable.GradientDrawable();
        pbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        pbg.setCornerRadius(Ui.dp(a, 14));
        pbg.setColor(dark ? 0xFF20252E : 0xFFF8FAFC);
        pbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x1FFFFFFF : 0xFFE6EDF7);
        priv.setBackground(pbg);
        priv.setPadding(Ui.dp(a, 11), Ui.dp(a, 9), Ui.dp(a, 11), Ui.dp(a, 9));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = Ui.dp(a, 10);
        plp.bottomMargin = Ui.dp(a, 12);
        card.addView(priv, plp);

        android.widget.FrameLayout lockBox = new android.widget.FrameLayout(a);
        android.graphics.drawable.GradientDrawable lb = new android.graphics.drawable.GradientDrawable();
        lb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        lb.setCornerRadius(Ui.dp(a, 10));
        lb.setColor(dark ? 0xFF1E3252 : 0xFFEAF2FF);
        lockBox.setBackground(lb);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32));
        llp.rightMargin = Ui.dp(a, 9);
        priv.addView(lockBox, llp);

        LineIcon lockIcon = new LineIcon(a, LineIcon.LOCK, dark ? 0xFF93C5FD : 0xFF2563EB);
        android.widget.FrameLayout.LayoutParams lklp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 16), Ui.dp(a, 16));
        lklp.gravity = Gravity.CENTER;
        lockBox.addView(lockIcon, lklp);

        LinearLayout pt = new LinearLayout(a);
        pt.setOrientation(LinearLayout.VERTICAL);
        priv.addView(pt, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView pn = new TextView(a);
        pn.setText("私有仓库");
        pn.setTextSize(13f);
        pn.setIncludeFontPadding(false);
        pn.getPaint().setFakeBoldText(true);
        pn.setSingleLine(true);
        pn.setTextColor(dark ? 0xFFF1F5F9 : 0xFF1E293B);
        pt.addView(pn);

        TextView pd = new TextView(a);
        pd.setText("只有你自己能看到，不公开源码与 Release");
        pd.setTextSize(10.5f);
        pd.setIncludeFontPadding(false);
        pd.setSingleLine(true);
        pd.setPadding(0, Ui.dp(a, 2), 0, 0);
        pd.setTextColor(dark ? 0xFF8C99AA : 0xFF64748B);
        pt.addView(pd);

        final android.graphics.drawable.GradientDrawable track =
                new android.graphics.drawable.GradientDrawable();
        track.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        track.setCornerRadius(Ui.dp(a, 999));
        track.setColor(dark ? 0xFF3A4250 : 0xFFCBD5E1);
        final android.widget.FrameLayout tg = new android.widget.FrameLayout(a);
        tg.setBackground(track);
        final View knob = new View(a);
        android.graphics.drawable.GradientDrawable kd = new android.graphics.drawable.GradientDrawable();
        kd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        kd.setColor(0xFFFFFFFF);
        knob.setBackground(kd);
        knob.setElevation(Ui.dp(a, 1));
        android.widget.FrameLayout.LayoutParams klp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 18), Ui.dp(a, 18));
        klp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        klp.leftMargin = Ui.dp(a, 3);
        tg.addView(knob, klp);
        tg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                privOn[0] = !privOn[0];
                track.setColor(privOn[0] ? 0xFF2563EB : (dark ? 0xFF3A4250 : 0xFFCBD5E1));
                knob.animate().translationX(Ui.dp(a, privOn[0] ? 18 : 0)).setDuration(180).start();
            }
        });
        priv.addView(tg, new LinearLayout.LayoutParams(Ui.dp(a, 42), Ui.dp(a, 24)));

        // ---- 底部：取消（0.85）+ 创建仓库（1.45，蓝渐变） ----
        LinearLayout acts = new LinearLayout(a);
        acts.setOrientation(LinearLayout.HORIZONTAL);

        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextSize(13.5f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setIncludeFontPadding(false);
        cancel.getPaint().setFakeBoldText(true);
        cancel.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        cbg.setCornerRadius(Ui.dp(a, 13));
        cbg.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        cancel.setBackground(cbg);
        Anim.press(cancel, 0.98f);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        acts.addView(cancel, new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 0.85f));

        final TextView ok = new TextView(a);
        ok.setText("创建仓库");
        ok.setTextSize(13.5f);
        ok.setGravity(Gravity.CENTER);
        ok.setIncludeFontPadding(false);
        ok.getPaint().setFakeBoldText(true);
        ok.setTextColor(0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable obg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFF3B82F6, 0xFF2563EB});
        obg.setCornerRadius(Ui.dp(a, 13));
        ok.setBackground(obg);
        Ui.elev(ok, 4);
        Anim.press(ok, 0.98f);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1.45f);
        olp.leftMargin = Ui.dp(a, 9);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) {
                    Tip.show(a, "先给仓库起个名");
                    return;
                }
                String ds = desc.getText().toString().trim();
                Tip.show(a, "正在创建…");
                GithubApi.createRepo(a, n, privOn[0], ds, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String r, String error) {
                        if (error != null) {
                            Tip.show(a, "创建失败：" + error, true);
                            return;
                        }
                        Tip.show(a, "已创建 " + n);
                        d.dismiss();
                        if (onCreated != null) onCreated.run();
                    }
                });
            }
        });
        acts.addView(ok, olp);
        card.addView(acts, new LinearLayout.LayoutParams(-1, -2));

        // 入场轻弹：0.94 → 1，160ms
        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();

        d.setContentView(card);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(a, 322),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 24));
            lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        Ui.showSafe(d);
        // 键盘弹出时居中弹窗自动上移，别让输入框被挡
        if (w != null) {
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface dg) {
                name.requestFocus();
            }
        });
    }

    /** 字段标签行：左 12sp 粗体 #334155，右「必填 / 选填」10sp #94A3B8。 */
    private static LinearLayout labelRow(Activity a, String label, String opt, boolean dark) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 4);
        row.setLayoutParams(lp);

        TextView l = new TextView(a);
        l.setText(label);
        l.setTextSize(12f);
        l.setIncludeFontPadding(false);
        l.getPaint().setFakeBoldText(true);
        l.setTextColor(dark ? 0xFFC7D2DE : 0xFF334155);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView o = new TextView(a);
        o.setText(opt);
        o.setTextSize(10f);
        o.setIncludeFontPadding(false);
        o.setTextColor(dark ? 0xFF7C8899 : 0xFF94A3B8);
        row.addView(o, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    /** 38dp 圆角 12 输入框：#DBE4F0 边 / #F8FAFC 底 / 12.5sp；聚焦变白底 + #3B82F6 边。 */
    private static EditText newInput(Activity a, String hint, final boolean dark) {
        final EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(dark ? 0xFF6E7A8A : 0xFF94A3B8);
        e.setTextSize(12.5f);
        e.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        e.setSingleLine(true);
        e.setIncludeFontPadding(false);
        e.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        paintNewInput(e, dark, false);
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                paintNewInput(e, dark, has);
            }
        });
        return e;
    }

    private static void paintNewInput(EditText e, boolean dark, boolean focused) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(e.getContext(), 12));
        g.setColor(focused
                ? (dark ? 0xFF1B2027 : 0xFFFFFFFF)
                : (dark ? 0xFF20252E : 0xFFF8FAFC));
        g.setStroke(Math.max(1, Ui.dp(e.getContext(), focused ? 2 : 1)),
                focused ? 0xFF3B82F6 : (dark ? 0xFF2E3846 : 0xFFDBE4F0));
        e.setBackground(g);
    }

    /** 表单小标签：12sp 700 深灰紫。 */
    private static TextView fieldLabel(Activity a, String text, boolean dark) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(12f);
        t.getPaint().setFakeBoldText(true);
        t.setSingleLine(true);
        t.setTextColor(dark ? 0xFFB4ABBF : 0xFF5F577C);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 5);
        t.setLayoutParams(lp);
        return t;
    }

    /** 42dp 输入框：13dp 圆角、1.5px 描边、13.5sp。 */
    /**
     * 2.30.225：照稿的表单输入框 —— 42dp 高、13dp 圆角、1.5px 淡紫边；
     * 聚焦时边变紫、底变白（稿 .input-box / .focused）。
     * 单独一份，不动共用 boxInput（那个还挂在改简介、改名字几个表单上）。
     */
    private static EditText formInput(Activity a, String hint, boolean dark, boolean multi) {
        final EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(dark ? 0xFF6E6590 : 0xFF9A92B2);
        e.setTextSize(13.5f);
        e.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        e.setSingleLine(!multi);
        e.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(a, 42)));
        paintInput(e, dark, false);
        e.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean has) {
                paintInput(e, dark, has);
            }
        });
        return e;
    }

    private static void paintInput(EditText e, boolean dark, boolean focused) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(e.getContext(), 13));
        g.setColor(focused ? (dark ? 0xFF23272F : 0xFFFFFFFF)
                : (dark ? 0xFF23272F : 0xFFF7F5FC));
        g.setStroke(Ui.dp(e.getContext(), 1.5f),
                focused ? 0xFF7C5CFF : (dark ? 0xFF322C46 : 0xFFE4DDF8));
        e.setBackground(g);
    }

    private static EditText boxInput(Activity a, String hint, boolean dark, boolean multi) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(dark ? 0xFF6E6590 : 0xFF9A92B2);
        e.setTextSize(13.5f);
        e.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        e.setSingleLine(!multi);
        e.setBackground(Ui.solid(a, 13f, dark ? 0xFF23272F : 0xFFF7F5FC));
        e.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(a, 42)));
        return e;
    }

    // ---------------------------------------------------------------- 编辑资料

    /**
     * 2.30.467：改资料前先用 /user 拉当前昵称和简介回填。
     * 原来是两个空输入框，点保存会把 GitHub 主页的 name / bio 直接 PATCH 成空串（清空资料）。
     * 顺手把弹窗换成统一居中白卡 CenterSheet（走「令牌管理 / 新建仓库」同款壳）。
     */
    static void editProfile(final Activity a) {
        if (a == null) return;
        Tip.show(a, "正在读取当前资料…");
        GithubApi.profile(a, new GithubApi.Callback<Owner>() {
            @Override
            public void onResult(final Owner me, String error) {
                if (me == null) {
                    Tip.show(a, "读不到当前资料：" + (error == null ? "网络异常" : error), true);
                    return;
                }
                showEditProfile(a, me);
            }
        });
    }

    private static void showEditProfile(final Activity a, final Owner me) {
        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(a, d, "编辑资料",
                "改的是 GitHub 账号上的公开昵称与简介；已回填当前值，保存后立即生效。");
        final EditText name = CenterSheet.input(a, "昵称", me.name == null ? "" : me.name, false);
        card.addView(name, new LinearLayout.LayoutParams(-1, Ui.dp(a, 42)));

        final EditText bio = CenterSheet.input(a, "简介", me.bio == null ? "" : me.bio, true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 96));
        blp.topMargin = Ui.dp(a, 10);
        card.addView(bio, blp);

        LinearLayout acts = new LinearLayout(a);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = Ui.dp(a, 14);
        card.addView(acts, alp);

        TextView cancel = CenterSheet.ghostBtn(a, "取消");
        cancel.setTextSize(13.5f);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        acts.addView(cancel, new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1f));

        View gap = new View(a);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 9), 1));
        acts.addView(gap);

        TextView save = CenterSheet.primaryBtn(a, "保存");
        save.setTextSize(13.5f);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GithubApi.updateProfile(a, name.getText().toString().trim(),
                        bio.getText().toString().trim(), new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                Tip.show(a, error == null ? "资料已更新" : "更新失败：" + error, error != null);
                                if (error == null) d.dismiss();
                            }
                        });
            }
        });
        acts.addView(save, new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1.3f));

        d.setContentView(card);
        CenterSheet.prepare(a, d, card, 0);
        Ui.showSafe(d);
    }

    // ---------------------------------------------------------------- 删仓库（带权限自检）

    /**
     * 仓库长按菜单：看版本资源 / 文件管理 / 复制链接 / 删除仓库。
     * 「我的 GitHub」的仓库列表和文件管理面板都从这里进，删完调 onDeleted 让列表自己刷新。
     */
    static void repoMenu(final Activity a, final Repo repo, final Runnable onDeleted) {
        if (a == null || repo == null) return;
        final String[] items = {"看版本资源", "文件管理", "复制仓库链接", "删除仓库"};
        // 2.30.369：仓库长按菜单换成统一玻璃小窗（原来是系统 AlertDialog）
        MenuSheet.show(a, repo.fullName, null, items, new String[]{
                "版本列表 / 资源下载", "新建、上传、移除仓库文件", "github.com/" + repo.fullName, "会二次确认"},
                new MenuSheet.Pick() {
                    @Override
                    public void onPick(int which) {
                        if (which == 0) {
                            RepoSheet.open(a, repo, null);
                        } else if (which == 1) {
                            openRepo(a, repo);
                        } else if (which == 2) {
                            copy(a, "https://github.com/" + repo.fullName, "仓库链接已复制");
                        } else {
                            deleteWithScopeCheck(a, repo, onDeleted);
                        }
                    }
                });
    }

    /** 复制到剪贴板（菜单里用）。 */
    private static void copy(Activity a, String text, String tip) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    a.getSystemService(Activity.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("xunliu", text));
            Tip.show(a, tip);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 删仓库前先查这个令牌有没有 delete_repo：
     *  · 有（或读不到权限头，比如细粒度令牌）→ 直接走确认流程；
     *  · 明确没有 → 先把「去勾 delete_repo」摆出来，而不是等 GitHub 回一句 403 让人猜。
     */
    static void deleteWithScopeCheck(final Activity a, final Repo repo, final Runnable onDeleted) {
        GithubApi.scopes(a, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String result, final String error) {
                // scopes() 返回 "login|scopes"，回调在线程池线程，必须切回主线程再弹窗
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String scopes = result == null ? "" : result;
                        int bar = scopes.indexOf('|');
                        if (bar >= 0) scopes = scopes.substring(bar + 1);
                        boolean known = error == null && !scopes.trim().isEmpty();
                        boolean ok = !known
                                || scopes.toLowerCase(java.util.Locale.US).contains("delete_repo");
                        if (ok) {
                            confirmDelete(a, repo, onDeleted);
                        } else {
                            scopeDialog(a, repo, scopes, onDeleted);
                        }
                    }
                });
            }
        });
    }

    /** 令牌缺 delete_repo 时的说明框：给一条能走通的路（去设置 / 硬着头皮试）。 */
    private static void scopeDialog(final Activity a, final Repo repo, String scopes,
                                    final Runnable onDeleted) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, "令牌没有删除仓库的权限",
                "当前令牌的权限：" + scopes
                        + "\n\nGitHub 删除仓库要求 delete_repo 权限，不给就一定回 403。"
                        + "\n· 经典令牌：Settings → Developer settings → Personal access tokens，编辑这个令牌勾上 delete_repo；"
                        + "\n· 细粒度令牌：进该仓库 Settings → Administration 勾 Read and write；"
                        + "\n· 别人的仓库、只读协作者没有管理权，也会 403。"));
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "去 GitHub 设置", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
                try {
                    a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/settings/tokens")));
                } catch (Throwable ignored) {
                }
            }
        }));
        box.addView(acts);
        LinearLayout acts2 = rowLine(a);
        acts2.addView(btn(a, "仍然尝试删除", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
                confirmDelete(a, repo, onDeleted);
            }
        }));
        box.addView(acts2);
        holder[0] = dialog(a, box);
    }

    /** 真正删除：一次确认，成功后刷新来源列表。 */
    private static void confirmDelete(final Activity a, final Repo repo, final Runnable onDeleted) {
        confirm(a, "删除仓库 " + repo.fullName + "？",
                "会永久删除这个仓库（含全部文件与 Releases），GitHub 上找不回来。",
                new Runnable() {
                    @Override
                    public void run() {
                        GithubApi.deleteRepo(a, repo.fullName, new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                if (error != null) {
                                    // 403 一律进「体检 + 指路」弹窗：toast 装不下这么多说明，
                                    // 用户只看到「没有权限」会以为是登录没生效（本机令牌能读能传，
                                    // 唯独删仓库要 delete_repo / Administration，这是 GitHub 的硬规则）。
                                    if (error.contains("403") || error.contains("权限")) {
                                        deleteFailDialog(a, repo, error, onDeleted);
                                    } else {
                                        Tip.show(a, "删除失败：" + error, true);
                                    }
                                    return;
                                }
                                Tip.show(a, "已删除 " + repo.fullName);
                                try {
                                    Follows.remove(a, repo.fullName);
                                } catch (Throwable ignored) {
                                }
                                if (onDeleted != null) onDeleted.run();
                            }
                        });
                    }
                });
    }

    /**
     * 删仓库 403 的专门弹窗：先跑一次令牌体检，把「你是谁 / 令牌什么类型 / 有哪些 scope」
     * 摆出来，再给三条能走通的路——不然用户永远以为是「明明登录了还没权限」。
     */
    private static void deleteFailDialog(final Activity a, final Repo repo, final String error,
                                         final Runnable onDeleted) {
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView loading = new TextView(a);
        loading.setText("正在核对这个令牌的权限…");
        loading.setTextSize(12f);
        loading.setTextColor(Ui.textSecondary(a));
        body.addView(loading);
        box.addView(body);
        final Dialog[] holder = new Dialog[1];
        final LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "关闭", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "复制说明", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copy(a, "应用版本 " + AppConfig.VERSION_NAME + "\n仓库 " + repo.fullName
                        + "\n返回：" + error, "说明已复制");
            }
        }));
        acts.addView(btn(a, "去 Token 设置", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(a, "https://github.com/settings/tokens");
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);

        GithubApi.tokenCheck(a, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String result, final String err) {
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        body.removeAllViews();
                        String login = "", scopes = "", kind = "", accepted = "";
                        if (result != null) {
                            String[] p = result.split("\\|", -1);
                            login = p.length > 0 ? p[0] : "";
                            scopes = p.length > 1 ? p[1] : "";
                            kind = p.length > 2 ? p[2] : "";
                            accepted = p.length > 3 ? p[3] : "";
                        }
                        boolean hasDelete = scopes.toLowerCase(java.util.Locale.US).contains("delete_repo");
                        boolean fine = "fine".equals(kind);
                        String fix;
                        if (hasDelete) {
                            fix = "scope 已经够了，那 403 只能是「不是这个仓库的管理员」：\n"
                                    + "· 仓库在别人名下 / 你只是协作者 → 只有 owner 能删；\n"
                                    + "· 仓库已转移到组织，且令牌没有该组织的访问授权 → 组织 Settings → "
                                    + "Third-party Access 里批准这个令牌。";
                        } else if (fine) {
                            fix = "细粒度令牌要单独给权限，步骤：\n"
                                    + "· 打开 Settings → Developer settings → Fine-grained tokens，编辑这个令牌；\n"
                                    + "· Repository access 里把 " + repo.name + " 加进 Selected repositories；\n"
                                    + "· Permissions → Repository permissions → Administration 选 Read and write；\n"
                                    + "· 保存后回这里重试（令牌内容不用换）。";
                        } else {
                            fix = "经典令牌要勾 delete_repo，步骤：\n"
                                    + "· 打开 Settings → Developer settings → Personal access tokens（Tokens (classic)）；\n"
                                    + "· 编辑当前这个令牌，勾上 delete_repo（在 repo 下面那一组）；\n"
                                    + "· 保存后回这里直接重试，不用重新登录。";
                        }
                        String detail = "GitHub 返回：" + error
                                + "\n\n当前登录：" + (login.isEmpty() ? "（读不到，可能令牌无效）" : login)
                                + "\n令牌类型：" + (fine ? "细粒度令牌（fine-grained）" : "经典令牌（classic）")
                                + "\n令牌 scope：" + (scopes.isEmpty() ? "无（细粒度令牌不显示 scope）" : scopes)
                                + (accepted.isEmpty() ? "" : "\n该接口要求的 scope：" + accepted)
                                + "\n\n" + fix;
                        body.addView(head(a,
                                hasDelete ? "令牌有 delete_repo，但还是 403" : "令牌没有删除仓库的权限",
                                detail));
                        LinearLayout again = rowLine(a);
                        again.addView(btn(a, "重新检测并删除", true, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                if (holder[0] != null) holder[0].dismiss();
                                deleteWithScopeCheck(a, repo, onDeleted);
                            }
                        }));
                        body.addView(again);
                    }
                });
            }
        });
    }

    private static void openUrl(Activity a, String url) {
        try {
            a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url)));
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 仓库文件

    private static String openedFor = null;

    /**
     * 仓库文件管理（2.30.441 照「文件管理弹窗设计预览」稿重做，并和切换账号/新建仓库一样改成居中弹窗）：
     * 居中 324dp 白卡 24dp 圆角（padding 12/15/15）、顶部 36×4 #DBE3EF 把手；
     * 仓库胶囊（#EEF4FF 底 #D4E4FF 边 #1D4ED8 字 11sp 粗体 + 13dp 文件夹实心图标）+ 26dp 圆形 ✕；
     * 标题「文件管理」16sp 粗体 + 副行「点文件名可以看内容，长按删掉」；
     * 工具条：「＋ 新建文件」32dp 蓝渐变圆角 10（白字 12sp 粗体）/「删仓库」32dp #FFF1F2 底 #FECDD3 边
     * #E11D48 字 + 垃圾桶图标；文件框 #F8FAFC 底 #E7EEF8 边 15dp 圆角，最高 218dp 可滚；
     * 每行：26dp 圆角 8 图标块（目录 #FEF3C7/#D97706 实心文件夹、文件 #E8F1FF/#2563EB 描边文档）、
     * 12.5sp 半粗文件名、右侧 10.5sp 大小 或「目录」#FEF3C7 胶囊，行间 1dp #EDF2F9 分隔线。
     * 逻辑不变：点目录进入 / 文件看内容，长按删除，删仓库先走 deleteWithScopeCheck。
     */
    static void openRepo(final Activity a, final Repo repo) {
        // 连点两下会叠出两个面板、两套网络请求，看起来就是「卡住点不动」
        if (repo != null && repo.fullName != null && repo.fullName.equals(openedFor)) return;
        openedFor = repo == null ? null : repo.fullName;
        final boolean dark = Ui.isDark(a);
        final SheetDialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.locked = true;
        d.setCanceledOnTouchOutside(true);

        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(a, 15), Ui.dp(a, 12), Ui.dp(a, 15), Ui.dp(a, 15));
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        cbg.setCornerRadius(Ui.dp(a, 24));
        cbg.setColor(dark ? 0xFF1D2229 : 0xFFFFFFFF);
        cbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x26FFFFFF : 0xEBFFFFFF);
        wrap.setBackground(cbg);
        wrap.setClipToOutline(true);
        Ui.elev(wrap, 10);

        // 顶部拖条 36×4 #DBE3EF
        View handle = new View(a);
        android.graphics.drawable.GradientDrawable hb = new android.graphics.drawable.GradientDrawable();
        hb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(a, 99));
        hb.setColor(dark ? 0xFF2E3846 : 0xFFDBE3EF);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 10);
        wrap.addView(handle, hlp);

        // 仓库胶囊 + ✕
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.bottomMargin = Ui.dp(a, 8);
        wrap.addView(bar, blp);

        LinearLayout pill = new LinearLayout(a);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable pbg = new android.graphics.drawable.GradientDrawable();
        pbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        pbg.setCornerRadius(Ui.dp(a, 999));
        pbg.setColor(dark ? 0xFF1E3252 : 0xFFEEF4FF);
        pbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF2C4363 : 0xFFD4E4FF);
        pill.setBackground(pbg);
        pill.setPadding(Ui.dp(a, 9), Ui.dp(a, 4), Ui.dp(a, 9), Ui.dp(a, 4));

        android.widget.FrameLayout fBox = new android.widget.FrameLayout(a);
        LineIcon folderIcon = new LineIcon(a, LineIcon.FOLDER, dark ? 0xFF93C5FD : 0xFF1D4ED8);
        fBox.addView(folderIcon, new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 13), Ui.dp(a, 13)));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(Ui.dp(a, 13), Ui.dp(a, 13));
        flp.rightMargin = Ui.dp(a, 6);
        pill.addView(fBox, flp);

        TextView repoName = new TextView(a);
        repoName.setText(repo.fullName == null ? "" : repo.fullName);
        repoName.setTextSize(11f);
        repoName.setIncludeFontPadding(false);
        repoName.getPaint().setFakeBoldText(true);
        repoName.setSingleLine(true);
        repoName.setEllipsize(TextUtils.TruncateAt.END);
        repoName.setMaxWidth(Ui.dp(a, 210));
        repoName.setTextColor(dark ? 0xFF93C5FD : 0xFF1D4ED8);
        pill.addView(repoName, new LinearLayout.LayoutParams(-2, -2));

        // 用外层容器让胶囊只占自身宽度、右边留白推开 ✕
        android.widget.FrameLayout pillWrap = new android.widget.FrameLayout(a);
        pillWrap.addView(pill);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, -2, 1f);
        pLp.rightMargin = Ui.dp(a, 8);
        bar.addView(pillWrap, pLp);

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(12f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.getPaint().setFakeBoldText(true);
        x.setTextColor(dark ? 0xFFA8B3C4 : 0xFF64748B);
        android.graphics.drawable.GradientDrawable xb = new android.graphics.drawable.GradientDrawable();
        xb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        xb.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        x.setBackground(xb);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        bar.addView(x, new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26)));

        // 标题 + 副行
        TextView title = new TextView(a);
        title.setText("文件管理");
        title.setTextSize(16f);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        wrap.addView(title);

        TextView sub = new TextView(a);
        sub.setText("点文件名可以看内容，长按删掉");
        sub.setTextSize(11f);
        sub.setIncludeFontPadding(false);
        sub.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(a, 3);
        slp.bottomMargin = Ui.dp(a, 10);
        wrap.addView(sub, slp);

        // 工具条：＋ 新建文件 / 删仓库
        LinearLayout toolbar = new LinearLayout(a);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.bottomMargin = Ui.dp(a, 10);
        wrap.addView(toolbar, tlp);

        TextView newBtn = new TextView(a);
        newBtn.setText("＋ 新建文件");
        newBtn.setTextSize(12f);
        newBtn.setIncludeFontPadding(false);
        newBtn.setGravity(Gravity.CENTER);
        newBtn.getPaint().setFakeBoldText(true);
        newBtn.setTextColor(0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable nbg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFF3B82F6, 0xFF2563EB});
        nbg.setCornerRadius(Ui.dp(a, 10));
        newBtn.setBackground(nbg);
        newBtn.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        Ui.elev(newBtn, 3);
        Anim.press(newBtn, 0.97f);
        toolbar.addView(newBtn, new LinearLayout.LayoutParams(-2, Ui.dp(a, 32)));

        View sp = new View(a);
        toolbar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        LinearLayout delBtn = new LinearLayout(a);
        delBtn.setOrientation(LinearLayout.HORIZONTAL);
        delBtn.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable dbg = new android.graphics.drawable.GradientDrawable();
        dbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dbg.setCornerRadius(Ui.dp(a, 10));
        dbg.setColor(dark ? 0xFF2A1D22 : 0xFFFFF1F2);
        dbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x33FB7185 : 0xFFFECDD3);
        delBtn.setBackground(dbg);
        delBtn.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), 0);
        Anim.press(delBtn, 0.97f);
        android.widget.FrameLayout dIconBox = new android.widget.FrameLayout(a);
        LineIcon trash = new LineIcon(a, LineIcon.TRASH, dark ? 0xFFFB7185 : 0xFFE11D48);
        dIconBox.addView(trash, new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 13), Ui.dp(a, 13)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(a, 13), Ui.dp(a, 13));
        dlp.rightMargin = Ui.dp(a, 4);
        delBtn.addView(dIconBox, dlp);
        TextView delT = new TextView(a);
        delT.setText("删仓库");
        delT.setTextSize(11.5f);
        delT.setIncludeFontPadding(false);
        delT.getPaint().setFakeBoldText(true);
        delT.setTextColor(dark ? 0xFFFB7185 : 0xFFE11D48);
        delBtn.addView(delT);
        toolbar.addView(delBtn, new LinearLayout.LayoutParams(-2, Ui.dp(a, 32)));

        // 文件列表容器：#F8FAFC / #E7EEF8 15dp 圆角，最高 218dp
        final ScrollView sc = new ScrollView(a);
        android.graphics.drawable.GradientDrawable lbg = new android.graphics.drawable.GradientDrawable();
        lbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        lbg.setCornerRadius(Ui.dp(a, 15));
        lbg.setColor(dark ? 0xFF1B2027 : 0xFFF8FAFC);
        lbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF262E39 : 0xFFE7EEF8);
        sc.setBackground(lbg);
        sc.setClipToOutline(true);
        sc.setVerticalScrollBarEnabled(true);
        final int maxH = Ui.dp(a, 218);
        wrap.addView(sc, new LinearLayout.LayoutParams(-1, Ui.dp(a, 160)));

        final LinearLayout listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sc.addView(listBox, new android.widget.FrameLayout.LayoutParams(-1, -2));

        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newFile(a, repo, "", new Runnable() {
                    @Override
                    public void run() {
                        load(a, repo, "", listBox, wrap, sc, d);
                    }
                });
            }
        });
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 先自检 delete_repo：缺权限会明确告诉他去勾哪个 scope，而不是回一句 403
                deleteWithScopeCheck(a, repo, new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                    }
                });
            }
        });

        // 入场轻弹：0.94 → 1，160ms
        wrap.setAlpha(0f);
        wrap.setScaleX(0.94f);
        wrap.setScaleY(0.94f);
        wrap.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();

        d.setContentView(wrap);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(a, 324),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 24));
            lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        // 关掉就解锁：不然 openedFor 一直记着这个仓库，返回后再点会被当成「重复打开」直接吞掉
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dd) {
                if (repo != null && repo.fullName != null
                        && repo.fullName.equals(openedFor)) {
                    openedFor = null;
                }
            }
        });
        Ui.showSafe(d);
        load(a, repo, "", listBox, wrap, sc, d);
    }

    private static void load(final Activity a, final Repo repo, final String path,
                             final LinearLayout listBox, final LinearLayout wrap, final ScrollView sc,
                             final Dialog dlg) {
        listBox.removeAllViews();
        listBox.addView(hintRow(a, "正在读 /" + path + " …"));
        GithubApi.listContents(a, repo.fullName, path, new GithubApi.Callback<List<GithubApi.GhFile>>() {
            @Override
            public void onResult(List<GithubApi.GhFile> files, String error) {
                listBox.removeAllViews();
                if (error != null) {
                    listBox.addView(hintRow(a, "读不到文件：" + error));
                    fitList(a, dlg, wrap, sc, listBox);
                    return;
                }
                if (!TextUtils.isEmpty(path)) {
                    listBox.addView(fileRow(a, true, "‹ 返回上级", null, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            String up = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
                            load(a, repo, up, listBox, wrap, sc, dlg);
                        }
                    }, null));
                }
                if (files == null || files.isEmpty()) {
                    if (!TextUtils.isEmpty(path)) listBox.addView(dividerRow(a));
                    listBox.addView(hintRow(a, "这个目录还是空的，点「新建文件」写一个吧"));
                    fitList(a, dlg, wrap, sc, listBox);
                    return;
                }
                boolean first = TextUtils.isEmpty(path);
                for (final GithubApi.GhFile f : files) {
                    if (!first) listBox.addView(dividerRow(a));
                    first = false;
                    View.OnClickListener click = new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (f.dir) {
                                load(a, repo, f.path, listBox, wrap, sc, dlg);
                            } else {
                                viewFile(a, repo, f);
                            }
                        }
                    };
                    View.OnLongClickListener hold = new View.OnLongClickListener() {
                        @Override
                        public boolean onLongClick(View v) {
                            confirm(a, "删除 " + f.name + "？", "会直接从仓库里删掉这个文件。",
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            GithubApi.deleteFile(a, repo.fullName, f.path, f.sha,
                                                    "delete " + f.path, new GithubApi.Callback<String>() {
                                                        @Override
                                                        public void onResult(String ok, String error) {
                                                            Tip.show(a, error == null ? "已删除" : "删除失败：" + error,
                                                                    error != null);
                                                            load(a, repo, path, listBox, wrap, sc, dlg);
                                                        }
                                                    });
                                        }
                                    });
                            return true;
                        }
                    };
                    listBox.addView(fileRow(a, f.dir, f.name, f.dir ? null : Fmt.size(f.size), click, hold));
                }
                fitList(a, dlg, wrap, sc, listBox);
            }
        });
    }

    /**
     * 2.30.442：文件列表内容变多/变少后重新量高度（最多 218dp），并强制重排窗口 ——
     * 之前只在 onLayout 里改 ScrollView 的 LayoutParams，窗口高度停在第一次 show 时的大小，
     * 卡片底部被裁掉一截（真机截图只露出两行）。现在量完直接把窗口 height 再设一次 WRAP_CONTENT。
     */
    private static void fitList(final Activity a, final Dialog dlg, final View root,
                                final ScrollView sc, final LinearLayout listBox) {
        sc.post(new Runnable() {
            @Override
            public void run() {
                int w = sc.getWidth();
                if (w <= 0) {
                    w = Math.max(Ui.dp(a, 200),
                            a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 24 + 30));
                }
                int ws = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST);
                int hs = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
                listBox.measure(ws, hs);
                int cap = Ui.dp(a, 218);
                int want = Math.max(Ui.dp(a, 56), Math.min(listBox.getMeasuredHeight(), cap));
                android.view.ViewGroup.LayoutParams lp = sc.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != want) {
                    lp.height = want;
                    sc.setLayoutParams(lp);
                }
                sc.requestLayout();
                root.requestLayout();
                Window win = dlg == null ? null : dlg.getWindow();
                if (win != null) {
                    android.view.WindowManager.LayoutParams wlp = win.getAttributes();
                    wlp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
                    win.setAttributes(wlp);
                    win.getDecorView().requestLayout();
                }
            }
        });
    }

    /** 行间 1dp 分隔线（#EDF2F9）。 */
    private static View dividerRow(Activity a) {
        View v = new View(a);
        v.setBackgroundColor(Ui.isDark(a) ? 0xFF262E39 : 0xFFEDF2F9);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));
        return v;
    }

    /** 列表里的提示行（读取中 / 空目录 / 出错）：居中灰字，左右 11dp。 */
    private static View hintRow(Activity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTextColor(Ui.isDark(a) ? 0xFF8C99AA : 0xFF94A3B8);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16));
        return t;
    }

    /**
     * 一行文件/目录：26dp 图标块（目录 #FEF3C7/#D97706 实心文件夹；文件 #E8F1FF/#2563EB 描边文档）
     * + 12.5sp 半粗文件名 + 右侧 10.5sp 大小 或「目录」胶囊（#FEF3C7 底 #B45309 字）。
     */
    private static View fileRow(Activity a, boolean dir, String name, String meta,
                                View.OnClickListener click, View.OnLongClickListener hold) {
        final boolean dark = Ui.isDark(a);
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(a, 11), Ui.dp(a, 8), Ui.dp(a, 11), Ui.dp(a, 8));
        Anim.press(r, 0.99f);

        android.widget.FrameLayout ic = new android.widget.FrameLayout(a);
        android.graphics.drawable.GradientDrawable ibg = new android.graphics.drawable.GradientDrawable();
        ibg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        ibg.setCornerRadius(Ui.dp(a, 8));
        ibg.setColor(dark
                ? (dir ? 0xFF3A2E18 : 0xFF1E3252)
                : (dir ? 0xFFFEF3C7 : 0xFFE8F1FF));
        ic.setBackground(ibg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26));
        ilp.rightMargin = Ui.dp(a, 9);
        r.addView(ic, ilp);

        LineIcon gi = new LineIcon(a, dir ? LineIcon.FOLDER : LineIcon.FILE,
                dark ? (dir ? 0xFFFBBF24 : 0xFF93C5FD) : (dir ? 0xFFD97706 : 0xFF2563EB));
        android.widget.FrameLayout.LayoutParams glp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 14), Ui.dp(a, 14));
        glp.gravity = Gravity.CENTER;
        ic.addView(gi, glp);

        TextView n = new TextView(a);
        n.setText(name);
        n.setTextSize(12.5f);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(dark ? 0xFFE5E7EB : 0xFF1E293B);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));

        if (dir) {
            TextView tag = new TextView(a);
            tag.setText("目录");
            tag.setTextSize(10f);
            tag.setIncludeFontPadding(false);
            tag.getPaint().setFakeBoldText(true);
            tag.setTextColor(dark ? 0xFFFBBF24 : 0xFFB45309);
            android.graphics.drawable.GradientDrawable tb = new android.graphics.drawable.GradientDrawable();
            tb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            tb.setCornerRadius(Ui.dp(a, 999));
            tb.setColor(dark ? 0xFF3A2E18 : 0xFFFEF3C7);
            tag.setBackground(tb);
            tag.setPadding(Ui.dp(a, 6), Ui.dp(a, 1), Ui.dp(a, 6), Ui.dp(a, 1));
            LinearLayout.LayoutParams tg = new LinearLayout.LayoutParams(-2, -2);
            tg.leftMargin = Ui.dp(a, 8);
            r.addView(tag, tg);
        } else if (meta != null) {
            TextView m = new TextView(a);
            m.setText(meta);
            m.setTextSize(10.5f);
            m.setIncludeFontPadding(false);
            m.setTextColor(dark ? 0xFF7C8899 : 0xFF94A3B8);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
            mlp.leftMargin = Ui.dp(a, 8);
            r.addView(m, mlp);
        }
        if (click != null) r.setOnClickListener(click);
        if (hold != null) r.setOnLongClickListener(hold);
        return r;
    }

    /** 建文件：直接写内容，等于「上传一个文本文件」。 */
    static void newFile(final Activity a, final Repo repo, final String dir, final Runnable done) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, "新建文件", TextUtils.isEmpty(dir) ? "放在仓库根目录"
                : "放在 /" + dir));
        final EditText name = input(a, "文件名，例如 README.md", "", false);
        box.addView(name);
        final EditText body = input(a, "文件内容", "", true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 8);
        box.addView(body, lp);
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "提交", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) {
                    Tip.show(a, "得有个文件名");
                    return;
                }
                String path = TextUtils.isEmpty(dir) ? n : dir + "/" + n;
                GithubApi.putFile(a, repo.fullName, path,
                        body.getText().toString().getBytes(), "add " + path,
                        new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                Tip.show(a, error == null ? "已提交" : "提交失败：" + error, error != null);
                                if (error == null) {
                                    if (holder[0] != null) holder[0].dismiss();
                                    if (done != null) done.run();
                                }
                            }
                        });
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);
    }

    /** 看文件内容，可以整段复制（等于「下载」到剪贴板）。 */
    /** 能当文本看的后缀（其余一律按二进制处理，绝不去拉内容）。 */
    private static boolean textLike(String name) {
        String n = name == null ? "" : name.toLowerCase();
        String[] ok = {"txt", "md", "markdown", "java", "kt", "kts", "xml", "json", "gradle",
                "properties", "yml", "yaml", "sh", "bat", "c", "cc", "cpp", "h", "hpp", "py",
                "html", "htm", "css", "js", "ts", "svg", "gitignore", "pro", "toml", "ini", "cfg"};
        int dot = n.lastIndexOf('.');
        if (dot < 0) return n.equals("gitignore") || n.equals("license");
        String ext = n.substring(dot + 1);
        for (String x : ok) if (x.equals(ext)) return true;
        return false;
    }

    private static final java.util.HashMap<String, String> TEXT_CACHE = new java.util.HashMap<>();

    static void viewFile(final Activity a, final Repo repo, final GithubApi.GhFile f) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, f.name, "/" + f.path + " · " + Fmt.size(f.size)));
        final TextView content = new TextView(a);
        content.setText("正在读取…");
        content.setTextSize(11f);
        content.setTextColor(Ui.textSecondary(a));
        content.setBackground(Ui.subtle(a, Ui.R_BTN));
        content.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        content.setTextIsSelectable(true);
        ScrollView sc = new ScrollView(a);
        sc.addView(content);
        box.addView(sc, new LinearLayout.LayoutParams(-1, Ui.dp(a, 260)));

        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "复制内容", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                android.content.ClipboardManager cp = (android.content.ClipboardManager)
                        a.getSystemService(Activity.CLIPBOARD_SERVICE);
                cp.setPrimaryClip(android.content.ClipData.newPlainText(f.name, content.getText()));
                Tip.show(a, "已复制到剪贴板");
            }
        }));
        acts.addView(btn(a, "关闭", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);

        // 压缩包 / 图片 / apk 这类根本不能当文本看：直接说清楚，别去拉几 MB 再卡住界面
        if (!textLike(f.name)) {
            content.setText("这是二进制文件（" + Fmt.size(f.size) + "），没法当文本预览。\n"
                    + "想用它：点「复制下载链接」，或到仓库页面直接下载。");
            ((TextView) acts.getChildAt(0)).setText("复制下载链接");
            acts.getChildAt(0).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LinkKit.copy(a, "https://raw.githubusercontent.com/" + repo.fullName
                            + "/HEAD/" + f.path);
                }
            });
            return;
        }

        String cacheKey = repo.fullName + "/" + f.path;
        String cached = TEXT_CACHE.get(cacheKey);
        if (cached != null) {
            content.setText(cached);
            return;
        }
        GithubApi.readFile(a, repo.fullName, f.path, new GithubApi.Callback<GithubApi.FileText>() {
            @Override
            public void onResult(GithubApi.FileText ft, String error) {
                if (error != null) {
                    content.setText("读不到：" + error);
                    return;
                }
                if (ft == null || TextUtils.isEmpty(ft.text)) {
                    content.setText("这个文件是空的，或者内容不可读。");
                    return;
                }
                TEXT_CACHE.put(cacheKey, ft.text);
                if (TEXT_CACHE.size() > 30) TEXT_CACHE.clear();
                content.setText(ft.text);
            }
        });
    }

    static void confirm(final Activity a, String title, String sub, final Runnable yes) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, title, sub));
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "确定", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
                yes.run();
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);
    }

    private static TextView hint(Activity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textTertiary(a));
        t.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        return t;
    }
}
