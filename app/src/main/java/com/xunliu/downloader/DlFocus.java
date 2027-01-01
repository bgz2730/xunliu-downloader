package com.xunliu.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

/**
 * 2.30.194：下载进度上小米官方超级岛（焦点通知）。
 *
 * 跟自绘那条 overlay 不冲突 —— overlay 是「不管系统认不认都有」，这里是「系统认就上官方岛」：
 *   · 小米/Redmi/POCO，且应用拿到了焦点通知白名单（content://miui.statusbar.notification.public 的 canShowFocus）
 *   · 两个条件都满足才发；不满足就一声不响，绝不留一条多余的通知在通知栏
 *
 * 官方规矩（dev.mi.com 焦点通知开发指南）：
 *   · extras 里塞 String：notification.extras.putString("miui.focus.param", json)，图放 putBundle("miui.focus.pics")
 *   · param_v2 下 business / param_island / ticker / aodTitle 必填
 *   · timeout 单位是分钟，islandTimeout 单位是秒
 *   · 收岛要发一条 cancel:true 的同 id 通知，光 cancel(ID) 不够干净
 *   · 整段 param 不超过 3072 字节
 *
 * 没白名单以前只会在通知栏躺着，不会上岛 —— 那是权限的事，不是参数的事。
 */
public final class DlFocus {

    private static final String CH = "xunliu_dl_focus";
    private static final int ID = 4210;
    /** 图在 JSON 里的名字，真图放 miui.focus.pics 里。 */
    private static final String PIC = "miui.focus.pic_dl";

    /** 官方对更新频率没写死，但这是系统级岛，900ms 一次够顺也不折腾。 */
    private static final long GAP = 900;

    /**
     * 系统岛是不是真的在显示（小米焦点通知 / AOSP 16 实时动态任一成功发出去）。
     * 自绘那条 overlay 读它来决定要不要往下让一档，免得跟系统岛压在一起。
     */
    static volatile boolean active;

    private static long lastAt;
    private static String lastKey = "";
    /** canShowFocus 一次查询结果缓存：进程内查一次就够，中途开权限要重启 App 才生效。 */
    private static Boolean can;

    private DlFocus() {
    }

