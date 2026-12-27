package com.xunliu.downloader;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * APK → 源码工程：本地解包。
 *
 * 做三件事（都在手机上完成，不联网、不上传）：
 *  1) 把 APK 当 zip 全量解开：classes*.dex、res/、assets/、lib/、resources.arsc 原样落地；
 *  2) 解析二进制 AndroidManifest.xml（AXML），拿到包名/版本/权限/四大组件，同时导出一份可读的元素树；
 *  3) 生成一个能直接拖进 Android Studio 的 Gradle 工程骨架（含 res/assets/so/dex 与最小 manifest）。
 *
 * 注意：dex → Java 源码需要反编译引擎（jadx），手机端跑不了，所以这里产出的是"工程骨架 + 全部资源与 dex"，
 * 真正还原 Java 代码要走云端 jadx（软件里另给入口）。说明文件里写清楚了，避免用户以为丢了源码。
 */
public final class Unpacker {

    public interface Progress {
        void onStep(int percent, String step, String detail);
    }

    public static class Result {
        public boolean ok;
        public String title = "";
        public final StringBuilder lines = new StringBuilder();
        public File dir;
        public File skeleton;
        public String error = "";

        void add(String s) {
            lines.append(s).append("\n");
        }
    }

    private Unpacker() {
    }

    public static Result unpack(Context c, String apkName, byte[] apk, Progress p) {
        Result r = new Result();
        String base = apkName == null ? "未命名" : apkName.replaceAll("(?i)\\.apk$", "");
        if (base.isEmpty()) base = "未命名";
        File dir = new File(OutDir.sub(c, OutDir.SRC), base);
        if (dir.exists()) deleteTree(dir);
        dir.mkdirs();
        File raw = new File(dir, "原始解包");
        raw.mkdirs();
        r.dir = dir;

        step(p, 6, "读取安装包", apkName + "（" + Fmt.size(apk.length) + "）");

        int dex = 0, res = 0, lib = 0, asset = 0, other = 0;
        byte[] manifest = null;
        long total = 0;
        try {
            ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(apk));
            ZipEntry e;
            byte[] buf = new byte[32768];
            int guard = 0;
            while ((e = zin.getNextEntry()) != null) {
                if (++guard > 20000) break;
                String n = e.getName();
                if (n == null || n.endsWith("/")) continue;
                n = n.replace("..", "_");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                int k;
                while ((k = zin.read(buf)) > 0) bo.write(buf, 0, k);
                byte[] data = bo.toByteArray();
                total += data.length;
                if ("AndroidManifest.xml".equals(n)) manifest = data;
                File out = new File(raw, n);
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream fo = new FileOutputStream(out);
                fo.write(data);
                fo.close();
                String low = n.toLowerCase();
                if (low.endsWith(".dex")) dex++;
                else if (low.startsWith("res/")) res++;
                else if (low.startsWith("lib/")) lib++;
                else if (low.startsWith("assets/")) asset++;
                else other++;
                zin.closeEntry();
            }
            zin.close();
        } catch (Exception ex) {
            r.ok = false;
            r.error = "解压失败：" + ex;
            r.add("✗ 解压中断：" + ex);
            return r;
        }

        step(p, 35, "解压完成", dex + " 个 dex · " + res + " 个资源 · " + lib + " 个 so · 共 " + Fmt.size((int) total));
        r.add("解包目录：" + raw.getAbsolutePath());
        r.add("内容：classes/dex " + dex + " 个，res " + res + " 个，lib " + lib + " 个，assets " + asset + " 个");

        // ---- 解析清单 ----
        step(p, 52, "解析 AndroidManifest", "读取包名 / 版本 / 权限 / 组件");
        Axml ax = null;
        if (manifest != null) {
            try {
                ax = Axml.parse(manifest);
                OutDir.writeText(c, dir, "AndroidManifest.结构.txt", ax.dump());
            } catch (Exception ignored) {
            }
        }
        String pkg = ax == null || ax.pkg == null ? "" : ax.pkg;
        String verName = ax == null || ax.versionName == null ? "" : ax.versionName;
        String verCode = ax == null || ax.versionCode == null ? "" : ax.versionCode;
        String minSdk = ax == null || ax.minSdk == null ? "21" : ax.minSdk;
        String targetSdk = ax == null || ax.targetSdk == null ? minSdk : ax.targetSdk;
        if (pkg.isEmpty()) pkg = "com.unpacked.app";

