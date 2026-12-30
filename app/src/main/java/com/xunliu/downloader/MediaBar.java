package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 站外音乐播放条（2.30.33）。
 *
 * <p>贴在屏幕底部的一条，不是 Activity 也不是 Service：关掉就停。之所以不做后台播放，
 * 是这个应用的主场是下载列表，用户听歌时基本还在界面上；真做后台要拉前台服务 + 通知渠道，
 * 代价大且容易被系统掐。
 *
 * <p>播放全部走 {@link MediaPlayer}，直链来自 {@link MediaClient#songUrl}。
 */
public final class MediaBar {

    private static MediaPlayer MP;
    private static Dialog D;
    private static TextView titleView;
    private static TextView playBtn;
    private static boolean playing;

    private MediaBar() {
    }

    /** 播一首。同一时间只留一条，新歌进来先停旧的。 */
    public static void play(final Activity act, final String title, final String url) {
        stop();
        try {
            MP = new MediaPlayer();
            MP.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            MP.setDataSource(url);
            MP.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    mp.start();
                    playing = true;
                    if (playBtn != null) playBtn.setText("暂停");
                    if (titleView != null) titleView.setText(title);
                }
            });
            MP.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    stop();
                }
            });
            MP.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    Toast.makeText(act, "这条播不了（" + what + "/" + extra + "）", Toast.LENGTH_SHORT).show();
                    stop();
                    return true;
                }
            });
            MP.prepareAsync();
        } catch (Throwable t) {
            Toast.makeText(act, "播放失败：" + t.getClass().getSimpleName(), Toast.LENGTH_SHORT).show();
            stop();
            return;
        }
        show(act, title);
    }

    public static void toggle() {
        try {
            if (MP == null) return;
            if (MP.isPlaying()) {
                MP.pause();
                playing = false;
                if (playBtn != null) playBtn.setText("继续");
            } else {
                MP.start();
                playing = true;
                if (playBtn != null) playBtn.setText("暂停");
            }
        } catch (Throwable ignored) {
        }
    }

    public static void stop() {
        try {
            if (MP != null) {
                if (MP.isPlaying()) MP.stop();
                MP.release();
            }
        } catch (Throwable ignored) {
        }
        MP = null;
        playing = false;
        if (D != null) {
            try {
                D.dismiss();
            } catch (Throwable ignored) {
            }
            D = null;
        }
        titleView = null;
        playBtn = null;
    }

    private static void show(final Activity act, final String title) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0f);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }

        LinearLayout outer = new LinearLayout(act);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(Ui.dp(act, 14), 0, Ui.dp(act, 14), Ui.dp(act, 18));

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(act, 18));
        bg.setColor(Ui.glassFill(act));
        bg.setStroke(Math.max(1, Ui.dp(act, 1)), Ui.glassLine(act));
        bar.setBackground(bg);
        bar.setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 10), Ui.dp(act, 10));
        bar.setElevation(Ui.dp(act, 6));

        TextView note = new TextView(act);
        note.setText("♪");
        note.setTextSize(15f);
        note.setTextColor(0xFF3B7BF6);
        bar.addView(note, new LinearLayout.LayoutParams(-2, -2));

        titleView = new TextView(act);
        titleView.setText(title);
        titleView.setTextSize(12.5f);
        titleView.setTextColor(Ui.textPrimary(act));
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        titleView.setMarqueeRepeatLimit(-1);
        titleView.setSelected(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.dp(act, 8);
        tlp.rightMargin = Ui.dp(act, 8);
        bar.addView(titleView, tlp);

        playBtn = pill(act, "暂停", 0xFF3B7BF6, 0xFFFFFFFF);
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle();
            }
        });
        bar.addView(playBtn, new LinearLayout.LayoutParams(-2, -2));

        TextView close = pill(act, "关", 0x1A3B7BF6, 0xFF3B7BF6);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stop();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(act, 6);
        bar.addView(close, clp);

        outer.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        d.setContentView(outer);
        d.setCanceledOnTouchOutside(true);
        D = d;
        try {
            Ui.showSafe(d);
        } catch (Throwable ignored) {
        }
    }

    private static TextView pill(Activity act, String text, int bgColor, int fgColor) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTextColor(fgColor);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 14));
        g.setColor(bgColor);
        t.setBackground(g);
        return t;
    }
}