    static boolean miui() {
        String m = (Build.MANUFACTURER == null ? "" : Build.MANUFACTURER).toLowerCase();
        String b = (Build.BRAND == null ? "" : Build.BRAND).toLowerCase();
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")
                || b.contains("xiaomi") || b.contains("redmi") || b.contains("poco");
    }

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private static boolean allowed(Context c) {
        if (Build.VERSION.SDK_INT >= 33) {
            return c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    /** 有没有超级岛权限（白名单）。查不到就当没有。 */
    static boolean canShow(Context c) {
        if (c == null || !miui()) return false;
        if (can != null) return can;
        boolean v = false;
        try {
            Uri uri = Uri.parse("content://miui.statusbar.notification.public");
            Bundle in = new Bundle();
            in.putString("package", c.getPackageName());
            Bundle out = c.getContentResolver().call(uri, "canShowFocus", null, in);
            v = out != null && out.getBoolean("canShowFocus", false);
        } catch (Throwable ignored) {
        }
        can = v;
        return v;
    }

    private static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = nm(c);
        if (m == null) return;
        NotificationChannel ch = new NotificationChannel(CH, "下载进度岛",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("下载时在超级岛上看进度，不响不震");
        ch.setShowBadge(false);
        ch.enableVibration(false);
        ch.setSound(null, null);
        m.createNotificationChannel(ch);
    }

    private static PendingIntent open(Context c) {
        try {
            Intent i = new Intent(c, DownloadsActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int f = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
            return PendingIntent.getActivity(c, 78, i, f);
        } catch (Throwable e) {
            return null;
        }
    }

    private static Bundle pics(Context c) {
        Bundle b = new Bundle();
        try {
            b.putParcelable(PIC, Icon.createWithResource(c, android.R.drawable.stat_sys_download));
        } catch (Throwable ignored) {
        }
        return b;
    }

    /**
     * 推一帧进度上去。
     *
     * @param unknown 大小未知（chunked 流），百分比没意义，岛里显示已下多少
     */
    static void push(Context c, String name, int pct, long speed, boolean unknown,
                     long done, long size) {
        if (c == null || name == null) return;
        if (!allowed(c)) return;
        // 小米走官方焦点通知；小米之外（含华为/OPPO/vivo/荣耀）只有 AOSP 16 的原生提权这一条路。
        // 小米优先，不再额外请求提权 —— 两头都上会打架。
        boolean miuiOk = miui() && canShow(c);
        boolean promoOk = !miuiOk && Promote.supported() && Promote.allowed(c);
        if (!miuiOk && !promoOk) return;

        long now = System.currentTimeMillis();
        String head = unknown ? Fmt.size(done) : (pct + "%");
        String right = speed > 0 ? Fmt.speed(speed) : (unknown ? "" : "下载中");
        String key = head + "|" + right + "|" + name;
        if (key.equals(lastKey) && now - lastAt < GAP) return;
        if (now - lastAt < GAP / 2) return;
        lastAt = now;
        lastKey = key;

        try {
            channel(c);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(name)
                    .setContentText(head + (right.isEmpty() ? "" : " · " + right))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_PROGRESS);
            if (!unknown && size > 0) b.setProgress(100, pct, false);
            if (Build.VERSION.SDK_INT >= 21) b.setVisibility(Notification.VISIBILITY_PUBLIC);
            PendingIntent pi = open(c);
            if (pi != null) b.setContentIntent(pi);

            if (promoOk) {
                Promote.request(b);
                Promote.chip(b, head);
            }
            Notification n = b.build();
            if (miuiOk) {
                n.extras.putString("miui.focus.param", json(head, right, name, unknown));
                n.extras.putBundle("miui.focus.pics", pics(c));
            }
            NotificationManager m = nm(c);
            if (m != null) m.notify(ID, n);
            if (!active) {
                active = true;
                DlPinService.relayout();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 收岛：按官方要求发一条 cancel:true，再撤通知。 */
    static void end(Context c) {
        if (c == null) return;
        lastKey = "";
        lastAt = 0;
        if (active) {
            active = false;
            DlPinService.relayout();
        }
        try {
            NotificationManager m = nm(c);
            if (m == null) return;
            if (miui() && canShow(c)) {
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(c, CH) : new Notification.Builder(c);
                b.setSmallIcon(android.R.drawable.stat_sys_download)
                        .setContentTitle("下载岛收起来了")
                        .setOngoing(false)
                        .setOnlyAlertOnce(true)
                        .setShowWhen(false);
                Notification n = b.build();
                n.extras.putString("miui.focus.param", cancelJson());
                m.notify(ID, n);
            }
            m.cancel(ID);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 岛参数。3072 字节上限，这里 ~1.2KB。
     * 大岛 A 区放「下载中 / 百分比 / 文件名」，B 区放速度；小岛左右各一小段字。
     */
    private static String json(String head, String right, String name, boolean unknown) {
        String nm = esc(name);
        String h = esc(head);
        String r = esc(right);
        StringBuilder j = new StringBuilder(1400);
        j.append("{\"param_v2\":{");
        j.append("\"protocol\":1,");
        j.append("\"business\":\"download\",");
        j.append("\"islandFirstFloat\":false,");
        j.append("\"enableFloat\":false,");
        j.append("\"updatable\":true,");
        j.append("\"timeout\":120,");
        j.append("\"filterWhenNoPermission\":false,");
        j.append("\"ticker\":\"").append(nm).append("\",");
        j.append("\"aodTitle\":\"").append(h).append(" 下载中\",");
        j.append("\"param_island\":{");
        j.append("\"islandProperty\":1,");
        j.append("\"islandTimeout\":7200,");
        j.append("\"bigIslandArea\":{");
        j.append("\"imageTextInfoLeft\":{\"type\":1,");
        j.append("\"picInfo\":{\"type\":1,\"pic\":\"").append(PIC).append("\"},");
        j.append("\"textInfo\":{\"frontTitle\":\"下载中\",\"title\":\"").append(h)
                .append("\",\"content\":\"").append(nm).append("\",\"useHighLight\":false}},");
        j.append("\"imageTextInfoRight\":{\"type\":2,\"textInfo\":{\"title\":\"")
                .append(r).append("\"}}");
        j.append("},");
        j.append("\"smallIslandArea\":{");
        j.append("\"imageTextInfoLeft\":{\"type\":1,");
        j.append("\"picInfo\":{\"type\":1,\"pic\":\"").append(PIC).append("\"},");
        j.append("\"textInfo\":{\"title\":\"").append(h).append("\"}},");
        j.append("\"imageTextInfoRight\":{\"type\":2,\"textInfo\":{\"title\":\"")
                .append(esc(shortSpeed(right))).append("\"}}");
        j.append("}");
        j.append("},");
        j.append("\"baseInfo\":{\"type\":1,");
        j.append("\"title\":\"").append(h).append("\",");
        j.append("\"content\":\"").append(nm).append("\",");
        j.append("\"colorTitle\":\"#FFEDEDED\",\"colorContent\":\"#FF9AA3B2\"},");
        j.append("\"hintInfo\":{\"type\":1,\"title\":\"")
                .append(unknown ? "点开看下载任务" : "点开看下载任务")
                .append("\"}");
        j.append("}}");
        return j.toString();
    }

    /** 收岛那一条。只带最小必填 + cancel。 */
    private static String cancelJson() {
        return "{\"param_v2\":{\"protocol\":1,\"business\":\"download\",\"cancel\":true,"
                + "\"updatable\":false,\"ticker\":\"下载结束\",\"aodTitle\":\"下载结束\","
                + "\"param_island\":{\"islandProperty\":1,\"islandTimeout\":1,"
                + "\"bigIslandArea\":{\"imageTextInfoLeft\":{\"type\":1,"
                + "\"textInfo\":{\"title\":\"下载结束\"}}},"
                + "\"smallIslandArea\":{\"imageTextInfoLeft\":{\"type\":1,"
                + "\"textInfo\":{\"title\":\"完\"}}}}}}";
    }

    /** 小岛右边只放得下几个字，把「6.9 MB/s」压成「6.9M」。 */
    private static String shortSpeed(String s) {
        if (s == null) return "";
        return s.replace(" ", "").replace("/s", "").replace("MB", "M").replace("KB", "K");
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.toString();
    }
}
