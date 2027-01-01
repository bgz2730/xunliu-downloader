package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

/**
 * 贴着某个按钮弹出的选择浮层（排序 / 风格这种「一小撮选项」用它，不走底部大弹层）。
 *
 * <p>样式参照 GitApps 1.6.3 的排序下拉：白卡、竖排选项、当前项右边打勾；
 * 弹出时整卡从 0.92 缩放 + 淡入（160ms），收起淡出，不做位移动画（跟手短、不飘）。
 */
public final class SortPop {

    public interface Pick {
        void onPick(int index);
    }

    private SortPop() {
    }

    /**
     * @param anchor  贴着谁弹（一般就是点下去的那个按钮）
     * @param checked 当前选中的下标；-1 表示都不打勾
     */
    public static void show(final Activity act, final View anchor, String title,
                            String[] items, int checked, final Pick pick) {
        if (act == null || anchor == null || items == null || items.length == 0) return;
        if (act.isFinishing()) return;

        final LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 8);
        card.setPadding(p, Ui.dp(act, 8), p, Ui.dp(act, 8));
        card.setBackground(Ui.sheetBg(act, SheetKit.R));

        if (title != null && !title.isEmpty()) {
            TextView head = new TextView(act);
            head.setText(title);
            head.setTextSize(10f);
            head.setTextColor(Ui.textHint(act));
            head.setPadding(Ui.dp(act, 10), Ui.dp(act, 2), Ui.dp(act, 10), Ui.dp(act, 6));
            card.addView(head);
        }

        final PopupWindow pop = new PopupWindow(card,
                Ui.dp(act, 176), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pop.setOutsideTouchable(true);
        pop.setElevation(Ui.dp(act, 12));

        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final boolean on = i == checked;
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.subtle(act, Ui.R_BTN));
            int rp = Ui.dp(act, 10);
            row.setPadding(rp, Ui.dp(act, 9), rp, Ui.dp(act, 9));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = Ui.dp(act, 4);
            row.setLayoutParams(rlp);

            TextView label = new TextView(act);
            label.setText(items[i]);
            label.setTextSize(13f);
            label.setTextColor(on ? Ui.col(act, R.color.accent) : Ui.textPrimary(act));
            label.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (on) label.getPaint().setFakeBoldText(true);
            row.addView(label);

            TextView tick = new TextView(act);
            tick.setText(on ? "✓" : "");
            tick.setTextSize(13f);
            tick.setTextColor(Ui.col(act, R.color.accent));
            row.addView(tick);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pop.dismiss();
                    if (pick != null) pick.onPick(idx);
                }
            });
            card.addView(row);
        }

        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setPivotY(0f);
        try {
            pop.showAsDropDown(anchor, 0, Ui.dp(act, 6), Gravity.END);
        } catch (Throwable t) {
            try {
                pop.showAsDropDown(anchor);
            } catch (Throwable ignored) {
                return;
            }
        }
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }
}
