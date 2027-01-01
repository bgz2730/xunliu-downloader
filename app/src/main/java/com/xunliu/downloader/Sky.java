package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 顶栏天气（2.30.56）：时间（到秒）+ 当前温度 + 天气词 + 今日最高最低 + 一句暖心提醒 + 天气动画码。
 *
 * <p>定位优先使用手动城市或已有的粗略系统定位，再退回 IP（ipwho.is，失败退 ipapi.co）；
 * 城市名做了一张中英映射表，「Nanning」→「南宁」，不认识的保持原样（宁可见到原名，也不瞎猜）。
 *
 * <p>2.30.64 修温度不准：根子是挂 VPN 时 IP 落在国外（休斯敦 7°C，南宁实际 20°C）。
 * 现在的口径是「先信人、再信网络」：
 *   1) 用户手动选过城市 → 直接用它，永不看 IP；
 *   2) 自动模式：手机时区在中国、但 IP 国家不是 CN → 判为代理出口，丢掉这枚坐标，
 *      退回上次记下的中国坐标；连这个都没有就用时区锚点城市（Asia/Shanghai → 上海）；
 *   3) 其余情况照旧用 IP。
 * 长按首页天气行即可换城市，选完永久生效。
 *
 * <p>天气走 open-meteo：current 拿当前温度与 WMO 码，daily 拿今日最高/最低。
 * 整包结果落 SharedPreferences，30 分钟内直接读缓存，网络全挂只显示时间。
 */
public final class Sky {

    private static final String PREF = "sky";
    private static final long TTL = 30 * 60 * 1000L;

    private static final String K_MANUAL = "manual";      // 手动选的城市（中文名），空 = 自动
    private static final String K_CN_LAT = "cn_lat";      // 上次在境内拿到的坐标，给 VPN 兜底
    private static final String K_CN_LON = "cn_lon";
    private static final String K_CN_CITY = "cn_city";

    /** 一个可选城市：中文名 + 坐标（open-meteo 只要经纬度，名字只用来显示）。 */
    public static final class Spot {
        public final String name;
        public final double lat, lon;
        /** 中国天气网城市编号（101xxxxxx）。有它就能直接读气象局实况，没有就退 open-meteo。 */
        public final String code;

        Spot(String n, double la, double lo, String code) {
            name = n;
            lat = la;
            lon = lo;
            this.code = code;
        }
    }

