package com.xunliu.downloader;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 输出目录：把「解包编译出来的东西」分区放好，方便一键去文件管理里翻。
 *
 * 迅流输出/
 *   ├─ APK软件/   编译出来的安装包
 *   ├─ 日志/      中文编译日志
 *   └─ 报错/      编译失败的中文说明（含原因与下一步）
 */
public final class OutDir {

    public static final String APK = "APK软件";
    public static final String LOG = "日志";
    public static final String ERR = "报错";
    public static final String SRC = "反编译源码";

    private OutDir() {
    }

    public static File root(Context c) {
        File base = c.getExternalFilesDir("Download");
        if (base == null) base = new File(c.getFilesDir(), "Download");
        File r = new File(base, "迅流输出");
        if (!r.exists()) r.mkdirs();
        return r;
    }

    public static File sub(Context c, String name) {
        File d = new File(root(c), name);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File apkDir(Context c) {
        return sub(c, APK);
    }

    public static File logDir(Context c) {
        return sub(c, LOG);
    }

    public static File errDir(Context c) {
        return sub(c, ERR);
    }

    public static File srcDir(Context c) {
        return sub(c, SRC);
    }

    public static int count(File dir) {
        File[] fs = dir == null ? null : dir.listFiles();
        return fs == null ? 0 : fs.length;
    }

    /** 写一个 UTF-8 文本文件（日志 / 报错说明）。 */
    public static File writeText(Context c, File dir, String name, String text) {
        try {
            File f = new File(dir, name);
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(text.getBytes("UTF-8"));
            fo.close();
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    /** 一键打开某个目录：先按文件夹去问文件管理器，不行就退化成文档选择器，再不行复制路径。 */
    public static String openFolder(Context c, File dir) {
        if (dir == null) return "目录还没创建";
        if (!dir.exists()) dir.mkdirs();
        // 1. 直接以文件夹 URI 交给文件管理器
        try {
            Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", dir);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "resource/folder");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return null;
        } catch (Exception ignored) {
        }
        // 2. 有的管理器只认 file:// （老版本系统才允许）
        try {
            if (Build.VERSION.SDK_INT < 24) {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.fromFile(dir), "resource/folder");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                return null;
            }
        } catch (Exception ignored) {
        }
        // 3. 退化成「在软件里看清单」由调用方处理，这里只回路径
        return dir.getAbsolutePath();
    }
}
