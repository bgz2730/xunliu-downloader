package com.xunliu.downloader;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

/**
 * 电池优化白名单（2.30.163）。
 *
 * <p>2.30.162 刚加了 {@link UpdateJob}（每 6 小时后台查一次关注更新），但国产 ROM 对
 * JobScheduler 的态度是「没进白名单就当你不存在」—— 小米/华为/OPPO 那些「省电策略」会把周期任务
 * 直接掐掉。GitApps 1.8 的原话就是这件事：`Allow background running to prevent the system from
 * killing scheduled tasks`，它把那句话做成了设置页里的一行引导（`isBatteryExempt` / `openBatterySettings`）。
 *
 * <p>这里的顺序：能直接申就直申（系统弹一个「允许后台运行」的原生对话框），
 * 被厂商拦了再退到「电池优化列表」让用户自己找。绝不自己偷偷改 AppOps。
 */
final class Battery {

    private Battery() {
    }

    /** 已经在白名单里了吗。 */
    static boolean ignored(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    /** 直接拉起原生「允许后台运行」对话框（需要清单里的 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS）。 */
    static void ask(Activity a) {
        if (a == null) return;
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + a.getPackageName()));
            a.startActivity(i);
        } catch (Throwable t) {
            openList(a);
        }
    }

    /** 退路：打开系统的电池优化设置列表，让用户自己找本应用。 */
    static void openList(Activity a) {
        if (a == null) return;
        try {
            a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Throwable ignored) {
        }
    }
}
