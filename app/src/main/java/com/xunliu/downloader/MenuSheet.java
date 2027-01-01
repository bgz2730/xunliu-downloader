package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 统一风格的「列表选择」弹窗：玻璃卡 + 圆角 + 把手 + 底部浮起。
 * <p>
 * 以前这类菜单用的是系统 AlertDialog（白底黑字、直角、和软件主题完全不搭），
 * 现在全部走这里：标题一行、每项一行（主文案 + 可选副文案 + 右侧箭头），
 * 项多时内部滚动，高度不超过屏幕 80%。
 */
final class MenuSheet {

    interface Pick {
        void onPick(int index);
    }

    private MenuSheet() {
    }

    /** 统一的「确认」弹窗：标题 + 说明 + 取消/确定，玻璃卡风格。 */
    static void confirm(final Activity act, String title, String message,
                        String okText, final Runnable ok) {
        confirm(act, title, message, okText, ok, null, null);
    }

    static void confirm(final Activity act, String title, String message, String okText,
                        final Runnable ok, String altText, final Runnable alt) {
        if (act == null || act.isFinishing()) return;
        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 18);
        card.setPadding(p, Ui.dp(act, 20), p, Ui.dp(act, 14));
        card.setBackground(Ui.sheetBg(act, SheetKit.R));

        TextView head = new TextView(act);
        head.setText(title == null ? "" : title);
        head.setTextSize(16f);
        head.setTextColor(Ui.textPrimary(act));
        head.getPaint().setFakeBoldText(true);
        card.addView(head);

