package com.xunliu.downloader;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 站内消息：三类
 *  · NEW  关注的作者发了比「你关注的那一版」更新的版本
 *  · OLD  你本机装的是旧版，作者那边已经有新版可以更新（自动检测出来的）
 *  · SYS  系统消息（留位置：权限、检查失败这类）
 * 每条都带「更新内容介绍」的摘要，点开回到该资源的版本弹窗。
 */
public final class Msgs {

    public static final String NEW = "new";
    public static final String OLD = "old";
    public static final String SYS = "sys";
    /** 作者动态：关注的资源作者在 GitHub 上发版 / 提交 / 开讨论 / 主页有变化。 */
    public static final String AUTHOR = "author";
    /** 机器人：把关注作者的全部动态和发布资源汇总成一条 AI 播报。 */
    public static final String BOT = "bot";
    /** 交流：关注仓库里别人/作者在 issue、讨论区说的话（带头像、昵称、正文，聊天式展示）。 */
    public static final String CHAT = "chat";

    private static final String KEY = "msgs";
    private static final int MAX = 200;

    private Msgs() {
    }

    public static class M {
        public String id = "";
        public String full = "";
        public String title = "";
        public String text = "";
        public String ver = "";
        public String installed = "";
        public String note = "";
        public String kind = NEW;
        public long time = 0;
        public boolean read = false;
        /** 交流类专用：说话的人、头像地址、原帖地址。 */
        public String speaker = "";
        public String avatar = "";
        public String link = "";

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("id", id);
                o.put("full", full);
                o.put("title", title);
                o.put("text", text);
                o.put("ver", ver);
                o.put("installed", installed);
                o.put("note", note);
                o.put("kind", kind);
                o.put("time", time);
                o.put("read", read);
                o.put("speaker", speaker);
                o.put("avatar", avatar);
                o.put("link", link);
                return o;
            } catch (Exception e) {
                return new JSONObject();
            }
        }

        static M from(JSONObject o) {
            M m = new M();
            // 统一走 Js.clean：存进去的是 "null" 字面量也能洗掉（老数据照样显示正常）
            m.id = Js.str(o, "id");
            m.full = Js.str(o, "full");
            m.title = Js.str(o, "title");
            m.text = Html.plain(Js.str(o, "text"));      // 旧数据里可能还留着 <img>/<a>，读的时候再洗一遍
            m.ver = Js.str(o, "ver");
            m.installed = Js.str(o, "installed");
            m.note = Html.plain(Js.str(o, "note"));
            m.kind = Js.str(o, "kind", NEW);
            m.time = o.optLong("time");
            m.read = o.optBoolean("read");
            m.speaker = Js.str(o, "speaker");
            m.avatar = Js.str(o, "avatar");
            m.link = Js.str(o, "link");
            return m;
        }

        public boolean isOld() {
            return OLD.equals(kind);
        }

        public boolean isSystem() {
            return SYS.equals(kind);
        }

        /** 分类名。 */
        public String kindName() {
            if (OLD.equals(kind)) return "可更新";
            if (SYS.equals(kind)) return "系统";
            if (AUTHOR.equals(kind)) return "作者动态";
            if (CHAT.equals(kind)) return "交流";
            if (BOT.equals(kind)) return "机器人";
            return "新版本";
        }
    }

    private static android.content.SharedPreferences sp(Context c) {
        return c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE);
    }

    /**
     * 解析结果缓存。
     *
     * 为什么必须有：all() 每次都要把整串 JSON 重新解析一遍，还要对每条正文跑 Html.plain 的正则
     * （findNextImpl 是 native 正则）。而它被调用得非常频繁——onResume 画角标要两次
     * （unreadFollow + unread）、列表、计数、轮询各一次。2.20.4 日志里
     * 「主线程单条消息 330ms」的栈就是 onResume → paintMsgDot → unreadFollow → all → M.from → Html.plain。
     * 现在按「原始字符串的长度 + hashCode」做键缓存解析结果，写操作（save/clear/markRead）主动失效。
     */
    private static List<M> MEMO;
    private static int MEMO_LEN = -1;
    private static int MEMO_HASH;

    private static void invalidateMemo() {
        MEMO = null;
        MEMO_LEN = -1;
    }

    public static List<M> all(Context c) {
        String raw = sp(c).getString(KEY, "");
        if (raw == null || raw.isEmpty()) {
            invalidateMemo();
            return new ArrayList<>();
        }
        int h = raw.hashCode();
        if (MEMO != null && MEMO_LEN == raw.length() && MEMO_HASH == h) {
            return new ArrayList<>(MEMO);   // 外面会改列表/字段，返回副本，缓存本体不动
        }
        List<M> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(M.from(o));
            }
        } catch (Exception ignored) {
        }
        MEMO = new ArrayList<>(out);
        MEMO_LEN = raw.length();
        MEMO_HASH = h;
        return out;
    }

    private static void save(Context c, List<M> list) {
        invalidateMemo();
        JSONArray arr = new JSONArray();
        for (M m : list) arr.put(m.toJson());
        sp(c).edit().putString(KEY, arr.toString()).apply();
    }

    /** 同一条资源 + 同一个版本 + 同一个类型只记一次，否则每次自动检查都会刷重复消息。 */
    private static boolean exists(List<M> list, String full, String ver, String kind) {
        if (full == null || ver == null || kind == null) return false;
        for (M m : list) {
            String f = m.full == null ? "" : m.full;
            if (f.equalsIgnoreCase(full) && ver.equals(m.ver) && kind.equals(m.kind)) return true;
        }
        return false;
    }

    /** 记一条「作者发了新版本」，note = 该版本的更新内容摘要。 */
    /**
     * 记一条「交流」：关注仓库里 issue / 讨论区的新发言，聊天式展示。
     * 同一个人 + 同一句话只说一次。
     */
    public static boolean addChat(Context c, String repoFull, String speaker, String avatar,
                                  String topic, String body, String link, long when) {
        if (body == null) body = "";
        body = Html.plain(body);          // 2.16.11：<img>/<a> 等标签不再裸露，图片写成「[图片]」
        body = body.replace("\r", "").trim();
        if (body.length() > 320) body = body.substring(0, 320) + "…";
        if (body.isEmpty()) body = "（只有图片/附件）";
        List<M> list = all(c);
        String key = body.length() > 40 ? body.substring(0, 40) : body;
        for (M m : list) {
            if (CHAT.equals(m.kind) && repoFull.equalsIgnoreCase(m.full)
                    && speaker.equalsIgnoreCase(m.speaker)
                    && m.text != null && m.text.startsWith(key)) {
                return false;
            }
        }
        M m = new M();
        m.id = "c" + when + ((key.hashCode() & 0x7fffffff) % 1000);
        m.kind = CHAT;
        m.full = repoFull;
        m.speaker = Js.clean(speaker);
        m.avatar = avatar == null ? "" : avatar;
        m.title = Html.plain(Js.clean(topic));
        m.text = body;
        m.link = link == null ? "" : link;
        m.time = when > 0 ? when : System.currentTimeMillis();
        list.add(0, m);
        trim(list);
        save(c, list);
        return true;
    }

    public static boolean addUpdate(Context c, Follows.Item it, String ver, String tag,
                                    String installedVer, String note) {
        return addUpdate(c, it, ver, tag, installedVer, note, null);
    }

    /** pub：作者实际发布的时间（MM-dd HH:mm），空就用当前时间。 */
    public static boolean addUpdate(Context c, Follows.Item it, String ver, String tag,
                                    String installedVer, String note, String pub) {
        final String when = (pub == null || pub.trim().isEmpty()) ? Pub.now() : pub;
        List<M> list = all(c);
        if (exists(list, it.full, ver, NEW)) return false;
        M m = new M();
        m.id = "n" + System.currentTimeMillis() + (int) (Math.random() * 999);
        m.kind = NEW;
        m.full = it.full;
        m.title = "作者 " + ownerOf(it) + " 在 " + when + " 发布了 " + it.name;
        m.ver = ver;
        m.installed = installedVer == null ? "" : installedVer;
        m.note = note == null ? "" : note;
        m.time = System.currentTimeMillis();
        if (m.installed.isEmpty()) {
            m.text = "最新版本 " + Ver.show(tag, "?") + " · 本机还没装，点开就能下载";
        } else {
            m.text = "最新版本 " + Ver.show(tag, "?") + " · 本机已装 " + Ver.show(m.installed, "?");
        }
        list.add(0, m);
        trim(list);
        save(c, list);
        return true;
    }

    /**
     * 记一条「你装的是旧版，可以更新」——自动检测本机已装版本低于作者最新版时触发。
     * 同一版本已经有「新版本」消息时直接升级成「可更新」，不重复占两条。
     */
    public static boolean addInstalledOutdated(Context c, Follows.Item it, String ver, String tag,
                                               String installedVer, String note) {
        return addInstalledOutdated(c, it, ver, tag, installedVer, note, null);
    }

    /** pub：作者实际发布的时间（MM-dd HH:mm），空就用当前时间。 */
    public static boolean addInstalledOutdated(Context c, Follows.Item it, String ver, String tag,
                                               String installedVer, String note, String pub) {
        final String when = (pub == null || pub.trim().isEmpty()) ? Pub.now() : pub;
        List<M> list = all(c);
        if (exists(list, it.full, ver, OLD)) return false;
        for (M m : list) {
            if (m.full.equalsIgnoreCase(it.full) && ver.equals(m.ver) && NEW.equals(m.kind)) {
                m.kind = OLD;
                m.installed = installedVer == null ? "" : installedVer;
                if (note != null && !note.isEmpty()) m.note = note;
                m.title = "作者 " + ownerOf(it) + " 在 " + when + " 发布的 "
                        + it.name + " 可以更新了";
                m.text = "本机 " + Ver.show(m.installed, "?") + " → 最新 " + Ver.show(tag, "?");
                save(c, list);
                return false;
            }
        }
        M m = new M();
        m.id = "o" + System.currentTimeMillis() + (int) (Math.random() * 999);
        m.kind = OLD;
        m.full = it.full;
        m.title = "作者 " + ownerOf(it) + " 在 " + when + " 发布的 "
                + it.name + " 可以更新了";
        m.ver = ver;
        m.installed = installedVer == null ? "" : installedVer;
        m.note = note == null ? "" : note;
        m.time = System.currentTimeMillis();
        m.text = "本机装的是 " + Ver.show(m.installed, "?") + "，作者最新 " + Ver.show(tag, "?");
        list.add(0, m);
        trim(list);
        save(c, list);
        return true;
    }

    /** 系统消息（检查失败、权限状态这类）。 */
    public static void addSystem(Context c, String title, String text) {
        List<M> list = all(c);
        for (M m : list) {
            if (SYS.equals(m.kind) && title.equals(m.title) && text.equals(m.text)
                    && System.currentTimeMillis() - m.time < 6 * 3600 * 1000L) {
                return;   // 同一条系统提示 6 小时内不重复
            }
        }
        M m = new M();
        m.id = "s" + System.currentTimeMillis() + (int) (Math.random() * 999);
        m.kind = SYS;
        m.title = title;
        m.text = text;
        m.time = System.currentTimeMillis();
        list.add(0, m);
        trim(list);
        save(c, list);
    }

    /**
     * 记一条作者动态 —— 同一个作者 24 小时内的动态都并进同一条消息里，
     * 这样「消息」里一个作者只占一个位置，点开能展开看他这几天的所有动静。
     */
    public static void addAuthor(Context c, String owner, String type, String text, String full) {
        List<M> list = all(c);
        long now = System.currentTimeMillis();
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US);
        String line = "· " + fmt.format(new java.util.Date(now)) + "  " + text;
        for (M m : list) {
            if (AUTHOR.equals(m.kind) && owner.equalsIgnoreCase(m.installed)) {
                if (m.note != null && m.note.contains(text)) return;   // 同内容不重复
                if (now - m.time > 24 * 3600 * 1000L) break;           // 隔天了，另起一条
                java.util.List<String> lines = new java.util.ArrayList<>();
                if (m.note != null && !m.note.isEmpty()) {
                    for (String l : m.note.split("\n")) if (!l.trim().isEmpty()) lines.add(l);
                }
                lines.add(0, line);
                while (lines.size() > 8) lines.remove(lines.size() - 1);
                StringBuilder sb = new StringBuilder();
                for (String l : lines) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(l);
                }
                m.note = sb.toString();
                m.text = "共 " + lines.size() + " 条动态 · 最新：" + text;
                m.title = "@" + owner + " · 作者动态";
                m.time = now;
                m.read = false;
                m.installed = owner;
                if (full != null && !full.isEmpty()) m.full = full;
                list.remove(m);
                list.add(0, m);
                trim(list);
                save(c, list);
                return;
            }
        }
        M m = new M();
        m.id = "a" + System.currentTimeMillis() + (int) (Math.random() * 999);
        m.kind = AUTHOR;
        m.full = full == null ? "" : full;
        m.installed = owner;
        m.title = "@" + owner + " · 作者动态";
        m.text = "最新：" + text;
        m.note = line;
        m.time = now;
        list.add(0, m);
        trim(list);
        save(c, list);
    }

    /** 机器人播报：把一轮检查里的作者动态 / 发布资源汇总成一条。 */
    public static void addBot(Context c, String title, String text, java.util.List<String> lines) {
        List<M> list = all(c);
        M m = new M();
        m.id = "b" + System.currentTimeMillis() + (int) (Math.random() * 999);
        m.kind = BOT;
        m.title = title;
        m.text = text;
        m.time = System.currentTimeMillis();
        if (lines != null && !lines.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            int n = Math.min(lines.size(), 6);
            for (int i = 0; i < n; i++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append("· ").append(lines.get(i));
            }
            if (lines.size() > n) sb.append("\n· 等 ").append(lines.size()).append(" 条");
            m.note = sb.toString();
        }
        list.add(0, m);
        trim(list);
        save(c, list);
    }

    /** 一条作者动态里的行数（用于「N 条」展示）。 */
    public static int lines(M m) {
        if (m == null || m.note == null || m.note.isEmpty()) return 0;
        int n = 0;
        for (String l : m.note.split("\n")) if (!l.trim().isEmpty()) n++;
        return n;
    }

    /** 作者名：Item.owner 为空时从 full 里切。 */
    public static String ownerOf(Follows.Item it) {
        if (it == null) return "";
        if (it.owner != null && !it.owner.trim().isEmpty()) return it.owner;
        int i = it.full == null ? -1 : it.full.indexOf('/');
        return i > 0 ? it.full.substring(0, i) : "";
    }

    /** 现在的时间（MM-dd HH:mm），用于「在某时间发布」。 */
    public static String when() {
        return new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
                .format(new java.util.Date(System.currentTimeMillis()));
    }

    private static void trim(List<M> list) {
        while (list.size() > MAX) list.remove(list.size() - 1);
    }

    /** 各分类条数：{全部, 可更新, 新版本, 作者动态, 机器人（含系统）, 交流}。 */
    public static int[] counts(Context c) {
        int[] n = new int[6];
        for (M m : all(c)) {
            n[0]++;
            if (OLD.equals(m.kind)) n[1]++;
            else if (AUTHOR.equals(m.kind)) n[3]++;
            else if (SYS.equals(m.kind) || BOT.equals(m.kind)) n[4]++;
            else if (CHAT.equals(m.kind)) n[5]++;
            else n[2]++;
        }
        return n;
    }

    /** 关注相关的未读数（新版本 + 可更新）：底部「关注」角标用这个数。 */
    public static int unreadFollow(Context c) {
        int n = 0;
        for (M m : all(c)) {
            if (!m.read && (NEW.equals(m.kind) || OLD.equals(m.kind))) n++;
        }
        return n;
    }

    /** 按分类筛：kind 为空 = 全部。 */
    public static List<M> of(Context c, String kind) {
        List<M> out = new ArrayList<>();
        for (M m : all(c)) {
            if (kind == null || kind.isEmpty()) {
                out.add(m);
            } else if ("bot".equals(kind)) {
                if (BOT.equals(m.kind) || SYS.equals(m.kind)) out.add(m);
            } else if (kind.equals(m.kind)) {
                out.add(m);
            }
        }
        return out;
    }

    public static int unread(Context c) {
        int n = 0;
        for (M m : all(c)) if (!m.read) n++;
        return n;
    }

    /** 未读的「可更新」条数：首页/关注页可以据此提示。 */
    public static int unreadOld(Context c) {
        int n = 0;
        for (M m : all(c)) if (!m.read && OLD.equals(m.kind)) n++;
        return n;
    }

    /** 2.30.339：删掉单条消息（长按条目 → 删除）。只动这一条。 */
    public static void remove(Context c, String id) {
        if (id == null || id.isEmpty()) return;
        List<M> list = all(c);
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).id)) {
                list.remove(i);
                break;
            }
        }
        save(c, list);
    }

    /** 单条标记已读（点开就消掉「新消息」标签）。 */
    public static void markRead(Context c, String id) {
        List<M> list = all(c);
        for (M m : list) {
            if (m.id != null && m.id.equals(id)) {
                m.read = true;
                break;
            }
        }
        save(c, list);
    }

    public static void markAllRead(Context c) {
        List<M> list = all(c);
        for (M m : list) m.read = true;
        save(c, list);
    }

    public static void clear(Context c) {
        save(c, new ArrayList<M>());
    }
}
