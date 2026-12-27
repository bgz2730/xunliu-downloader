package com.xunliu.downloader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 源码包识别：把一个源码 zip 就地「解包」成结构信息（不解到磁盘，避免占空间），
 * 判断是不是 Android / Gradle 工程，并抽出版本号，供云端编译使用。
 */
public class SourceKit {

    public static class Info {
        public String zipName = "";
        public int files = 0;
        public int dirs = 0;
        public long unpacked = 0;
        public boolean android = false;
        public boolean gradle = false;
        public boolean wrapper = false;
        public String root = "";              // 压缩包内的一级目录（常见的 xxx-main/）
        public String packageName = "";
        public String versionName = "";
        public final Set<String> modules = new LinkedHashSet<>();
        public final List<String> sample = new ArrayList<>();

        public String headline() {
            if (!zipName.toLowerCase().endsWith(".zip")) {
                return "这不是 zip 源码包，跳过解包";
            }
            if (android) {
                return "已解包 · Android 工程（" + files + " 个文件）";
            }
            if (gradle) {
                return "已解包 · Gradle 工程（" + files + " 个文件）";
            }
            return "已解包 · " + files + " 个文件，未识别到 Android 工程";
        }

        public String detail() {
            StringBuilder sb = new StringBuilder();
            if (!root.isEmpty()) sb.append("根目录 ").append(root).append(" · ");
            sb.append(files).append(" 文件 / ").append(dirs).append(" 目录");
            if (unpacked > 0) sb.append(" · 解包 ").append(Fmt.size(unpacked));
            if (!modules.isEmpty()) {
                sb.append("\n模块：");
                int i = 0;
                for (String m : modules) {
                    if (i++ > 0) sb.append("、");
                    sb.append(m);
                    if (i >= 6) {
                        sb.append(" …");
                        break;
                    }
                }
            }
            if (!packageName.isEmpty()) sb.append("\n包名 ").append(packageName);
            if (!versionName.isEmpty()) sb.append(" · 版本 ").append(versionName);
            if (android) {
                sb.append(wrapper ? "\n含 gradlew，可直接云端 ./gradlew assembleRelease"
                        : "\n无 gradlew，云端用系统 gradle 尝试编译");
            }
            return sb.toString();
        }
    }

    private static final long SCAN_LIMIT = 64L * 1024 * 1024;

    /** 只读地解包分析，不落盘。 */
    public static Info analyze(String name, byte[] bytes) {
        Info info = new Info();
        info.zipName = name == null ? "" : name;
        if (bytes == null || bytes.length == 0) return info;
        if (!info.zipName.toLowerCase().endsWith(".zip")) return info;

        ZipInputStream zin = null;
        try {
            zin = new ZipInputStream(new ByteArrayInputStream(bytes));
            ZipEntry e;
            long scanned = 0;
            while ((e = zin.getNextEntry()) != null) {
                String path = e.getName();
                if (path == null || path.isEmpty()) continue;
                if (path.startsWith("__MACOSX/") || path.endsWith("/.DS_Store")) continue;
                boolean dir = e.isDirectory() || path.endsWith("/");
                if (dir) {
                    info.dirs++;
                } else {
                    info.files++;
                    info.unpacked += Math.max(0, e.getSize());
                    if (info.sample.size() < 8) info.sample.add(path);
                }
                String lower = path.toLowerCase();
                if (info.root.isEmpty()) {
                    int slash = path.indexOf('/');
                    if (slash > 0) info.root = path.substring(0, slash);
                }
                if (lower.endsWith("settings.gradle") || lower.endsWith("settings.gradle.kts")) {
                    info.gradle = true;
                }
                if (lower.endsWith("/build.gradle") || lower.endsWith("/build.gradle.kts")) {
                    String[] seg = path.split("/");
                    for (int i = 0; i < seg.length - 1; i++) {
                        String s = seg[i];
                        if (s.isEmpty() || s.equals("buildSrc")) continue;
                        if (i == seg.length - 2 && !s.equals("app")) {
                            // 只收一级模块名
                        }
                    }
                    if (seg.length >= 2) info.modules.add(seg[seg.length - 2]);
                }
                if (lower.endsWith("gradlew")) {
                    info.wrapper = true;
                }
                if (lower.endsWith("androidmanifest.xml")) {
                    info.android = true;
                    if (scanned < SCAN_LIMIT) {
                        String xml = readEntry(zin, 200 * 1024);
                        scanned += xml.length();
                        if (info.packageName.isEmpty()) {
                            info.packageName = attr(xml, "package");
                        }
                        if (info.versionName.isEmpty()) {
                            info.versionName = attr(xml, "android:versionName");
                        }
                    }
                } else if (lower.endsWith("build.gradle") || lower.endsWith("build.gradle.kts")) {
                    if (scanned < SCAN_LIMIT && !info.android) {
                        String txt = readEntry(zin, 200 * 1024);
                        scanned += txt.length();
                        if (txt.contains("com.android.application") || txt.contains("com.android.library")) {
                            info.android = true;
                            info.gradle = true;
                        }
                        if (info.packageName.isEmpty()) {
                            String p = between(txt, "applicationId", "\n");
                            if (p != null) info.packageName = p;
                        }
                        if (info.versionName.isEmpty()) {
                            String v = between(txt, "versionName", "\n");
                            if (v != null) info.versionName = v;
                        }
                    }
                }
                zin.closeEntry();
            }
        } catch (Exception ignored) {
        } finally {
            try {
                if (zin != null) zin.close();
            } catch (Exception ignored) {
            }
        }
        // 一级目录本身就是模块名的情况去掉
        if (info.root != null && info.modules.size() == 1) {
            String only = info.modules.iterator().next();
            if (only.equals(info.root)) info.modules.clear();
        }
        return info;
    }