    /** 首页长按天气行能选的城市。顺序按常用度排，第一个给「自动」。 */
    private static final Spot[] SPOTS = new Spot[]{
            new Spot("南宁", 22.817, 108.366, "101300101"),
            new Spot("柳州", 24.326, 109.428, "101300601"),
            new Spot("桂林", 25.274, 110.290, "101300501"),
            new Spot("北海", 21.473, 109.119, "101301301"),
            new Spot("北京", 39.904, 116.407, "101010100"),
            new Spot("上海", 31.230, 121.474, "101020100"),
            new Spot("广州", 23.129, 113.264, "101280101"),
            new Spot("深圳", 22.543, 114.058, "101280601"),
            new Spot("杭州", 30.274, 120.155, "101210101"),
            new Spot("南京", 32.060, 118.796, "101190101"),
            new Spot("成都", 30.573, 104.067, "101270101"),
            new Spot("重庆", 29.563, 106.551, "101040100"),
            new Spot("武汉", 30.593, 114.306, "101200101"),
            new Spot("西安", 34.341, 108.940, "101110101"),
            new Spot("天津", 39.125, 117.199, "101030100"),
            new Spot("苏州", 31.299, 120.585, "101190401"),
            new Spot("长沙", 28.228, 112.939, "101250101"),
            new Spot("郑州", 34.747, 113.625, "101180101"),
            new Spot("青岛", 36.067, 120.383, "101120201"),
            new Spot("大连", 38.914, 121.615, "101070201"),
            new Spot("厦门", 24.480, 118.089, "101230201"),
            new Spot("福州", 26.075, 119.297, "101230101"),
            new Spot("合肥", 31.820, 117.229, "101220101"),
            new Spot("济南", 36.651, 117.120, "101120101"),
            new Spot("沈阳", 41.805, 123.431, "101070101"),
            new Spot("哈尔滨", 45.803, 126.535, "101050101"),
            new Spot("长春", 43.817, 125.324, "101060101"),
            new Spot("昆明", 25.039, 102.712, "101290101"),
            new Spot("贵阳", 26.578, 106.713, "101260101"),
            new Spot("南昌", 28.682, 115.858, "101240101"),
            new Spot("石家庄", 38.042, 114.515, "101090101"),
            new Spot("太原", 37.870, 112.549, "101100101"),
            new Spot("兰州", 36.061, 103.834, "101160101"),
            new Spot("西宁", 36.617, 101.778, "101150101"),
            new Spot("银川", 38.487, 106.231, "101170101"),
            new Spot("乌鲁木齐", 43.826, 87.617, "101130101"),
            new Spot("拉萨", 29.652, 91.172, "101140101"),
            new Spot("海口", 20.044, 110.199, "101310101"),
            new Spot("三亚", 18.253, 109.512, "101310201"),
            new Spot("宁波", 29.868, 121.544, "101210401"),
            new Spot("无锡", 31.491, 120.312, "101190201"),
            new Spot("佛山", 23.022, 113.122, "101280800"),
            new Spot("东莞", 23.021, 113.752, "101281601"),
            new Spot("珠海", 22.271, 113.577, "101280701"),
            new Spot("温州", 27.994, 120.699, "101210701"),
            new Spot("泉州", 24.874, 118.676, "101230501"),
            new Spot("扬州", 32.394, 119.413, "101190601"),
            new Spot("香港", 22.319, 114.169, "101320101"),
            new Spot("澳门", 22.199, 113.544, "101330101"),
            new Spot("台北", 25.033, 121.565, "101340101"),
    };

    private static volatile String sBig = "", sTip = "", sRange = "", sCity = "";
    private static volatile int sCode = -1;
    private static volatile int sTemp = Integer.MIN_VALUE;
    private static volatile double sTempD = Double.NaN;   // 实况原值（一位小数），2.30.65
    private static boolean loading;
    private static long lastTry;
    private static long generation;
    private static long loadingGeneration;
    private static HttpURLConnection activeConnection;
    private static Thread worker;

    private Sky() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 时间到秒：「05:52:33」。 */
    public static String clockSec() {
        return new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
    }

    /** 大字：当前温度 + 天气词，如「10°C 多云」；没数据返回空串。 */
    public static String big(Context c) {
        if (!TextUtils.isEmpty(sBig)) return sBig;
        if (fresh(c)) sBig = sp(c).getString("big", "");
        return sBig;
    }

    /** 次行：「南宁 · 6~14°C」；缺一项就少一项。 */
    public static String range(Context c) {
        if (!TextUtils.isEmpty(sRange)) return sRange;
        if (fresh(c)) sRange = sp(c).getString("range", "");
        return sRange;
    }

    /** 暖心提醒，12–26 字。 */
    public static String tip(Context c) {
        if (!TextUtils.isEmpty(sTip)) return sTip;
        if (fresh(c)) sTip = sp(c).getString("tip", "");
        return sTip;
    }

    /** 当前温度；没数据给 Integer.MIN_VALUE。 */
    public static int temp(Context c) {
        if (sTemp != Integer.MIN_VALUE) return sTemp;
        if (fresh(c)) sTemp = sp(c).getInt("temp", Integer.MIN_VALUE);
        return sTemp;
    }

    /** 实况温度原值（一位小数）；没数据返回 NaN。 */
    public static double tempD(Context c) {
        if (!Double.isNaN(sTempD)) return sTempD;
        if (fresh(c)) sTempD = sp(c).getFloat("temp_d", Float.NaN);
        return sTempD;
    }

