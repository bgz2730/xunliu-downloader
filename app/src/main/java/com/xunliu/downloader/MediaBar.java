package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.view.MotionEvent;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * 站外音乐播放条（2.30.33 起，2.30.384 改常驻悬浮）。
 *
 * <p>三版演进：
 * <ul>
 *   <li>2.30.33：Dialog 贴底一条，页面一销毁就停；</li>
 *   <li>2.30.383：加进度条（播放 + 缓冲 + 时间 + 可拖）、15 秒超时、点了立刻出条；</li>
 *   <li>2.30.384：不再是 Dialog —— 直接挂在 Activity 窗口最外层（decorView 是一个 FrameLayout），
 *       配合 {@code App} 里的 {@code ActivityLifecycleCallbacks}：进哪个页面就贴到哪个页面，
 *       退到后台、切页面、关面板都不停播，只有点「关」或者进程结束才真停。
 *       这就是用户要的「常驻悬浮」：它的存在不依赖任何页面。</li>
 * </ul>
 *
 * <p>为什么不做系统级悬浮窗（SYSTEM_ALERT_WINDOW）：要单独权限弹窗，且跑在其他 App 上属于另一套
 * 交互；这里常驻在 Git.App 内所有页面 + 后台继续出声，已经覆盖「边刷商店边听」的用法。
 */
public final class MediaBar {

    private static MediaPlayer MP;
    private static View CARD;
    private static Activity HOST;

    private static TextView titleView;
    private static PlayDot playBtn;
    private static TextView timeNow;
    private static TextView timeAll;
    private static WaveBar seek;
    private static boolean playing;

    /** 2.30.401：整条胶囊本体（可拖，固定右下）。 */
    private static DragPill PILL;
    /** 记住用户拖到哪，切页面重建视图不跳回原位。 -1 表示还没定位过。 */
    private static int POS_X = -1;
    private static int POS_Y = -1;
    /** 2.30.403：只剩一颗播点，整块就是 26dp 圆 + 6dp 边距 = 38dp。 */
    private static final int W_FULL = 38;
    /** 2.30.407：自动播放从第 30 秒（高潮段）起播，普通点播传 0。 */
    private static int START_MS = 0;
    private static String CUR_URL = "";
    /** 2.30.409：自动播放传进来的「这首放不了就换下一首」回调；点播传 null。 */
    private static Runnable RETRY;
    /** 已经 onPrepared 过（15 秒超时只在没准备好时才判失败，别把暂停误杀）。 */
    private static boolean READY;
    /** 2.30.410：最近一次播放失败原因（点播点/自动播都写这里，用户点播点直接看到）。 */
    private static String LAST_ERR = "";
    /** 2.30.416：每换一首/一 stop 就加一；后台下载线程靠它判断自己是不是过期任务。 */
    private static volatile long JOB = 0L;
    /** 音频焦点监听：全 App 一份，别每次 new 泄漏。 */
    static android.media.AudioManager.OnAudioFocusChangeListener FOCUS;