        if (message != null && !message.isEmpty()) {
            TextView body = new TextView(act);
            body.setText(message);
            body.setTextSize(12f);
            body.setTextColor(Ui.textSecondary(act));
            body.setLineSpacing(Ui.dp(act, 4), 1.05f);
            body.setPadding(0, Ui.dp(act, 10), 0, 0);
            card.addView(body);
        }

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, Ui.dp(act, 18), 0, 0);
        card.addView(btns);

        if (altText != null) {
            TextView altView = new TextView(act);
            altView.setText(altText);
            altView.setTextSize(12.5f);
            altView.setGravity(Gravity.CENTER);
            altView.setTextColor(Ui.textSecondary(act));
            altView.setBackground(Ui.subtle(act, Ui.R_BTN));
            altView.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            alp.rightMargin = Ui.dp(act, 10);
            btns.addView(altView, alp);
            altView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (alt != null) alt.run();
                }
            });
        }

        TextView okView = new TextView(act);
        okView.setText(okText == null ? "确定" : okText);
        okView.setTextSize(12.5f);
        okView.setGravity(Gravity.CENTER);
        okView.setTextColor(0xFFFFFFFF);
        okView.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        okView.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
        okView.getPaint().setFakeBoldText(true);
        btns.addView(okView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        okView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                if (ok != null) ok.run();
            }
        });

        // 2.30.369：窗口参数（宽/贴底/遮罩/动画/圆角/把手）全交给 SheetDialog → Sheet.shell，
        // 这里原来手抄一遍再被壳盖掉，是重复劳动，已删。
        d.setContentView(card);
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    /** 输入框回调（2.30.369）：全应用统一的一行输入弹窗走这个。 */
    interface TextCb {
        void onText(String v);
    }

    /**
     * 2.30.369：统一的一行输入弹窗 —— 跟 {@link #confirm} 同一张玻璃卡、同一个居中壳。
     *
     * <p>之前设置里的「改天气城市」「改接口地址 / Key」都是系统 AlertDialog +
     * 一只光秃秃的 EditText（白底方框、直角、深色主题下刺眼），现在换成这一套。
     */
    static void input(final Activity act, String title, String hint, String initial,
                      String okText, final TextCb cb) {
        if (act == null || act.isFinishing()) return;
        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 18);
        card.setPadding(p, Ui.dp(act, 20), p, Ui.dp(act, 14));
        card.setBackground(Ui.sheetBg(act, SheetKit.R));

        TextView head = new TextView(act);
        head.setText(title == null ? "" : title);
        head.setTextSize(16f);
        head.setTextColor(Ui.textPrimary(act));
        head.getPaint().setFakeBoldText(true);
        card.addView(head);

        final android.widget.EditText et = new android.widget.EditText(act);
        et.setText(initial == null ? "" : initial);
        et.setHint(hint == null ? "" : hint);
        et.setTextSize(13.5f);
        et.setSingleLine(true);
        et.setTextColor(Ui.textPrimary(act));
        et.setHintTextColor(Ui.textHint(act));
        et.setBackground(Ui.subtle(act, Ui.R_BTN));
        int ep = Ui.dp(act, 12);
        et.setPadding(ep, Ui.dp(act, 11), ep, Ui.dp(act, 11));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
        elp.topMargin = Ui.dp(act, 12);
        card.addView(et, elp);

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, Ui.dp(act, 16), 0, 0);
        card.addView(btns);

        TextView cancel = new TextView(act);
        cancel.setText("取消");
        cancel.setTextSize(12.5f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Ui.textSecondary(act));
        cancel.setBackground(Ui.subtle(act, Ui.R_BTN));
        cancel.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = Ui.dp(act, 10);
        btns.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        TextView ok = new TextView(act);
        ok.setText(okText == null ? "保存" : okText);
        ok.setTextSize(12.5f);
        ok.setGravity(Gravity.CENTER);
        ok.setTextColor(0xFFFFFFFF);
        ok.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        ok.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
        ok.getPaint().setFakeBoldText(true);
        btns.addView(ok, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String v2 = et.getText() == null ? "" : et.getText().toString().trim();
                d.dismiss();
                if (cb != null) cb.onText(v2);
            }
        });

        d.setContentView(card);
        Ui.showSafe(d);
    }

    static void show(final Activity act, String title, String[] items, Pick pick) {
        show(act, title, items, null, pick);
    }

    /**
     * 2.30.369：列表选择 + 标题下说明（原来带说明的只有系统 AlertDialog.setMessage）。
     * 说明为空等于原来的 show。
     */
    static void show(final Activity act, String title, String note, String[] items, Pick pick) {
        show(act, title, note, items, null, pick);
    }

    static void show(final Activity act, String title, String[] items, String[] descs, final Pick pick) {
        show(act, title, null, items, descs, pick);
    }

    static void show(final Activity act, String title, String note, String[] items,
                     String[] descs, final Pick pick) {
        if (act == null || act.isFinishing() || items == null || items.length == 0) return;

        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(act);
        card.setId(R.id.card);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 16);
        card.setPadding(p, Ui.dp(act, 18), p, Ui.dp(act, 12));
        card.setBackground(Ui.sheetBg(act, SheetKit.R));

        if (title != null && !title.isEmpty()) {
            TextView head = new TextView(act);
            head.setText(title);
            head.setTextSize(15f);
            head.setTextColor(Ui.textPrimary(act));
            head.getPaint().setFakeBoldText(true);
            head.setPadding(Ui.dp(act, 4), 0, Ui.dp(act, 4), Ui.dp(act, 12));
            card.addView(head);
        }

        if (note != null && !note.isEmpty()) {
            TextView nt = new TextView(act);
            nt.setText(note);
            nt.setTextSize(11.5f);
            nt.setTextColor(Ui.textSecondary(act));
            nt.setLineSpacing(Ui.dp(act, 3), 1.05f);
            nt.setPadding(Ui.dp(act, 4), 0, Ui.dp(act, 4), Ui.dp(act, 12));
            card.addView(nt);
        }

        ScrollView scroll = new ScrollView(act);
        scroll.setId(R.id.settingsScroll);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.subtle(act, Ui.R_BTN));
            int rp = Ui.dp(act, 12);
            row.setPadding(rp, Ui.dp(act, 11), Ui.dp(act, 10), Ui.dp(act, 11));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = Ui.dp(act, 8);
            row.setLayoutParams(rlp);

            TextView num = new TextView(act);
            num.setText(String.valueOf(i + 1));
            num.setTextSize(10f);
            num.setGravity(Gravity.CENTER);
            num.setTextColor(Ui.col(act, R.color.accent));
            num.setBackground(Ui.subtle(act, Ui.R_BTN));
            int ns = Ui.dp(act, 22);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ns, ns);
            nlp.rightMargin = Ui.dp(act, 10);
            row.addView(num, nlp);

            LinearLayout texts = new LinearLayout(act);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(texts);

            TextView label = new TextView(act);
            label.setText(items[i]);
            label.setTextSize(12.5f);
            label.setTextColor(Ui.textPrimary(act));
            texts.addView(label);

            if (descs != null && i < descs.length && descs[i] != null && !descs[i].isEmpty()) {
                TextView sub = new TextView(act);
                sub.setText(descs[i]);
                sub.setTextSize(10f);
                sub.setTextColor(Ui.textTertiary(act));
                sub.setPadding(0, Ui.dp(act, 2), 0, 0);
                texts.addView(sub);
            }

            TextView arrow = new TextView(act);
            arrow.setText("›");
            arrow.setTextSize(15f);
            arrow.setTextColor(Ui.textHint(act));
            row.addView(arrow);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (pick != null) pick.onPick(idx);
                }
            });
            Anim.press(row, 0.98f);
            list.addView(row);
        }

        TextView cancel = new TextView(act);
        cancel.setText("关闭");
        cancel.setTextSize(12f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Ui.textTertiary(act));
        cancel.setPadding(0, Ui.dp(act, 10), 0, Ui.dp(act, 4));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        card.addView(cancel);

        // 2.30.369：窗口参数交给 SheetDialog → Sheet.shell，别在这手抄一遍
        d.setContentView(card);
        d.setCanceledOnTouchOutside(true);

        int maxH = (int) (Ui.usableHeight(act) * 0.8f);
        android.view.ViewGroup.LayoutParams slp = scroll.getLayoutParams();
        slp.height = Math.min(maxH, Ui.usableHeight(act));
        scroll.setLayoutParams(slp);
        // 内容不高的时候让卡片自己收起来，只剩几项却占大半屏会显得很空
        final ScrollView sc = scroll;
        final LinearLayout lst = list;
        final LinearLayout cd = card;
        sc.post(new Runnable() {
            @Override
            public void run() {
                int listH = lst.getHeight();
                if (listH <= 0) return;
                int extra = cd.getPaddingTop() + cd.getPaddingBottom();
                for (int i = 0; i < cd.getChildCount(); i++) {
                    View c = cd.getChildAt(i);
                    if (c != sc) extra += c.getHeight();
                }
                int avail = maxH - extra;
                if (listH < avail) {
                    ViewGroup.LayoutParams lp = sc.getLayoutParams();
                    lp.height = listH;
                    sc.setLayoutParams(lp);
                }
            }
        });

        Ui.showSafe(d);
    }

    /**
     * 长文本小窗（更新日志、协议说明这类）：和列表弹窗同一套玻璃卡 + 底部浮起，
     * 内容可上下滑动，标题固定在顶部，底部一个「知道了」。
     */
    static void text(final Activity act, String title, CharSequence body) {
        text(act, title, body, null, null);
    }

    /** 长文本小窗 + 一个可选的副按钮（例如「清记忆并重扫」）。 */
    static void text(final Activity act, String title, CharSequence body,
                     String altText, final Runnable alt) {
        if (act == null || act.isFinishing()) return;

        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(act);
        card.setId(R.id.card);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 16);
        card.setPadding(p, Ui.dp(act, 18), p, Ui.dp(act, 12));
        card.setBackground(Ui.sheetBg(act, SheetKit.R));

        // 把手
        View grip = new View(act);
        grip.setBackground(Ui.subtle(act, Ui.R_BTN));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.dp(act, 34), Ui.dp(act, 4));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.bottomMargin = Ui.dp(act, 10);
        card.addView(grip, glp);

        if (title != null && !title.isEmpty()) {
            TextView head = new TextView(act);
            head.setText(title);
            head.setTextSize(15f);
            head.setTextColor(Ui.textPrimary(act));
            head.getPaint().setFakeBoldText(true);
            head.setPadding(Ui.dp(act, 4), 0, Ui.dp(act, 4), Ui.dp(act, 10));
            card.addView(head);
        }

        ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackground(Ui.subtle(act, Ui.R_BTN));
        int sp = Ui.dp(act, 12);
        scroll.setPadding(sp, sp, sp, sp);
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tv = new TextView(act);
        tv.setText(body == null ? "" : body);
        tv.setTextSize(12f);
        tv.setLineSpacing(Ui.dp(act, 5), 1.06f);
        tv.setTextColor(Ui.textSecondary(act));
        tv.setTextIsSelectable(true);
        scroll.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (altText != null) {
            TextView altView = new TextView(act);
            altView.setText(altText);
            altView.setTextSize(12f);
            altView.setGravity(Gravity.CENTER);
            altView.setTextColor(Ui.textSecondary(act));
            altView.setBackground(Ui.subtle(act, Ui.R_BTN));
            altView.setPadding(0, Ui.dp(act, 9), 0, Ui.dp(act, 9));
            LinearLayout.LayoutParams alp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp2.topMargin = Ui.dp(act, 10);
            card.addView(altView, alp2);
            altView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (alt != null) alt.run();
                }
            });
        }

        TextView ok = new TextView(act);
        ok.setText("知道了");
        ok.setTextSize(12.5f);
        ok.setGravity(Gravity.CENTER);
        ok.setTextColor(0xFFFFFFFF);
        ok.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        ok.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = Ui.dp(act, 12);
        card.addView(ok, olp);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 2.30.369：窗口参数（宽/贴底/遮罩/动画/圆角/把手）全交给 SheetDialog → Sheet.shell，
        // 这里原来手抄一遍再被壳盖掉，是重复劳动，已删。
        d.setContentView(card);
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);

        // 最多占屏幕 76%，日志再长也只在里面滚，不会顶出屏幕
        scroll.post(new Runnable() {
            @Override
            public void run() {
                int maxH = (int) (Ui.usableHeight(act) * 0.76f);
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                if (scroll.getHeight() > maxH) {
                    lp.height = maxH;
                    scroll.setLayoutParams(lp);
                }
            }
        });
    }
}