        r.title = base;
        r.add("包名：" + pkg);
        r.add("版本：" + (verName.isEmpty() ? "未知" : verName) + (verCode.isEmpty() ? "" : "（code " + verCode + "）"));
        r.add("SDK：min " + minSdk + " / target " + targetSdk);
        if (ax != null && !ax.permissions.isEmpty()) {
            r.add("权限 " + ax.permissions.size() + " 项：" + join(ax.permissions, 5));
        }
        if (ax != null && !ax.components.isEmpty()) {
            r.add("组件：activity " + ax.count("activity") + " · service " + ax.count("service")
                    + " · receiver " + ax.count("receiver") + " · provider " + ax.count("provider"));
        }

        // ---- 生成工程骨架 ----
        step(p, 78, "生成 Gradle 工程骨架", "res / assets / libs / 最小 manifest");
        File sk = new File(dir, "工程骨架");
        sk.mkdirs();
        r.skeleton = sk;
        try {
            String app = base.replaceAll("[^A-Za-z0-9_]", "_");
            OutDir.writeText(c, sk, "settings.gradle",
                    "rootProject.name = \"" + app + "\"\ninclude ':app'\n");
            OutDir.writeText(c, sk, "build.gradle",
                    "// 迅流下载 自动生成的工程骨架\n"
                            + "buildscript {\n    repositories { google(); mavenCentral() }\n"
                            + "    dependencies { classpath 'com.android.tools.build:gradle:7.4.2' }\n}\n"
                            + "allprojects { repositories { google(); mavenCentral() } }\n");
            OutDir.writeText(c, sk, "gradle.properties",
                    "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2048m\n");
            File appDir = new File(sk, "app");
            appDir.mkdirs();
            OutDir.writeText(c, appDir, "build.gradle",
                    "apply plugin: 'com.android.application'\n\n"
                            + "android {\n"
                            + "    namespace '" + pkg + "'\n"
                            + "    compileSdk 33\n"
                            + "    defaultConfig {\n"
                            + "        applicationId '" + pkg + "'\n"
                            + "        minSdk " + minSdk + "\n"
                            + "        targetSdk " + targetSdk + "\n"
                            + "        versionCode " + (verCode.isEmpty() ? "1" : verCode) + "\n"
                            + "        versionName '" + (verName.isEmpty() ? "1.0" : verName) + "'\n"
                            + "    }\n"
                            + "    compileOptions {\n        sourceCompatibility JavaVersion.VERSION_1_8\n"
                            + "        targetCompatibility JavaVersion.VERSION_1_8\n    }\n"
                            + "}\n");
            File main = new File(appDir, "src/main");
            main.mkdirs();
            StringBuilder mf = new StringBuilder();
            mf.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
            mf.append("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n");
            mf.append("    package=\"").append(pkg).append("\"\n");
            mf.append("    android:versionCode=\"").append(verCode.isEmpty() ? "1" : verCode).append("\"\n");
            mf.append("    android:versionName=\"").append(verName.isEmpty() ? "1.0" : verName).append("\">\n");
            mf.append("    <uses-sdk android:minSdkVersion=\"").append(minSdk)
                    .append("\" android:targetSdkVersion=\"").append(targetSdk).append("\" />\n");
            if (ax != null) {
                for (String perm : ax.permissions) {
                    mf.append("    <uses-permission android:name=\"").append(perm).append("\" />\n");
                }
            }
            mf.append("    <application>\n");
            if (ax != null) {
                for (String cmp : ax.components) {
                    mf.append("        ").append(cmp).append("\n");
                }
            }
            mf.append("    </application>\n</manifest>\n");
            OutDir.writeText(c, main, "AndroidManifest.xml", mf.toString());

            copyTree(new File(raw, "res"), new File(main, "res"));
            copyTree(new File(raw, "assets"), new File(main, "assets"));
            copyTree(new File(raw, "lib"), new File(appDir, "libs"));
            File dexDir = new File(main, "dex");
            dexDir.mkdirs();
            File[] raws = raw.listFiles();
            if (raws != null) {
                for (File f : raws) {
                    if (f.isFile() && f.getName().toLowerCase().endsWith(".dex")) {
                        copyFile(f, new File(dexDir, f.getName()));
                    }
                }
            }
        } catch (Exception ex) {
            r.add("⚠ 骨架生成有异常：" + ex);
        }

