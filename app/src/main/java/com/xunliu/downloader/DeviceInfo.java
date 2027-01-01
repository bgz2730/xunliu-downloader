package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.wifi.WifiManager;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 设备信息面板（2.30.248 照稿重做）。
 *
 * <p>稿子是 2026-12-31 那份「深色设备信息弹窗 - 改进效果图」，四条都照办：
 * <ol>
 *   <li>不再把全部分组挤在一张卡里、大圆弧穿正文 —— 现在是一组一张卡；</li>
 *   <li>内核 / 基带 / 指纹这类长值走等宽字体自然折行，不截断；</li>
 *   <li>顶部搜索框 + 长值右侧「复制」小胶囊；</li>
 *   <li>底栏固定（重新检测 / 复制全部 N 项），内容区自己滚，不再裁。</li>
 * </ol>
 *
 * <p>数据全部来自 {@link SysInfo} 的真实采集（普通权限，不 root）。圆角 16dp 方体，
 * 跟本版其余弹层统一；稿里那个 28px 是上一套的值，不往回退。
 */
public final class DeviceInfo {

    private static final int ROSE_DARK = 0xFFFF88B5;
    private static final int ROSE_LIGHT = 0xFFC9457C;

    private DeviceInfo() {
    }

    static void show(final Activity a) {
        final boolean dark = Ui.isDark(a);
        final int rose = dark ? ROSE_DARK : ROSE_LIGHT;
        final int sheetBg = dark ? 0xFF17131E : 0xFFFFFFFF;
        final int cardBg = dark ? 0xFF1F192A : 0xFFF7F3FB;
        final int cardLine = dark ? 0x13FFFFFF : 0x14111827;
        final int searchBg = dark ? 0xFF211A2B : 0xFFF2EDF9;
        final int kvKey = dark ? 0xFF968BA8 : 0xFF7A6E8C;
        final int kvVal = dark ? 0xFFF2ECF8 : 0xFF1C1726;
        final int dashColor = dark ? 0x1FFFFFFF : 0x14111827;

        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(SheetKit.flat(a, SheetKit.R, sheetBg,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFECE6FF));

        // 抓手
        android.graphics.drawable.GradientDrawable hg = new android.graphics.drawable.GradientDrawable();
        hg.setColor(dark ? 0xFF4B3F59 : 0xFFDDD5F5);
        hg.setCornerRadius(Ui.dp(a, 99));
        View handle = new View(a);
        handle.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = Ui.dp(a, 9);
        hlp.bottomMargin = Ui.dp(a, 2);
        sheet.addView(handle, hlp);

        // ---- 头部 ----
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.TOP);
        header.setPadding(Ui.dp(a, 16), Ui.dp(a, 6), Ui.dp(a, 16), Ui.dp(a, 10));

        LinearLayout titleBox = new LinearLayout(a);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleBox.addView(titleRow);

        TextView title = new TextView(a);
        title.setText("设备信息");
        title.setTextSize(18.5f);
        title.setTextColor(Ui.textPrimary(a));
        title.getPaint().setFakeBoldText(true);
        title.setLetterSpacing(-0.02f);
        titleRow.addView(title);

