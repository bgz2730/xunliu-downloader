package com.xunliu.downloader;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;

/**
 * 前端对「后端 App」的唯一出口（不联网，全在本机）。
 * <p>
 * 两个 App 各有自己的沙箱，后端读不到前端的 SharedPreferences，所以这里开一个 ContentProvider：
 * <ul>
 *   <li>authority：{@link #AUTHORITY}</li>
 *   <li>权限：{@link #PERM}，protectionLevel=signature —— 只有用同一张证书签名的 App 才拿得到，
 *       别的 App 装了也读不出来（系统在 IPC 层就拒了）</li>
 * </ul>
 * 对外只给脱敏数据：账号名、昵称、时间、状态、四项功能计数。盐和密码哈希永不出这个进程。
 * 写操作走 {@link #call}，方法名见常量 M_*。
 */
public class AuthProvider extends ContentProvider {

    public static final String AUTHORITY = "com.xunliu.downloader.xl.auth";
    public static final String PERM = "com.xunliu.downloader.xl.permission.AUTH";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY + "/accounts");

    public static final String M_PING = "ping";
    public static final String M_LIST = "list";
    public static final String M_RESET = "reset";
    public static final String M_BAN = "ban";
    public static final String M_REMOVE = "remove";
    public static final String M_NICK = "nick";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor c = new MatrixCursor(new String[]{"json"});
        c.addRow(new Object[]{Auth.exportJson(getContext())});
        return c;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (method == null) {
            out.putBoolean("ok", false);
            out.putString("msg", "缺少方法名");
            return out;
        }
        String user = extras == null ? null : extras.getString("user");
        try {
            switch (method) {
                case M_PING: {
                    out.putBoolean("ok", true);
                    out.putString("version", AppConfig.VERSION_NAME);
                    out.putString("app", getContext().getPackageName());
                    return out;
                }
                case M_LIST: {
                    out.putBoolean("ok", true);
                    out.putString("json", Auth.exportJson(getContext()));
                    return out;
                }
                case M_RESET: {
                    String pass = extras == null ? null : extras.getString("pass");
                    String e = Auth.resetPass(getContext(), user, pass);
                    out.putBoolean("ok", e == null);
                    out.putString("msg", e == null ? "" : e);
                    return out;
                }
                case M_BAN: {
                    boolean ban = extras == null || extras.getBoolean("ban", true);
                    Auth.setBanned(getContext(), user, ban);
                    out.putBoolean("ok", true);
                    out.putString("msg", ban ? "已停用" : "已启用");
                    return out;
                }
                case M_REMOVE: {
                    Auth.remove(getContext(), user);
                    out.putBoolean("ok", true);
                    out.putString("msg", "已删除");
                    return out;
                }
                case M_NICK: {
                    String nick = extras == null ? null : extras.getString("nick");
                    Auth.setNick(getContext(), user, nick);
                    out.putBoolean("ok", true);
                    out.putString("msg", "已保存");
                    return out;
                }
                default:
                    out.putBoolean("ok", false);
                    out.putString("msg", "未知方法 " + method);
                    return out;
            }
        } catch (Throwable t) {
            out.putBoolean("ok", false);
            out.putString("msg", t.getClass().getSimpleName());
            return out;
        }
    }

    @Override
    public String getType(Uri uri) {
        return TextUtils.isEmpty(uri == null ? null : uri.toString()) ? null : "vnd.android.cursor.item/xl-auth";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