    /** 中文城市名，没数据返回空串。 */
    public static String city(Context c) {
        if (!TextUtils.isEmpty(sCity)) return sCity;
        if (fresh(c)) sCity = sp(c).getString("city", "");
        return sCity;
    }

    /** WMO 天气码，给动画用；-1 表示还没有数据。 */
    public static int code(Context c) {
        if (sCode >= 0) return sCode;
        if (fresh(c)) sCode = sp(c).getInt("code", -1);
        return sCode;
    }

    /** 可选城市名（不含「自动」）。给首页长按弹窗用。 */
    public static String[] spotNames() {
        String[] out = new String[SPOTS.length];
        for (int i = 0; i < SPOTS.length; i++) out[i] = SPOTS[i].name;
        return out;
    }

    /** 当前手动城市，空串 = 自动。 */
    public static String manualName(Context c) {
        String s = sp(c).getString(K_MANUAL, "");
        return s == null ? "" : s;
    }

    /** 设/清手动城市（null 或空 = 回到自动）。顺手把缓存清掉，下一次 warm 立刻重算。 */
    public static void setManual(Context c, String name) {
        SharedPreferences.Editor e = sp(c).edit();
        if (name == null || name.trim().isEmpty()) e.remove(K_MANUAL);
        else e.putString(K_MANUAL, name.trim());
        e.remove("at").apply();
        sBig = "";
        sRange = "";
        sTip = "";
        sCity = "";
        sCode = -1;
        sTemp = Integer.MIN_VALUE;
        lastTry = 0;
        loading = false;
    }

    private static Spot spotOf(String name) {
        if (name == null || name.isEmpty()) return null;
        for (Spot s : SPOTS) if (s.name.equals(name)) return s;
        return null;
    }

    /** 手机时区在中国？挂 VPN 时 IP 会跳到国外，靠它判断「坐标可不可信」。 */
    private static boolean cnZone() {
        try {
            String id = java.util.TimeZone.getDefault().getID();
            if (id == null) return false;
            return id.startsWith("Asia/Shanghai") || id.startsWith("Asia/Chongqing")
                    || id.startsWith("Asia/Harbin") || id.startsWith("Asia/Urumqi")
                    || id.startsWith("Asia/Kashgar") || id.startsWith("Asia/Hong_Kong")
                    || id.startsWith("Asia/Macau");
        } catch (Throwable e) {
            return false;
        }
    }

    /** 中国时区的锚点城市：拿不到任何境内坐标时的最后退路。 */
    private static Spot anchor() {
        return spotOf("上海");
    }