        final TextView badge = new TextView(a);
        badge.setText("读取中");
        badge.setTextSize(11f);
        badge.setTextColor(rose);
        badge.getPaint().setFakeBoldText(true);
        badge.setPadding(Ui.dp(a, 8), Ui.dp(a, 2), Ui.dp(a, 8), Ui.dp(a, 2));
        android.graphics.drawable.GradientDrawable bbg = new android.graphics.drawable.GradientDrawable();
        bbg.setCornerRadius(Ui.dp(a, 99));
        bbg.setColor(Ui.withAlpha(rose, dark ? 0x29 : 0x1F));
        bbg.setStroke(Math.max(1, Ui.dp(a, 1)), Ui.withAlpha(rose, dark ? 0x52 : 0x3D));
        badge.setBackground(bbg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = Ui.dp(a, 8);
        titleRow.addView(badge, blp);

        final TextView sub = new TextView(a);
        sub.setText("普通权限可读的系统参数 · 点右侧「复制」单独取一条");
        sub.setTextSize(11.5f);
        sub.setTextColor(Ui.textTertiary(a));
        sub.setPadding(0, Ui.dp(a, 4), 0, 0);
        titleBox.addView(sub);

        TextView close = new TextView(a);
        close.setText("✕");
        close.setTextSize(13f);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(dark ? 0xFFD7CCE2 : 0xFF6B5F80);
        close.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cbg.setColor(dark ? 0x14FFFFFF : 0xFFEFE9F7);
        cbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x1FFFFFFF : 0xFFE2D8F2);
        close.setBackground(cbg);
        header.addView(close, new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        sheet.addView(header);

        // ---- 搜索框 ----
        LinearLayout searchWrap = new LinearLayout(a);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(SheetKit.flat(a, 12f, searchBg,
                Math.max(1, Ui.dp(a, 1)), cardLine));
        searchWrap.setPadding(Ui.dp(a, 11), 0, Ui.dp(a, 11), 0);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 38));
        swlp.leftMargin = Ui.dp(a, 14);
        swlp.rightMargin = Ui.dp(a, 14);
        swlp.bottomMargin = Ui.dp(a, 6);
        sheet.addView(searchWrap, swlp);

        TextView mag = new TextView(a);
        mag.setText("🔍");
        mag.setTextSize(11.5f);
        searchWrap.addView(mag);

        final EditText search = new EditText(a);
        search.setHint("搜索参数名或值（如 kernel、SELinux）");
        search.setHintTextColor(Ui.textHint(a));
        search.setTextSize(12.5f);
        search.setTextColor(kvVal);
        search.setBackground(null);
        search.setSingleLine(true);
        search.setPadding(Ui.dp(a, 8), 0, 0, 0);
        search.getPaint().setFakeBoldText(true);
        searchWrap.addView(search, new LinearLayout.LayoutParams(0, -1, 1f));

        // ---- 内容区（自己滚） ----
        ScrollView sc = new ScrollView(a);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, 0, 1f);
        sclp.leftMargin = Ui.dp(a, 14);
        sclp.rightMargin = Ui.dp(a, 14);
        sheet.addView(sc, sclp);

        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 14));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));

        final TextView loading = new TextView(a);
        loading.setText("读取中…");
        loading.setTextSize(12f);
        loading.setTextColor(Ui.textTertiary(a));
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, Ui.dp(a, 40), 0, Ui.dp(a, 40));
        body.addView(loading);

        // ---- 底栏（固定） ----
        LinearLayout footer = new LinearLayout(a);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 15));
        sheet.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        TextView again = btn(a, "重新检测", false, dark);
        footer.addView(again, new LinearLayout.LayoutParams(0, Ui.dp(a, 43), 1f));
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                show(a);
            }
        });

        final TextView copyAll = btn(a, "复制全部", true, dark);
        LinearLayout.LayoutParams calf = new LinearLayout.LayoutParams(0, Ui.dp(a, 43), 1.5f);
        calf.leftMargin = Ui.dp(a, 8);
        footer.addView(copyAll, calf);

        final StringBuilder[] all = {new StringBuilder()};
        copyAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copy(a, all[0].length() == 0 ? "设备信息还在读取" : all[0].toString());
            }
        });

        d.setContentView(sheet);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams wlp = d.getWindow().getAttributes();
            wlp.gravity = Gravity.BOTTOM;
            int m = Ui.dp(a, 6);
            wlp.width = a.getResources().getDisplayMetrics().widthPixels - m * 2;
            wlp.height = (int) (Ui.usableHeight(a) * 0.86f);
            wlp.y = Ui.dp(a, 4);
            d.getWindow().setAttributes(wlp);
            d.getWindow().setWindowAnimations(R.style.SheetAnim);
        }
        Ui.showSafe(d);

        final List<Row> rows = new ArrayList<>();
        final List<GroupBlock> blocks = new ArrayList<>();
        final TextView[] pubHolder = new TextView[1];

        SysInfo.collect(a, new SysInfo.Cb() {
            @Override
            public void onDone(final List<SysInfo.Group> data) {
                if (a.isFinishing() || !d.isShowing()) return;
                body.removeAllViews();
                rows.clear();
                blocks.clear();

                final int total = SysInfo.countRows(data);
                badge.setText(total + " 项参数");
                all[0] = new StringBuilder(SysInfo.export(data));
                copyAll.setText("复制全部 " + total + " 项");

                for (SysInfo.Group g : data) {
                    if (g.rows == null || g.rows.isEmpty()) continue;

                    LinearLayout block = new LinearLayout(a);
                    block.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams bklp = new LinearLayout.LayoutParams(-1, -2);
                    bklp.bottomMargin = Ui.dp(a, 11);
                    body.addView(block, bklp);
                    blocks.add(new GroupBlock(block));

                    // 分组标签：竖条 + 玫瑰小标
                    LinearLayout labelRow = new LinearLayout(a);
                    labelRow.setOrientation(LinearLayout.HORIZONTAL);
                    labelRow.setGravity(Gravity.CENTER_VERTICAL);
                    labelRow.setPadding(Ui.dp(a, 3), 0, 0, Ui.dp(a, 6));
                    block.addView(labelRow);

                    View bar = new View(a);
                    android.graphics.drawable.GradientDrawable vbg = new android.graphics.drawable.GradientDrawable();
                    vbg.setColor(rose);
                    vbg.setCornerRadius(Ui.dp(a, 4));
                    bar.setBackground(vbg);
                    LinearLayout.LayoutParams vblp = new LinearLayout.LayoutParams(Ui.dp(a, 3), Ui.dp(a, 12));
                    vblp.rightMargin = Ui.dp(a, 6);
                    labelRow.addView(bar, vblp);

                    TextView label = new TextView(a);
                    label.setText(g.title);
                    label.setTextSize(12f);
                    label.setTextColor(rose);
                    label.getPaint().setFakeBoldText(true);
                    label.setLetterSpacing(0.02f);
                    labelRow.addView(label);

                    // 分组卡
                    LinearLayout card = new LinearLayout(a);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackground(SheetKit.flat(a, SheetKit.R, cardBg,
                            Math.max(1, Ui.dp(a, 1)), cardLine));
                    int cp = Ui.dp(a, 12);
                    card.setPadding(cp, Ui.dp(a, 4), cp, Ui.dp(a, 4));
                    block.addView(card);

                    List<SysInfo.Row> list = g.rows;
                    for (int i = 0; i < list.size(); i++) {
                        SysInfo.Row r = list.get(i);
                        boolean last = i == list.size() - 1;
                        View rowView = kvRow(a, r.k, r.v, dark, rose, kvKey, kvVal,
                                dashColor, !last, pubHolder);
                        card.addView(rowView);
                        rows.add(new Row(r.k, r.v, rowView, block));
                    }
                }

                // 公网 IP：单独查，先占位，回来再填
                View pub = kvRow(a, "公网 IP", "查询中…", dark, rose, kvKey, kvVal,
                        dashColor, false, pubHolder);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
                plp.bottomMargin = Ui.dp(a, 11);
                body.addView(pub, plp);

                search.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int st, int c, int af) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int st, int b, int c) {
                    }

                    @Override
                    public void afterTextChanged(Editable e) {
                        applyFilter(rows, blocks, e == null ? "" : e.toString().trim());
                    }
                });

                if (Anim.ON) {
                    for (int i = 0; i < Math.min(10, body.getChildCount()); i++) {
                        View v = body.getChildAt(i);
                        v.setAlpha(0f);
                        v.animate().alpha(1f).setDuration(Anim.MID).setStartDelay(18L * i).start();
                    }
                }
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                final String ip = publicIp();
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (pubHolder[0] != null) {
                            pubHolder[0].setText(ip == null ? "没查到（网络受限）" : ip);
                        }
                    }
                });
            }
        }).start();
    }

    /** 一行键值：左 78dp 键、右等宽值 + 长值配「复制」胶囊；行下虚线。 */
    private static View kvRow(Activity a, String k, String v, boolean dark, int rose,
                              int kvKey, int kvVal, int dashColor,
                              boolean dashedBottom, final TextView[] pubHolder) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));
        col.addView(row, new LinearLayout.LayoutParams(-1, -2));

        TextView keyV = new TextView(a);
        keyV.setText(k);
        keyV.setTextSize(12f);
        keyV.setTextColor(kvKey);
        keyV.getPaint().setFakeBoldText(true);
        keyV.setPadding(0, Ui.dp(a, 1), 0, 0);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(Ui.dp(a, 78), -2);
        klp.rightMargin = Ui.dp(a, 10);
        row.addView(keyV, klp);

        TextView val = new TextView(a);
        val.setText(TextUtils.isEmpty(v) ? "?" : v);
        val.setTextSize(12f);
        val.setTextColor(kvVal);
        val.setTypeface(Typeface.MONOSPACE);
        val.setLineSpacing(Ui.dp(a, 1.5f), 1.0f);
        val.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        val.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        row.addView(val, new LinearLayout.LayoutParams(0, -2, 1f));
        if ("公网 IP".equals(k)) pubHolder[0] = val;

        if (v != null && v.length() >= 18) {
            TextView cp = new TextView(a);
            cp.setText("复制");
            cp.setTextSize(10f);
            cp.setTextColor(rose);
            cp.getPaint().setFakeBoldText(true);
            cp.setPadding(Ui.dp(a, 6), Ui.dp(a, 2), Ui.dp(a, 6), Ui.dp(a, 2));
            android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
            cbg.setCornerRadius(Ui.dp(a, 6));
            cbg.setColor(Ui.withAlpha(rose, dark ? 0x24 : 0x1A));
            cbg.setStroke(Math.max(1, Ui.dp(a, 1)), Ui.withAlpha(rose, dark ? 0x42 : 0x33));
            cp.setBackground(cbg);
            final String txt = v;
            cp.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    copy((Activity) view.getContext(), txt);
                }
            });
            LinearLayout.LayoutParams cplp = new LinearLayout.LayoutParams(-2, -2);
            cplp.leftMargin = Ui.dp(a, 8);
            row.addView(cp, cplp);
        }

        if (dashedBottom) {
            View line = new View(a);
            line.setBackground(new DashLine(dashColor, Ui.dp(a, 3), Ui.dp(a, 3)));
            col.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));
        }
        return col;
    }

    private static void applyFilter(List<Row> rows, List<GroupBlock> blocks, String q) {
        String s = q == null ? "" : q.toLowerCase(Locale.US);
        for (Row r : rows) {
            boolean hit = s.isEmpty()
                    || (r.k != null && r.k.toLowerCase(Locale.US).contains(s))
                    || (r.v != null && r.v.toLowerCase(Locale.US).contains(s));
            r.view.setVisibility(hit ? View.VISIBLE : View.GONE);
        }
        for (GroupBlock gb : blocks) {
            boolean any = false;
            for (Row r : rows) {
                if (r.block == gb.view && r.view.getVisibility() == View.VISIBLE) {
                    any = true;
                    break;
                }
            }
            gb.view.setVisibility(any ? View.VISIBLE : View.GONE);
        }
    }

    private static TextView btn(Activity a, String text, boolean primary, boolean dark) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(primary ? 13.5f : 13f);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(primary ? 0xFFFFFFFF : (dark ? 0xFFD6C9E4 : 0xFF5A4E70));
        t.getPaint().setFakeBoldText(true);
        if (primary) {
            t.setBackground(Ui.gradient(a, 14f, Theme.accentFrom(a), Theme.accentTo(a)));
        } else {
            t.setBackground(SheetKit.flat(a, 14f, dark ? 0xFF241D30 : 0xFFF1EBF8,
                    Math.max(1, Ui.dp(a, 1)), dark ? 0x1AFFFFFF : 0xFFE7DEF6));
        }
        Anim.press(t, 0.96f);
        return t;
    }

    private static void copy(Activity a, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("设备信息", text));
            Toast.makeText(a, "已复制", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    /** 搜索用的行登记。 */
    private static final class Row {
        final String k;
        final String v;
        final View view;
        final ViewGroup block;

        Row(String k, String v, View view, ViewGroup block) {
            this.k = k;
            this.v = v;
            this.view = view;
            this.block = block;
        }
    }

    /** 分组块登记（搜索里整组藏）。 */
    private static final class GroupBlock {
        final View view;

        GroupBlock(View view) {
            this.view = view;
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

    /** 虚线：1dp 高的 View 当分隔线，DashPathEffect 画，省一个 drawable 文件。 */
    private static final class DashLine extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect r = new Rect();

        DashLine(int color, float seg, float gap) {
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setPathEffect(new DashPathEffect(new float[]{Math.max(1f, seg), Math.max(1f, gap)}, 0));
        }

        @Override
        public void draw(Canvas c) {
            r.set(getBounds());
            float y = r.exactCenterY();
            c.drawLine(r.left, y, r.right, y, p);
        }

        @Override
        public void setAlpha(int alpha) {
            p.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            p.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
