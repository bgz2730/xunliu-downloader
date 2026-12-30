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
 * <p>定位走 IP（ipwho.is，失败退 ipapi.co），不申请定位权限；城市名做了一张中英映射表，
 * 「Nanning」→「南宁」，不认识的保持原样（宁可见到原名，也不瞎猜）。
 *
 * <p>天气走 open-meteo：current 拿当前温度与 WMO 码，daily 拿今日最高/最低。
 * 整包结果落 SharedPreferences，30 分钟内直接读缓存，网络全挂只显示时间。
 */
public final class Sky {

    private static final String PREF = "sky";
    private static final long TTL = 30 * 60 * 1000L;

    private static String sBig = "", sTip = "", sRange = "", sCity = "";
    private static int sCode = -1;
    private static int sTemp = Integer.MIN_VALUE;
    private static boolean loading;
    private static long lastTry;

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

    private static boolean fresh(Context c) {
        return System.currentTimeMillis() - sp(c).getLong("at", 0L) < TTL;
    }

    public static void warm(final Context ctx, final Runnable done) {
        final Context app = ctx.getApplicationContext();
        if (fresh(app)) {
            sBig = sp(app).getString("big", "");
            sRange = sp(app).getString("range", "");
            sTip = sp(app).getString("tip", "");
            sCode = sp(app).getInt("code", -1);
            sCity = sp(app).getString("city", "");
            sTemp = sp(app).getInt("temp", Integer.MIN_VALUE);
        }
        long now = System.currentTimeMillis();
        if (loading || (now - lastTry < 5 * 60 * 1000L)) return;
        loading = true;
        lastTry = now;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    double lat = Double.NaN, lon = Double.NaN;
                    String city = "";
                    String geo = get("https://ipwho.is/?fields=success,city,latitude,longitude");
                    if (geo != null) {
                        JSONObject o = new JSONObject(geo);
                        if (o.optBoolean("success", false)) {
                            city = o.optString("city", "");
                            lat = o.optDouble("latitude", Double.NaN);
                            lon = o.optDouble("longitude", Double.NaN);
                        }
                    }
                    if (Double.isNaN(lat)) {
                        String alt = get("https://ipapi.co/json/");
                        if (alt != null) {
                            JSONObject o = new JSONObject(alt);
                            city = o.optString("city", city);
                            lat = o.optDouble("latitude", Double.NaN);
                            lon = o.optDouble("longitude", Double.NaN);
                        }
                    }
                    if (Double.isNaN(lat) || Double.isNaN(lon)) return;

                    String wx = get("https://api.open-meteo.com/v1/forecast?latitude=" + lat
                            + "&longitude=" + lon
                            + "&current=temperature_2m,weather_code"
                            + "&daily=temperature_2m_max,temperature_2m_min"
                            + "&forecast_days=1&timezone=auto");
                    if (wx == null) return;
                    JSONObject root = new JSONObject(wx);
                    JSONObject cur = root.optJSONObject("current");
                    if (cur == null) return;
                    int t = (int) Math.round(cur.optDouble("temperature_2m", 0));
                    int code = cur.optInt("weather_code", -1);

                    int tmax = Integer.MIN_VALUE, tmin = Integer.MIN_VALUE;
                    JSONObject daily = root.optJSONObject("daily");
                    if (daily != null) {
                        JSONArray mx = daily.optJSONArray("temperature_2m_max");
                        JSONArray mn = daily.optJSONArray("temperature_2m_min");
                        if (mx != null && mx.length() > 0) tmax = (int) Math.round(mx.optDouble(0, 0));
                        if (mn != null && mn.length() > 0) tmin = (int) Math.round(mn.optDouble(0, 0));
                    }

                    String zh = zh(city);
                    String big = t > -100 ? word(code) + " " + t + "°C" : "";
                    StringBuilder r = new StringBuilder();
                    if (!TextUtils.isEmpty(zh)) r.append(zh);
                    if (tmin > -100 && tmax > -100 && tmax > tmin) {
                        if (r.length() > 0) r.append(" · ");
                        r.append(tmin).append("~").append(tmax).append("°C");
                    } else if (t > -100) {
                        if (r.length() > 0) r.append(" · ");
                        r.append(t).append("°C");
                    }
                    String tip = advice(t, tmin, tmax, code, zh);

                    sBig = big;
                    sTemp = t;
                    sCity = zh;
                    sRange = r.toString();
                    sTip = tip;
                    sCode = code;
                    sp(app).edit().putString("big", big).putString("range", r.toString())
                            .putInt("temp", t).putString("city", zh)
                            .putString("tip", tip).putInt("code", code)
                            .putLong("at", System.currentTimeMillis()).apply();
                } catch (Throwable ignored) {
                } finally {
                    loading = false;
                    if (done != null) new Handler(Looper.getMainLooper()).post(done);
                }
            }
        }, "sky-warm").start();
    }

    private static String get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("User-Agent", "Git.App/Android");
            if (c.getResponseCode() / 100 != 2) return null;
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null) sb.append(l);
            r.close();
            return sb.toString();
        } catch (Throwable e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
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
        if (code == 45 || code == 48) return p + "起雾了，能见度低，骑车开车都留足距离";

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
