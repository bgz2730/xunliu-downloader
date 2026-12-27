package com.xunliu.downloader;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;

/**
 * 下载完成后往系统「下载」目录复制一份（Download/迅流下载/），
 * 这样在小米/红米自带的文件管理里能直接看到，不用去 Android/data 里翻。
 */
public final class PublicStore {

    private PublicStore() {
    }

    public static String publish(Context c, File src, String name) {
        if (src == null || !src.exists() || src.length() == 0) return null;
        if (Build.VERSION.SDK_INT < 29) return null;   // 低版本走应用目录，避免要存储权限
        try {
            ContentResolver cr = c.getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name == null ? src.getName() : name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime(name == null ? src.getName() : name));
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/迅流下载");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return null;
            OutputStream out = cr.openOutputStream(uri);
            if (out == null) return null;
            FileInputStream in = new FileInputStream(src);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            out.flush();
            out.close();
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, v, null, null);
            return "Download/迅流下载/" + (name == null ? src.getName() : name);
        } catch (Exception e) {
            return null;
        }
    }

    private static String mime(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".ipa")) return "application/octet-stream";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".txt") || n.endsWith(".log") || n.endsWith(".md")) return "text/plain";
        return "application/octet-stream";
    }
}
