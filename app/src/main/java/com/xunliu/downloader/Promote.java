package com.xunliu.downloader;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/**
 * 2.30.195：小米之外那些机型的「岛」。
 *
 * 现状（没法绕的）：华为实况窗、OPPO 实况通知、vivo 原子通知、荣耀灵动胶囊，
 * 都是各家私有协议，本地塞 extras 一律不认 —— 华为明确写了「不支持三方应用直接创建」，
 * 只能走 HMS Push Kit 的场景化消息 + 权益申请；另外几家同理要走各自开放平台。
 * 猜 key 塞进去只会给日志添垃圾，所以这里一个都不猜。
 *
 * 能真正跨厂商的只有一条：Android 16（API 36）起 AOSP 自带的 Live Updates。
 * 提权条件官方写明：
 *   · manifest 里声明 POST_PROMOTED_NOTIFICATIONS（非运行时权限）
 *   · setRequestPromotedOngoing(true) 主动请求提权
 *   · 必须 ongoing、必须有 contentTitle、不许带 customContentView（RemoteViews）
 *   · 渠道 importance 不能是 MIN
 *   · 状态栏胶囊文字用 setShortCriticalText，7 个字符以内能整段显示
 *
 * 项目 compileSdk 是 33，这两个方法编译期不存在，全走反射；调不到就当没这功能，
 * 老机型上什么都不发生，靠自绘那条 overlay 顶住。
 */
final class Promote {

    private Promote() {
    }

    /** 系统是不是 AOSP 16 以上（有 Live Updates 那套 API）。 */
    static boolean supported() {
        return Build.VERSION.SDK_INT >= 36;
    }

    /** 用户/系统有没有关掉提权。查不到就当能试。 */
    static boolean allowed(Context c) {
        if (!supported()) return false;
        try {
            NotificationManager m = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (m == null) return false;
            Object v = m.getClass().getMethod("canPostPromotedNotifications").invoke(m);
            return !(v instanceof Boolean) || (Boolean) v;
        } catch (Throwable e) {
            return true;
        }
    }

    /** 请求把这条通知提升成实时动态（状态栏胶囊 / 锁屏置顶）。 */
    static void request(Notification.Builder b) {
        if (b == null || !supported()) return;
        try {
            b.getClass().getMethod("setRequestPromotedOngoing", boolean.class).invoke(b, true);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 状态栏胶囊上那几个字。官方规则：整段放得下才显示；少于 7 个字符整段显示；
     * 放不下一半就只剩图标。所以传短的：下载传「62%」，授权传「待同意」。
     */
    static void chip(Notification.Builder b, String text) {
        if (b == null || text == null || !supported()) return;
        try {
            b.getClass().getMethod("setShortCriticalText", String.class).invoke(b, text);
        } catch (Throwable ignored) {
        }
    }
}
