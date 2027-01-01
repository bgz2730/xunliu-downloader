package com.xunliu.downloader;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * 2.30.381：酷狗登录改成「扫码 + 浏览器登录」两路，不再走内置网页。
 *
 * <p>为什么不走内置 WebView 了：酷狗的登录页在 WebView 里大概率白屏 / 只出静态壳，登录态还常常
 * 只落在 App 内或 passport 域，读完 Cookie 也没有 userid / token。所以改成：
 * <ul>
 *   <li>主路：直接调酷狗二维码接口拿官方码（{@code /v2/qrcode} + {@code /v2/get_userinfo_qrcode} 的
 *       web 签名），App 里画出来，手机酷狗 App 一扫，status=4 时接口回 token / userid，存下来；
 *   <li>副路（你要的）：右上「浏览器登录」直接外跳系统浏览器打开酷狗网页登录页。
 *       外置浏览器的 Cookie 软件读不到，所以那条只负责「登进去看」，自动读 token 还是靠扫码。
 * </ul>
 *
 * <p>web 签名：{@code md5(盐 + 按 key 升序拼 "k=v" + 空请求体 + 盐)}，盐 {@code NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt}。
 */
public class KgLoginActivity extends AppCompatActivity {

    private static final String SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt";
    private static final String LOGIN_BASE = "https://login-user.kugou.com";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; 23117RK66C) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();

    private String dfid;
    private String mid;
    private String uuid;
    private String dev;

    private String key;
    private long keyAt;
    private boolean busy;
    private boolean closed;
    private int fails;

    private ImageView qr;
    private TextView state;
    private TextView hint;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        KgNet.init();
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        dfid = hex(24);
        mid = hex(32);
        uuid = mid;
        dev = hex(20);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.pageBg(this));
        int pad = Ui.dp(this, 16);

        // ---- 顶栏
        LinearLayout barRow = new LinearLayout(this);
        barRow.setOrientation(LinearLayout.HORIZONTAL);
        barRow.setGravity(Gravity.CENTER_VERTICAL);
        barRow.setPadding(pad, Ui.dp(this, 34), pad, Ui.dp(this, 8));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(22f);
        back.setTextColor(Ui.textPrimary(this));
        back.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 10), 0);
        barRow.addView(back);

        TextView title = new TextView(this);
        title.setText("登录酷狗");
        title.setTextSize(17f);
        title.setTextColor(Ui.textPrimary(this));
        title.getPaint().setFakeBoldText(true);
        barRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView webBtn = new TextView(this);
        webBtn.setText("浏览器登录");
        webBtn.setTextSize(12.5f);
        webBtn.setGravity(Gravity.CENTER);
        webBtn.setTextColor(0xFF2F6BFF);
        webBtn.getPaint().setFakeBoldText(true);
        webBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        webBtn.setBackground(Ui.boxTint(this, Ui.R_BTN));
        barRow.addView(webBtn);
        root.addView(barRow, new LinearLayout.LayoutParams(-1, -2));

        // ---- 二维码卡
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(Ui.glass(this, Ui.R_CARD));
        card.setPadding(pad, Ui.dp(this, 16), pad, Ui.dp(this, 16));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = Ui.dp(this, 6);
        root.addView(card, clp);

        qr = new ImageView(this);
        int qs = Ui.dp(this, 210);
        card.addView(qr, new LinearLayout.LayoutParams(qs, qs));

        state = new TextView(this);
        state.setText("正在取二维码…");
        state.setTextSize(13f);
        state.setTextColor(Ui.textPrimary(this));
        state.setGravity(Gravity.CENTER);
        state.setPadding(0, Ui.dp(this, 12), 0, 0);
        card.addView(state);

        hint = new TextView(this);
        hint.setText("手机打开酷狗 App → 我的 → 扫一扫，扫上面的码并确认登录");
        hint.setTextSize(11f);
        hint.setTextColor(Ui.textSoft(this));
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(Ui.dp(this, 2), 1.3f);
        hint.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), 0);
        card.addView(hint);

        // ---- 底部动作
        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
        olp.topMargin = Ui.dp(this, 14);
        root.addView(ops, olp);

        TextView again = new TextView(this);
        again.setText("换一张码");
        again.setTextSize(13.5f);
        again.setGravity(Gravity.CENTER);
        again.setTextColor(Ui.textPrimary(this));
        again.getPaint().setFakeBoldText(true);
        again.setBackground(Ui.glass(this, Ui.R_BTN));
        ops.addView(again, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));

        TextView openWeb = new TextView(this);
        openWeb.setText("用浏览器登录");
        openWeb.setTextSize(13.5f);
        openWeb.setGravity(Gravity.CENTER);
        openWeb.setTextColor(0xFFFFFFFF);
        openWeb.getPaint().setFakeBoldText(true);
        openWeb.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f);
        wlp.leftMargin = Ui.dp(this, 10);
        ops.addView(openWeb, wlp);

        TextView foot = new TextView(this);
        foot.setText("浏览器登录那条走系统浏览器，登录态在浏览器里 —— 软件读不到 Cookie，"
                + "所以自动填好账号只能靠上面的扫码。扫码一次，之后都不用再登。");
        foot.setTextSize(10.5f);
        foot.setTextColor(Ui.textSoft(this));
        foot.setLineSpacing(Ui.dp(this, 3), 1.35f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = Ui.dp(this, 12);
        root.addView(foot, flp);

        setContentView(root);

        back.setOnClickListener(v -> finish());
        again.setOnClickListener(v -> {
            if (busy) return;
            newQr();
        });
        View.OnClickListener toBrowser = v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.kugou.com/")));
                Tip.show(KgLoginActivity.this, "已用浏览器打开酷狗，登录完回来点扫码那条");
            } catch (Throwable t) {
                Tip.show(KgLoginActivity.this, "没有可用的浏览器");
            }
        };
        webBtn.setOnClickListener(toBrowser);
        openWeb.setOnClickListener(toBrowser);

        if (Kugou.logged()) {
            state.setText("已经登过了：" + mask(Kugou.userid()) + " —— 重新扫码会覆盖");
        }
        newQr();
    }

    // ---------------------------------------------------------------- 拿码 / 轮询

    private void newQr() {
        busy = true;
        state.setText("正在取二维码…");
        qr.setImageDrawable(null);
        new Thread(() -> {
            final Bitmap bmp;
            final String k;
            try {
                TreeMap<String, String> p = base();
                p.put("appid", "1001");
                p.put("type", "1");
                p.put("plat", "4");
                p.put("qrcode_txt", "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1005&");
                p.put("srcappid", "2919");
                JSONObject o = new JSONObject(KgNet.get(url(LOGIN_BASE + "/v2/qrcode", p), heads()));
                JSONObject data = o.optJSONObject("data");
                if (data == null || data.optString("qrcode", "").isEmpty()) {
                    throw new Exception("接口没给码（" + o.optInt("error_code", 0) + "）");
                }
                k = data.optString("qrcode", "");
                bmp = decode(data.optString("qrcode_img", ""));
            } catch (Throwable t) {
                ui.post(() -> {
                    busy = false;
                    state.setText("取二维码失败：" + brief(t));
                    hint.setText("点「换一张码」重试；也可以走浏览器登录");
                });
                return;
            }
            ui.post(() -> {
                busy = false;
                if (closed) return;
                key = k;
                keyAt = System.currentTimeMillis();
                if (bmp != null) qr.setImageBitmap(bmp);
                else qr.setImageBitmap(render("https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=" + k));
                state.setText("等手机扫码…");
                hint.setText("手机打开酷狗 App → 我的 → 扫一扫，扫上面的码并确认登录");
                poll();
            });
        }, "kg-qr").start();
    }

    private void poll() {
        if (closed || key == null) return;
        if (System.currentTimeMillis() - keyAt > 180_000L) {
            state.setText("码过期了");
            hint.setText("点「换一张码」重新来");
            return;
        }
        new Thread(() -> {
            int st = -1;
            String token = null, uid = null, err = null;
            try {
                TreeMap<String, String> p = base();
                p.put("plat", "4");
                p.put("appid", "1005");
                p.put("srcappid", "2919");
                p.put("qrcode", key);
                p.put("dev", dev);
                JSONObject o = new JSONObject(KgNet.get(url(LOGIN_BASE + "/v2/get_userinfo_qrcode", p), heads()));
                JSONObject data = o.optJSONObject("data");
                if (data != null) {
                    st = data.optInt("status", -1);
                    token = data.optString("token", "");
                    uid = data.optString("userid", "");
                }
                int code = o.optInt("error_code", 0);
                if (st < 0 && code != 0) err = "error_code " + code;
            } catch (Throwable t) {
                err = brief(t);
            }
            final int fst = st;
            final String ft = token;
            final String fu = uid;
            final String fe = err;
            ui.post(() -> {
                if (closed) return;
                if (fe != null) {
                    // 网络抖动 / DNS 抽风：不打断扫码，安静重试；连挂 12 次才报出来
                    fails++;
                    if (fails < 12) {
                        state.setText("网络抖了一下，重试中…（" + fails + "/12）");
                        ui.postDelayed(this::poll, 2000);
                    } else {
                        state.setText("网络连不上：" + fe);
                        hint.setText("点「换一张码」重试；网络恢复它会自己接上");
                    }
                    return;
                }
                fails = 0;
                switch (fst) {
                    case 4:
                        if (ft == null || ft.isEmpty() || fu == null || fu.isEmpty()) {
                            state.setText("登录成功但没回 token，换一张码再试");
                        } else {
                            save(fu, ft);
                        }
                        return;
                    case 2:
                        state.setText("扫到了，请在手机上点「确认登录」");
                        break;
                    case 0:
                        state.setText("码过期了");
                        hint.setText("点「换一张码」重新来");
                        return;
                    default:
                        state.setText("等手机扫码…");
                        break;
                }
                ui.postDelayed(this::poll, 2000);
            });
        }, "kg-poll").start();
    }

    private void save(final String uid, final String token) {
        String raw = "userid=" + uid + "; token=" + token;
        Prefs.setKugouCookie(this, raw);
        Kugou.setCookie(raw);
        state.setText("登录成功，正在验账号…");
        Kugou.me(new MediaClient.Cb() {
            @Override
            public void onResult(final java.util.List<MediaClient.Item> data, final String error) {
                ui.post(() -> {
                    if (closed) return;
                    if (error != null || data == null || data.isEmpty()) {
                        state.setText("登录拿到了 token，但验账号没过：" + (error == null ? "没返回" : error));
                        hint.setText("token 已存好，可直接回设置页试我的歌单");
                    } else {
                        MediaClient.Item it = data.get(0);
                        Tip.show(KgLoginActivity.this, "酷狗已连接：" + it.title);
                        finish();
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- 网络 / 工具

    private TreeMap<String, String> base() {
        TreeMap<String, String> p = new TreeMap<>();
        p.put("dfid", dfid);
        p.put("mid", mid);
        p.put("uuid", uuid);
        p.put("clientver", "20489");
        p.put("clienttime", String.valueOf(System.currentTimeMillis() / 1000));
        return p;
    }

    /** 拼 URL 并加 web 签名（签名算在加 signature 之前的全部参数上，请求体为空）。 */
    private static String url(String baseUrl, TreeMap<String, String> p) {
        StringBuilder sb = new StringBuilder();
        for (String k : p.keySet()) sb.append(k).append('=').append(p.get(k));
        TreeMap<String, String> q = new TreeMap<>(p);
        q.put("signature", md5(SALT + sb + SALT));
        StringBuilder u = new StringBuilder(baseUrl).append('?');
        boolean first = true;
        for (String k : q.keySet()) {
            if (!first) u.append('&');
            first = false;
            u.append(enc(k)).append('=').append(enc(q.get(k)));
        }
        return u.toString();
    }

    /** 请求头：酷狗的 web 端认得 dfid / mid / clienttime。 */
    private Map<String, String> heads() {
        Map<String, String> h = new HashMap<>();
        h.put("Referer", "https://www.kugou.com/");
        h.put("dfid", dfid);
        h.put("mid", mid);
        h.put("clienttime", String.valueOf(System.currentTimeMillis() / 1000));
        return h;
    }

    private Bitmap decode(String dataUrl) {
        try {
            int at = dataUrl.indexOf("base64,");
            if (at < 0) return null;
            byte[] b = Base64.decode(dataUrl.substring(at + 7), Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(b, 0, b.length);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 接口没图时自己画一张（QrCode 只支持 106 字节，这条 URL 刚好够）。 */
    private Bitmap render(String text) {
        int target = Ui.dp(this, 210);
        QrCode q;
        try {
            q = new QrCode(text);
        } catch (Throwable t) {
            Bitmap b = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            return b;
        }
        int quiet = 2;
        int cell = Math.max(2, target / (q.size + quiet * 2));
        int px = (q.size + quiet * 2) * cell;
        Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        int[] row = new int[px];
        for (int r = 0; r < px; r++) {
            int mr = r / cell - quiet;
            boolean inRow = mr >= 0 && mr < q.size;
            for (int col = 0; col < px; col++) {
                boolean dark = false;
                if (inRow) {
                    int mc = col / cell - quiet;
                    dark = mc >= 0 && mc < q.size && q.m[mr][mc];
                }
                row[col] = dark ? 0xFF11161C : 0xFFFFFFFF;
            }
            bmp.setPixels(row, 0, px, 0, r, px, 1);
        }
        return bmp;
    }

    private String hex(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(Character.forDigit(rnd.nextInt(16), 16));
        return sb.toString();
    }

    private static String mask(String s) {
        if (s == null || s.isEmpty()) return "已登录";
        return s.length() <= 4 ? s : s.substring(0, 2) + "***" + s.substring(s.length() - 2);
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Throwable t) {
            return s;
        }
    }

    private static String brief(Throwable t) {
        String m = t.getMessage();
        if (m == null) return t.getClass().getSimpleName();
        return m.length() > 60 ? m.substring(0, 60) : m;
    }

    @Override
    protected void onDestroy() {
        closed = true;
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