    /** 当前这条的标题，换页面重建视图时按它还原。 */
    private static String CUR_TITLE = "";
    /** 卡在哪一步：0 取源中 / 1 播放中 / 2 暂停 / 3 播完 / 4 出错 */
    private static int STATE;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            syncProgress();
            if (MP != null) UI.postDelayed(this, 500);
        }
    };

    private MediaBar() {
    }

    // ---------------------------------------------------------------- 对外

    /** 播一首。同一时间只留一条，新歌进来先停旧的。 */
    public static void play(final Activity act, final String title, final String url) {
        play(act, title, url, 0);
    }

    /**
     * 同上，但可以从第 {@code startMs} 毫秒开播（切掉前奏，用户点「高潮段」时用）。
     *
     * <p>2.30.416：在线直链不再直接喂给 MediaPlayer —— 先落到本机缓存文件再按文件播。
     * 用户实测「本地文件是响的、在线直链不响」，说明播放器链路没问题，病在
     * Stagefright 直接吃 http 直链这一环（签名 URL 里的 + / 明文 http / CDN 重定向
     * 各家机型处理不一）。落盘一律由 HttpURLConnection 去拿，编码和 Referer 都是一次性的。
     */
    public static void play(final Activity act, final String title, final String url, final int startMs) {
        if (isNet(url)) {
            playNet(act, title, url, startMs);
            return;
        }
        playLocal(act, title, url, startMs);
    }

    /** 是不是网络直链（http/https）。file:// 或 /sdcard 路径走 playLocal。 */
    private static boolean isNet(String u) {
        return u != null && (u.startsWith("http://") || u.startsWith("https://"));
    }

    /**
     * 在线曲：先下到 {@code cacheDir/mbcache} 再按本地文件起播。
     * <p>缓存命中（>200KB）直接播，命中不到就现下；25 秒没落盘算失败。
     * 换歌 / 停止会把 {@link #JOB} 加一，旧线程写完也不落地、不回调。
     */
    private static void playNet(final Activity act, final String title, final String url, final int startMs) {
        stop();
        HOST = act;
        CUR_TITLE = title == null ? "" : title;
        CUR_URL = url;
        START_MS = Math.max(0, startMs);
        STATE = 0;
        READY = false;
        RETRY = null;
        LAST_ERR = "";
        attach(act);
        final long my = JOB;
        final java.io.File dir = new java.io.File(act.getCacheDir(), "mbcache");
        if (!dir.exists()) dir.mkdirs();
        prune(dir);
        final java.io.File f = new java.io.File(dir, md5hex(url) + ".mp3");
        if (f.exists() && f.length() > 200000L) {
            playLocal(act, title, "file://" + f.getAbsolutePath(), startMs);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                java.io.InputStream in = null;
                java.io.FileOutputStream out = null;
                final java.io.File tmp = new java.io.File(dir, f.getName() + ".part");
                long t0 = System.currentTimeMillis();
                long total = 0;
                try {
                    java.net.HttpURLConnection c =
                            (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setConnectTimeout(9000);
                    c.setReadTimeout(20000);
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; 23117RK66C) "
                            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
                    if (url.contains("music.126.net") || url.contains("music.163.com")) {
                        c.setRequestProperty("Referer", "https://music.163.com/");
                    } else if (url.contains("kuwo.cn")) {
                        c.setRequestProperty("Referer", "https://www.kuwo.cn/");
                    } else if (url.contains("kugou")) {
                        c.setRequestProperty("Referer", "https://m.kugou.com/");
                    }
                    int code = c.getResponseCode();
                    if (code != 200 && code != 206) {
                        err = "下载失败 HTTP " + code;
                    } else {
                        in = c.getInputStream();
                        out = new java.io.FileOutputStream(tmp);
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            total += n;
                            if (total > 40L * 1024 * 1024) break;
                            if (my != JOB) break;
                        }
                        out.flush();
                        out.close();
                        out = null;
                        if (total < 60000L) {
                            err = "只拿到 " + total + " 字节，不是音频";
                        } else if (!tmp.renameTo(f)) {
                            err = "缓存写不进去";
                        }
                    }
                } catch (Throwable t) {
                    err = "下载出错 " + t.getClass().getSimpleName();
                } finally {
                    try {
                        if (in != null) in.close();
                    } catch (Throwable ig) {
                    }
                    try {
                        if (out != null) out.close();
                    } catch (Throwable ig) {
                    }
                    if (err != null) {
                        try {
                            tmp.delete();
                        } catch (Throwable ig) {
                        }
                    }
                }
                if (my != JOB) return;
                final String e = err;
                final long cost = System.currentTimeMillis() - t0;
                final long len = f.length();
                UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (my != JOB) return;
                        if (e == null) {
                            com.xunliu.downloader.log.Logx.eventWarn(
                                    com.xunliu.downloader.log.Logx.UX,
                                    "media.fetch.ok", (cost / 1000f) + "s / " + len + "B", null);
                            playLocal(act, title, "file://" + f.getAbsolutePath(), START_MS);
                        } else {
                            com.xunliu.downloader.log.Logx.eventWarn(
                                    com.xunliu.downloader.log.Logx.UX, "media.fetch.err", e, null);
                            fail(e);
                        }
                    }
                });
            }
        }, "mb-fetch").start();
        UI.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (my == JOB && STATE == 0 && !f.exists()) {
                    fail("25 秒还没下完，网络太慢");
                }
            }
        }, 25000L);
    }

    /** 缓存目录留最近 8 首，别的删掉，别把 cacheDir 撑爆。 */
    private static void prune(java.io.File dir) {
        try {
            java.io.File[] all = dir.listFiles();
            if (all == null || all.length < 9) return;
            java.util.Arrays.sort(all, new java.util.Comparator<java.io.File>() {
                @Override
                public int compare(java.io.File a, java.io.File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (int i = 0; i < all.length - 8; i++) all[i].delete();
        } catch (Throwable ignored) {
        }
    }

    private static String md5hex(String s) {
        try {
            java.security.MessageDigest d = java.security.MessageDigest.getInstance("MD5");
            byte[] b = d.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < b.length; i++) sb.append(String.format("%02x", b[i] & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** 本地文件（file:// 或绝对路径）直接起播。 */
    private static void playLocal(final Activity act, final String title, final String url, final int startMs) {
        // 只停上一个播放器，不动悬浮点（在线曲下载完再起播时，点不能消失一下又出现）
        stopPlayerOnly();
        RETRY = null;
        READY = false;
        START_MS = Math.max(0, startMs);
        CUR_URL = url == null ? "" : url;
        HOST = act;
        CUR_TITLE = title == null ? "" : title;
        STATE = 0;
        attach(act);
        try {
            MP = new MediaPlayer();
            MP.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            // 2.30.413：媒体音量是 0 的时候，一切「正常」但用户什么都听不到 ——
            // 这是「界面在、没声音、也没有报错」最容易被漏掉的一环。这里抬到 30% 并记一笔。
            try {
                android.media.AudioManager amv = (android.media.AudioManager)
                        act.getSystemService(android.content.Context.AUDIO_SERVICE);
                if (amv != null) {
                    int vol = amv.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
                    int max = amv.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                    com.xunliu.downloader.log.Logx.eventWarn(
                            com.xunliu.downloader.log.Logx.UX,
                            "media.vol", vol + "/" + max, null);
                    if (vol <= 0 && max > 0) {
                        int target = Math.max(1, Math.round(max * 0.3f));
                        amv.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
                        com.xunliu.downloader.log.Logx.eventWarn(
                                com.xunliu.downloader.log.Logx.UX,
                                "media.vol.up", String.valueOf(target), null);
                    }
                }
            } catch (Throwable ignored) {
            }
            // 2.30.391：边用软件边听 —— 熄屏/切后台也不掐断，屏锁了照样走音频轨
            try {
                MP.setWakeMode(act.getApplicationContext(),
                        android.os.PowerManager.PARTIAL_WAKE_LOCK);
            } catch (Throwable ignored) {
            }
            // 音频焦点：来电 / 别人放歌时让位，让完再回来，不在两个播放器中间抢
            try {
                android.media.AudioManager am = (android.media.AudioManager)
                        act.getSystemService(android.content.Context.AUDIO_SERVICE);
                if (am != null && FOCUS == null) {
                    FOCUS = new android.media.AudioManager.OnAudioFocusChangeListener() {
                        @Override
                        public void onAudioFocusChange(int f) {
                            if (MP == null) return;
                            try {
                                if (f == android.media.AudioManager.AUDIOFOCUS_LOSS
                                        || f == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                    MP.pause();
                                    playing = false;
                                    STATE = 2;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    };
                }
                if (am != null) {
                    am.requestAudioFocus(FOCUS, android.media.AudioManager.STREAM_MUSIC,
                            android.media.AudioManager.AUDIOFOCUS_GAIN);
                }
            } catch (Throwable ignored) {
            }
            Map<String, String> h = new HashMap<>();
            h.put("User-Agent", "Mozilla/5.0 (Linux; Android 13; 23117RK66C) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
            // 2.30.392：CDN 认 Referer。网易云的 m*.music.126.net 只认 music.163.com，
            // 拿酷狗的 referer 去要会 403；酷我那批反过来只认 kuwo.cn
            if (url.contains("music.126.net") || url.contains("music.163.com")) {
                h.put("Referer", "https://music.163.com/");
            } else if (url.contains("kuwo.cn")) {
                h.put("Referer", "https://www.kuwo.cn/");
            } else {
                h.put("Referer", "https://m.kugou.com/");
            }
            if (url.startsWith("file://") || url.startsWith("/")) {
                // 本机音频（酷狗下载目录里的整曲）：直接按路径喂，别走 ContentResolver 加请求头
                MP.setDataSource(url.startsWith("file://") ? Uri.parse(url).getPath() : url);
            } else {
                // 2.30.410：网易云 CDN 的签名 URL 里带 base64 的 vuutv（含 + 与 /），
                // 走 setDataSource(Context, Uri, headers) 时 + 会被当空格发出去 → 鉴权 403。
                // 现在先把 query 里的 + 编成 %2B（服务端 decode 回来还是 +），并且优先用
                // 纯字符串 data source —— CDN 实测不看 Referer，少一层经手少一个坑。
                String fixed = encodePlus(url);
                boolean started = false;
                try {
                    MP.setDataSource(fixed);
                    started = true;
                } catch (Throwable t) {
                    com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.UX,
                            "media.src.plain", t.getClass().getSimpleName(), null);
                }
                if (!started) MP.setDataSource(act, Uri.parse(fixed), h);
            }
            MP.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    // 2.30.407：先跳到高潮段再开声，别从 0 秒慢慢起
                    if (START_MS > 0) {
                        try {
                            int dur = mp.getDuration();
                            if (dur > START_MS + 3000) mp.seekTo(START_MS);
                        } catch (Throwable ignored) {
                        }
                    }
                    try {
                        mp.start();
                    } catch (Throwable t) {
                        // 2.30.411：以前这里 catch 一吞，start 抛异常就变成「界面在、没声音、也没错」
                        fail("起播失败：" + t.getClass().getSimpleName());
                        return;
                    }
                    READY = true;
                    RETRY = null;   // 已经出声，这次自动播的「换下一首」回调用完即弃
                    playing = true;
                    STATE = 1;
                    refreshState();
                    if (seek != null) {
                        seek.setMax(Math.max(1, mp.getDuration()));
                        seek.setProgress(0);
                        seek.setSecondaryProgress(0);
                    }
                    if (timeAll != null) timeAll.setText(fmtDur(mp.getDuration()));
                    // 2.30.408：记住这次成功的直链，下次开机先试它（CDN 一般能扛几小时）
                    try {
                        if (HOST != null && CUR_URL != null && !CUR_URL.isEmpty()) {
                            Prefs.setLastMusicUrl(HOST, CUR_URL);
                            Prefs.setLastMusicTitle(HOST, CUR_TITLE);
                        }
                    } catch (Throwable ignored) {
                    }
                    if (timeNow != null) timeNow.setText("0:00");
                    UI.removeCallbacks(TICK);
                    UI.post(TICK);
                    // 2.30.411：start() 没抛异常也可能一声不出（音轨没起来）。1.2 秒后复查一次
                    UI.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (MP == null || STATE != 1) return;
                                if (!MP.isPlaying()) {
                                    fail("起播后没在响（音轨没起来）");
                                    return;
                                }
                                com.xunliu.downloader.log.Logx.eventWarn(
                                        com.xunliu.downloader.log.Logx.UX,
                                        "media.playing",
                                        CUR_TITLE + " · " + (MP.getDuration() / 1000) + "s", null);
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 1200L);
                }
            });
            MP.setOnBufferingUpdateListener(new MediaPlayer.OnBufferingUpdateListener() {
                @Override
                public void onBufferingUpdate(MediaPlayer mp, int percent) {
                    if (seek == null || seek.getMax() <= 0) return;
                    try {
                        seek.setSecondaryProgress(seek.getMax() * Math.max(0, Math.min(100, percent)) / 100);
                    } catch (Throwable ignored) {
                    }
                }
            });
            MP.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    playing = false;
                    STATE = 3;
                    refreshState();
                    // 2.30.415：播完 4 秒把点收掉（留 4 秒够点一下重播）
                    UI.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (STATE == 3) hideIfIdle();
                        }
                    }, 4000L);
                    if (seek != null) seek.setProgress(seek.getMax());
                    if (timeNow != null) timeNow.setText(fmt(seek == null ? 0 : seek.getMax()));
                    UI.removeCallbacks(TICK);
                }
            });
            MP.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    fail("这条播不了（" + what + "/" + extra + "），换一首试试");
                    return true;
                }
            });
            MP.prepareAsync();
            UI.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!READY) {
                        fail("网络太慢，15 秒还没准备好，换一首或检查网络");
                    }
                }
            }, 15000);
        } catch (Throwable t) {
            fail("播放失败：" + t.getClass().getSimpleName());
        }
    }

    public static void toggle() {
        try {
            if (STATE == 4 && !LAST_ERR.isEmpty() && HOST != null) {
                // 2.30.410：播点已经是叹号，点它就看原因 —— 不用翻日志
                Tip.show(HOST, LAST_ERR);
                return;
            }
            if (MP == null) return;
            if (MP.isPlaying()) {
                MP.pause();
                playing = false;
                STATE = 2;
                refreshState();
            } else {
                if (!prepared()) return;   // 还在取源，点了没意义
                MP.start();
                playing = true;
                STATE = 1;
                refreshState();
                syncProgress();
                UI.removeCallbacks(TICK);
                UI.post(TICK);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 用户按下「关」：真停，条也收掉。 */
    /** 只释放播放器，不动视图/不重置标题 —— 换歌起播时用，避免悬浮点闪一下。 */
    private static void stopPlayerOnly() {
        UI.removeCallbacks(TICK);
        try {
            if (MP != null) {
                if (MP.isPlaying()) MP.stop();
                MP.release();
            }
        } catch (Throwable ignored) {
        }
        MP = null;
        playing = false;
        READY = false;
        RETRY = null;
    }

    public static void stop() {
        JOB++;
        UI.removeCallbacksAndMessages(null);
        try {
            if (MP != null) {
                if (MP.isPlaying()) MP.stop();
                MP.release();
            }
        } catch (Throwable ignored) {
        }
        MP = null;
        playing = false;
        READY = false;
        RETRY = null;
        STATE = 0;
        CUR_TITLE = "";
        detach();
        CARD = null;
        playBtn = null;
        timeNow = null;
        timeAll = null;
        seek = null;
    }

    /** 有没有在播。页面想判断要不要留位置时用。 */
    public static boolean alive() {
        return MP != null;
    }

    /** 2.30.413：当前状态码（0 取源中 / 1 播放 / 2 暂停 / 3 播完 / 4 出错）。 */
    public static int state() {
        return STATE;
    }

    /**
     * 2.30.415：没歌/播完了就把悬浮点收起来 —— 平时屏幕上不该有它。
     * 用户口径：只在「播放音乐的时候」跳出来。
     */
    private static void hideIfIdle() {
        if (STATE == 1) return;
        detach();
        CARD = null;
        playBtn = null;
    }


    // ---------------------------------------------------------------- 常驻挂载

    /** 页面可见：把条贴到它窗口最外层。由 App 的 ActivityLifecycleCallbacks 调。 */
    public static void onResumed(Activity a) {
        HOST = a;
        // 2.30.415：没歌的时候不挂那颗点 —— 用户要的是「只有播放时才跳出来」
        if (MP == null) return;
        attach(a);
        if (playing) {
            UI.removeCallbacks(TICK);
            UI.post(TICK);
        }
    }

    /** 页面离开：只把视图摘下来，播放不停（这就是「常驻」）。 */
    public static void onPaused(Activity a) {
        if (a != null && a == HOST) detach();
    }

    /**
     * 页面销毁：同样只摘视图。2.30.368 那会儿这里会直接 stop()，是为了防静态泄漏；
     * 现在播放器本来就要跨页面活，视图摘掉就不含 Activity 引用，漏不了。
     */
    public static void onActivityDestroyed(Activity a) {
        if (a == null) return;
        if (a == HOST) {
            detach();
            HOST = null;
        }
    }

    private static void attach(Activity a) {
        if (a == null || a.isFinishing()) return;
        try {
            View decor = a.getWindow() == null ? null : a.getWindow().getDecorView();
            if (!(decor instanceof ViewGroup)) return;
            final ViewGroup root = (ViewGroup) decor;
            if (CARD == null || CARD.getContext() != a) {
                detach();
                CARD = build(a);
            }
            if (CARD.getParent() == root) return;
            detach();
            // 2.30.402：必须是 EXACTLY 定宽 —— 用 WRAP_CONTENT 时 FrameLayout 会拿
            // AT_MOST(全屏宽) 去量，内部有 weight=1 的块时 LinearLayout 会把整屏剩余
            // 全分给它，条被撑成横条（2.30.401 装机就是这个毛病）
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    Ui.dp(a, W_FULL), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            root.addView(CARD, lp);
            refreshState();
            syncProgress();
            CARD.post(new Runnable() {
                @Override
                public void run() {
                    clampAndApply(HOST);
                    // 2.30.406：第一帧还没排完的话，位置可能是按屏幕尺寸算的 —— 再校一次
                    CARD.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            clampAndApply(HOST);
                        }
                    }, 120L);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static void detach() {
        try {
            if (CARD != null && CARD.getParent() instanceof ViewGroup) {
                ((ViewGroup) CARD.getParent()).removeView(CARD);
            }
        } catch (Throwable ignored) {
        }
    }

    private static int bottomInset(Activity a) {
        try {
            androidx.core.view.WindowInsetsCompat in =
                    androidx.core.view.ViewCompat.getRootWindowInsets(a.getWindow().getDecorView());
            if (in != null) {
                return in.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    // ---------------------------------------------------------------- 视图

    private static View build(final Activity act) {
        // 2.30.403：只剩一颗播点。歌名、时间、声纹刻度全删，整块就是 38dp 圆。
        // 颜色不写死琥珀，全取 Theme.accent*，换主题色它跟着变。
        PILL = new DragPill(act);
        PILL.setOrientation(LinearLayout.HORIZONTAL);
        PILL.setGravity(Gravity.CENTER_VERTICAL);
        PILL.setBackground(amberBg(act));
        PILL.setPadding(Ui.dp(act, 6), Ui.dp(act, 6), Ui.dp(act, 6), Ui.dp(act, 6));
        PILL.setElevation(Ui.dp(act, 10));

        playBtn = new PlayDot(act);
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.401 整条只干一件事：暂停 / 播放
                toggle();
            }
        });
        PILL.addView(playBtn, new LinearLayout.LayoutParams(Ui.dp(act, 26), Ui.dp(act, 26)));

        return PILL;
    }

    /** 胶囊底：深色玻璃 + 主题色描边。主题换色它自动跟着走。 */
    private static GradientDrawable amberBg(Activity a) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.alphaOver(0xFF171310, Theme.accent(a), 0.10f), 0xFF100E0C});
        g.setCornerRadius(Ui.dp(a, 999));
        g.setStroke(Math.max(1, Ui.dp(a, 1)), Ui.withAlpha(Theme.accent(a), 0x4A));
        return g;
    }

    /** 把记住的位置夹回屏幕内并落到布局参数上。 */
    private static void clampAndApply(Activity a) {
        if (CARD == null || a == null) return;
        ViewGroup p = (ViewGroup) CARD.getParent();
        if (p == null || !(CARD.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) CARD.getLayoutParams();
        int pw = p.getWidth();
        int ph = p.getHeight();
        // 2.30.406：attach 时 CARD.post 常常比 decorView 的第一次 layout 还早 —— 那时
        // p.getWidth()/getHeight() 都是 0，「右边 4dp / 竖向居中」算出来被夹成 (4dp, 8dp)，
        // 播点直接跑到左上角。这里父容器没量完就退回整块屏幕尺寸，位置一次算对。
        if (pw <= 0 || ph <= 0) {
            android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
            pw = dm.widthPixels;
            ph = dm.heightPixels;
        }
        int w = Ui.dp(a, W_FULL);
        int h = CARD.getHeight() > 0 ? CARD.getHeight() : Ui.dp(a, 38);
        int minX = Ui.dp(a, 4);
        int maxX = Math.max(minX, pw - w - Ui.dp(a, 4));
        int minY = Ui.dp(a, 8) + Ui.insetTop(a);
        int maxY = Math.max(minY, ph - h - Ui.dp(a, 12) - Ui.insetBottom(a));
        if (POS_X < 0 || POS_Y < 0) {
            // 2.30.405：默认落在右侧中间 —— 右边 4dp，竖着居中（用户从「右下」改口要「右中边」）
            POS_X = Math.max(minX, pw - w - Ui.dp(a, 4));
            POS_Y = Math.max(minY, Math.min(maxY, (ph - h) / 2));
        }
        POS_X = Math.max(minX, Math.min(maxX, POS_X));
        POS_Y = Math.max(minY, Math.min(maxY, POS_Y));
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = POS_X;
        lp.topMargin = POS_Y;
        lp.width = w;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        CARD.setLayoutParams(lp);
    }

    /** 拖动松手：左右靠边就吸边，中间就留着，不再收缩（整条一直这么大）。 */
    private static void snap(Activity a) {
        if (CARD == null || a == null) return;
        ViewGroup p = (ViewGroup) CARD.getParent();
        if (p == null) return;
        int pw = p.getWidth();
        int w = Ui.dp(a, W_FULL);
        int centerX = POS_X + w / 2;
        if (centerX < pw * 0.30f) {
            POS_X = Ui.dp(a, 4);
        } else if (centerX > pw * 0.70f) {
            POS_X = pw - w - Ui.dp(a, 4);
        } else {
            POS_X = Math.max(Ui.dp(a, 4), Math.min(pw - w - Ui.dp(a, 4), POS_X));
        }
        clampAndApply(a);
    }

    /** 按 STATE 把按钮/标题文字同步到当前视图（换页面重建视图也靠它还原）。 */
    private static void refreshState() {
        if (titleView != null) titleView.setText(CUR_TITLE);
        if (playBtn == null) return;
        playBtn.setState(STATE);
    }

    private static void fail(String msg) {
        STATE = 4;
        LAST_ERR = msg == null ? "" : msg;
        CUR_TITLE = msg;
        refreshState();
        UI.removeCallbacks(TICK);
        try {
            if (MP != null) {
                MP.release();
                MP = null;
            }
        } catch (Throwable ignored) {
        }
        playing = false;
        READY = false;
        // 2.30.416：缓存文件本身坏了（下了一半 / CDN 给了错误页）→ 删掉，下次重下，别一直命中坏文件
        try {
            if (CUR_URL != null && CUR_URL.startsWith("file://") && CUR_URL.contains("/mbcache/")) {
                java.io.File bad = new java.io.File(Uri.parse(CUR_URL).getPath());
                if (bad.exists()) bad.delete();
            }
        } catch (Throwable ignored) {
        }
        // 2.30.409：自动播放挂着「换下一首」的回调 → 静默交回去，不弹提示
        Runnable r = RETRY;
        RETRY = null;
        if (r != null) {
            com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.UX,
                    "autoPlay.player.err", msg, null);
            UI.post(r);
            return;
        }
        if (HOST != null) {
            try {
                Tip.show(HOST, msg);
            } catch (Throwable ignored) {
            }
        }
        // 2.30.415：出错的点留 9 秒给看一眼，然后撤走，别在屏幕上常驻
        UI.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (STATE == 4) hideIfIdle();
            }
        }, 9000L);
    }

    /**
     * 2.30.410：只把 query 里的 {@code +} 换成 {@code %2B}。
     *
     * <p>网易云 enhance 回的直链长这样：
     * {@code http://m804.music.126.net/.../xxx.mp3?vuutv=GG8b...BV+VfbTiS5...&authSecret=...&cdntag=...}
     * 里面 {@code vuutv} 是 URL-safe base64，{@code +} 是签名的一部分。某些播放器把 {@code +}
     * 按表单规则当空格发出去，签名就废了 —— 服务端 403，MediaPlayer 只回 onError(1,-1004)。
     */
    private static String encodePlus(String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        if (q < 0) return url;
        String head = url.substring(0, q + 1);
        String tail = url.substring(q + 1).replace("+", "%2B");
        return head + tail;
    }

    private static boolean prepared() {
        try {
            return MP != null && MP.getDuration() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void syncProgress() {
        try {
            if (MP == null || seek == null) return;
            int pos = MP.getCurrentPosition();
            int dur = MP.getDuration();
            if (dur > 0 && seek.getMax() != dur) seek.setMax(dur);
            seek.setProgress(Math.max(0, Math.min(pos, seek.getMax())));
            if (timeNow != null) timeNow.setText(fmt(pos));
            if (timeAll != null) timeAll.setText(fmtDur(dur));
        } catch (Throwable ignored) {
        }
    }

    private static String fmt(int ms) {
        if (ms <= 0) return "0:00";
        return fmt2(ms);
    }

    /** 时长拿不到（流没解析完 / 服务端不给长度）就写 --:--，别写 0:00 骗人。 */
    private static String fmtDur(int ms) {
        if (ms <= 0) return "--:--";
        return fmt2(ms);
    }

    private static String fmt2(int ms) {
        if (ms <= 0) return "0:00";
        int s = ms / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    private static TextView pill(Activity act, String text, int bgColor, int fgColor) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTextColor(fgColor);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 14));
        g.setColor(bgColor);
        t.setBackground(g);
        return t;
    }

    // ---------------------------------------------------------------- 自绘件

    /**
     * 胶囊本体：自己在窗口里拖。按在声纹刻度上不抢事件（那是 seek），
     * 其他位置横竖一滑就接管，抬手交给 {@link #snap(Activity)} 吸附左右。
     */
    private static class DragPill extends LinearLayout {
        private float downRawX;
        private float downRawY;
        private int startL;
        private int startT;
        private boolean dragging;
        private boolean insideSeek;

        DragPill(android.content.Context c) {
            super(c);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    dragging = false;
                    insideSeek = inside(seek, e);
                    if (getLayoutParams() instanceof FrameLayout.LayoutParams) {
                        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
                        startL = lp.leftMargin;
                        startT = lp.topMargin;
                    }
                    return false;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (insideSeek) return false;
                    float dx = e.getRawX() - downRawX;
                    float dy = e.getRawY() - downRawY;
                    if (!dragging && Math.hypot(dx, dy) > Ui.dp(getContext(), 9)) {
                        dragging = true;
                        return true;
                    }
                    return false;
                }
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (!dragging) return true;
                    ViewGroup p = (ViewGroup) getParent();
                    if (p == null || !(getLayoutParams() instanceof FrameLayout.LayoutParams)) return true;
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
                    int nx = startL + Math.round(e.getRawX() - downRawX);
                    int ny = startT + Math.round(e.getRawY() - downRawY);
                    int w = getWidth();
                    int h = getHeight();
                    POS_X = Math.max(0, Math.min(p.getWidth() - w, nx));
                    POS_Y = Math.max(0, Math.min(p.getHeight() - h, ny));
                    lp.leftMargin = POS_X;
                    lp.topMargin = POS_Y;
                    lp.gravity = Gravity.TOP | Gravity.LEFT;
                    setLayoutParams(lp);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean was = dragging;
                    dragging = false;
                    if (was) snap(HOST);
                    return true;
                }
            }
            return true;
        }

        /** e 的落点是否在这个子视图范围内（声纹条要自己接 seek）。 */
        private boolean inside(View child, MotionEvent e) {
            if (child == null || child.getVisibility() != View.VISIBLE) return false;
            int[] loc = new int[2];
            child.getLocationOnScreen(loc);
            int x = Math.round(e.getRawX());
            int y = Math.round(e.getRawY());
            return x >= loc[0] && x <= loc[0] + child.getWidth()
                    && y >= loc[1] && y <= loc[1] + child.getHeight();
        }
    }

    /**
     * 左侧金属播点：自绘三角 / 双竖，不靠字体，小字号也不会糊。
     * 播放时填充主题渐变并亮一圈，暂停 / 取源 / 出错各有各的样子。
     */
    private static class PlayDot extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tri = new Path();
        private int state;
        private final int cFrom;
        private final int cTo;
        private final int cRing;

        PlayDot(android.content.Context c) {
            super(c);
            cFrom = Theme.accentFrom(c);
            cTo = Theme.accentTo(c);
            cRing = Ui.withAlpha(Theme.accent(c), 0x59);
            setClickable(true);
            setBackground(null);
        }

        void setState(int s) {
            state = s;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float rad = Math.min(w, h) / 2f;
            boolean on = state == 1 || state == 3;

            fill.setStyle(Paint.Style.FILL);
            if (on) {
                fill.setShader(new LinearGradient(0, 0, w, h, cFrom, cTo, Shader.TileMode.CLAMP));
            } else {
                fill.setShader(new RadialGradient(cx, cy * 0.8f, rad,
                        Ui.alphaOver(0xFF3A2B1D, Theme.accent(getContext()), 0.18f), 0xFF191410,
                        Shader.TileMode.CLAMP));
            }
            cv.drawCircle(cx, cy, rad - Ui.dp(getContext(), 0.6f), fill);
            fill.setShader(null);

            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.dp(getContext(), 1));
            ring.setColor(on ? Ui.withAlpha(cTo, 0x66) : cRing);
            cv.drawCircle(cx, cy, rad - Ui.dp(getContext(), 0.6f), ring);

            // 图形：播放=实心三角，暂停=两竖，取源中=小圆点流水，出错=叹号点
            glyph.setStyle(Paint.Style.FILL);
            glyph.setColor(on ? 0xFF1B1208 : Ui.withAlpha(cTo, 0xE6));
            float s = rad * 0.42f;
            if (state == 1) {
                // 暂停：两竖
                float bw = s * 0.52f;
                float gap = s * 0.45f;
                cv.drawRoundRect(cx - gap - bw, cy - s, cx - gap, cy + s, bw / 2f, bw / 2f, glyph);
                cv.drawRoundRect(cx + gap, cy - s, cx + gap + bw, cy + s, bw / 2f, bw / 2f, glyph);
            } else if (state == 2 || state == 3) {
                // 继续 / 重播：三角
                tri.reset();
                tri.moveTo(cx - s * 0.72f, cy - s);
                tri.lineTo(cx + s * 0.95f, cy);
                tri.lineTo(cx - s * 0.72f, cy + s);
                tri.close();
                cv.drawPath(tri, glyph);
            } else if (state == 4) {
                cv.drawCircle(cx, cy - s * 0.25f, s * 0.34f, glyph);
                cv.drawCircle(cx, cy + s * 0.72f, s * 0.34f, glyph);
            } else {
                // 取源中：两个小方块
                float bs = s * 0.34f;
                cv.drawCircle(cx - s * 0.55f, cy, bs, glyph);
                cv.drawCircle(cx + s * 0.55f, cy, bs, glyph);
            }
        }
    }
}
