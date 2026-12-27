package com.xunliu.downloader.log;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;

/**
 * 「上次是不是正常退出」的运行标记 —— 专门用来抓那些**进程根本没机会写日志**的死亡：
 * native crash（signal 直接杀进程）、被系统低内存杀掉、被用户「强行停止」、被厂商省电策略清理。
 *
 * 原理很简单，也很土，但有效：
 *   1. 启动时先看上次留下的标记文件：如果它写着「还没收尾」，那上次就是非正常死亡 → 记一条 crash.prev；
 *   2. 然后写一份新标记（pid、启动时间、心跳时间、当时页面、内存、trim 等级、环境快照）；
 *   3. 运行期间每 5 秒更新一次心跳（由 AnrWatch 的看门狗线程顺手做，不额外开线程）；
 *   4. 用户正常退出（最后一个页面 finish）时把标记改成 clean=true。
 *
 * 这样下次启动就知道：上次活了多少秒、死的时候在哪一页、内存剩多少、是不是正好被系统通知过内存紧张。
 *
 * 线程：begin / markClean / markCrash 主线程调用；beat() 由看门狗线程调用。
 * 文件读写都在锁里做，几 KB，不会卡主线程（begin 只在启动一次性执行）。
 */
public final class LastRun {

    private static final String FILE = "last_run.json";

    private static volatile File file;
    private static volatile JSONObject cur;      // 本次运行的标记，beat() 只改内存对象，定期落盘
    private static volatile long savedAt = 0;

    private LastRun() {
    }

    /**
     * 启动时调用一次：检查上次是否异常结束，然后写本次的新标记。
     *
     * @param c Application Context
     */
    public static synchronized void begin(Context c) {
        if (c == null) return;
        try {
            file = new File(c.getFilesDir(), FILE);
        } catch (Throwable t) {
            return;
        }
        JSONObject old = read();
        if (old != null) reportPrev(old);

        JSONObject now = new JSONObject();
        try {
            now.put("pid", android.os.Process.myPid());                 // 进程号
            now.put("start", System.currentTimeMillis());               // 启动时刻（墙钟，毫秒）
            now.put("beat", System.currentTimeMillis());                // 最后心跳（毫秒）
            now.put("clean", false);                                    // 是否正常退出
            now.put("crash", false);                                    // 是否已捕获到 Java 崩溃
            now.put("uptime", android.os.SystemClock.elapsedRealtime() / 1000); // 开机到现在的秒数（判断是否刚重启）
            now.put("page", Logx.pageNow());                            // 当时页面
            now.put("trim", MemWatch.trim());                           // 最近一次内存紧张等级
            now.put("availMB", MemWatch.availMB());                     // 可用内存（MB）
            now.put("fg", com.xunliu.downloader.App.isForeground());     // 是否在前台
        } catch (Throwable ignored) {
        }
        cur = now;
        flush();
        savedAt = System.currentTimeMillis();
    }

    /** 心跳：由看门狗每 5 秒调一次（顺带把页面 / 内存 / trim 刷进标记）。线程：后台。 */
    public static void beat() {
        JSONObject o = cur;
        if (o == null) return;
        try {
            o.put("beat", System.currentTimeMillis());
            o.put("page", Logx.pageNow());
            o.put("trim", MemWatch.trim());
            o.put("availMB", MemWatch.availMB());
            o.put("fg", com.xunliu.downloader.App.isForeground());       // 死之前是不是在前台
        } catch (Throwable ignored) {
        }
        long now = System.currentTimeMillis();
        if (now - savedAt < 15000) return;    // 15 秒才落一次盘，避免频繁写
        savedAt = now;
        flush();
    }