    private static String readEntry(ZipInputStream zin, int limit) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = zin.read(buf)) > 0 && total < limit) {
                bo.write(buf, 0, n);
                total += n;
            }
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String attr(String xml, String key) {
        int i = xml.indexOf(key);
        if (i < 0) return "";
        int q1 = xml.indexOf('"', i);
        if (q1 < 0) return "";
        int q2 = xml.indexOf('"', q1 + 1);
        if (q2 < 0) return "";
        return xml.substring(q1 + 1, q2).trim();
    }

    private static String between(String txt, String key, String stop) {
        int i = txt.indexOf(key);
        if (i < 0) return null;
        int eq = txt.indexOf('=', i);
        if (eq < 0) return null;
        int q1 = txt.indexOf('"', eq);
        if (q1 < 0) return null;
        int q2 = txt.indexOf('"', q1 + 1);
        if (q2 < 0) return null;
        String v = txt.substring(q1 + 1, q2).trim();
        return v.isEmpty() ? null : v;
    }

    /** 读 res/raw/build_apk.yml：云端编译脚本（改脚本不用改 Java）。 */
    public static String workflow(android.content.Context c) {
        try {
            java.io.InputStream in = c.getResources().openRawResource(R.raw.build_apk);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "name: Build APK\non:\n  workflow_dispatch:\n";
        }
    }

    /** 把日志里的典型报错翻译成人话，软件里直接告诉用户哪里不对。 */
    public static String diagnose(String log) {
        if (log == null || log.isEmpty()) return "";
        String l = log.toLowerCase();
        if (l.contains("自检：")) {
            int i = l.lastIndexOf("自检：");
            String tail = log.substring(i, Math.min(log.length(), i + 120)).split("\n")[0];
            if (l.contains("仍没出 apk")) {
                return "脚本已自动补装 SDK/JDK/Gradle、挂了国内镜像重试两轮，仍然失败。看下面第一条 FAILURE 或 error: 就是真正原因。";
            }
            return "脚本已自动处理：" + tail;
        }
        if (l.contains("dependencyhandler.module")) {
            return "Gradle 版本比项目要求的新（AGP 太旧）。脚本已改成自动降级到 7.6.3 / 6.9.4 重试。";
        }
        if (l.contains("unsupported class file major version")) {
            return "JDK 版本和项目/插件不匹配。脚本会自动换 JDK 11 / 17 重试。";
        }
        if (l.contains("sdk location not found")) {
            return "缺 Android SDK 路径。脚本会自动写 local.properties，重跑一次即可。";
        }
        if (l.contains("could not resolve com.android.tools.build") || l.contains("could not find com.android.tools.build")) {
            return "找不到 AGP 版本（网络或版本号写错），检查 build.gradle 里的 classpath 版本号。";
        }
        if (l.contains("failed to find target with hash string") || l.contains("failed to find build tools revision")) {
            return "项目要的 compileSdk / build-tools 云端没装。新脚本会读报错里的版本号，自动下载对应平台再重试，一般不用再改代码。";
        }
        if (l.contains("could not resolve") || l.contains("could not download") || l.contains("connection timed out")) {
            return "依赖下载失败（多为国内访问 Google/Maven 不稳）。新脚本会自动挂阿里云镜像重试；若仍失败，检查是否引用了私有仓库需要凭据。";
        }
        if (l.contains("keystore") || l.contains("signingconfig") || l.contains("failed to read key")) {
            return "release 需要签名文件。脚本已改成先编 debug（免签名），确认 apk 出在 debug 目录。";
        }
        if (l.contains("could not find method implementation") || l.contains("could not find method compile")) {
            return "工程语法太老/太新，Gradle 与 AGP 不配套，看脚本降级重试的结果。";
        }
        if (l.contains("could not determine java version")) {
            return "Gradle 不认当前 JDK 版本，脚本已并行安装 11 和 17 自动切换。";
        }
        if (l.contains("no matching variant") || l.contains("incompatible because")) {
            return "依赖的 ABI/版本不匹配（常见于旧 support 库与新 androidx 混用）。";
        }
        if (l.contains("unresolved reference") || l.contains("error: cannot find symbol")) {
            return "源码本身缺文件或依赖没同步（编译期 Java/Kotlin 报错，看上面第一条 error 定位到行）。";
        }
        if (l.contains("settings.gradle") && l.contains("error")) {
            return "仓库里的 zip 解包后不是标准 Gradle 工程，检查压缩包是否套了多余目录。";
        }
        return "";
    }
}
