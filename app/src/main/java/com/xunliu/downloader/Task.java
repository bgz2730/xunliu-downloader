package com.xunliu.downloader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** 一条下载任务。 */
public class Task {

    public static final int QUEUED = 0;
    public static final int RUNNING = 1;
    public static final int PAUSED = 2;
    public static final int DONE = 3;
    public static final int ERROR = 4;

    public String id = "";
    public String name = "";
    public String url = "";
    public String sourceUrl = "";
    /** 这条任务属于哪个仓库（owner/repo）。直接记下来，不再靠 URL 反推——
     *  走镜像/加速之后 URL 里经常已经没有 github.com/owner/repo 了，反推会失败，
     *  结果就是「明明下载安装了，关注里还显示可下载」。 */
    public String repo = "";
    public String path = "";
    /** 公开目录里的副本路径（MediaStore 的 Download/迅流下载/…），方便文件管理里找到。 */
    public String publicPath = "";
    public String dir = "";
    public String error = "";
    /** 2.30.163：期望的 SHA-256（小写 hex，来自 Release 的 digest）。空 = 不校验。 */
    public String sha256 = "";
    public long size = 0;
    public long done = 0;
    public long speed = 0;
    public long createdAt = 0;
    public int status = QUEUED;
    public boolean ranged = false;
    /**
     * 服务器没给 content-length（用 chunked 流式返回，Gitee 的源码 zip 就是这样）：
     * 大小未知、不能分段、也不能续传，只能一条连接读到 EOF，读完再按实际字节补 size。
     */
    public boolean unknownSize = false;

    /** 最近一次响应里的 Content-Type（小写）。用来识别「下回来的是网页而不是文件」。 */
    public String ctype = "";

    /**
     * 总大小未知（Gitee 的 chunked 归档）：算不出百分比。
     * UI 看到 true 就别显示 0%/100%，改显示「已下多少」。
     */
    public boolean sizeUnknown() {
        return unknownSize || size <= 0;
    }
    /**
     * 这个任务是否需要认证（私有仓库）。为 true 时：一律不走第三方中转，
     * 也不允许任何代理地址收到认证头 —— 见 DownloadEngine.open()。
     */
    public boolean needAuth = false;
    /**
     * 这条任务下完不要自动弹安装（2.16.9：自更新用）。
     * 自更新的包要先校验大小/sha256/包名/versionCode/签名，再自己拉安装；
     * 让引擎抢先 autoInstall，等于跳过校验直接装。只存内存，不进 json（重启后无意义）。
     */
    public boolean skipAutoInstall = false;
    public long chunkSize = 0;
    public long[] chunkDone;
    /**
     * 2.30.18：分片线程的实时快照（引擎在跑分片时挂上来，UI 只读）。
     * transient 语义：**不进 tasks.json**，重启后没有意义；引擎跑完会置 null。
     */
    public transient java.util.List<DownloadEngine.ThreadView> views;

    /** 为什么走单连接（"HTTP 200" / "timeout" / 异常摘要）。直接显示在任务行上，
     *  免得每次都要翻日志才知道是「服务器忽略 Range」还是「探测超时」。transient：不落盘。 */
    public transient String rangeWhy;

    public int progress() {
        if (size <= 0) return 0;
        return (int) Math.min(100, done * 100 / size);
    }

    public String ext() {
        int i = name.lastIndexOf('.');
        if (i <= 0 || i == name.length() - 1) return "FILE";
        String e = name.substring(i + 1).toUpperCase(Locale.US);
        return e.length() > 5 ? e.substring(0, 5) : e;
    }

    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("url", url);
        o.put("sourceUrl", sourceUrl);
        o.put("repo", repo == null ? "" : repo);
        o.put("path", path);
        o.put("publicPath", publicPath == null ? "" : publicPath);
        o.put("dir", dir);
        o.put("error", error == null ? "" : error);
        o.put("sha256", sha256 == null ? "" : sha256);
        o.put("size", size);
        o.put("done", done);
        o.put("createdAt", createdAt);
        o.put("status", status);
        o.put("ranged", ranged);
        o.put("needAuth", needAuth);
        o.put("unknownSize", unknownSize);
        o.put("ctype", ctype == null ? "" : ctype);
        o.put("chunkSize", chunkSize);
        if (chunkDone != null) {
            JSONArray a = new JSONArray();
            for (long v : chunkDone) a.put(v);
            o.put("chunkDone", a);
        }
        return o;
    }

    public static Task fromJson(JSONObject o) {
        try {
            Task t = new Task();
            t.id = o.optString("id");
            t.name = o.optString("name");
            t.url = o.optString("url");
            t.sourceUrl = o.optString("sourceUrl");
            t.repo = o.optString("repo");
            t.path = o.optString("path");
            t.publicPath = o.optString("publicPath");
            t.dir = o.optString("dir");
            t.error = o.optString("error");
            t.sha256 = o.optString("sha256");
            t.size = o.optLong("size");
            t.done = o.optLong("done");
            t.createdAt = o.optLong("createdAt");
            t.status = o.optInt("status", PAUSED);
            t.ranged = o.optBoolean("ranged");
            t.needAuth = o.optBoolean("needAuth", false);
            t.unknownSize = o.optBoolean("unknownSize", false);
            t.ctype = o.optString("ctype");
            t.chunkSize = o.optLong("chunkSize");
            JSONArray a = o.optJSONArray("chunkDone");
            if (a != null) {
                t.chunkDone = new long[a.length()];
                for (int i = 0; i < a.length(); i++) t.chunkDone[i] = a.optLong(i);
            }
            return t;
        } catch (Exception e) {
            return null;
        }
    }
}
