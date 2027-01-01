package com.xunliu.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;

/**
 * 2.30.184：授权码的常驻通知。
 *
 * 为什么不用自绘胶囊就够了：自绘那条挂在 Activity 的 DecorView 上，登录弹层是独立窗口、
 * 盖在它上面 —— 要码的时候弹层正开着，胶囊根本露不出来，看起来就是「没上岛」。
 * 通知在系统层，弹层、浏览器、别的 App 都压不住它。
 *
 * 小米 / Redmi / POCO（HyperOS 的「超级岛」= 焦点通知）：除了标准 CATEGORY_PROGRESS，
 * 再塞 miui.focus.param 那套 extras —— 跟下载进度条用的是同一套写法，系统认就上岛，
 * 不认就退化成普通常驻通知，不会报错。别的厂商不加这些字段。
 */
public final class GhAuth {

    private static final String CH = "xunliu_gh_auth";
    private static final int ID = 4207;

    private GhAuth() {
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

    private static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = nm(c);
        if (m == null) return;
        NotificationChannel ch = new NotificationChannel(CH, "授权登录",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("等你在网页上确认授权时，这串码会一直挂在通知栏");
        ch.setShowBadge(false);
        ch.enableVibration(false);
        ch.setSound(null, null);
        m.createNotificationChannel(ch);
    }

    /** 是不是小米系：超级岛（焦点通知）只有这几家认 miui.focus.* 那套字段。 */
    private static boolean miui() {
        String m = (Build.MANUFACTURER == null ? "" : Build.MANUFACTURER).toLowerCase();
        String b = (Build.BRAND == null ? "" : Build.BRAND).toLowerCase();
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")
                || b.contains("xiaomi") || b.contains("redmi") || b.contains("poco");
    }

    private static PendingIntent open(Context c) {
        try {
            Intent i = new Intent(c, MainActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int f = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
            return PendingIntent.getActivity(c, 77, i, f);
        } catch (Throwable e) {
            return null;
        }
    }

    /** 码回来了：挂着等同意。minutes 是剩余分钟。 */
    public static void start(Context c, String code, int minutes) {
        if (c == null || code == null || code.isEmpty()) return;
        if (!allowed(c)) return;
        try {
            channel(c);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            String sub = "剩余 " + Math.max(1, minutes) + " 分钟";
            b.setSmallIcon(android.R.drawable.ic_lock_lock)
                    .setContentTitle(code)
                    .setContentText("在 GitHub 网页上点同意，这边自己就会登上")
                    .setSubText(sub)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setProgress(15, Math.max(1, Math.min(15, minutes)), false);
            if (Build.VERSION.SDK_INT >= 21) b.setVisibility(Notification.VISIBILITY_PUBLIC);
            PendingIntent pi = open(c);
            if (pi != null) b.setContentIntent(pi);
            // 小米走焦点通知；小米之外（AOSP 16）请求原生提权，状态栏胶囊写「待同意」
            if (!miui() && Promote.supported() && Promote.allowed(c)) {
                Promote.request(b);
                Promote.chip(b, "待同意");
            }
            Notification n = b.build();
            focus(c, n, code, "在网页上点同意，这边自己登上", Math.max(1, minutes), true);
            NotificationManager m = nm(c);
            if (m != null) m.notify(ID, n);
        } catch (Throwable ignored) {
        }
    }

    /** 登上去了：通知变一句结果，三秒后自己撤。 */
    public static void ok(final Context c, final String login) {
        if (c == null) return;
        try {
            channel(c);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            String who = login == null || login.isEmpty() ? "GitHub 账号" : "@" + login;
            b.setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                    .setContentTitle("已连上 " + who)
                    .setContentText("令牌只存在本机，随时可以在「我的 GitHub」里退出")
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_STATUS);
            PendingIntent pi = open(c);
            if (pi != null) b.setContentIntent(pi);
            Notification n = b.build();
            focus(c, n, "已连上", who, 0, false);
            NotificationManager m = nm(c);
            if (m != null) m.notify(ID, n);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    stop(c);
                }
            }, 3200);
        } catch (Throwable ignored) {
        }
    }

    /** 没登成：短一句，撤掉。 */
    public static void no(final Context c, final String why) {
        if (c == null) return;
        try {
            channel(c);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle("这次没登上")
                    .setContentText(why == null ? "码过期了，重新要一个" : why)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_ERROR);
            Notification n = b.build();
            NotificationManager m = nm(c);
            if (m != null) m.notify(ID, n);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    stop(c);
                }
            }, 2600);
        } catch (Throwable ignored) {
        }
    }

    public static void stop(Context c) {
        try {
            NotificationManager m = nm(c);
            if (m != null) {
                // 小米官方：结束超级岛要发一条 cancel:true 的同 id 通知，只 cancel(ID) 岛会拖一会儿
                if (miui()) {
                    try {
                        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                                ? new Notification.Builder(c, CH) : new Notification.Builder(c);
                        b.setSmallIcon(android.R.drawable.ic_lock_lock)
                                .setContentTitle("授权码已撤")
                                .setOngoing(false)
                                .setOnlyAlertOnce(true)
                                .setShowWhen(false);
                        Notification n = b.build();
                        n.extras.putString("miui.focus.param", cancelJson());
                        m.notify(ID, n);
                    } catch (Throwable ignored) {
                    }
                }
                m.cancel(ID);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 收岛的最小参数：只带必填 + cancel。 */
    private static String cancelJson() {
        return "{\"param_v2\":{\"protocol\":1,\"business\":\"auth\",\"cancel\":true,"
                + "\"updatable\":false,\"ticker\":\"授权结束\",\"aodTitle\":\"授权结束\","
                + "\"param_island\":{\"islandProperty\":1,\"islandTimeout\":1,"
                + "\"bigIslandArea\":{\"imageTextInfoLeft\":{\"type\":1,"
                + "\"textInfo\":{\"title\":\"授权结束\"}}},"
                + "\"smallIslandArea\":{\"imageTextInfoLeft\":{\"type\":1,"
                + "\"textInfo\":{\"title\":\"完\"}}}}}}";
    }

    /** 焦点通知（超级岛）的图片 key。JSON 里 pic 字段填这个名字，pics Bundle 里放真图。 */
    private static final String PIC_LOCK = "miui.focus.pic_lock";

    /**
     * 应用有没有焦点通知（超级岛）权限。
     *
     * 小米系统对这个白名单卡得紧：第三方 App 默认没有，得发邮件申请。查不到一律当没有。
     * 没有也能发通知，只是不上岛 —— 参数照样塞，系统自己忽略。
     */
    public static boolean canFocus(Context c) {
        if (c == null || !miui()) return false;
        try {
            Uri uri = Uri.parse("content://miui.statusbar.notification.public");
            Bundle in = new Bundle();
            in.putString("package", c.getPackageName());
            Bundle out = c.getContentResolver().call(uri, "canShowFocus", null, in);
            return out != null && out.getBoolean("canShowFocus", false);
        } catch (Throwable e) {
            return false;
        }
    }

    /** 岛里要用的图。key 跟 JSON 里的 pic 字段一一对应。 */
    private static Bundle pics(Context c) {
        Bundle b = new Bundle();
        try {
            b.putParcelable(PIC_LOCK, Icon.createWithResource(c, android.R.drawable.ic_lock_lock));
        } catch (Throwable ignored) {
        }
        return b;
    }

    /**
     * 焦点通知 / 超级岛参数。
     *
     * 硬性规矩（小米官方）：
     *  - extras 里这个 key 必须是 <b>String</b>：notification.extras.putString("miui.focus.param", json)。
     *    上一版写成 putBundle 再套一层同名 String，系统按 String 读不到，整段被丢掉 —— 那就是没上岛的原因。
     *  - param_v2 下 business / param_island / ticker / aodTitle 都是必填，缺一个就可能整条不认。
     *  - 内容文案在 baseInfo 里，不在 param_v2 顶层。
     *  - 前置摄像头旁边那个摘要态小岛 = param_island.smallIslandArea；点开的大卡片 = bigIslandArea。
     */
    private static String islandJson(String code, String sub, int minutesLeft, boolean progress) {
        String c = esc(code);
        String s = esc(sub);
        StringBuilder j = new StringBuilder(1400);
        j.append("{\"param_v2\":{");
        j.append("\"protocol\":1,");
        j.append("\"business\":\"auth\",");
        j.append("\"islandFirstFloat\":false,");          // 第一次出现走摘要态，别automatic展开挡摄像头
        j.append("\"enableFloat\":false,");
        j.append("\"updatable\":true,");
        j.append("\"timeout\":20,");                      // 焦点通知 20 分钟后自己消失
        j.append("\"filterWhenNoPermission\":false,");    // 没权限时退化成普通通知，别把通知也吞掉
        // 状态栏（OS2 焦点通知文案）+ 息屏
        j.append("\"ticker\":\"").append(c).append("\",");
        // progress 那支以前只往 " 待同意" 后面接，没补逗号 —— 于是等同意这条（最常用的）JSON 直接断，
        // 系统读不成 JSON 就整段丢弃，表现就是「验证码从来不上岛」。
        j.append("\"aodTitle\":\"").append(c).append(progress ? " 待同意\"," : "\",");
        // 岛
        j.append("\"param_island\":{");
        j.append("\"islandProperty\":1,");
        j.append("\"islandTimeout\":").append(progress ? 1080 : 8).append(",");
        // 大岛：点开的卡片
        j.append("\"bigIslandArea\":{");
        j.append("\"imageTextInfoLeft\":{\"type\":1,");
        j.append("\"picInfo\":{\"type\":1,\"pic\":\"").append(PIC_LOCK).append("\"},");
        j.append("\"textInfo\":{\"frontTitle\":\"GitHub 授权\",\"title\":\"").append(c)
                .append("\",\"content\":\"").append(s).append("\",\"useHighLight\":false}},");
        j.append("\"imageTextInfoRight\":{\"type\":2,");
        j.append("\"textInfo\":{\"title\":\"").append(right(minutesLeft, true)).append("\"}}");
        j.append("},");
        // 小岛：前置摄像头两侧那个摘要态
        j.append("\"smallIslandArea\":{");
        j.append("\"imageTextInfoLeft\":{\"type\":1,");
        j.append("\"picInfo\":{\"type\":1,\"pic\":\"").append(PIC_LOCK).append("\"},");
        j.append("\"textInfo\":{\"title\":\"").append(c).append("\"}},");
        j.append("\"imageTextInfoRight\":{\"type\":2,");
        j.append("\"textInfo\":{\"title\":\"").append(right(minutesLeft, false)).append("\"}}");
        j.append("}");
        j.append("},");
        // 通知内容
        j.append("\"baseInfo\":{\"type\":1,");
        j.append("\"title\":\"").append(c).append("\",");
        j.append("\"content\":\"").append(s).append("\",");
        j.append("\"colorTitle\":\"#FFEDEDED\",\"colorContent\":\"#FF9AA3B2\"},");
        j.append("\"hintInfo\":{\"type\":1,\"title\":\"")
                .append(progress ? "点同意后这边自动登录" : "授权完成")
                .append("\"}");
        j.append("}}");
        return j.toString();
    }

    /**
     * 把岛参数挂到通知上。必须是 putString，别再套 Bundle。
     * 只有小米系才挂，别的机型不会看见 miui.focus.* 这些私有 key。
     */
    private static void focus(Context c, Notification n, String code, String sub,
                              int minutesLeft, boolean progress) {
        if (n == null || !miui()) return;
        try {
            n.extras.putString("miui.focus.param", islandJson(code, sub, minutesLeft, progress));
            n.extras.putBundle("miui.focus.pics", pics(c));
        } catch (Throwable ignored) {
        }
    }

    /** 右区那几个字。分钟用完了（成功/失败那条）就只说完成。 */
    private static String right(int minutesLeft, boolean longForm) {
        if (minutesLeft <= 0) return "完成";
        return Math.max(1, minutesLeft) + (longForm ? " 分钟" : " 分");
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