        // ---- 说明 ----
        step(p, 94, "写中文说明", "告诉你这套东西怎么用、还差什么");
        r.add("工程骨架：" + sk.getAbsolutePath());
        String note = "【迅流下载 · APK 解包说明】\n"
                + "来源：" + apkName + "\n"
                + "包名：" + pkg + "\n"
                + "时间：" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
                .format(new java.util.Date()) + "\n\n"
                + "一、这次解出了什么\n"
                + "· 原始解包/：APK 里的全部内容原样落地，classes*.dex、res、assets、lib（so）、resources.arsc、META-INF 都在。\n"
                + "· AndroidManifest.结构.txt：二进制清单反解出来的元素树，包名/版本/权限/组件都在这里。\n"
                + "· 工程骨架/：可直接用 Android Studio 打开的 Gradle 工程，已经是 namespace/applicationId/版本号/SDK 都填好的样子，"
                + "res、assets、so、dex 已就位。\n\n"
                + "二、Java 源码在哪\n"
                + "APK 里只有 dex 字节码，dex → Java 需要反编译引擎（jadx / dex2jar）。这一层手机本地跑不动，"
                + "软件里给了「深度反编译」入口走云端，做完会把带 .java 的源码包回传到「反编译源码」目录。\n\n"
                + "三、想让它重新变成能装的 APK\n"
                + "1) 用 Android Studio 打开「工程骨架」；\n"
                + "2) 把反编译出来的 .java（云端产物）放进 app/src/main/java 对应包名下；\n"
                + "3) 自己补一个签名（原包签名已失效，不能直接覆盖安装）。\n\n"
                + "四、常见坑\n"
                + "· 资源被混淆过的包（res 目录名像 a/b/c）依然能编译，但代码里的 R.xxx 对不上，需要手工改。\n"
                + "· 有加固/加壳的 APK，dex 实际是壳，解出来看不到真实逻辑，需要先脱壳，本地解不了。\n";
        OutDir.writeText(c, dir, "说明.md", note);

