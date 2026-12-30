package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 设备信息面板：系统 / 处理器 / 内存存储 / 屏幕 / 电池 / 网络 / 安全 / 传感器，
 * 一次采集分组展示；全部用普通权限读取（2.19.6 起不再申请 root）。
 * 长按任意位置可复制整份报告。
 */
public final class DeviceInfo {

    private DeviceInfo() {
    }

    static void show(final Activity a) {
        final Dialog d = new Dialog(a);
        final LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(a, Ui.R_CARD));
        int p = Ui.dp(a, 18);
        wrap.setPadding(p, Ui.dp(a, 16), p, Ui.dp(a, 12));

        // 标题行
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(head);

        LinearLayout titleBox = new LinearLayout(a);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(titleBox);

        TextView title = new TextView(a);
        title.setText("设备信息");
        title.setTextSize(17f);
        title.setTextColor(Ui.textPrimary(a));
        title.getPaint().setFakeBoldText(true);
        titleBox.addView(title);

        final TextView sub = new TextView(a);
        sub.setText("正在读取本机参数…");
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.textTertiary(a));
        sub.setPadding(0, Ui.dp(a, 3), 0, 0);
        titleBox.addView(sub);


        // 正文
        final ScrollView sc = new ScrollView(a);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(a, 12);
        wrap.addView(sc, slp);

        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));

        final TextView loading = new TextView(a);
        loading.setText("读取中…");
        loading.setTextSize(11.5f);
        loading.setTextColor(Ui.textTertiary(a));
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, Ui.dp(a, 28), 0, Ui.dp(a, 28));
        body.addView(loading);

        final StringBuilder[] all = {new StringBuilder()};

        // 底部按钮
        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.dp(a, 10);
        wrap.addView(btns, blp);

        TextView copyBtn = pill(a, "复制全部", true);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = all[0].length() == 0 ? "设备信息还在读取" : all[0].toString();
                copy(a, text);
            }
        });
        btns.addView(copyBtn);

        TextView again = pill(a, "重新检测", false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.leftMargin = Ui.dp(a, 8);
        btns.addView(again, alp);
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                show(a);
            }
        });

        TextView close = pill(a, "关闭", false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(a, 8);
        btns.addView(close, clp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int h = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.78);
            d.getWindow().setLayout(Math.min(Ui.dp(a, 380),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 30)), h);
        }
        Ui.showSafe(d);

        final int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.52);
        sc.post(new Runnable() {
            @Override
            public void run() {
                android.view.ViewGroup.LayoutParams lp = sc.getLayoutParams();
                lp.height = maxH;
                sc.setLayoutParams(lp);
            }
        });

        // 公网 IP 单独查（会慢一点，先占位再替换）
        final TextView pubRow = new TextView(a);
        pubRow.setText("公网 IP：查询中…");
        pubRow.setTextSize(11.5f);
        pubRow.setTextColor(Ui.textSecondary(a));
        pubRow.setTypeface(Typeface.MONOSPACE);

        SysInfo.collect(a, new SysInfo.Cb() {
            @Override
            public void onDone(final List<SysInfo.Group> groups) {
                if (a.isFinishing()) return;
                body.removeAllViews();
                sub.setText(SysInfo.countRows(groups) + " 项参数 · 普通权限可读的系统参数 · 长按可复制");
                all[0] = new StringBuilder(SysInfo.export(groups));

                LinearLayout card = new LinearLayout(a);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(Ui.subtle(a, Ui.R_BTN));
                int cp = Ui.dp(a, 12);
                card.setPadding(cp, Ui.dp(a, 6), cp, Ui.dp(a, 10));
                int idx = 0;
                for (SysInfo.Group g : groups) {
                    if (g.rows.isEmpty()) continue;
                    TextView h = new TextView(a);
                    h.setText(g.title);
                    h.setTextSize(11f);
                    h.setTextColor(Ui.col(a, R.color.accent));
                    h.getPaint().setFakeBoldText(true);
                    h.setLetterSpacing(0.06f);
                    h.setPadding(Ui.dp(a, 2), Ui.dp(a, 12), 0, Ui.dp(a, 4));
                    card.addView(h);
                    for (SysInfo.Row r : g.rows) {
                        View row = row(a, r);
                        card.addView(row);
                        if (idx < 10 && Anim.ON) {
                            row.setAlpha(0f);
                            row.animate().alpha(1f).setDuration(Anim.MID)
                                    .setStartDelay(18L * idx).start();
                        }
                        idx++;
                    }
                }
                body.addView(card);

                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
                plp.topMargin = Ui.dp(a, 8);
                body.addView(pubRow, plp);
            }
        });

        wrap.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (all[0].length() > 0) copy(a, all[0].toString());
                return true;
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                final String ip = publicIp();
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        pubRow.setText("公网 IP：" + (ip == null ? "没查到（网络受限）" : ip));
                    }
                });
            }
        }).start();
    }

    private static View row(Context c, SysInfo.Row r) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4));

        TextView key = new TextView(c);
        key.setText(r.k);
        key.setTextSize(11f);
        key.setTextColor(Ui.textTertiary(c));
        key.setMaxLines(2);
        key.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 96), -2));
        row.addView(key);

        TextView val = new TextView(c);
        val.setText(r.v);
        val.setTextSize(11.5f);
        val.setTextColor(Ui.textPrimary(c));
        val.setTypeface(Typeface.MONOSPACE);
        val.setTextIsSelectable(true);
        val.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(val);
        return row;
    }

    private static TextView pill(Activity a, String text, boolean primary) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(12.5f);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(primary ? 0xFFFFFFFF : Ui.textSecondary(a));
        t.setBackground(primary ? Ui.gradient(a, Ui.R_BTN, Theme.accentFrom(a), Theme.accentTo(a))
                : Ui.subtle(a, Ui.R_BTN));
        t.setPadding(Ui.dp(a, 16), Ui.dp(a, 9), Ui.dp(a, 16), Ui.dp(a, 9));
        Anim.press(t, 0.94f);
        return t;
    }

    private static void copy(Activity a, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("设备信息", text));
            Toast.makeText(a, "已复制设备信息", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    /** 本机 IP：优先 Wi-Fi 地址，没有就找第一个 IPv4（流量卡一般是 rmnet 口）。 */
    public static String localIp(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                int ip = wm.getConnectionInfo().getIpAddress();
                if (ip != 0) {
                    return String.format(Locale.US, "%d.%d.%d.%d",
                            ip & 0xff, (ip >> 8) & 0xff, (ip >> 16) & 0xff, (ip >> 24) & 0xff);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress ia : Collections.list(ni.getInetAddresses())) {
                    if (ia instanceof Inet4Address && !ia.isLoopbackAddress()) {
                        String h = ia.getHostAddress();
                        if (h != null && !h.startsWith("127.")) return h;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "未连接";
    }

    /** 公网出口 IP：三家挨个试，国内那几个基本能直连。 */
    private static String publicIp() {
        String[] urls = {"https://ip.3322.net", "https://myip.ipip.net", "https://api.ipify.org"};
        for (String u : urls) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(u).openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setRequestProperty("User-Agent", "XunLiu/" + AppConfig.VERSION_NAME);
                if (c.getResponseCode() != 200) continue;
                BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null && sb.length() < 200) sb.append(line).append(' ');
                r.close();
                String t = sb.toString().trim();
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})").matcher(t);
                if (m.find()) return m.group(1);
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return null;
    }
}
