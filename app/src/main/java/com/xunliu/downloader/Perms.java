package com.xunliu.downloader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;


/**
 * 软件真正要用到的几项系统授权，一次说清楚并引导开启：
 * ① 通知（Android 13+ 弹窗）—— 下载进度、关注资源发新版提醒
 * ② 安装未知应用 —— 下完 APK 能直接装
 * ③ 查询已安装应用（QUERY_ALL_PACKAGES，普通权限，无需弹窗，这里只做说明）
 * ④ 天气用粗略定位；拒绝后退回 IP 定位
 * 通知和定位走系统运行时弹窗；安装权限必须去系统设置页。
 */
public final class Perms {

    public static final int REQUEST_WEATHER_LOCATION = 7101;
    private static boolean prompted = false;

    private Perms() {
    }

    public static boolean canNotify(Activity a) {
        if (Build.VERSION.SDK_INT < 33) return true;
        return a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean canInstall(Activity a) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return a.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable e) {
            return true;
        }
    }

    /** Weather uses approximate location only; denial falls back to IP geolocation. */
    public static void ensureWeatherLocation(Activity a) {
        if (a == null || Build.VERSION.SDK_INT < 23) return;
        try {
            if (a.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) return;
            android.content.SharedPreferences prefs =
                    a.getSharedPreferences("xunliu_loc", android.content.Context.MODE_PRIVATE);
            if (prefs.getBoolean("asked", false)) return;
            a.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION},
                    REQUEST_WEATHER_LOCATION);
            prefs.edit().putBoolean("asked", true).apply();
        } catch (RuntimeException e) {
            android.util.Log.w("Perms", "Unable to request weather location permission", e);
        }
    }

    /** 缺什么补什么：先弹通知授权，再提示安装权限；都齐了就什么都不做。 */
    public static void ensure(final Activity a) {
        try {
            if (!canNotify(a) && Build.VERSION.SDK_INT >= 33) {
                a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9001);
            }
        } catch (Throwable ignored) {
        }
        if (prompted) return;
        prompted = true;
        final boolean needInstall = !canInstall(a);
        if (!needInstall) return;
        try {
            // 2.30.369：统一玻璃确认小窗
            MenuSheet.confirm(a, "还差一项授权",
                    "「安装未知应用」没开，下载完的安装包点了也没法装。\n\n"
                            + "另外两项已经在用了：\n"
                            + "· 通知 —— 下载进度、关注资源发新版提醒\n"
                            + "· 查询已安装应用 —— 判断本机装的是哪个版本，好显示「更新」还是「下载」",
                    "去开启", new Runnable() {
                        @Override
                        public void run() {
                            openInstallSetting(a);
                        }
                    }, "稍后", null);
        } catch (Throwable ignored) {
        }
    }

    private static void openInstallSetting(Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Throwable e) {
            try {
                a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }
}