        step(p, 100, "完成", r.lines.toString().isEmpty() ? "已输出到反编译源码目录" : "已输出到 反编译源码/" + base);
        r.ok = true;
        return r;
    }

    private static void step(Progress p, int pct, String s, String d) {
        if (p != null) p.onStep(pct, s, d);
    }

    private static String join(List<String> list, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < max; i++) {
            if (i > 0) sb.append("、");
            sb.append(list.get(i).replace("android.permission.", ""));
        }
        if (list.size() > max) sb.append(" 等");
        return sb.toString();
    }

    private static void copyFile(File from, File to) {
        try {
            InputStream in = new java.io.FileInputStream(from);
            FileOutputStream fo = new FileOutputStream(to);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            in.close();
            fo.close();
        } catch (Exception ignored) {
        }
    }

    private static void copyTree(File from, File to) {
        if (from == null || !from.exists()) return;
        if (from.isFile()) {
            File parent = to.getParentFile();
            if (parent != null) parent.mkdirs();
            copyFile(from, to);
            return;
        }
        to.mkdirs();
        File[] fs = from.listFiles();
        if (fs == null) return;
        for (File f : fs) copyTree(f, new File(to, f.getName()));
    }

    private static void deleteTree(File f) {
        if (f == null) return;
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) for (File c : fs) deleteTree(c);
        }
        f.delete();
    }

    /** 极简 AXML 解析：只取包名/版本/SDK/权限/组件，并导出一份元素树。 */
    static class Axml {
        String pkg, versionName, versionCode, minSdk, targetSdk;
        final List<String> permissions = new ArrayList<String>();
        final List<String> components = new ArrayList<String>();
        private final List<String[]> tags = new ArrayList<String[]>();

        int count(String tag) {
            int n = 0;
            for (String[] t : tags) if (t[0].equals(tag)) n++;
            return n;
        }

        String dump() {
            StringBuilder sb = new StringBuilder();
            sb.append("【AndroidManifest 结构树】（由二进制 AXML 解析，属性值仅供参考）\n\n");
            for (String[] t : tags) sb.append(t[1]).append("\n");
            return sb.toString();
        }

        static Axml parse(byte[] b) {
            Axml a = new Axml();
            int[] off = new int[]{0};
            int type = le16(b, 0);
            if (type != 0x0003) return a;
            int pos = le16(b, 2);           // headerSize
            int total = le32(b, 4);
            String[] pool = new String[0];
            boolean inManifest = false;
            int depth = 0;
            while (pos + 8 <= Math.min(total, b.length)) {
                int ctype = le16(b, pos);
                int chead = le16(b, pos + 2);
                int csize = le32(b, pos + 4);
                if (csize <= 0 || pos + csize > b.length) break;
                if (ctype == 0x0001) {
                    pool = readPool(b, pos);
                } else if (ctype == 0x0102) {
                    int ext = pos + chead;
                    int nsIdx = le32(b, ext);
                    int nameIdx = le32(b, ext + 4);
                    int attrStart = le16(b, ext + 8);
                    int attrSize = le16(b, ext + 10);
                    int attrCount = le16(b, ext + 12);
                    String name = str(pool, nameIdx);
                    StringBuilder line = new StringBuilder();
                    for (int i = 0; i < depth; i++) line.append("  ");
                    line.append("<").append(name);
                    String pkgAttr = null, vn = null, vc = null, permName = null;
                    int minS = -1, targetS = -1;
                    for (int i = 0; i < attrCount; i++) {
                        int ap = ext + attrStart + i * attrSize;
                        if (ap + 20 > b.length) break;
                        int ans = le32(b, ap);
                        int aname = le32(b, ap + 4);
                        int araw = le32(b, ap + 8);
                        int dtype = b[ap + 15] & 0xFF;
                        int data = le32(b, ap + 16);
                        String key = str(pool, aname);
                        String val = raw(pool, araw, dtype, data);
                        if (key.isEmpty()) key = String.format("attr_0x%08x", ans);
                        line.append("\n");
                        for (int j = 0; j <= depth; j++) line.append("  ");
                        line.append(key).append("=\"").append(val).append("\"");
                        if ("package".equals(key)) pkgAttr = val;
                        else if ("versionName".equals(key)) vn = val;
                        else if ("versionCode".equals(key)) vc = val;
                        else if ("name".equals(key)) permName = val;
                        else if ("minSdkVersion".equals(key) && dtype >= 0x10 && dtype <= 0x11) minS = data;
                        else if ("targetSdkVersion".equals(key) && dtype >= 0x10 && dtype <= 0x11) targetS = data;
                    }
                    line.append(">");
                    a.tags.add(new String[]{name, line.toString()});
                    if ("manifest".equals(name)) {
                        inManifest = true;
                        if (pkgAttr != null) a.pkg = pkgAttr;
                        if (vn != null) a.versionName = vn;
                        if (vc != null) a.versionCode = vc;
                    }
                    if ("uses-sdk".equals(name)) {
                        if (minS >= 0) a.minSdk = String.valueOf(minS);
                        if (targetS >= 0) a.targetSdk = String.valueOf(targetS);
                    }
                    if ("uses-permission".equals(name) && permName != null) a.permissions.add(permName);
                    if (("activity".equals(name) || "service".equals(name)
                            || "receiver".equals(name) || "provider".equals(name)) && permName != null
                            && permName.startsWith(".") && a.pkg != null) {
                        permName = a.pkg + permName;
                    }
                    if (("activity".equals(name) || "service".equals(name)
                            || "receiver".equals(name) || "provider".equals(name)) && permName != null) {
                        a.components.add("<" + name + " android:name=\"" + permName + "\" />");
                    }
                    depth++;
                } else if (ctype == 0x0103) {
                    depth = depth > 0 ? depth - 1 : 0;
                }
                pos += csize;
            }
            return a;
        }

        private static String[] readPool(byte[] b, int pos) {
            int head = le16(b, pos + 2);
            int count = le32(b, pos + 8);
            boolean utf8 = (le32(b, pos + 16) & 0x100) != 0;
            int stringsStart = le32(b, pos + 20);
            String[] out = new String[Math.min(count, 20000)];
            for (int i = 0; i < out.length; i++) {
                int so = le32(b, pos + head + i * 4);
                int p = pos + stringsStart + so;
                try {
                    if (utf8) {
                        int p2 = p + ((b[p] & 0xFF) >= 0x80 ? 2 : 1);
                        int len = b[p2] & 0xFF;
                        if ((len & 0x80) != 0) {
                            len = ((len & 0x7F) << 8) | (b[p2 + 1] & 0xFF);
                            p2++;
                        }
                        p2++;
                        out[i] = new String(b, p2, Math.max(len, 0), "UTF-8");
                    } else {
                        int len = le16(b, p);
                        out[i] = new String(b, p + 2, Math.max(len, 0) * 2, "UTF-16LE");
                    }
                } catch (Exception e) {
                    out[i] = "";
                }
            }
            return out;
        }

        private static String str(String[] pool, int idx) {
            if (idx < 0 || idx >= pool.length || pool[idx] == null) return "";
            return pool[idx];
        }

        private static String raw(String[] pool, int araw, int dtype, int data) {
            if (araw >= 0 && araw < pool.length) return pool[araw];
            switch (dtype) {
                case 0x03:
                    return str(pool, data);
                case 0x12:
                    return data != 0 ? "true" : "false";
                case 0x11:
                    return "0x" + Integer.toHexString(data);
                case 0x01:
                    return "@ref/0x" + Integer.toHexString(data);
                default:
                    return String.valueOf(data);
            }
        }

        private static int le16(byte[] b, int i) {
            return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8);
        }

        private static int le32(byte[] b, int i) {
            return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | ((b[i + 3] & 0xFF) << 24);
        }
    }
}
