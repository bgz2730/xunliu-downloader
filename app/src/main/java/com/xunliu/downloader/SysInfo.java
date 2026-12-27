package com.xunliu.downloader;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.util.DisplayMetrics;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 设备信息采集器：一次采集，分组展示。
 *
 * 普通权限就能读到很大一部分（getprop / /proc / /sys 公开文件），
 * 拿到 root 之后再补一批只有 uid=0 才能看的东西：
 *  · Magisk / KernelSU / APatch 版本、模块列表、Zygisk / LSPosed；
 *  · android_id、/proc/cmdline、分区表、挂载参数、隐藏安装数量；
 *  · 更多内核参数、完整的 getprop（部分 ROM 会把敏感 prop 藏起来）。
 *
 * 只做「读取」，不修改任何系统设置。
 */
public final class SysInfo {

    public static final class Row {
        public final String k;
        public final String v;
        public final boolean rootOnly;

        Row(String k, String v, boolean rootOnly) {
            this.k = k;
            this.v = v == null ? "" : v;
            this.rootOnly = rootOnly;
        }
    }

    public static final class Group {
        public final String title;
        public final List<Row> rows = new ArrayList<>();

        Group(String title) {
            this.title = title;
        }

        void add(String k, String v) {
            rows.add(new Row(k, trim(v), false));
        }

        void addRoot(String k, String v) {
            rows.add(new Row(k, trim(v), true));
        }
    }

    public interface Cb {
        void onDone(List<Group> groups, boolean root);
    }

    private static final Map<String, String> PROPS = new HashMap<>();

    private SysInfo() {
    }

