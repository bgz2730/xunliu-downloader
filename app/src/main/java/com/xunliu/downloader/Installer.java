package com.xunliu.downloader;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import java.io.File;
import java.util.Locale;

/**
 * 安装包直装：
 *  · 下完的点「完成通知」不再只是回到下载列表，而是直接弹系统安装器；
 *  · 有「安装未知应用」授权就直接装，没有就带去授权页，授权完再点一次即可。
 */
public final class Installer {

    public static final String MIME_APK = "application/vnd.android.package-archive";

    private Installer() {
    }

    public static boolean isApk(File f) {
        return f != null && f.getName().toLowerCase(Locale.US).endsWith(".apk");
    }

    /** 有没有「安装未知应用」的权限（API 26 才需要）。 */
    public static boolean canInstall(Context c) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return c.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable e) {
            return true;
        }
    }

    /** 系统安装器的 Intent；拿不到 FileProvider 就返回 null。 */
    public static Intent intentFor(Context c, File apk) {
        try {
            Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, MIME_APK);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return i;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 去开「安装未知应用」。 */
    public static Intent settingsIntent(Context c) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return i;
        } catch (Throwable e) {
            return new Intent(Settings.ACTION_SECURITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
    }

    /** 直接拉系统安装器。成功返回 true。 */
    public static boolean open(Context c, File apk) {
        if (apk == null || !apk.exists()) return false;
        if (!canInstall(c)) {
            try {
                c.startActivity(settingsIntent(c));
            } catch (Throwable ignored) {
            }
            return false;
        }
        Intent i = intentFor(c, apk);
        if (i == null) return false;
        try {
            c.startActivity(i);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * 给通知用的 PendingIntent：
     * 有安装权限 → 点开直接是系统安装器；没权限 → 点开是「允许安装」设置页。
     * 两种情况都比「回到一个已经把任务清空的列表页、点了没反应」有用。
     */
    public static PendingIntent pending(Context c, File apk, int code) {
        Intent i = (apk != null && apk.exists() && canInstall(c))
                ? intentFor(c, apk) : settingsIntent(c);
        if (i == null) i = settingsIntent(c);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        try {
            return PendingIntent.getActivity(c, code, i, flags);
        } catch (Throwable e) {
            return null;
        }
    }
}
