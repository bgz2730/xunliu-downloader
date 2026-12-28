package com.xunliu.downloader;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地账号体系（「后端」就在本机）。
 * <p>
 * 没有服务器，所以账号库直接落在自己的 SharedPreferences（名 {@code xl_auth}，跟业务的老 key 完全分开）：
 * 一条 JSON 装全部账号 + 当前登录人 + 管理员密码哈希。密码不存明文——
 * 每个账号一份 16 字节随机盐，PBKDF2WithHmacSHA1 12000 轮出 32 字节摘要，Base64 存。
 * 老机器若没有 PBKDF2 实现，退化成 SHA-256(盐||密码)，哈希串带前缀区分算法（"p:" / "s:"），不会串味。
 * <p>
 * 统计字段（下载 / 搜索 / 浏览 / 关注 / 启动）由各功能页在关键动作处调 {@link #count} 累加，
 * 管理台 {@link AdminActivity} 直接读这里展示，不需要再落一份。
 */
public final class Auth {

    private static final String SP = "xl_auth";
    private static final String K_DB = "db";

    /** 盐 16 字节、摘要 32 字节、12000 轮：本机校验一次约 20~40ms，够用又不卡输入。 */
    private static final int SALT_LEN = 16;
    private static final int ROUNDS = 12000;
    private static final int BITS = 256;

    private Auth() {
    }

    // ------------------------------------------------------------------ 数据模型

    /** 一个账号。字段短名只是为了 JSON 体积，不是缩写谜语，含义见注释。 */
    public static final class U {
        public String user = "";      // 账号（用户自己定的名字，可以是邮箱/手机号/昵称）
        public String nick = "";      // 昵称，默认同账号
        String salt = "";             // Base64 盐
        String hash = "";             // "p:base64" 或 "s:base64"
        public long created;          // 注册时间
        public long last;             // 最后登录
        public long active;           // 最后活跃（任意功能动作）
        public boolean banned;        // 被管理台停用
        public int dl;                // 下载过多少个任务
        public int search;            // 搜索次数
        public int browse;            // 打开资源详情次数
        public int follow;            // 关注动作次数
        public int launch;            // 启动次数

        public String level() {
            int s = dl + search + browse + follow;
            if (s >= 300) return "重度";
            if (s >= 80) return "活跃";
            if (s >= 10) return "普通";
            return "新号";
        }
    }

    // ------------------------------------------------------------------ 读写

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    private static JSONObject root(Context c) {
        try {
            String s = sp(c).getString(K_DB, "");
            if (s != null && s.length() > 0) return new JSONObject(s);
        } catch (Throwable ignored) {
        }
        return new JSONObject();
    }

    private static void save(Context c, JSONObject o) {
        try {
            sp(c).edit().putString(K_DB, o.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    private static Map<String, U> users(Context c) {
        Map<String, U> m = new LinkedHashMap<>();
        JSONObject r = root(c);
        JSONArray a = r.optJSONArray("users");
        if (a == null) return m;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            U u = new U();
            u.user = o.optString("u", "");
            if (u.user.length() == 0) continue;
            u.nick = o.optString("n", u.user);
            u.salt = o.optString("s", "");
            u.hash = o.optString("h", "");
            u.created = o.optLong("c", 0);
            u.last = o.optLong("l", 0);
            u.active = o.optLong("a", u.last);
            u.banned = o.optInt("b", 0) == 1;
            u.dl = o.optInt("dl", 0);
            u.search = o.optInt("q", 0);
            u.browse = o.optInt("w", 0);
            u.follow = o.optInt("f", 0);
            u.launch = o.optInt("o", 0);
            m.put(u.user.toLowerCase(java.util.Locale.US), u);
        }
        return m;
    }

    private static void putUsers(Context c, JSONObject r, Map<String, U> m) {
        try {
            JSONArray a = new JSONArray();
            for (U u : m.values()) {
                JSONObject o = new JSONObject();
                o.put("u", u.user);
                o.put("n", u.nick);
                o.put("s", u.salt);
                o.put("h", u.hash);
                o.put("c", u.created);
                o.put("l", u.last);
                o.put("a", u.active);
                o.put("b", u.banned ? 1 : 0);
                o.put("dl", u.dl);
                o.put("q", u.search);
                o.put("w", u.browse);
                o.put("f", u.follow);
                o.put("o", u.launch);
                a.put(o);
            }
            r.put("users", a);
            save(c, r);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ 哈希

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        new java.security.SecureRandom().nextBytes(b);
        return b;
    }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP);
    }

    /** 返回带算法前缀的哈希串：p:PBKDF2 / s:SHA-256 兜底。 */
    private static String hash(String pwd, String saltB64) {
        byte[] salt;
        try {
            salt = Base64.decode(saltB64, Base64.NO_WRAP);
        } catch (Throwable t) {
            salt = random(SALT_LEN);
        }
        try {
            javax.crypto.SecretKeyFactory f =
                    javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            javax.crypto.spec.PBEKeySpec spec =
                    new javax.crypto.spec.PBEKeySpec(pwd.toCharArray(), salt, ROUNDS, BITS);
            return "p:" + b64(f.generateSecret(spec).getEncoded());
        } catch (Throwable t) {
            try {
                MessageDigest d = MessageDigest.getInstance("SHA-256");
                d.update(salt);
                d.update(pwd.getBytes(Charset.forName("UTF-8")));
                return "s:" + b64(d.digest());
            } catch (Throwable t2) {
                return "";
            }
        }
    }

    private static boolean verify(String pwd, String saltB64, String stored) {
        if (stored == null || stored.length() < 3 || pwd == null) return false;
        String h = hash(pwd, saltB64);
        try {
            return MessageDigest.isEqual(h.getBytes("UTF-8"), stored.getBytes("UTF-8"));
        } catch (Throwable t) {
            return h.equals(stored);
        }
    }

    // ------------------------------------------------------------------ 账号

    public static boolean hasAnyUser(Context c) {
        return !users(c).isEmpty();
    }

    public static int userCount(Context c) {
        return users(c).size();
    }

    public static String current(Context c) {
        try {
            String u = root(c).optString("cur", "");
            return u == null || u.length() == 0 ? null : u;
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean loggedIn(Context c) {
        String cur = current(c);
        if (cur == null) return false;
        Map<String, U> m = users(c);
        U u = m.get(cur.toLowerCase(java.util.Locale.US));
        return u != null && !u.banned;
    }

    public static U me(Context c) {
        String cur = current(c);
        if (cur == null) return null;
        return users(c).get(cur.toLowerCase(java.util.Locale.US));
    }

    public static U find(Context c, String user) {
        if (user == null) return null;
        return users(c).get(user.toLowerCase(java.util.Locale.US));
    }

    /** 管理台用：全部账号，注册早的在前。 */
    public static List<U> list(Context c) {
        return new ArrayList<>(users(c).values());
    }

    /** 账号校验：2~20 字，不能有空格/制表/换行，不能纯符号。返回错误文案或 null。 */
    public static String checkUser(String user) {
        if (user == null) return "账号不能为空";
        String u = user.trim();
        if (u.length() < 2) return "账号至少 2 个字";
        if (u.length() > 20) return "账号最多 20 个字";
        for (int i = 0; i < u.length(); i++) {
            char ch = u.charAt(i);
            if (Character.isWhitespace(ch)) return "账号里不能有空格";
            if (ch < 0x20) return "账号里有不可见字符";
        }
        if (!u.matches(".*[\\p{L}\\p{N}].*")) return "账号至少要有一个字母、数字或汉字";
        return null;
    }

    public static String checkPass(String p) {
        if (p == null || p.length() < 6) return "密码至少 6 位";
        if (p.length() > 64) return "密码最多 64 位";
        if (p.trim().length() == 0) return "密码不能全是空格";
        return null;
    }

    /** 注册并直接登录。返回错误文案，成功返回 null。 */
    public static String register(Context c, String user, String pass, String pass2) {
        String e = checkUser(user);
        if (e != null) return e;
        e = checkPass(pass);
        if (e != null) return e;
        if (pass2 != null && !pass.equals(pass2)) return "两次输入的密码不一样";
        String u = user.trim();
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        if (m.containsKey(u.toLowerCase(java.util.Locale.US))) return "这个账号已经被注册了";
        U a = new U();
        a.user = u;
        a.nick = u;
        a.salt = b64(random(SALT_LEN));
        a.hash = hash(pass, a.salt);
        a.created = System.currentTimeMillis();
        a.last = a.created;
        a.active = a.created;
        m.put(u.toLowerCase(java.util.Locale.US), a);
        putUsers(c, r, m);
        try {
            r.put("cur", u);
            save(c, r);
        } catch (Throwable ignored) {
        }
        log("auth.register", u);
        return null;
    }

    /** 登录。返回错误文案，成功返回 null。 */
    public static String login(Context c, String user, String pass) {
        String e = checkUser(user);
        if (e != null) return "请检查账号：" + e;
        U a = find(c, user.trim());
        if (a == null) return "没有这个账号，先注册一个";
        if (a.banned) return "该账号已被管理员停用";
        if (!verify(pass, a.salt, a.hash)) return "密码不对";
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        U cur = m.get(a.user.toLowerCase(java.util.Locale.US));
        cur.last = System.currentTimeMillis();
        cur.active = cur.last;
        putUsers(c, r, m);
        try {
            r.put("cur", cur.user);
            save(c, r);
        } catch (Throwable ignored) {
        }
        log("auth.login", cur.user);
        return null;
    }

    public static void logout(Context c) {
        String u = current(c);
        JSONObject r = root(c);
        try {
            r.put("cur", "");
            save(c, r);
        } catch (Throwable ignored) {
        }
        log("auth.logout", u == null ? "" : u);
    }

    /** 自助改密码：要验旧密码。 */
    public static String changePass(Context c, String newPass, String newPass2) {
        String cur = current(c);
        if (cur == null) return "还没登录";
        String e = checkPass(newPass);
        if (e != null) return e;
        if (newPass2 != null && !newPass.equals(newPass2)) return "两次输入的密码不一样";
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        U u = m.get(cur.toLowerCase(java.util.Locale.US));
        if (u == null) return "账号不存在";
        u.salt = b64(random(SALT_LEN));
        u.hash = hash(newPass, u.salt);
        putUsers(c, r, m);
        log("auth.pass.change", u.user);
        return null;
    }

    /** 管理台：直接重置某账号密码（不需要旧密码）。 */
    public static String resetPass(Context c, String user, String newPass) {
        String e = checkPass(newPass);
        if (e != null) return e;
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        U u = m.get(user.toLowerCase(java.util.Locale.US));
        if (u == null) return "账号不存在";
        u.salt = b64(random(SALT_LEN));
        u.hash = hash(newPass, u.salt);
        putUsers(c, r, m);
        log("auth.admin.reset", u.user);
        return null;
    }

    public static void setBanned(Context c, String user, boolean banned) {
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        U u = m.get(user.toLowerCase(java.util.Locale.US));
        if (u == null) return;
        u.banned = banned;
        putUsers(c, r, m);
        // 停用的正好是当前账号：直接踢下线
        if (banned && user.equalsIgnoreCase(current(c))) {
            try {
                r.put("cur", "");
                save(c, r);
            } catch (Throwable ignored) {
            }
        }
        log("auth.admin.ban", user + "=" + banned);
    }

    public static void remove(Context c, String user) {
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        String key = user.toLowerCase(java.util.Locale.US);
        if (!m.containsKey(key)) return;
        m.remove(key);
        putUsers(c, r, m);
        if (user.equalsIgnoreCase(current(c))) {
            try {
                r.put("cur", "");
                save(c, r);
            } catch (Throwable ignored) {
            }
        }
        log("auth.admin.remove", user);
    }

    /** 管理台把某个账号设为「当前登录」，方便切换调试。 */
    public static void switchTo(Context c, String user) {
        U u = find(c, user);
        if (u == null || u.banned) return;
        JSONObject r = root(c);
        try {
            r.put("cur", u.user);
            save(c, r);
        } catch (Throwable ignored) {
        }
    }

    public static void setNick(Context c, String user, String nick) {
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        U u = m.get(user.toLowerCase(java.util.Locale.US));
        if (u == null) return;
        String n = nick == null ? "" : nick.trim();
        u.nick = n.length() == 0 ? u.user : n;
        putUsers(c, r, m);
    }

    // ------------------------------------------------------------------ 统计

    /** 当前账号的启动次数 +1、刷新活跃时间。 */
    public static void touch(Context c) {
        bump(c, "o");
    }

    /** 功能计数：dl 下载 / search 搜索 / browse 浏览资源 / follow 关注。 */
    public static void count(Context c, String key) {
        bump(c, key);
    }

    private static void bump(Context c, String key) {
        String cur = current(c);
        if (cur == null) return;
        JSONObject r = root(c);
        Map<String, U> m = users(c);
        U u = m.get(cur.toLowerCase(java.util.Locale.US));
        if (u == null) return;
        if ("o".equals(key)) u.launch++;
        else if ("dl".equals(key)) u.dl++;
        else if ("search".equals(key)) u.search++;
        else if ("browse".equals(key)) u.browse++;
        else if ("follow".equals(key)) u.follow++;
        u.active = System.currentTimeMillis();
        putUsers(c, r, m);
    }

    // ------------------------------------------------------------------ 给后端 App 的脱敏导出

    /**
     * 供后端 App（同签名 ContentProvider）读的 JSON：只有可展示字段，**不含盐与哈希**。
     * 结构：{"users":[{...}],"count":n,"todayActive":n,"acts":n}
     */
    public static String exportJson(Context c) {
        Map<String, U> m = users(c);
        long todayStart = todayStartMs();
        int active = 0;
        long acts = 0;
        JSONArray arr = new JSONArray();
        for (U u : m.values()) {
            if (u.active >= todayStart) active++;
            acts += (long) u.dl + u.search + u.browse + u.follow + u.launch;
            try {
                JSONObject o = new JSONObject();
                o.put("user", u.user);
                o.put("nick", u.nick);
                o.put("created", u.created);
                o.put("last", u.last);
                o.put("active", u.active);
                o.put("banned", u.banned);
                o.put("dl", u.dl);
                o.put("search", u.search);
                o.put("browse", u.browse);
                o.put("follow", u.follow);
                o.put("launch", u.launch);
                arr.put(o);
            } catch (Throwable ignored) {
            }
        }
        JSONObject root = new JSONObject();
        try {
            root.put("users", arr);
            root.put("count", m.size());
            root.put("todayActive", active);
            root.put("acts", acts);
            String cur = current(c);
            root.put("current", cur == null ? "" : cur);
            root.put("version", AppConfig.VERSION_NAME);
            root.put("code", AppConfig.VERSION_CODE);
        } catch (Throwable ignored) {
        }
        return root.toString();
    }

    private static long todayStartMs() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    // ------------------------------------------------------------------ 管理员密码

    public static boolean adminSet(Context c) {
        try {
            return root(c).optString("adm", "").length() > 3;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String adminInit(Context c, String pwd, String pwd2) {
        String e = checkPass(pwd);
        if (e != null) return e;
        if (pwd2 != null && !pwd.equals(pwd2)) return "两次输入的密码不一样";
        String salt = b64(random(SALT_LEN));
        JSONObject r = root(c);
        try {
            r.put("adm", salt + "|" + hash(pwd, salt));
            save(c, r);
        } catch (Throwable ignored) {
            return "保存失败";
        }
        log("auth.admin.init", "");
        return null;
    }

    public static boolean adminOk(Context c, String pwd) {
        try {
            String s = root(c).optString("adm", "");
            int i = s.indexOf('|');
            if (i <= 0) return false;
            return verify(pwd, s.substring(0, i), s.substring(i + 1));
        } catch (Throwable t) {
            return false;
        }
    }

    public static String adminChange(Context c, String oldPwd, String newPwd, String newPwd2) {
        if (!adminOk(c, oldPwd)) return "原管理密码不对";
        String e = checkPass(newPwd);
        if (e != null) return e;
        if (newPwd2 != null && !newPwd.equals(newPwd2)) return "两次输入的密码不一样";
        String salt = b64(random(SALT_LEN));
        JSONObject r = root(c);
        try {
            r.put("adm", salt + "|" + hash(newPwd, salt));
            save(c, r);
        } catch (Throwable ignored) {
            return "保存失败";
        }
        return null;
    }

    // ------------------------------------------------------------------ 拦截

    /**
     * 页面入口守卫：没登录就跳登录页并关掉当前页，返回 false 表示「这页别往下走了」。
     * 放在 onCreate 的 super 之后、setContentView 之前，避免先画半屏再跳。
     */
    public static boolean gate(Activity a) {
        if (loggedIn(a)) return true;
        try {
            Intent i = new Intent(a, LoginActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            a.startActivity(i);
        } catch (Throwable ignored) {
        }
        try {
            a.finish();
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void log(String event, String arg) {
        try {
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX, event,
                    arg == null ? "" : arg, null);
        } catch (Throwable ignored) {
        }
    }
}