    public static void collect(final Context c, final Cb cb) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean root = Root.state(app) == Root.GRANTED;
                List<Group> groups = new ArrayList<>();
                try {
                    loadProps(root);
                    groups.add(systemGroup(app));
                    groups.add(cpuGroup(app));
                    groups.add(memoryGroup(app));
                    groups.add(storageGroup(app));
                    groups.add(screenGroup(app));
                    groups.add(batteryGroup(app));
                    groups.add(networkGroup(app));
                    groups.add(rootGroup(app, root));
                    groups.add(securityGroup(app, root));
                    groups.add(sensorGroup(app));
                    groups.add(appGroup(app));
                } catch (Throwable ignored) {
                }
                final List<Group> out = groups;
                final boolean r = root;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) cb.onDone(out, r);
                    }
                });
            }
        }, "sysinfo").start();
    }

    // ------------------------------------------------------------------ 采集

    /** getprop 不需要 root 也能读（个别 ROM 会藏敏感项，root 后再读一次）。 */
    private static void loadProps(boolean root) {
        PROPS.clear();
        parseProps(root ? Root.batch("getprop") : Root.plain("getprop"));
        if (PROPS.isEmpty() && root) parseProps(Root.batch("getprop"));
    }

    private static void parseProps(String dump) {
        if (dump == null) return;
        for (String line : dump.split("\n")) {
            // 格式：[key]: [value]
            int a = line.indexOf('[');
            int b = line.indexOf(']');
            if (a < 0 || b <= a) continue;
            String k = line.substring(a + 1, b).trim();
            int c1 = line.indexOf('[', b);
            int c2 = line.indexOf(']', c1 + 1);
            if (c1 < 0 || c2 <= c1) continue;
            String v = line.substring(c1 + 1, c2).trim();
            if (!k.isEmpty()) PROPS.put(k, v);
        }
    }

    private static String prop(String k, String def) {
        String v = PROPS.get(k);
        return v == null || v.isEmpty() ? def : v;
    }

    private static Group systemGroup(Context c) {
        Group g = new Group("系统");
        g.add("品牌 / 厂商", cap(Build.BRAND) + " · " + Build.MANUFACTURER);
        g.add("机型", Build.MODEL);
        g.add("设备代号", Build.DEVICE + " · " + Build.PRODUCT);
        g.add("主板 / 硬件", Build.BOARD + " · " + Build.HARDWARE);
        g.add("Android", Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）");
        g.add("版本类型", prop("ro.build.type", "?") + " · " + prop("ro.build.tags", "?"));
        g.add("安全补丁", prop("ro.build.version.security_patch", Build.VERSION.SECURITY_PATCH));
        g.add("编译号", prop("ro.build.display.id", Build.DISPLAY));
        g.add("编译时间", prop("ro.build.date", "?"));
        g.add("内核", prop("ro.kernel.version", System.getProperty("os.version"))
                + " · " + (prop("ro.build.version.base_os", "").isEmpty() ? "非 GSI" : "GSI"));
        g.add("Bootloader", empty(Build.BOOTLOADER) ? "?" : Build.BOOTLOADER);
        g.add("基带", empty(prop("gsm.version.baseband", "")) ? "?" : prop("gsm.version.baseband", ""));
        g.add("CPU ABI", Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0
                ? Build.SUPPORTED_ABIS[0] + (Build.SUPPORTED_64_BIT_ABIS != null
                && Build.SUPPORTED_64_BIT_ABIS.length > 0 ? "（64 位）" : "（32 位）") : "?");
        g.add("SELinux", Root.plain("getenforce").trim());
        g.add("指纹", Build.FINGERPRINT);
        g.add("运行时长", uptime());
        return g;
    }

    private static Group cpuGroup(Context c) {
        Group g = new Group("处理器");
        String cpuInfo = Root.plain("cat /proc/cpuinfo");
        g.add("核心数", String.valueOf(Runtime.getRuntime().availableProcessors()));
        String hw = pick(cpuInfo, "Hardware");
        if (hw.isEmpty()) hw = pick(cpuInfo, "model name");
        if (hw.isEmpty()) hw = prop("ro.hardware", "?");
        g.add("型号", hw);
        g.add("最高频率", cpuFreq());
        g.add("当前频率", curFreq());
        String load = Root.plain("cat /proc/loadavg").trim();
        g.add("负载 (1/5/15 分钟)", load.isEmpty() ? "?" : load);
        String temps = thermal();
        g.add("温度", temps.isEmpty() ? "读取不到（需要 root）" : temps);
        g.add("GPU", prop("ro.hardware.egl", prop("ro.opengles.version", "?")));
        String abi = Build.SUPPORTED_ABIS == null ? "" : join(Build.SUPPORTED_ABIS);
        g.add("支持的 ABI", abi);
        g.add("指令集", prop("ro.product.cpu.abilist", abi));
        return g;
    }

    private static Group memoryGroup(Context c) {
        Group g = new Group("内存与存储");
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        long total = 0, avail = 0, low = 0;
        boolean lowMem = false;
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            total = mi.totalMem;
            avail = mi.availMem;
            low = mi.threshold;
            lowMem = mi.lowMemory;
        }
        g.add("运行内存", gb(total) + "（可用 " + gb(avail) + " · " + pct(avail, total) + "）");
        g.add("低内存阈值", gb(low));
        g.add("内存状态", lowMem ? "偏紧" : "正常");
        g.add("内存占用", pct(total - avail, total));
        String mi = Root.plain("cat /proc/meminfo");
        String swap = pick(mi, "SwapTotal");
        if (!swap.isEmpty()) g.add("Swap", swap);
        String zram = pick(mi, "ZramTotal");
        if (!zram.isEmpty()) g.add("Zram", zram);
        g.add("应用内存上限", am != null ? gb(am.getMemoryClass() * 1024L * 1024L) : "?");
        g.add("大内存模式", am != null && am.getLargeMemoryClass() > am.getMemoryClass() ? "支持" : "不支持");
        StatFs data = new StatFs(Environment.getDataDirectory().getAbsolutePath());
        long dt = data.getTotalBytes(), dfree = data.getAvailableBytes();
        g.add("内部存储 /data", gb(dt) + "（可用 " + gb(dfree) + " · " + pct(dfree, dt) + "）");
        try {
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null && ext.exists()) {
                StatFs s = new StatFs(ext.getAbsolutePath());
                g.add("共享存储", gb(s.getTotalBytes()) + "（可用 " + gb(s.getAvailableBytes()) + "）");
            }
        } catch (Throwable ignored) {
        }
        g.add("系统分区", df("/system"));
        g.add("缓存分区", df("/cache"));
        return g;
    }

    private static Group storageGroup(Context c) {
        Group g = new Group("分区");
        String df = Root.plain("df -k /data /system /vendor /cache /storage/emulated 2>/dev/null");
        for (String line : df.split("\n")) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("Filesystem")) continue;
            String[] p = l.split("\\s+");
            if (p.length < 6) continue;
            g.add(p[0].replace("/dev/block/", ""),
                    "已用 " + gb(parseLong(p[2]) * 1024) + " / 共 " + gb(parseLong(p[1]) * 1024)
                            + " · " + p[5]);
        }
        if (g.rows.isEmpty()) g.add("分区", "读取不到（部分系统限制 df）");
        return g;
    }

    private static Group screenGroup(Context c) {
        Group g = new Group("屏幕");
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        g.add("分辨率", dm.widthPixels + " × " + dm.heightPixels + " px");
        g.add("密度", dm.densityDpi + " dpi（" + String.format(Locale.US, "%.2f", dm.density) + "x）");
        g.add("可用尺寸", dm.widthPixels / dm.density + " × " + dm.heightPixels / dm.density + " dp");
        float inch = 0f, refresh = 0f;
        try {
            android.view.WindowManager wm =
                    (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            android.view.Display d = wm == null ? null : wm.getDefaultDisplay();
            if (d != null) {
                android.util.DisplayMetrics real = new android.util.DisplayMetrics();
                d.getRealMetrics(real);
                g.add("物理分辨率", real.widthPixels + " × " + real.heightPixels + " px");
                refresh = d.getRefreshRate();
                android.view.Display.Mode m = d.getMode();
                if (m != null) g.add("当前模式", m.getPhysicalWidth() + "×" + m.getPhysicalHeight()
                        + " @" + Math.round(m.getRefreshRate()) + "Hz");
            }
        } catch (Throwable ignored) {
        }
        if (refresh > 0) g.add("刷新率", Math.round(refresh) + " Hz");
        String density = prop("ro.sf.lcd_density", "");
        if (!density.isEmpty()) g.add("ROM 设定密度", density);
        g.add("HDR", hdr(c));
        g.add("屏幕尺寸", screenInch(c, dm));
        return g;
    }

    private static Group batteryGroup(Context c) {
        Group g = new Group("电池");
        try {
            Intent battery = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int health = battery.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
                int temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                int volt = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
                String tech = battery.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
                g.add("电量", (scale > 0 ? (level * 100 / scale) : level) + "%");
                g.add("状态", batteryStatus(status));
                g.add("健康度", batteryHealth(health));
                g.add("温度", String.format(Locale.US, "%.1f ℃", temp / 10f));
                g.add("电压", volt + " mV");
                g.add("电池技术", tech == null ? "?" : tech);
            }
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null && Build.VERSION.SDK_INT >= 21) {
                int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (cap > 0) g.add("系统电量", cap + "%");
                long charge = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) / 1000;
                if (charge != 0) g.add("剩余容量", charge + " mAh");
            }
        } catch (Throwable ignored) {
        }
        String ds = Root.plain("dumpsys battery | grep -E 'Charge counter|capacity|level' | head -4");
        if (!ds.trim().isEmpty()) {
            g.add("电池详细", ds.trim().replace("\n", " · "));
        }
        return g;
    }

    private static Group networkGroup(Context c) {
        Group g = new Group("网络");
        try {
            ConnectivityManager cm =
                    (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            g.add("连接类型", ni == null ? "未连接"
                    : (ni.getTypeName() + (ni.getSubtypeName() == null || ni.getSubtypeName().isEmpty()
                    ? "" : " · " + ni.getSubtypeName())));
            g.add("连接状态", ni == null ? "离线" : (ni.isConnected() ? "已连接" : "未连接"));
        } catch (Throwable ignored) {
        }
        g.add("本机 IP", DeviceInfo.localIp(c));
        g.add("Wi-Fi", wifiName(c));
        g.add("运营商", carrier(c));
        g.add("飞行模式", prop("ro.airplane_mode_on", "0").equals("1") ? "开" : "关");
        g.add("代理", prop("http.proxy", "未设置"));
        return g;
    }

    private static Group rootGroup(Context c, boolean root) {
        Group g = new Group("Root 与框架");
        g.add("root 状态", Root.text(c));
        String mgr = Root.manager(c);
        if (!mgr.isEmpty()) g.add("实现 / 管理器", mgr);
        g.add("增强检测", Prefs.rootEnabled(c) ? "已开启" : "已关闭");
        if (root) {
            String magisk = Root.batch("magisk -V 2>/dev/null; magisk -v 2>/dev/null").trim();
            if (!magisk.isEmpty()) g.addRoot("Magisk 版本", magisk.replace("\n", " · "));
            String mods = Root.batch("ls /data/adb/modules 2>/dev/null");
            int n = 0;
            StringBuilder names = new StringBuilder();
            for (String m : mods.split("\n")) {
                String t = m.trim();
                if (t.isEmpty()) continue;
                n++;
                if (names.length() < 90) names.append(names.length() > 0 ? "、" : "").append(t);
            }
            g.addRoot("Magisk 模块", n == 0 ? "没有装模块" : (n + " 个 · " + names));
            g.addRoot("Zygisk", Root.batch("getprop | grep -i zygisk | head -3").trim().isEmpty()
                    ? "未启用 / 未检测到" : "已启用");
            String lsp = Root.batch("ls /data/adb/lspd 2>/dev/null; pm list packages | grep -i lsposed").trim();
            g.addRoot("LSPosed", lsp.isEmpty() ? "未安装" : "已安装");
            g.addRoot("SELinux", Root.batch("getenforce").trim());
            g.addRoot("内核", Root.batch("uname -a").trim());
            g.addRoot("内核参数", Root.batch("cat /proc/cmdline").trim());
            g.addRoot("android_id", Root.batch("settings get secure android_id").trim());
            g.addRoot("序列号", Root.batch("getprop ro.serialno").trim());
            g.addRoot("分区表", Root.batch("ls /dev/block/by-name 2>/dev/null | head -24")
                    .trim().replace("\n", " · "));
            g.addRoot("/data/app 隐藏安装", Root.batch(
                    "ls /data/app 2>/dev/null | wc -l").trim() + " 个目录");
            g.addRoot("挂载", Root.batch("mount | grep -E ' /(data|system|vendor) ' | head -3")
                    .trim().replace("\n", " | "));
        } else {
            g.add("提示", "未授权 root：只显示公开参数，点右上「检测 root」可解锁完整信息");
        }
        return g;
    }

    private static Group securityGroup(Context c, boolean root) {
        Group g = new Group("安全");
        g.add("SELinux", empty(Root.plain("getenforce").trim()) ? "?" : Root.plain("getenforce").trim());
        g.add("调试模式", prop("ro.debuggable", "0").equals("1") ? "开启（adb 可调试）" : "关闭");
        g.add("系统完整性", prop("ro.boot.verifiedbootstate", "green").equals("green") ? "通过" : "已解锁 / 校验失败");
        g.add("Bootloader", prop("ro.boot.flash.locked", "1").equals("1") ? "已上锁" : "已解锁");
        g.add("安全补丁", prop("ro.build.version.security_patch", Build.VERSION.SECURITY_PATCH));
        g.add("DRM", drmLevel(c));
        if (root) {
            g.addRoot("iptables 规则", Root.batch("iptables -L -n 2>/dev/null | wc -l").trim() + " 行");
        }
        return g;
    }

    private static Group sensorGroup(Context c) {
        Group g = new Group("传感器");
        try {
            SensorManager sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
            if (sm != null) {
                List<Sensor> list = sm.getSensorList(Sensor.TYPE_ALL);
                g.add("数量", list.size() + " 个");
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < list.size(); i++) {
                    if (sb.length() > 120) {
                        sb.append("…");
                        break;
                    }
                    if (i > 0) sb.append("、");
                    sb.append(list.get(i).getName());
                }
                g.add("列表", sb.toString());
            }
        } catch (Throwable ignored) {
        }
        return g;
    }

    private static Group appGroup(Context c) {
        Group g = new Group("软件与运行");
        g.add("应用版本", AppConfig.VERSION_NAME + "（" + AppConfig.VERSION_CODE + "）");
        g.add("包名", c.getPackageName());
        g.add("安装来源", c.getPackageManager().getInstallerPackageName(c.getPackageName()) == null
                ? "手动安装 / 未知" : c.getPackageManager().getInstallerPackageName(c.getPackageName()));
        int total = 0, sys = 0;
        try {
            List<android.content.pm.PackageInfo> all =
                    c.getPackageManager().getInstalledPackages(0);
            total = all.size();
            for (android.content.pm.PackageInfo pi : all) {
                if ((pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) sys++;
            }
        } catch (Throwable ignored) {
        }
        g.add("已安装应用", total + " 个（系统 " + sys + " · 第三方 " + (total - sys) + "）");
        g.add("处理器", Runtime.getRuntime().availableProcessors() + " 核");
        g.add("Java 堆", gb(Runtime.getRuntime().maxMemory()));
        return g;
    }

    // ------------------------------------------------------------------ 工具

    public static String export(List<Group> groups) {
        StringBuilder sb = new StringBuilder();
        sb.append("迅流下载 · 设备信息\n");
        sb.append("====================\n");
        for (Group g : groups) {
            sb.append("\n【").append(g.title).append("】\n");
            for (Row r : g.rows) {
                sb.append(r.k).append("：").append(r.v).append(r.rootOnly ? "   (root)" : "").append('\n');
            }
        }
        return sb.toString();
    }

    public static int countRows(List<Group> groups) {
        int n = 0;
        for (Group g : groups) n += g.rows.size();
        return n;
    }

    private static String trim(String s) {
        if (s == null) return "";
        String t = s.replace("\r", "").trim();
        return t.length() > 400 ? t.substring(0, 400) + "…" : t;
    }

    private static boolean empty(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String cap(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase(Locale.US);
    }

    private static String gb(long bytes) {
        if (bytes <= 0) return "0 B";
        if (bytes < 1024L * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.0f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.1f GB", bytes / 1073741824.0);
    }

    private static String pct(long part, long all) {
        if (all <= 0) return "?%";
        return Math.round(part * 100.0 / all) + "%";
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static String join(String[] a) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++) {
            if (i > 0) sb.append(" / ");
            sb.append(a[i]);
        }
        return sb.toString();
    }

    /** 从 /proc/cpuinfo 里取某一行冒号后面的值。 */
    private static String pick(String text, String key) {
        if (text == null) return "";
        for (String line : text.split("\n")) {
            int c = line.indexOf(':');
            if (c <= 0) continue;
            if (line.substring(0, c).trim().equalsIgnoreCase(key)) {
                return line.substring(c + 1).trim();
            }
        }
        return "";
    }

    private static String cpuFreq() {
        String out = Root.plain("cat /sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq 2>/dev/null; "
                + "cat /sys/devices/system/cpu/cpu4/cpufreq/cpuinfo_max_freq 2>/dev/null; "
                + "cat /sys/devices/system/cpu/cpu7/cpufreq/cpuinfo_max_freq 2>/dev/null");
        long max = 0;
        for (String s : out.split("\n")) {
            long v = parseLong(s);
            if (v > max) max = v;
        }
        if (max <= 0) {
            String prop = prop("ro.soc.model", "");
            return prop.isEmpty() ? "读取不到" : prop;
        }
        return String.format(Locale.US, "%.2f GHz", max / 1000000.0);
    }

    private static String curFreq() {
        String out = Root.plain("cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq 2>/dev/null");
        long sum = 0;
        int n = 0;
        for (String s : out.split("\n")) {
            long v = parseLong(s);
            if (v > 0) {
                sum += v;
                n++;
            }
        }
        if (n == 0) return "读取不到";
        return String.format(Locale.US, "%.2f GHz（%d 核平均）", sum / (double) n / 1000000.0, n);
    }

    private static String thermal() {
        String out = Root.plain("for z in /sys/class/thermal/thermal_zone*; do "
                + "t=$(cat $z/temp 2>/dev/null); n=$(cat $z/type 2>/dev/null); "
                + "[ -n \"$t\" ] && echo \"$n:$t\"; done");
        if (out.trim().isEmpty()) {
            out = Root.batch("for z in /sys/class/thermal/thermal_zone*; do "
                    + "t=$(cat $z/temp 2>/dev/null); n=$(cat $z/type 2>/dev/null); "
                    + "[ -n \"$t\" ] && echo \"$n:$t\"; done");
        }
        List<String> parts = new ArrayList<>();
        for (String line : out.split("\n")) {
            int c = line.lastIndexOf(':');
            if (c <= 0) continue;
            String name = line.substring(0, c).trim();
            long v = parseLong(line.substring(c + 1));
            if (v <= 0) continue;
            if (v > 1000) v = v / 1000;
            parts.add(name + " " + v + "℃");
            if (parts.size() >= 4) break;
        }
        Collections.sort(parts);
        return join(parts.toArray(new String[0]));
    }

    private static String uptime() {
        String up = Root.plain("cat /proc/uptime").trim();
        if (up.isEmpty()) return "?";
        double sec = 0;
        try {
            sec = Double.parseDouble(up.split("\\s+")[0]);
        } catch (Exception ignored) {
        }
        long h = (long) (sec / 3600);
        long m = (long) ((sec % 3600) / 60);
        return h + " 小时 " + m + " 分";
    }

    private static String df(String path) {
        try {
            StatFs s = new StatFs(path);
            if (s.getTotalBytes() <= 0) return "未挂载";
            return gb(s.getTotalBytes()) + " · 可用 " + gb(s.getAvailableBytes());
        } catch (Throwable e) {
            return "读取不到";
        }
    }

    private static String hdr(Context c) {
        try {
            android.view.WindowManager wm =
                    (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            android.view.Display d = wm == null ? null : wm.getDefaultDisplay();
            if (d != null) {
                android.view.Display.HdrCapabilities hc = d.getHdrCapabilities();
                int[] types = hc == null ? null : hc.getSupportedHdrTypes();
                if (types == null || types.length == 0) return "不支持";
                StringBuilder sb = new StringBuilder();
                for (int t : types) {
                    if (sb.length() > 0) sb.append(" / ");
                    sb.append(t == 1 ? "HDR10" : t == 2 ? "HDR10+" : t == 3 ? "HLG" : t == 4 ? "Dolby" : ("类型" + t));
                }
                return sb.toString();
            }
        } catch (Throwable ignored) {
        }
        return "未知";
    }

    private static String screenInch(Context c, DisplayMetrics dm) {
        try {
            android.view.WindowManager wm =
                    (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            android.view.Display d = wm == null ? null : wm.getDefaultDisplay();
            if (d == null) return "?";
            android.util.DisplayMetrics real = new android.util.DisplayMetrics();
            d.getRealMetrics(real);
            double x = Math.pow(real.widthPixels / real.xdpi, 2);
            double y = Math.pow(real.heightPixels / real.ydpi, 2);
            double inch = Math.sqrt(x + y);
            if (inch <= 0 || inch > 30) return "?";
            return String.format(Locale.US, "%.1f 英寸", inch);
        } catch (Throwable ignored) {
        }
        return "?";
    }

    private static String wifiName(Context c) {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return "未知";
            android.net.wifi.WifiInfo wi = wm.getConnectionInfo();
            if (wi == null) return "未知";
            String ssid = wi.getSSID();
            if (ssid == null) return "未知";
            return ssid.replace("\"", "");
        } catch (Throwable ignored) {
        }
        return "未知（需要定位权限）";
    }

    private static String carrier(Context c) {
        try {
            android.telephony.TelephonyManager tm = (android.telephony.TelephonyManager)
                    c.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return "未知";
            String name = tm.getNetworkOperatorName();
            String sim = tm.getSimOperatorName();
            StringBuilder sb = new StringBuilder();
            if (name != null && !name.isEmpty()) sb.append(name);
            if (sim != null && !sim.isEmpty() && !sim.equals(name)) {
                if (sb.length() > 0) sb.append(" · SIM ");
                sb.append(sim);
            }
            return sb.length() == 0 ? "未知" : sb.toString();
        } catch (Throwable ignored) {
        }
        return "未知";
    }

    private static String drmLevel(Context c) {
        try {
            android.media.MediaDrm drm = new android.media.MediaDrm(
                    java.util.UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"));
            String level = drm.getPropertyString("securityLevel");
            drm.close();
            return level == null ? "未知" : ("Widevine L" + level.replaceAll("[^0-9]", ""));
        } catch (Throwable ignored) {
        }
        return "未知";
    }

    private static String batteryStatus(int s) {
        switch (s) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                return "充电中";
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
                return "放电中";
            case BatteryManager.BATTERY_STATUS_FULL:
                return "已充满";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                return "未充电";
            default:
                return "未知";
        }
    }

    private static String batteryHealth(int h) {
        switch (h) {
            case BatteryManager.BATTERY_HEALTH_GOOD:
                return "良好";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:
                return "过热";
            case BatteryManager.BATTERY_HEALTH_DEAD:
                return "损坏";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
                return "电压过高";
            case BatteryManager.BATTERY_HEALTH_COLD:
                return "温度过低";
            default:
                return "未知";
        }
    }
}
