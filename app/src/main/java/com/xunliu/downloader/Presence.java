package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * 在线人数心跳（虚拟主机 + 二级域名版）。
 *
 * 接入只需两处：
 *   1) 把下面 BASE / KEY 改成你自己的；
 *   2) App.onCreate 里 CTX = this 之后加一行 Presence.start(this);
 *
 * 行为：每 60 秒一拍，只在前台（App.isForeground()）发；3 秒超时；任何异常静默；
 *       在线数内存缓存 5 分钟，拉不到就沿用旧值，不显示就算（online() 返回 -1）。
 * 线程：定时在主线程 Handler；网络在独立后台线程，不碰主线程。
 */
public final class Presence {

    /** 改成你的二级域名；必须是 https（Android 9+ 默认禁明文）。 */
    private static final String BASE = "https://gitapp.dada.im/count/ping.php";
    /** 与 config.php 里的 app_key 一致。 */
    private static final String KEY = "44f3ddfeea3f8e74772209f0";
    /** 心跳间隔。 */
    private static final long PING_MS = 60_000L;
    /** 在线数缓存时长。 */
    private static final long CACHE_MS = 5 * 60_000L;
    /** 网络超时。 */
    private static final int TIMEOUT_MS = 5000;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static volatile int online = -1;
    private static volatile int total = -1;
    private static volatile long at = 0;
    private static volatile boolean running = false;

    private Presence() {
    }

    /** 当前在线数；-1 = 还没拿到过。 */
    public static int online() {
        return online;
    }

    /** 累计使用人数（历史装过并打开过的心跳设备总数）；-1 = 还没拿到过。 */
    public static int total() {
        return total;
    }

    /** App.onCreate 里调一次。 */
    public static void start(final Context c) {
        if (running) return;
        running = true;
        final Context app = c.getApplicationContext();
        H.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (App.isForeground()) ping(app);
                } catch (Throwable ignored) {
                }
                H.postDelayed(this, PING_MS);
            }
        }, 1500L);   // 启动 1.5 秒后打第一拍
    }

    /** 立刻补一拍（页面 onResume 调），失败静默，不影响已有值。 */
    public static void kick(final Context c) {
        try {
            if (c == null) return;
            ping(c.getApplicationContext());
        } catch (Throwable ignored) {
        }
    }

    private static void ping(final Context app) {
        final String dev = deviceId(app);
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL u = new URL(BASE + "?d=" + dev);
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setConnectTimeout(TIMEOUT_MS);
                    conn.setReadTimeout(TIMEOUT_MS);
                    conn.setRequestMethod("GET");
                    conn.setRequestProperty("X-App", KEY);
                    conn.setRequestProperty("Accept", "application/json");
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        try { com.xunliu.downloader.log.Logx.i("presence", "ping_http", "code=" + code); } catch (Throwable ignored) {}
                        return;
                    }
                    InputStream in = conn.getInputStream();
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[512];
                    int r, got = 0;
                    while ((r = in.read(buf)) > 0) {
                        bos.write(buf, 0, r);
                        got += r;
                        if (got > 4096) break;   // 应答就几十字节，封顶防呆
                    }
                    in.close();
                    String body = new String(bos.toByteArray(), "UTF-8");
                    org.json.JSONObject jo = new org.json.JSONObject(body);
                    int n = jo.optInt("online", -1);
                    if (n >= 0) {
                        online = n;
                        at = System.currentTimeMillis();
                    }
                    // 2.30.464：这里原来局部变量也叫 total（记录读到的字节数），
                    // `total = t` 写进了局部变量，静态 Presence.total 永远是 -1 ——
                    // 首页「累计使用」一直显示「…」。局部改名 got，这行才真正写到静态字段。
                    int t = jo.optInt("total", -1);
                    if (t >= 0) total = t;
                    try { com.xunliu.downloader.log.Logx.i("presence", "ping_ok", "online=" + online + " total=" + total); } catch (Throwable ignored) {}
                } catch (Throwable e) {
                    try { com.xunliu.downloader.log.Logx.i("presence", "ping_err", String.valueOf(e)); } catch (Throwable ignored) {}
                } finally {
                    try {
                        if (conn != null) conn.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "presence-ping").start();
    }

    /** sha256(androidId + 盐) 前 32 位 hex；只存哈希，不传原始标识。 */
    private static String deviceId(Context c) {
        String id = "";
        try {
            id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Throwable ignored) {
        }
        if (id == null) id = "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((id + "|gitapp-presence").getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", d[i]));   // 16 字节 = 32 hex
            return sb.toString();
        } catch (Throwable e) {
            return "00000000000000000000000000000000";
        }
    }
}
