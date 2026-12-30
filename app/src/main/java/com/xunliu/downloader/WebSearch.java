package com.xunliu.downloader;

import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * 国内可直接访问的网页搜索。
 * 依次尝试：百度移动版 → 必应中国 → 搜狗 → 360，任一返回够 3 条就停。
 * 遇到「验证码 / 安全验证」页面直接判为失败换下一个引擎，不再把拦截页当结果。
 */
public final class WebSearch {

    public interface Cb {
        void onResult(List<Item> items, String source, String error);
    }

    public static class Item {
        public String title = "";
        public String url = "";
        public String snippet = "";
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; 22127RK46C) AppleWebKit/537.36"
            + " (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    private WebSearch() {
    }

    public static void search(final String kw, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<Item> best = new ArrayList<>();
                String bestFrom = "";
                String lastErr = null;

                // 1) 百度移动版：比 PC 版少弹验证码
                try {
                    List<Item> l = baidu(kw, true);
                    if (l.size() > best.size()) {
                        best = l;
                        bestFrom = "百度";
                    }
                } catch (Exception e) {
                    lastErr = msg(e);
                }
                // 2) 百度 PC 版（移动版被拦时再试一次）
                if (best.size() < 3) {
                    try {
                        List<Item> l = baidu(kw, false);
                        if (l.size() > best.size()) {
                            best = l;
                            bestFrom = "百度";
                        }
                    } catch (Exception e) {
                        lastErr = msg(e);
                    }
                }
                // 3) 必应中国
                if (best.size() < 3) {
                    try {
                        List<Item> l = bing(kw);
                        if (l.size() > best.size()) {
                            best = l;
                            bestFrom = "必应";
                        }
                    } catch (Exception e) {
                        lastErr = msg(e);
                    }
                }
                // 4) 搜狗
                if (best.size() < 3) {
                    try {
                        List<Item> l = generic("https://www.sogou.com/web?query="
                                + URLEncoder.encode(kw, "UTF-8"), new String[]{
                                "<h3[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>"});
                        if (l.size() > best.size()) {
                            best = l;
                            bestFrom = "搜狗";
                        }
                    } catch (Exception e) {
                        lastErr = msg(e);
                    }
                }
                // 5) 360
                if (best.size() < 3) {
                    try {
                        List<Item> l = generic("https://www.so.com/s?q="
                                + URLEncoder.encode(kw, "UTF-8"), new String[]{
                                "<h3[^>]*class=\"[^\"]*res-title[^\"]*\"[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                                "<h3[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>"});
                        if (l.size() > best.size()) {
                            best = l;
                            bestFrom = "360";
                        }
                    } catch (Exception e) {
                        lastErr = msg(e);
                    }
                }

                // 6) 必应 RSS：纯 XML，不会被验证码拦（2.30.43）
                if (best.size() < 3) {
                    try {
                        List<Item> l = bingRss(kw);
                        if (l.size() > best.size()) {
                            best = l;
                            bestFrom = "必应RSS";
                        }
                    } catch (Exception e) {
                        lastErr = msg(e);
                    }
                }
                // 7) 百科直搜：中文条目大多是百科，RSS 常只给词条页（2.30.43）
                if (best.size() < 3) {
                    try {
                        List<Item> l = bingRss(kw + " 维基百科 OR 百度百科");
                        if (l.size() > best.size()) {
                            best = l;
                            bestFrom = "必应RSS-百科";
                        }
                    } catch (Exception e) {
                        lastErr = msg(e);
                    }
                }

                final List<Item> fi = best;
                final String ff = bestFrom;
                final String fe = best.isEmpty()
                        ? (lastErr == null ? "所有引擎都没返回结果" : lastErr) : null;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(fi, ff, fe);
                    }
                });
            }
        });
    }

    private static String msg(Exception e) {
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    // ---------------------------------------------------------------- 百度

    private static List<Item> baidu(String kw, boolean mobile) throws Exception {
        String url = mobile
                ? "https://m.baidu.com/s?word=" + URLEncoder.encode(kw, "UTF-8")
                : "https://www.baidu.com/s?ie=utf-8&wd=" + URLEncoder.encode(kw, "UTF-8");
        String html = get(url, mobile ? "https://m.baidu.com/" : "https://www.baidu.com/");
        List<Item> out = genericHtml(html, new String[]{
                "<h3[^>]*class=\"[^\"]*t[^\"]*\"[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                "<h3[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                "<div[^>]*class=\"[^\"]*c-title[^\"]*\"[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>"});
        if (out.isEmpty() && isBlocked(html)) throw new Exception("百度要求验证码（已自动换引擎）");
        // 摘要
        Matcher s = Pattern.compile(
                "class=\"(?:content-right_[^\"]*|c-abstract|c-abstract-new|content)\"[^>]*>(.*?)</(?:span|div)>",
                Pattern.DOTALL).matcher(html);
        int i = 0;
        while (s.find() && i < out.size()) {
            String t = strip(s.group(1));
            if (!t.isEmpty()) {
                out.get(i).snippet = t;
                i++;
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 必应中国

    private static List<Item> bing(String kw) throws Exception {
        String html = get("https://cn.bing.com/search?q=" + URLEncoder.encode(kw, "UTF-8")
                + "&setlang=zh-CN", "https://cn.bing.com/");
        List<Item> out = genericHtml(html, new String[]{
                "<li class=\"b_algo\".*?<h2[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                "<h2[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>"});
        Matcher m = Pattern.compile("<li class=\"b_algo\".*?<p[^>]*>(.*?)</p>", Pattern.DOTALL).matcher(html);
        int i = 0;
        while (m.find() && i < out.size()) {
            String t = strip(m.group(1));
            if (!t.isEmpty()) {
                out.get(i).snippet = t;
                i++;
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 通用解析

    /**
     * 必应 RSS（2.30.43）：{@code cn.bing.com/search?format=rss} 返回标准 RSS 2.0，
     * 只有标题/链接/描述三类文本，没有验证码、没有前端脚本，是百度被拦时最稳的一条路。
     */
    private static List<Item> bingRss(String kw) throws Exception {
        String xml = get("https://cn.bing.com/search?format=rss&q="
                + URLEncoder.encode(kw, "UTF-8"), "https://cn.bing.com/");
        List<Item> out = new ArrayList<>();
        if (xml == null || xml.isEmpty()) return out;
        Matcher im = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL).matcher(xml);
        while (im.find() && out.size() < 8) {
            String blk = im.group(1);
            Item it = new Item();
            it.title = tag(blk, "title");
            it.url = tag(blk, "link");
            it.snippet = tag(blk, "description");
            if (it.title.isEmpty() && it.url.isEmpty()) continue;
            out.add(it);
        }
        return out;
    }

    /** 抠一个 RSS 标签里的文字，顺手去 CDATA 与常见实体。 */
    private static String tag(String block, String name) {
        Matcher m = Pattern.compile("<" + name + ">(.*?)</" + name + ">", Pattern.DOTALL).matcher(block);
        if (!m.find()) return "";
        String v = m.group(1).trim();
        v = v.replace("<![CDATA[", "").replace("]]>", "");
        v = v.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&");
        v = v.replaceAll("<[^>]+>", "").trim();
        return v;
    }

    private static List<Item> generic(String url, String[] patterns) throws Exception {
        return genericHtml(get(url, url), patterns);
    }

    private static List<Item> genericHtml(String html, String[] patterns) {
        List<Item> out = new ArrayList<>();
        if (html == null || html.isEmpty() || isBlocked(html)) return out;
        for (String p : patterns) {
            Matcher m = Pattern.compile(p, Pattern.DOTALL).matcher(html);
            while (m.find() && out.size() < 8) {
                Item it = new Item();
                it.url = m.group(1);
                it.title = strip(m.group(2));
                if (it.title.isEmpty() || it.url.startsWith("javascript")) continue;
                boolean dup = false;
                for (Item x : out) {
                    if (x.title.equals(it.title)) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) out.add(it);
            }
            if (out.size() >= 3) break;
        }
        return out;
    }

    /** 验证码 / 安全校验 / 环境异常页。 */
    private static boolean isBlocked(String html) {
        if (html == null) return true;
        String h = html.length() > 20000 ? html.substring(0, 20000) : html;
        return h.contains("请输入验证码") || h.contains("安全验证") || h.contains("wappass.baidu.com")
                || h.contains("网络不给力") || h.contains("访问异常") || h.contains("captcha")
                || h.contains("人机验证") || h.contains("verify you are human");
    }

    // ---------------------------------------------------------------- 工具

    private static String get(String url, String referer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6");
        c.setRequestProperty("Referer", referer);
        c.setRequestProperty("Cookie", "BAIDUID=" + hex(16) + ":FG=1; BIDUPSID=" + hex(16));
        if (c.getResponseCode() >= 400) throw new Exception("HTTP " + c.getResponseCode());
        InputStream in = c.getInputStream();
        if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        in.close();
        c.disconnect();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private static final Random RND = new Random();

    private static String hex(int bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes * 2; i++) sb.append("0123456789ABCDEF".charAt(RND.nextInt(16)));
        return sb.toString();
    }

    private static String strip(String html) {
        if (html == null) return "";
        String t = html.replaceAll("<[^>]+>", "");
        t = t.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
        return t.replaceAll("\\s+", " ").trim();
    }
}
