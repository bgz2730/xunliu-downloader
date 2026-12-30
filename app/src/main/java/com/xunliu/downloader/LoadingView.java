package com.xunliu.downloader;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.64：统一的「等一下」占位 —— 一个转圈 + 一行小字，居中。
 *
 * 换掉原来的灰块骨架：骨架块看着像内容已经来了（只是浅色），
 * 而转圈一眼就知道「还在拿，别急」。首页推荐、本机应用列表、论坛列表都用这一个。
 *
 * 用法两种：
 *   1) XML 里直接当标签：&lt;com.xunliu.downloader.LoadingView ... /&gt;，用 defaultText 换文案
 *   2) 代码 new LoadingView(ctx) 然后 setText 再 addView
 */
public class LoadingView extends LinearLayout {

    private String text;
    private TextView label;
    private SpinView spin;

    public LoadingView(Context c) {
        this(c, null);
    }

    public LoadingView(Context c, AttributeSet a) {
        super(c, a);
        build();
        if (a != null) {
            String t = a.getAttributeValue("http://schemas.android.com/apk/res/android", "text");
            if (t != null && t.length() > 0) setText(t);
        }
    }

    private int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    private void build() {
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setPadding(0, dp(26), 0, dp(26));

        spin = new SpinView(getContext());
        spin.setColor(Ui.col(getContext(), R.color.accent));
        addView(spin, new LinearLayout.LayoutParams(dp(28), dp(28)));

        label = new TextView(getContext());
        label.setTextSize(12f);
        label.setIncludeFontPadding(false);
        label.setTextColor(Ui.textTertiary(getContext()));
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        addView(label, lp);

        setText("正在加载…");
    }

    /** 紧凑档：给「列表底下补一批」那种小等待用，转圈 22dp、上下留白小。 */
    public void setCompact(boolean compact) {
        int pad = dp(compact ? 10 : 26);
        setPadding(0, pad, 0, pad);
        if (spin != null) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) spin.getLayoutParams();
            int sz = dp(compact ? 22 : 28);
            lp.width = sz;
            lp.height = sz;
            spin.setLayoutParams(lp);
        }
        if (label != null) label.setTextSize(compact ? 11f : 12f);
    }

    public void setText(String s) {
        text = s == null ? "" : s;
        if (label != null) label.setText(text);
    }

    public String getText() {
        return text;
    }

    @Override
    public void setVisibility(int v) {
        super.setVisibility(v);
        if (spin != null) {
            if (v == VISIBLE) spin.start();
            else spin.stop();
        }
    }
}