    /**
     * 2.30.85：从系统定位服务拿最后一次已知坐标（GPS / 网络 / 被动三路取最新的一个）。
     * 只读不请求：不弹权限、不持续定位、不掉电。坐标超过 30 分钟算旧，宁可退回 IP 也不用过期点。
     */
    private static double[] deviceFix(Context c) {
        try {
            if (c.checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) return null;
            android.location.LocationManager lm =
                    (android.location.LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            android.location.Location best = null;
            String[] provs = {
                    android.location.LocationManager.GPS_PROVIDER,
                    android.location.LocationManager.NETWORK_PROVIDER,
                    android.location.LocationManager.PASSIVE_PROVIDER};
            for (String p : provs) {
                android.location.Location l;
                try {
                    if (!lm.isProviderEnabled(p)) continue;
                    l = lm.getLastKnownLocation(p);
                } catch (Throwable ignored) {
                    continue;
                }
                if (l == null || l.getTime() <= 0L) continue;
                if (best == null || l.getTime() > best.getTime()) best = l;
            }
            if (best == null) return null;
            if (System.currentTimeMillis() - best.getTime() > 30L * 60L * 1000L) return null;
            if (Math.abs(best.getLatitude()) < 0.001 && Math.abs(best.getLongitude()) < 0.001) return null;
            return new double[]{best.getLatitude(), best.getLongitude()};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 2.30.85：坐标反查城市名（Geocoder，本地/系统服务，失败返回空串，不影响用坐标取天气）。 */
    private static String reverseCity(Context c, double lat, double lon) {
        try {
            android.location.Geocoder geo =
                    new android.location.Geocoder(c, java.util.Locale.SIMPLIFIED_CHINESE);
            java.util.List<android.location.Address> list = geo.getFromLocation(lat, lon, 1);
            if (list == null || list.isEmpty()) return "";
            android.location.Address a = list.get(0);
            String n = a.getLocality();
            if (TextUtils.isEmpty(n)) n = a.getSubAdminArea();
            if (TextUtils.isEmpty(n)) n = a.getAdminArea();
            if (TextUtils.isEmpty(n)) return "";
            // 「南宁市」→「南宁」，和手动城市表、IP 返回的口径对齐
            if (n.endsWith("市")) n = n.substring(0, n.length() - 1);
            return n;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 2.30.85：拿到定位权限后强制丢掉缓存，下一次 warm 立刻按真坐标算。 */
    public static synchronized void invalidate(Context c) {
        generation++;
        lastTry = 0L;
        cancelLoadingLocked();
        try {
            sp(c).edit().remove("at").apply();
        } catch (Throwable ignored) {
        }
    }

    /** 页面销毁时只停止当前请求，不删除有效缓存。 */
    public static synchronized void cancel() {
        generation++;
        cancelLoadingLocked();
    }

    private static void cancelLoadingLocked() {
        loading = false;
        HttpURLConnection connection = activeConnection;
        activeConnection = null;
        Thread running = worker;
        worker = null;
        if (connection != null) connection.disconnect();
        if (running != null) running.interrupt();
    }

    private static boolean fresh(Context c) {
        return System.currentTimeMillis() - sp(c).getLong("at", 0L) < TTL;
    }

    public static synchronized void warm(final Context ctx, final Runnable done) {
        final Context app = ctx.getApplicationContext();
        if (fresh(app)) {
            sBig = sp(app).getString("big", "");
            sRange = sp(app).getString("range", "");
            sTip = sp(app).getString("tip", "");
            sCode = sp(app).getInt("code", -1);
            sCity = sp(app).getString("city", "");
            sTemp = sp(app).getInt("temp", Integer.MIN_VALUE);
            sTempD = sp(app).getFloat("temp_d", Float.NaN);
        }
        long now = System.currentTimeMillis();
        final long requestGeneration = generation;
        if ((loading && loadingGeneration == requestGeneration)
                || (now - lastTry < 5 * 60 * 1000L)) return;
        loading = true;
        loadingGeneration = requestGeneration;
        lastTry = now;
        final Thread requestThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Spot manual = spotOf(manualName(app));
                    double lat = Double.NaN, lon = Double.NaN;
                    String city = "";

                    if (manual != null) {
                        // 手动选过城市：永不看 IP，这是最可靠的一条路
                        lat = manual.lat;
                        lon = manual.lon;
                        city = manual.name;
                    } else {
                        // 2.30.85：先问系统要定位。以前只吃 IP，IP 库常把城里人定到省会或邻市
                        //（截图里在南宁却报别的城市），天气跟着坐标跑偏。系统定位拿到的经纬度最准，
                        // 城市名用 Geocoder 反查；系统没数据或没授权才退回 IP。
                        double[] fix = deviceFix(app);
                        String devCity = "";
                        if (fix != null) {
                            lat = fix[0];
                            lon = fix[1];
                            devCity = reverseCity(app, fix[0], fix[1]);
                            city = devCity;
                            if (!TextUtils.isEmpty(devCity)) {
                                sp(app).edit().putFloat(K_CN_LAT, (float) lat)
                                        .putFloat(K_CN_LON, (float) lon)
                                        .putString(K_CN_CITY, devCity).apply();
                            }
                        }
                        // 有系统坐标就不让 IP 覆盖它；IP 只当兜底
                        boolean haveFix = !Double.isNaN(lat) && !Double.isNaN(lon);
                        String cc = "";
                        String geo = haveFix ? null : get(
                                "https://ipwho.is/?fields=success,city,country_code,latitude,longitude",
                                requestGeneration);
                        if (geo != null) {
                            JSONObject o = new JSONObject(geo);
                            if (o.optBoolean("success", false)) {
                                city = o.optString("city", "");
                                cc = o.optString("country_code", "");
                                lat = o.optDouble("latitude", Double.NaN);
                                lon = o.optDouble("longitude", Double.NaN);
                            }
                        }
                        if (!haveFix && Double.isNaN(lat)) {
                            String alt = get("https://ipapi.co/json/", requestGeneration);
                            if (alt != null) {
                                JSONObject o = new JSONObject(alt);
                                city = o.optString("city", city);
                                String cc2 = o.optString("country_code", "");
                                if (!cc2.isEmpty()) cc = cc2;
                                lat = o.optDouble("latitude", Double.NaN);
                                lon = o.optDouble("longitude", Double.NaN);
                            }
                        }

                        // 时区在中国、IP 却在国外 = 挂了 VPN / 代理，这枚坐标是出口 IP 的，不能拿来当本地天气
                        boolean suspect = !haveFix && cnZone() && !cc.isEmpty() && !"CN".equalsIgnoreCase(cc);
                        if (suspect) {
                            float clat = sp(app).getFloat(K_CN_LAT, Float.NaN);
                            float clon = sp(app).getFloat(K_CN_LON, Float.NaN);
                            if (!Float.isNaN(clat) && !Float.isNaN(clon)) {
                                lat = clat;
                                lon = clon;
                                city = sp(app).getString(K_CN_CITY, "");
                            } else {
                                Spot a = anchor();
                                if (a != null) {
                                    lat = a.lat;
                                    lon = a.lon;
                                    city = a.name;
                                }
                            }
                        } else if ("CN".equalsIgnoreCase(cc) && !Double.isNaN(lat) && !Double.isNaN(lon)) {
                            // 境内拿到就记下来，下次 VPN 兜底用
                            sp(app).edit().putFloat(K_CN_LAT, (float) lat)
                                    .putFloat(K_CN_LON, (float) lon)
                                    .putString(K_CN_CITY, city).apply();
                        }
                    }
                    if (Double.isNaN(lat) || Double.isNaN(lon)) return;

                    String wx = get("https://api.open-meteo.com/v1/forecast?latitude=" + lat
                            + "&longitude=" + lon
                            + "&current=temperature_2m,weather_code"
                            + "&daily=temperature_2m_max,temperature_2m_min"
                            + "&forecast_days=1&timezone=auto", requestGeneration);
                    JSONObject root = wx == null ? null : new JSONObject(wx);
                    JSONObject cur = root == null ? null : root.optJSONObject("current");

                    int tmax = Integer.MIN_VALUE, tmin = Integer.MIN_VALUE;
                    if (root != null) {
                        JSONObject daily = root.optJSONObject("daily");
                        if (daily != null) {
                            JSONArray mx = daily.optJSONArray("temperature_2m_max");
                            JSONArray mn = daily.optJSONArray("temperature_2m_min");
                            if (mx != null && mx.length() > 0) tmax = (int) Math.round(mx.optDouble(0, 0));
                            if (mn != null && mn.length() > 0) tmin = (int) Math.round(mn.optDouble(0, 0));
                        }
                    }

                    // 2.30.65 以实测为准：中国天气网 sk_2d 是气象局站点实况，和系统自带天气同一口径；
                    // open-meteo 是模式值，实测通常比它低 1~2°（南宁 12:30 模式 18.9°、实况 17.5°）。
                    double tD = Double.NaN;
                    String wText = "";
                    int code = -1;
                    if (cur != null) {
                        tD = cur.optDouble("temperature_2m", Double.NaN);
                        code = cur.optInt("weather_code", -1);
                    }
                    String zhCity = zh(city);
                    Spot here = manual != null ? manual : spotOf(zhCity);
                    if (here != null && here.code != null && !here.code.isEmpty()) {
                        String sraw = getSk(here.code, requestGeneration);
                        if (sraw != null) {
                            try {
                                JSONObject sk = new JSONObject(sraw);
                                double d = parseD(sk.optString("temp", ""));
                                if (!Double.isNaN(d)) {
                                    tD = d;                       // 温度换成实况
                                    String w = sk.optString("weather", "");
                                    if (!w.isEmpty()) {
                                        wText = w;                // 天气词也换成实况（霾 / 雾 / 小雨…）
                                        int c2 = wmoOf(w);
                                        if (c2 >= 0) code = c2;
                                    }
                                    String st = sk.optString("time", "");
                                    if (!st.isEmpty()) sp(app).edit().putString("sk_time", st).apply();
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    if (cur == null && Double.isNaN(tD)) return;

                    int t = Double.isNaN(tD) ? Integer.MIN_VALUE : (int) Math.floor(tD + 1e-6);
                    String tText = Double.isNaN(tD) ? "" : fmtTemp(tD);
                    String wword = TextUtils.isEmpty(wText) ? word(code) : wText;

                    String big = "";
                    if (!TextUtils.isEmpty(tText)) {
                        big = (TextUtils.isEmpty(wword) ? tText + "°C" : wword + " " + tText + "°C")
                                + (TextUtils.isEmpty(zhCity) ? "" : " · " + zhCity);
                    }

                    StringBuilder r = new StringBuilder();
                    if (!TextUtils.isEmpty(zhCity)) r.append(zhCity);
                    if (tmin > -100 && tmax > -100 && tmax > tmin) {
                        if (r.length() > 0) r.append(" · ");
                        r.append(tmin).append("~").append(tmax).append("°C");
                    } else if (!tText.isEmpty()) {
                        if (r.length() > 0) r.append(" · ");
                        r.append(tText).append("°C");
                    }
                    String tip = TextUtils.isEmpty(tText) ? "" : advice(t, tmin, tmax, code, zhCity);

                    synchronized (Sky.class) {
                        if (requestGeneration != generation) return;
                        sBig = big;
                        sTemp = t;
                        sTempD = tD;
                        sCity = zhCity;
                        sRange = r.toString();
                        sTip = tip;
                        sCode = code;
                        sp(app).edit().putString("big", big).putString("range", r.toString())
                                .putInt("temp", t).putFloat("temp_d", Double.isNaN(tD) ? Float.NaN : (float) tD)
                                .putString("city", zhCity)
                                .putString("tip", tip).putInt("code", code)
                                .putLong("at", System.currentTimeMillis()).apply();
                    }
                } catch (Throwable ignored) {
                } finally {
                    boolean current;
                    synchronized (Sky.class) {
                        if (loadingGeneration == requestGeneration) loading = false;
                        if (worker == Thread.currentThread()) worker = null;
                        current = generation == requestGeneration;
                    }
                    if (done != null && current) {
                        new Handler(Looper.getMainLooper()).post(new Runnable() {
                            @Override
                            public void run() {
                                if (isCurrentGeneration(requestGeneration)) done.run();
                            }
                        });
                    }
                }
            }
        }, "sky-warm");
        worker = requestThread;
        requestThread.start();
    }

    private static boolean isCurrentGeneration(long requestGeneration) {
        synchronized (Sky.class) {
            return generation == requestGeneration;
        }
    }

    private static String get(String url, long requestGeneration) {
        return get(url, null, requestGeneration);
    }

    /** 中国天气网实况：返回 var dataSK={...} 里那段 JSON，拿不到返回 null。 */
    private static String getSk(String code, long requestGeneration) {
        String raw = get("https://d1.weather.com.cn/sk_2d/" + code + ".html",
                "https://www.weather.com.cn/", requestGeneration);
        if (raw == null) return null;
        int i = raw.indexOf('{');
        int j = raw.lastIndexOf('}');
        if (i < 0 || j <= i) return null;
        return raw.substring(i, j + 1);
    }

    /** "17.5" → 17.5；解析不了给 NaN。 */
    private static double parseD(String s) {
        if (s == null) return Double.NaN;
        try {
            return Double.parseDouble(s.trim());
        } catch (Throwable e) {
            return Double.NaN;
        }
    }

    /** 温度显示：整数不带小数点，"17.5" 保留一位（跟气象局实况一致，不再四舍五入抹掉）。 */
    private static String fmtTemp(double t) {
        // 2.30.65：显示与手机自带天气同一个数字——气象局实况 17.5 就显示 17°（向下取整），
        // 不再四舍五入成 18°，也不再显示「17.5°C」这种对不齐的画面。
        return String.valueOf((int) Math.floor(t + 1e-6));
    }

    /**
     * 实况天气词 → WMO 码（只为了让动画对上）。
     * 认不出返回 -1，调用方继续用 open-meteo 的 code。
     */
    private static int wmoOf(String w) {
        if (w == null) return -1;
        if (w.contains("雷")) return 95;
        if (w.contains("雪")) return 71;
        if (w.contains("雨")) return w.contains("阵") ? 80 : (w.contains("大") || w.contains("暴") ? 65 : 61);
        if (w.contains("霾") || w.contains("雾") || w.contains("沙") || w.contains("尘")) return 45;
        if (w.contains("晴")) return 0;
        if (w.contains("云")) return 3;
        if (w.contains("阴")) return 3;
        return -1;
    }

    private static String get(String url, String referer, long requestGeneration) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("User-Agent", "Git.App/Android");
            if (referer != null) c.setRequestProperty("Referer", referer);
            synchronized (Sky.class) {
                if (generation != requestGeneration || Thread.currentThread().isInterrupted()) {
                    return null;
                }
                activeConnection = c;
            }
            if (c.getResponseCode() / 100 != 2) return null;
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null) {
                if (Thread.currentThread().isInterrupted()
                        || !isCurrentGeneration(requestGeneration)) return null;
                sb.append(l);
            }
            r.close();
            return sb.toString();
        } catch (Throwable e) {
            return null;
        } finally {
            if (c != null) {
                synchronized (Sky.class) {
                    if (activeConnection == c) activeConnection = null;
                }
                c.disconnect();
            }
        }
    }

    /** WMO 天气码 → 中文短词。 */
    public static String word(int code) {
        if (code < 0) return "";
        if (code == 0) return "晴";
        if (code == 1) return "少云";
        if (code <= 3) return "多云";
        if (code == 45 || code == 48) return "有雾";
        if (code >= 51 && code <= 57) return "毛毛雨";
        if (code >= 61 && code <= 67) return "有雨";
        if (code >= 71 && code <= 77) return "有雪";
        if (code >= 80 && code <= 82) return "阵雨";
        if (code >= 85 && code <= 86) return "阵雪";
        if (code >= 95) return "雷雨";
        return "阴";
    }

    /**
     * 暖心提醒（2.30.56）：先危险天气，再温差，再温度，最后按时段收尾。
     * 一律带具体数字，不说「注意保暖」这种空话。
     */
    private static String advice(int t, int tmin, int tmax, int code, String city) {
        String p = TextUtils.isEmpty(city) ? "" : city + " ";
        if (code >= 95) return p + "有雷雨，伞带上，别在空旷处久留";
        if (code >= 80 && code <= 82) return p + "有阵雨，出门带把伞，鞋别选浅色";
        if (code >= 61 && code <= 67) return p + "在下雨，伞别忘了，路上慢一点";
        if (code >= 71 && code <= 86) return p + "下雪了，路面滑，走慢点，手别插兜";
        if (code == 45 || code == 48) return p + "有霾或雾，能见度低，口罩戴好，骑车开车留足距离";

        int diff = (tmin > -100 && tmax > -100) ? tmax - tmin : 0;
        if (diff >= 12) return p + "白天 " + tmax + "° 夜里 " + tmin + "°，温差 " + diff + "°，外套随时备着";
        if (t >= 35) return p + t + "° 太晒了，正午少出门，水杯不离手";
        if (t >= 30) return p + t + "°，热，多喝水，帽子戴一个";
        if (t <= 0) return p + t + "°，很冷，羽绒服和手套都上，别硬扛";
        if (t <= 8) return p + t + "°，冷，出门加件厚外套，脖子也护上";
        if (t <= 14) return p + t + "°，有点凉，出门加件外套刚好";
        if (t <= 20) return p + t + "°，不冷不热，一件长袖正合适";
        if (t <= 26) return p + t + "°，舒服，适合出门跑腿办事";
        return p + t + "°，偏热，出门走阴凉那边";
    }

    /** 常见城市的英文 → 中文。没命中就原样返回，不瞎猜。 */
    private static final Map<String, String> CITY = new HashMap<String, String>();

    static {
        CITY.put("nanning", "南宁");
        CITY.put("liuzhou", "柳州");
        CITY.put("guilin", "桂林");
        CITY.put("beihai", "北海");
        CITY.put("beijing", "北京");
        CITY.put("shanghai", "上海");
        CITY.put("guangzhou", "广州");
        CITY.put("shenzhen", "深圳");
        CITY.put("hangzhou", "杭州");
        CITY.put("nanjing", "南京");
        CITY.put("chengdu", "成都");
        CITY.put("chongqing", "重庆");
        CITY.put("wuhan", "武汉");
        CITY.put("xi'an", "西安");
        CITY.put("xian", "西安");
        CITY.put("tianjin", "天津");
        CITY.put("suzhou", "苏州");
        CITY.put("changsha", "长沙");
        CITY.put("zhengzhou", "郑州");
        CITY.put("qingdao", "青岛");
        CITY.put("dalian", "大连");
        CITY.put("xiamen", "厦门");
        CITY.put("fuzhou", "福州");
        CITY.put("hefei", "合肥");
        CITY.put("jinan", "济南");
        CITY.put("shenyang", "沈阳");
        CITY.put("harbin", "哈尔滨");
        CITY.put("changchun", "长春");
        CITY.put("kunming", "昆明");
        CITY.put("guiyang", "贵阳");
        CITY.put("nanchang", "南昌");
        CITY.put("shijiazhuang", "石家庄");
        CITY.put("taiyuan", "太原");
        CITY.put("lanzhou", "兰州");
        CITY.put("xining", "西宁");
        CITY.put("yinchuan", "银川");
        CITY.put("urumqi", "乌鲁木齐");
        CITY.put("lhasa", "拉萨");
        CITY.put("haikou", "海口");
        CITY.put("sanya", "三亚");
        CITY.put("ningbo", "宁波");
        CITY.put("wuxi", "无锡");
        CITY.put("foshan", "佛山");
        CITY.put("dongguan", "东莞");
        CITY.put("zhuhai", "珠海");
        CITY.put("wenzhou", "温州");
        CITY.put("quanzhou", "泉州");
        CITY.put("yangzhou", "扬州");
        CITY.put("hong kong", "香港");
        CITY.put("macau", "澳门");
        CITY.put("taipei", "台北");
    }

    private static String zh(String city) {
        if (TextUtils.isEmpty(city)) return "";
        String key = city.trim().toLowerCase(Locale.US);
        String hit = CITY.get(key);
        if (hit != null) return hit;
        // 已经就是中文（ipapi 某些地区会直接回中文名）
        for (int i = 0; i < key.length(); i++) {
            if (key.charAt(i) > 0x2E80) return city.trim();
        }
        return city.trim();
    }
}