    /**
     * 前后台切换（2.16.7）：**立刻**把 fg 写进标记并落盘，不等 15 秒节流。
     *
     * <p>为什么必须立刻：0617 那份日志里，用户 22:18:27 正常 page.exit 切后台（还打了 mem.trim），
     * 进程随后被 MIUI 清掉；下次启动却报 ERROR「上次进程在前台时异常结束」。原因是 fg 只在
     * beat() 每 15 秒落盘时更新 —— 切后台那一秒被杀，文件里留的还是上一次的前台 true。
     * 于是「后台被回收」这种用户无感的事被写成了「前台闪退」，正是最招人烦的误报。
     */
    public static synchronized void setFg(boolean fg) {
        JSONObject o = cur;
        if (o == null) return;
        try {
            if (o.optBoolean("fg", true) == fg) return;   // 没变就不写盘
            o.put("fg", fg);
            o.put("beat", System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        savedAt = 0;
        try {
            flush();
        } catch (Throwable ignored) {
        }
    }

    /** 捕获到 Java 崩溃：标记成 crash（这样下次启动不会再重复报 crash.prev）。线程：崩溃线程。 */
    public static void markCrash() {
        JSONObject o = cur;
        if (o == null) return;
        try {
            o.put("crash", true);
            o.put("beat", System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        flush();
    }

    /** 正常退出（最后一个页面 finish）：标记 clean。线程：主线程。 */
    public static void markClean() {
        JSONObject o = cur;
        if (o == null) return;
        try {
            o.put("clean", true);
            o.put("beat", System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        flush();
    }

    // ------------------------------------------------------------------ 上次 / 本次标记的读写

    /** 读上次的标记，读不到返回 null。 */
    private static JSONObject read() {
        try {
            File f = file;
            if (f == null || !f.exists() || f.length() <= 0) return null;
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            byte[] buf = new byte[(int) Math.min(f.length(), 8192)];
            raf.readFully(buf);
            raf.close();
            return new JSONObject(new String(buf, "UTF-8"));
        } catch (Throwable t) {
            return null;
        }
    }

    /** 把内存里的标记写盘（先写临时文件再改名，避免写一半被杀留下坏 JSON）。 */
    private static synchronized void flush() {
        JSONObject o = cur;
        File f = file;
        if (o == null || f == null) return;
        try {
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(o.toString().getBytes("UTF-8"));
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Throwable ignored) {
            }
            fos.close();
            if (!tmp.renameTo(f)) {
                // rename 失败（极少见）：退化成直接覆盖写
                FileOutputStream out = new FileOutputStream(f);
                out.write(o.toString().getBytes("UTF-8"));
                out.close();
                tmp.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 上次没正常结束 → 记一条 crash.prev（ERROR）。
     * 这是「用户说闪退，但日志里一条崩溃都没有」时唯一的现场证据。
     */
    private static void reportPrev(JSONObject old) {
        try {
            boolean clean = old.optBoolean("clean", false);
            boolean crashed = old.optBoolean("crash", false);
            if (clean || crashed) return;      // 正常退出 / 崩溃已经单独记过，不重复报

            long beat = old.optLong("beat", 0);
            long diedAt = beat > 0 ? beat : old.optLong("start", 0);
            long ageMs = diedAt > 0 ? Math.max(0, System.currentTimeMillis() - diedAt) : -1;

            boolean fg = old.optBoolean("fg", true);
            JSONObject d = new JSONObject();
            d.put("reason", fg
                    ? "上次进程在前台时异常结束（可能是 native crash / 被强行停止）"
                    : "上次进程在后台被回收（系统低内存或厂商省电清理，用户通常无感）");
            d.put("last_fg", fg);                                       // 死之前在前台还是后台
            d.put("last_page", old.optString("page"));                  // 上次最后所在的页面
            d.put("died_ago_ms", ageMs);                                // 距最后一次心跳多久（毫秒）
            d.put("started_ago_ms", old.optLong("start", 0) > 0
                    ? System.currentTimeMillis() - old.optLong("start", 0) : -1); // 那次进程活了多久（毫秒）
            d.put("last_trim", old.optInt("trim", -1));                  // 上次最后的内存紧张等级
            d.put("last_avail_mb", old.optLong("availMB", -1));          // 上次最后可用内存（MB）
            d.put("last_pid", old.optInt("pid", -1));                    // 上次进程号
            d.put("note", "崩溃堆栈不在本进程内，native crash 需要 tombstone / 复现日志配合");
            String msg = "上次进程异常结束 · 最后页面 " + old.optString("page")
                    + (ageMs >= 0 ? " · 心跳停在 " + (ageMs / 1000) + " 秒前" : "");
            if (fg) {
                // 前台死的：这是真正的「闪退但日志里没有崩溃」，必须 ERROR 级别
                Logx.eventError(Logx.CRASH, LogEvents.CRASH_PREV, msg, d);
            } else {
                // 后台被回收：绝大多数情况用户无感，WARN 记录即可，别当成崩溃吓人
                Logx.eventWarn(Logx.CRASH, LogEvents.CRASH_PREV, msg, d);
            }
        } catch (Throwable ignored) {
        }
    }
}
