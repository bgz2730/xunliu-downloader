package com.xunliu.downloader;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * 分级震动（2.30.163）。
 *
 * <p>以前全工程只有 {@code Notify} 里一处 {@code vibrate(40)}，下载完成和安装失败同一个手感。
 * GitApps 1.8 的做法是分开（原文：
 * `Graded vibration for taps/switches/download done/install success/failure; rotor motors (no amplitude control) are off by default`），
 * 这里按同样四种场景给不同的时长与振幅：失败最长最重，成功短而实，下载完成最轻。
 *
 * <p>转子马达（`hasAmplitudeControl() == false`，老机型 / 部分国产机）拿不到振幅档位，
 * 直接退回「只给时长」，不是关掉 —— 关掉会让这些用户彻底没反馈。
 */
final class Hap {

    static final int TAP = 0;
    static final int DL_DONE = 1;
    static final int INSTALL_OK = 2;
    static final int INSTALL_FAIL = 3;

    private Hap() {
    }

    static void play(Context c, int kind) {
        if (c == null) return;
        // 轻点默认不震（我们的界面点按太密，每次震会烦）；下载/安装类走「下载完成震动」开关
        if (kind != TAP && !Prefs.vibrateDone(c)) return;
        int ms;
        int amp;
        switch (kind) {
            case DL_DONE:
                ms = 30;
                amp = 110;
                break;
            case INSTALL_OK:
                ms = 55;
                amp = 150;
                break;
            case INSTALL_FAIL:
                ms = 110;
                amp = 200;
                break;
            default:
                ms = 18;
                amp = 90;
                break;
        }
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                boolean graded = true;
                try {
                    graded = v.hasAmplitudeControl();
                } catch (Throwable ignored) {
                }
                v.vibrate(VibrationEffect.createOneShot(ms, graded ? amp : VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(ms);
            }
        } catch (Throwable ignored) {
        }
    }
}
