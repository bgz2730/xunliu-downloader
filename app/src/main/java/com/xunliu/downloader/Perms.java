package com.xunliu.downloader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.appcompat.app.AlertDialog;

/**
 * 软件真正要用到的几项系统授权，一次说清楚并引导开启：
 * ① 通知（Android 13+ 弹窗）—— 下载进度、关注资源发新版提醒
 * ② 安装未知应用 —— 下完 APK 能直接装
 * ③ 查询已安装应用（QUERY_ALL_PACKAGES，普通权限，无需弹窗，这里只做说明）
 * 只有 ① 是系统弹窗，② 必须去系统设置页，所以用一张说明卡带着跳。
 */
public final class Perms {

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
            new AlertDialog.Builder(a)
                    .setTitle("还差一项授权")
                    .setMessage("「安装未知应用」没开，下载完的安装包点了也没法装。\n\n"
                            + "另外两项已经在用了：\n"
                            + "· 通知 —— 下载进度、关注资源发新版提醒\n"
                            + "· 查询已安装应用 —— 判断本机装的是哪个版本，好显示「更新」还是「下载」")
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("去开启", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            openInstallSetting(a);
                        }
                    })
                    .show();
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
