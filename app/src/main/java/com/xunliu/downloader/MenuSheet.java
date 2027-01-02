package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 统一风格的「列表选择 / 确认 / 输入 / 长文本」弹窗。
 * 2.30.444：全部换成标准居中大圆角白卡（{@link CenterSheet}）—— 居中 324dp、24dp 圆角、
 * 白→#F9FBFF 渐变、1dp 白描边、把手 + 16sp 粗体标题 + 26dp 圆形 ✕、压暗 0.42、
 * locked=true 自管窗口、160ms 轻弹；底部按钮统一 40dp 圆角 13（主渐变 / 次 #F1F5F9）。
 * 行为与回调与原版完全一致：点项 dismiss 后回调；输入/确认/文本都只改外观。
 */
final class MenuSheet {

    interface Pick {
        void onPick(int index);
    }

    /** 输入框回调（2.30.369）：全应用统一的一行输入弹窗走这个。 */
    interface TextCb {
        void onText(String v);
    }

    private MenuSheet() {
    }

    /** 统一的「确认」弹窗：标题 + 说明 + 取消/确定。 */
    static void confirm(final Activity act, String title, String message,
                        String okText, final Runnable ok) {
        confirm(act, title, message, okText, ok, null, null);
    }

    static void confirm(final Activity act, String title, String message, String okText,
                        final Runnable ok, String altText, final Runnable alt) {
        if (act == null || act.isFinishing()) return;
        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        boolean dark = Ui.isDark(act);

        LinearLayout card = CenterSheet.card(act, d, title, null);

        if (message != null && !message.isEmpty()) {
            TextView body = new TextView(act);
            body.setText(message);
            body.setTextSize(12f);
            body.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
            body.setLineSpacing(Ui.dp(act, 4), 1.08f);
            card.addView(body);
        }

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.dp(act, 16);
        card.addView(btns, blp);

        if (altText != null) {
            TextView altView = CenterSheet.ghostBtn(act, altText);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f);
            alp.rightMargin = Ui.dp(act, 9);
            btns.addView(altView, alp);
            altView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (alt != null) alt.run();
                }
            });
        }

        TextView okView = CenterSheet.primaryBtn(act, okText == null ? "确定" : okText);
        btns.addView(okView, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));
        okView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                if (ok != null) ok.run();
            }
        });

        d.setContentView(card);
        CenterSheet.show(act, d, card);
    }

    /** 统一的一行输入弹窗。 */
    static void input(final Activity act, String title, String hint, String initial,
                      String okText, final TextCb cb) {
        if (act == null || act.isFinishing()) return;
        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = CenterSheet.card(act, d, title, hint);
        final android.widget.EditText et = CenterSheet.input(act, hint == null ? "" : hint,
                initial == null ? "" : initial, false);
        card.addView(et, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.dp(act, 14);
        card.addView(btns, blp);

        TextView cancel = CenterSheet.ghostBtn(act, "取消");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f);
        clp.rightMargin = Ui.dp(act, 9);
        btns.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        TextView ok = CenterSheet.primaryBtn(act, okText == null ? "保存" : okText);
        btns.addView(ok, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String v2 = et.getText() == null ? "" : et.getText().toString().trim();
                d.dismiss();
                if (cb != null) cb.onText(v2);
            }
        });

        d.setContentView(card);
        CenterSheet.show(act, d, card);
    }

    static void show(final Activity act, String title, String[] items, Pick pick) {
        show(act, title, items, null, pick);
    }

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

        LinearLayout card = CenterSheet.card(act, d, title, note);
        card.setId(R.id.card);

        final ScrollView scroll = new ScrollView(act);
        scroll.setId(R.id.settingsScroll);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(-1, -2));

        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            String ds = (descs != null && i < descs.length) ? descs[i] : null;
            LinearLayout row = CenterSheet.optionRow(act, items[i], ds, false);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (pick != null) pick.onPick(idx);
                }
            });
            list.addView(row);
        }

        TextView cancel = CenterSheet.ghostBtn(act, "关闭");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 40));
        clp.topMargin = Ui.dp(act, 2);
        card.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(card);
        CenterSheet.prepare(act, d, card, 0);

        final int maxH = Math.min(Ui.dp(act, 360), (int) (Ui.usableHeight(act) * 0.6f));
        list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int want = Math.min(Math.max(1, b - t), maxH);
                ViewGroup.LayoutParams slp = scroll.getLayoutParams();
                if (slp.height != want) {
                    slp.height = want;
                    scroll.setLayoutParams(slp);
                    CenterSheet.reapply(act, d);
                }
            }
        });

        Ui.showSafe(d);
    }

    /** 长文本小窗（更新日志、协议说明这类），内部滚动，底部一个「知道了」。 */
    static void text(final Activity act, String title, CharSequence body) {
        text(act, title, body, null, null);
    }

    /** 长文本小窗 + 一个可选的副按钮（例如「清记忆并重扫」）。 */
    static void text(final Activity act, String title, CharSequence body,
                     String altText, final Runnable alt) {
        if (act == null || act.isFinishing()) return;
        boolean dark = Ui.isDark(act);
        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = CenterSheet.card(act, d, title, null);
        card.setId(R.id.card);

        final ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        android.graphics.drawable.GradientDrawable sbg = new android.graphics.drawable.GradientDrawable();
        sbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        sbg.setCornerRadius(Ui.dp(act, 15));
        // 2.30.469：长文本窗内框跟窗口主题配色走
        sbg.setColor(Theme.winField(act));
        sbg.setStroke(Math.max(1, Ui.dp(act, 1)), Theme.winFieldLine(act));
        scroll.setBackground(sbg);
        int sp = Ui.dp(act, 12);
        scroll.setPadding(sp, sp, sp, sp);
        scroll.setClipToPadding(true);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, -2));

        final TextView tv = new TextView(act);
        tv.setText(body == null ? "" : body);
        tv.setTextSize(12f);
        tv.setLineSpacing(Ui.dp(act, 5), 1.08f);
        tv.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        tv.setTextIsSelectable(true);
        scroll.addView(tv, new LinearLayout.LayoutParams(-1, -2));

        if (altText != null) {
            TextView altView = CenterSheet.ghostBtn(act, altText);
            LinearLayout.LayoutParams alp2 = new LinearLayout.LayoutParams(-1, Ui.dp(act, 40));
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

        TextView ok = CenterSheet.primaryBtn(act, "知道了");
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 40));
        olp.topMargin = Ui.dp(act, 12);
        card.addView(ok, olp);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(card);
        CenterSheet.prepare(act, d, card, 0);

        final int maxH = (int) (Ui.usableHeight(act) * 0.6f);
        tv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int want = Math.min(Math.max(1, b - t) + scroll.getPaddingTop()
                        + scroll.getPaddingBottom(), maxH);
                ViewGroup.LayoutParams slp = scroll.getLayoutParams();
                if (slp.height != want) {
                    slp.height = want;
                    scroll.setLayoutParams(slp);
                    CenterSheet.reapply(act, d);
                }
            }
        });

        Ui.showSafe(d);
    }
}
