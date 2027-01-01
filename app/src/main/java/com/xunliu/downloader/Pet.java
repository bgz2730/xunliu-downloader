package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import java.io.InputStream;

/**
 * 2.30.125：快捷入口卡（下载任务 / 关注更新 / 日志诊断）里那只来回走的小二次元角色。
 *
 * <p>素材：assets/pets/&lt;style&gt;/f0..f2.png（像素 chibi 少女，来源 CC0 的 Pinku sprite sheet，
 * 白底抠成透明、缩成 36×40 逻辑像素×3 帧；蓝/紫是换色变体）。NEAREST 放大保住像素硬边。
 *
 * <p>行为：
 * <ol>
 *   <li>沿着那张卡来回走：撞到左边或右边就转身，脚下不停。</li>
 *   <li>走着走着停下来做事：<b>打招呼</b>（原地跳两下 + 「嗨～」）、
 *       <b>问号</b>（头顶冒一个大的 ?）、<b>欢迎</b>（「欢迎回来～」），每次随机挑一个。</li>
 *   <li>安静模式关掉之后就不冒话。</li>
 * </ol>
 *
 * <p>坐标：View 与那张卡同宽、比卡高多出 40dp（往上留出气泡的地方），
 * 每帧按锚点的窗口位置重贴一次，所以吸顶、滚动、切页都跟得住。不接触摸。
 */
public class Pet extends View {

    // 走动 / 三个动作
    private static final int WALK = 0;
    private static final int GREET = 1;      // 打招呼：跳 + 嗨～
    private static final int ASK = 2;        // 问号
    private static final int WELCOME = 3;    // 欢迎
    private static final int IDLE = 4;       // 站稳喘口气
    private static final int CHAT = 5;       // 聊软件的事 / 暖心话
    /** 2.30.130：正面朝屏幕、两脚站着踏步打招呼（用 g0/g1 正面帧）。 */
    private static final int FACE = 6;
    /** 2.30.131：一对里两只手牵手慢慢走（h0/h1 牵手帧）。 */
    private static final int HOLD = 7;
    /** 2.30.131：停住抱住（hug 帧）。 */
    private static final int HUG = 8;
    /** 2.30.136：歇会儿 —— 脚下变出一张小凳子，坐上去待 6~14 秒。 */
    private static final int SIT = 9;

    private static final String[] GREET_WORDS = {
            "嗨～", "你好呀", "在呢在呢", "来啦", "看着你呢", "今天也来逛"
    };
    private static final String[] WELCOME_WORDS = {
            "欢迎回来～", "欢迎来逛", "随便看看～", "又见面了", "坐会儿再走"
    };
    private static final String[] ASK_WORDS = {
            "?", "找什么？", "要我帮忙？", "搜关键词？", "想下哪个？"
    };
    /** 软件相关 + 祝福暖心。 */
    private static final String[] CHAT_WORDS = {
            "这版修了几个坑",
            "下完记得装",
            "搜词更准些",
            "更新我盯着",
            "排队下着呢",
            "慢的话换线路",
            "流量还够吗",
            "别熬夜了",
            "今天顺一点",
            "慢点也没事",
            "记得喝水",
            "歇会儿眼睛",
            "吃了吗",
            "累了就躺会儿",
            "你已经够好了",
            "有我在，放心",
    };

    /** 正面帧的台词：站到屏幕前、两脚直立对着人招手时说的。 */
    private static final String[] FACE_WORDS = {
            "嗨，看着你呢", "你好呀", "站你面前啦", "招个手～", "在的，别急",
            "有我在，放心", "今天也顺", "来，跟我走"
    };

    /**
     * 2.30.135：日常说话池 —— 跟动作解耦，走着也冒泡，约 5 秒换一句。
     * 一半问好用，一半介绍软件能干啥、入口在哪（底部五个格子 + 设置里的几项）。
     */
    private static final String[] TALK_WORDS = {
            "嗨，我在",
            "你好呀",
            "今天也来逛",
            "看着你呢",
            "坐下歇会儿",
            "我在旁边待着",
            "搜仓库点商店的搜索框",
            "GitHub 和 Gitee 得勾一个",
            "下面五个格子都能点",
            "关注里看仓库更新",
            "消息里是站内提醒",
            "设置里能换主题色",
            "下载慢就去设置换线路",
            "加速器长按能重测线路",
            "想换我只用：设置·宠物库",
            "下完自动装，设置里有开关",
            "清缓存：设置·下载目录",
            "搜到东西点开就能下",
            "资源主页都在站内看",
            "排序筛选在列表顶上",
    };

    /** 坐上小凳子歇脚时说的话。 */
    private static final String[] SIT_WORDS = {
            "坐会儿", "歇一下", "这凳子是给你的", "腿有点酸", "坐坐再走",
            "别站着了，坐", "脚搭一下", "歇够了我再走"
    };

    /** 情侣模式下停下来抱住时说的话。 */
    private static final String[] HUG_WORDS = {
            "抱一个", "贴贴", "抱会儿再走", "冷了就靠过来", "别急，先抱一下", "手不松"
    };

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bold = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final RectF dst = new RectF();
    private final Path path = new Path();

    private Bitmap[] frames;
    /** 正面直立帧（g0 站 / g1 迈步）：没有这套素材的旧角色就退回侧面帧。 */
    private Bitmap[] frontFrames;
    /** 情侣素材（pets/pairs/<style>/）：r0/r1 追跑、h0/h1 牵手、hug 抱抱。 */
    private Bitmap[] pairRun;
    private Bitmap[] pairHold;
    private Bitmap pairHug;
    private boolean couple = false;
    /** 这趟走多快（dp/s），每次开走随机一次。 */
    private float speed = 22f;
    /** 用户选的宠物高度（dp）：极小 26 / 小 34 / 标准 44 / 大 56。 */
    private int sizeDp = 44;
    /** 角色实际宽高比，取自位图，不写死。 */
    private float aspect = 0.9f;
    private String style = "cat";
    /** 0.55 = 半透明（能看出卡底），1 = 不透明。 */
    private float alpha = 1f;
    private boolean quiet = false;

    /** 角色中心在 View 内的横坐标 + 方向（1 向右 / -1 向左）。 */
    private float px = -1f;
    private int dir = 1;
    private float phase = 0f;
    private long lastT = 0;

    private int act = WALK;
    private long actUntil = 0;
    private long actAt = 0;
    private String say = null;
    private long sayAt = 0;
    private long sayUntil = 0;

    private long walkUntil = 0;      // 这一趟走到什么时候
    private long nextActAt = 0;      // 下一次停下来做事的时间
    private long nextSayAt = 0;      // 下一次换台词（2.30.135：固定约 5 秒一句）
    private long nextFaceAt = 0;     // 下一次站到屏幕前招手（2.30.135）
    private long nextSitAt = 0;      // 下一次坐下歇脚（2.30.136）

    private View anchor;
    private boolean running = false;

    // ---------------- 2.30.313：跨格路线（时间格 → 天气格 → 搜索框） ----------------
    // 宠物挂 root 铺满整屏，脚下位置不来自 anchor，而来自「当前站点」的窗口矩形。
    // 站点矩形每帧重读，所以滚动、吸顶、折叠都跟得住；走到站的右沿就跳到下一站左沿，
    // 三站循环，一圈正好把时间格、天气格、搜索框各走一遍。
    private final java.util.ArrayList<View> stops = new java.util.ArrayList<View>();
    private int stopIdx = 0;
    private float stL = 0f, stT = 0f, stR = 0f, stB = 0f;
    private boolean hopping = false;
    private long hopStart = 0L;
    private float hopX0 = 0f, hopY0 = 0f, hopX1 = 0f, hopY1 = 0f;
    private int hopTarget = 0;
    private final int[] locA = new int[2];
    private final int[] locP = new int[2];
    private static final long HOP_MS = 560L;
    private int accent, ink, bubbleBg, bubbleText;
    private int benchFace, benchLeg, benchLine;   // 小凳子的面 / 腿 / 亮边

    public Pet(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
        // 2.30.314：不再强制软件层。宠物现在铺满整屏（挂 root），SOFTWARE 层等于
        // 用 CPU 每帧把整屏重绘一遍，30fps 下就是持续掉帧 + 烫手。
        // 像素硬边本来就靠 `setFilterBitmap(false)` 保住，跟硬件层无关。
        // 默认层（不设）在真机上由 RenderThread 承担，同样的画法省一半电。
        accent = Theme.accent(c);
        ink = 0xFF3A2C22;
        // 2.30.167：气泡配色不再问 isDark / cardTop，直接由**真实的正文文字色**反推底色。
        // 为什么换：2.30.166 用 Ui.isDark(c) 判，装机后气泡还是白的、字还是糊的 ——
        // isDark 读的是这个 context 的 Configuration.uiMode，而 App 的深色皮肤跟它不同步时（
        // 独立主题 / 配置未刷新），这里判成浅色，底就回到 0xFFFFFFFF，白底浅字照旧。
        // 换成「文字色亮度 → 反推出对比底 + 对比字」：两边都由同一个 lum 决定，任何一路错都不会再糊。
        //   lum > 140：正文是浅色（深底）→ 底用深墨绿、字纯白
        //   否则：正文是深色（浅底）→ 底用白、字用深灰（原浅色表现，不动）
        // 2.30.168：不再用任何「猜当前是不是深色」的判断，气泡恒为深底白字。
        // 前两版的教训：Ui.isDark(c) 读的是这个 context 的 Configuration.uiMode，
        // Ui.textPrimary(c) 读的是这个 context 的 resources —— 两者在 App 自己用
        // AppCompatDelegate 覆写夜间模式、且 Activity 重建过的情况下会跟屏幕上真实底色打架，
        // 166（只信 isDark）、167（isDark || 文字亮度）都还是白底，说明两路同时给的都是浅色。
        // 与其继续猜，不如把气泡当成「贴纸」：底固定深墨、字固定纯白，深浅主题下都看得清。
        // 唯一保留主题相关的只有 20% 强调色染色，让它跟当前主题色不脱节。
        int tp = Ui.textPrimary(c);
        int lum = (((tp >> 16) & 0xFF) * 299 + ((tp >> 8) & 0xFF) * 587 + (tp & 0xFF) * 114) / 1000;
        bubbleBg = Ui.alphaOver(0xFF10151A, Theme.accent(c), 0.20f);
        bubbleText = 0xFFFFFFFF;
        benchFace = Ui.alphaOver(0xFFFFFFFF, Theme.accent(c), 0.30f);
        benchLeg = Ui.withAlpha(Theme.accent(c), 0xB4);
        benchLine = Ui.withAlpha(Theme.accent(c), 0x66);
        p.setFilterBitmap(false);
        bold.setFilterBitmap(false);
        bold.setTextAlign(Paint.Align.CENTER);
        rollSpeed();
        long t = now();
        nextActAt = t + 5200;
        walkUntil = t + 4200;
        // 2.30.137：这三个节拍原来都是 0，第一帧就全部到点 —— 一进首页宠物立刻坐下 6~14 秒、
        // 紧接着又站着招手，完全怪。给首次触发留出走路的时间。
        nextSayAt = t + 1200;
        nextFaceAt = t + 7000 + (long) (Math.random() * 4000);
        nextSitAt = t + 26000 + (long) (Math.random() * 14000);
    }

    private long now() {
        return android.os.SystemClock.uptimeMillis();
    }

    public void applyPrefs(String style, int sizeDp, boolean quiet, boolean translucent, boolean coupleMode) {
        boolean changed = this.style != null && (!this.style.equals(style));
        this.style = (style == null || style.length() == 0) ? "cat" : style;
        this.quiet = quiet;
        this.sizeDp = sizeDp;
        this.alpha = translucent ? 0.55f : 1f;
        boolean pairChanged = this.couple != coupleMode;
        this.couple = coupleMode;
        if (quiet) say = null;
        if (changed || pairChanged) {
            frames = null;
            frontFrames = null;   // 正面帧也得跟着换，否则换角色后还是上一只的脸
            pairRun = null;
            pairHold = null;
            pairHug = null;
            px = -1f;   // 换角色回到最左边重新走
            // 2.30.137：正在坐凳子 / 招手时换角色会带着旧姿势坐到超时，这里直接归零重走
            act = WALK;
            actUntil = 0;
            say = null;
        }
        invalidate();
    }

    public String style() {
        return style;
    }

    public boolean hasAnchor() {
        return anchor != null && anchor.isShown();
    }

    /**
     * 2.30.313：设定行走路线。传进几块框，宠物就依次在这些框里走 ——
     * 首页给的是 时间格 / 天气格 / 搜索框。
     *
     * <p>为什么不再「住进某一块框」：住进时间格只能在那 76dp 高的框里打转，
     * 想要它从时间格走到天气格再走到搜索框，绘制层必须跨框。挂 root 铺满整屏、
     * 每帧读一遍站点矩形，是唯一不用改布局层级的办法（content 是 LinearLayout，
     * 往里塞子 View 会被当成新的一行，把首页撑开）。
     */
    public void setStops(View... vs) {
        java.util.ArrayList<View> in = new java.util.ArrayList<View>();
        if (vs != null) for (View v : vs) if (v != null) in.add(v);
        // 2.30.315：同一条路线不要重置站位。attachPet() 挂在 renderNotice() 第一行，
        // onResume / 公告刷新都会走到 —— 原来每次都清空站点、px 打回 -1，
        // 结果「每次回首页宠物都瞬移回时间格左沿重走」。路线没变就只刷新矩形。
        boolean same = in.size() == stops.size();
        if (same) {
            for (int i = 0; i < in.size(); i++) {
                if (in.get(i) != stops.get(i)) { same = false; break; }
            }
        }
        if (same && !stops.isEmpty()) {
            readStop();
            return;
        }
        stops.clear();
        stops.addAll(in);
        stopIdx = 0;
        hopping = false;
        px = -1f;
        dir = 1;
        readStop();
        invalidate();
    }

    private boolean route() {
        return stops.size() > 0;
    }

    /** 把当前站点换算到本 View 的坐标系里（PET 坐标 = 站点左/上/右/下）。 */
    private void readStop() {
        if (stops.isEmpty()) return;
        int i = stopIdx < 0 ? 0 : (stopIdx >= stops.size() ? stops.size() - 1 : stopIdx);
        View v = stops.get(i);
        if (v == null || getWidth() <= 0) return;
        v.getLocationInWindow(locA);
        getLocationInWindow(locP);
        float l = locA[0] - locP[0];
        float t = locA[1] - locP[1];
        stL = l;
        stT = t;
        stR = l + v.getWidth();
        stB = t + v.getHeight();
    }

    private float hopT() {
        if (!hopping) return 1f;
        float t = (now() - hopStart) / (float) HOP_MS;
        return t < 0f ? 0f : (t > 1f ? 1f : t);
    }

    /**
     * 跳到别的站：起点是现在这只脚，终点是目标站左沿内侧。
     * 落点故意留成「左沿」，因为 {@link #step()} 走完一趟是「从左到右」，
     * 换站后统一从左沿起走，一圈三站才不会在两块框之间来回弹。
     */
    private void beginHop(int target) {
        int n = stops.size();
        if (n == 0) return;
        target = ((target % n) + n) % n;
        hopX0 = px;
        hopY0 = stB - Ui.dp(getContext(), 3);
        int keep = stopIdx;
        stopIdx = target;
        readStop();
        hopX1 = stL + Ui.dp(getContext(), 10);
        hopY1 = stB - Ui.dp(getContext(), 3);
        stopIdx = keep;
        readStop();
        hopTarget = target;
        hopStart = now();
        hopping = true;
    }

    /** 绑到快捷入口卡：每帧按它的窗口位置重贴，滚动、吸顶、切页都跟得住。 */
    public void attachTo(View card) {
        if (card == null) return;
        anchor = card;
        align();
        start();
    }

    /** 2.30.316：宠物被 remove 掉时（切页面、面板整层重建）也把 32ms 的表停掉，
     *  否则一个已经不在窗口树上的 View 还在 postDelayed + invalidate。重新 add 回来会走
     *  attachTo() → start() 自己复活，不用手动补 resume。 */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pause();
    }

    public void pause() {
        running = false;
        h.removeCallbacksAndMessages(null);
        invalidate();
    }

    public void resume() {
        if (!running) start();
    }

    private void start() {
        if (running) return;   // 重复 attach 别叠出第二个 tick 循环
        running = true;
        lastT = now();
        invalidate();
        h.postDelayed(tick, 32);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            // 2.30.314：看不见的时候别按 30fps 空转。切到别的 tab、首页被盖住、
            // 宠物自己 GONE 的时段，原来仍在每 32ms 读一次三个 View 的窗口坐标 + 重绘。
            // 现在可见才 30fps，不可见降到 5fps 只做位置跟踪，回前台立刻恢复。
            boolean vis = isShown() && anchor != null && anchor.isShown();
            align();                       // 锚点动了就重贴（吸顶带搬动、滚动都在这里跟上）
            if (vis) {
                step();
                invalidate();
            }
            h.postDelayed(this, vis ? 32 : 200);
        }
    };

    private void step() {
        long t = now();
        float dt = Math.min(0.05f, (t - lastT) / 1000f);
        lastT = t;
        phase += dt * 6f;

        int w = getWidth();
        readStop();
        int cardH = boxH();
        if (w <= 0 || cardH <= 0) return;

        float roleH = roleH(cardH);
        float roleW = roleH * aspect;
        float minX = route() ? stL + roleW * 0.5f + Ui.dp(getContext(), 5)
                : roleW * 0.5f + Ui.dp(getContext(), 4);
        float maxX = route() ? stR - roleW * 0.5f - Ui.dp(getContext(), 5)
                : w - roleW * 0.5f - Ui.dp(getContext(), 4);

        // 2.30.313：换站飞行中，不走路、只推进插值
        if (hopping) {
            float ht = hopT();
            px = hopX0 + (hopX1 - hopX0) * ht;
            if (ht >= 1f) {
                hopping = false;
                stopIdx = hopTarget;
                readStop();
                px = -1f;      // 下一帧按新站左沿落位
                dir = 1;
            }
            return;
        }

        if (px < 0) px = minX;

        // 动作到期 → 回到走路
        if (act != WALK && t > actUntil) {
            act = WALK;
            rollSpeed();
            if (say != null && t > sayUntil) say = null;
        }
        if (say != null && t > sayUntil) say = null;

        if (act == WALK) {
            // 2.30.131：速度不再写死 24dp/s，每趟开走前随机一次（12~36dp/s）。
            // 情侣是两只你追我赶，再快一点。
            px += dir * speed * (pair() ? 1.15f : 1f) * dt;
            if (px <= minX) {
                px = minX;
                dir = 1;
                rollSpeed();
            } else if (px >= maxX) {
                if (route() && stops.size() > 1) {   // 走到这格右沿 → 跳下一格
                    beginHop(stopIdx + 1);
                    return;
                }
                px = maxX;
                dir = -1;
                rollSpeed();
            }
            if (t > nextActAt) {
                pickAct(t);
            } else if (t > walkUntil && Math.random() < 0.012) {
                act = IDLE;
                actUntil = t + 700 + (long) (Math.random() * 900);
            }
        } else if (act == HOLD) {
            // 手牵手慢慢走：半速，撞边照常转身
            px += dir * speed * 0.5f * dt;
            if (px <= minX) {
                px = minX;
                dir = 1;
            } else if (px >= maxX) {
                if (route() && stops.size() > 1) {
                    beginHop(stopIdx + 1);
                    return;
                }
                px = maxX;
                dir = -1;
            }
        } else if (act == IDLE) {
            // 站住不动
        }

        // 2.30.136：歇会儿 —— 到点坐凳子，6~14 秒（都在 15 秒内），凳子跟着动作一起出现一起收。
        if (act == WALK && t > nextSitAt) {
            act = SIT;
            actAt = t;
            actUntil = t + 6000 + (long) (Math.random() * 8000);
            nextSitAt = actUntil + 18000 + (long) (Math.random() * 20000);
            if (!quiet) {
                say = SIT_WORDS[(int) (Math.random() * SIT_WORDS.length)];
                sayAt = t;
                sayUntil = t + 2400;
                nextSayAt = actUntil + 900;
            }
        }

        // 2.30.135：站定 → 面向屏幕 → 招手打招呼。不再靠 pickAct 里 1/5 的随机，
        // 到点必来一次，3 秒站直对着人，帧在 g0/g1 之间踏步切。
        if (act == WALK && !pair() && frontFrames != null && t > nextFaceAt) {
            act = FACE;
            actAt = t;
            actUntil = t + 3000;
            nextFaceAt = t + 11000 + (long) (Math.random() * 7000);
            if (!quiet) {
                say = FACE_WORDS[(int) (Math.random() * FACE_WORDS.length)];
                sayAt = t;
                sayUntil = actUntil;
                nextSayAt = actUntil + 900;
            }
        }

        // 2.30.135：说话跟动作彻底分开 —— 走也好、站着也好，约 5 秒换一句。
        if (!quiet && t > nextSayAt) {
            say = TALK_WORDS[(int) (Math.random() * TALK_WORDS.length)];
            sayAt = t;
            sayUntil = t + 4200;                       // 亮 4.2 秒，留 0.8 秒空档
            nextSayAt = t + 5000 + (long) (Math.random() * 800);
        }

        if (maxX < minX) px = route() ? (stL + stR) * 0.5f : w * 0.5f;   // 框太窄时居中
    }

    /** 随机挑一个动作：打招呼 / 问号 / 欢迎 / 聊两句，各四分之一。 */
    private void pickAct(long t) {
        rollSpeed();   // 每次做动作前换一档速度，快慢随机
        if (pair()) {
            // 情侣：牵手走 / 停住抱住 / 聊两句，三选一
            int k = (int) (Math.random() * 3);
            act = k == 0 ? HOLD : (k == 1 ? HUG : CHAT);
            actAt = t;
            actUntil = act == HUG ? t + 2600 : t + 2400;
            if (!quiet) {
                String[] pool = act == HUG ? HUG_WORDS : CHAT_WORDS;
                say = pool[(int) (Math.random() * pool.length)];
                sayAt = t;
                sayUntil = t + 2200;
                nextSayAt = actUntil + 900;
            }
            nextActAt = t + 9000 + (long) (Math.random() * 8000);
            walkUntil = t + 5500;
            return;
        }
        // 动作四选一；「站到屏幕前招手」不在这里抽，交给 nextFaceAt 定时必来（2.30.135）
        int pick = (int) (Math.random() * 4);
        act = pick == 0 ? GREET : (pick == 1 ? ASK : (pick == 2 ? WELCOME : CHAT));
        actAt = t;
        actUntil = t + 1800;
        if (!quiet) {
            String[] pool = act == GREET ? GREET_WORDS
                    : (act == ASK ? ASK_WORDS : (act == WELCOME ? WELCOME_WORDS
                    : (act == FACE ? FACE_WORDS : CHAT_WORDS)));
            say = pool[(int) (Math.random() * pool.length)];
            sayAt = t;
            sayUntil = t + 2200;
            nextSayAt = actUntil + 900;      // 动作台词说完再交回 5 秒节拍
        }
        nextActAt = t + 9000 + (long) (Math.random() * 8000);
        walkUntil = t + 5500;
    }

    /**
     * 2.30.312：站立基准高度。住卡内时直接用<b>自己的框高</b>，不再问锚点要。
     *
     * <p>{@code anchor.getHeight()} 在两个时机量出来是错的：卡刚布局完拿到的是首帧高度，
     * 横向 heroRow 里卡还在做二次测量时甚至只有十几二十 dp。拿这个数去算角色高，
     * 结果是「一只指甲盖大小的小东西挂在卡外面」—— 真机截图就是这么来的：
     * rh 掉到 {@code Ui.dp(12)} 下限附近，脚却仍按卡高落位，人和脚分离。
     */
    private int boxH() {
        if (route()) {
            int h = Math.round(stB - stT);
            if (h > 0) return h;
            return anchor != null ? anchor.getHeight() : 0;
        }
        if (anchor != null && getParent() == anchor && getHeight() > 0) return getHeight();
        return anchor != null ? anchor.getHeight() : 0;
    }

    private float roleH(int cardH) {
        // 2.30.134：尺寸档终于真的生效了。以前这里只按卡高算（0.82 卡高、封顶 44dp），
        // 设置里的「小/标准/大」写进 Prefs 却没人读，改了没反应。
        // 住卡内时别占满整张卡 —— 时间卡的 82% 会盖到「20:28」那行大字上，取 0.6 更收
        float byCard = cardH * (route() ? 0.70f
                : ((anchor != null && getParent() == anchor) ? 0.62f : 0.82f));
        float want = Ui.dp(getContext(), sizeDp);
        // 情侣是一对，本来就宽，高度再压一点，免得两只挤满整张卡
        if (couple) want *= 0.86f;
        // 2.30.312：下限从 12dp 抬到 18dp、want 也兜到 34dp —— 免得任何一路参数异常时
        // 画出一只「只有指甲盖大」的宠物，看着就像「显示不完全」。
        want = Math.max(want, Ui.dp(getContext(), 34));
        return Math.max(Ui.dp(getContext(), 18), Math.min(byCard, want));
    }

    /**
     * 贴到锚点卡的矩形上：宽 = 卡宽，高 = 卡高 + 40dp（上面留气泡的地方），
     * 顶边比卡顶高 40dp。
     */
    public void align() {
        if (anchor == null || getParent() == null) return;
        // 路线模式：整屏铺开，位置全靠站点矩形，不做任何 margin 换算
        if (route()) {
            android.view.ViewGroup.LayoutParams lpR = getLayoutParams();
            if (lpR != null && (lpR.width != android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    || lpR.height != android.view.ViewGroup.LayoutParams.MATCH_PARENT)) {
                lpR.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                lpR.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                setLayoutParams(lpR);
            }
            readStop();
            return;
        }
        // 2.30.309：直接住在锚点卡里（父 == 锚点）。这时不需要任何窗口坐标换算 ——
        // 铺满自己，onDraw 自己按 getWidth/getHeight 画。换锚点后宠物消失，
        // 就是因为走的是「挂 root + 窗口坐标反算 margin」那条路，卡高首帧为 0 时整块被算到屏外。
        if (getParent() == anchor) {
            android.view.ViewGroup.LayoutParams lp0 = getLayoutParams();
            if (lp0 != null && (lp0.width != android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    || lp0.height != android.view.ViewGroup.LayoutParams.MATCH_PARENT)) {
                lp0.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                lp0.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                setLayoutParams(lp0);
            }
            return;
        }
        if (!(getParent() instanceof FrameLayout)) return;
        int[] a = new int[2];
        int[] me = new int[2];
        anchor.getLocationInWindow(a);
        getLocationInWindow(me);

        int w = anchor.getWidth();
        // 2.30.308：高度兜底。timeCard 在 heroRow 里是 height=match_parent，
        // 首帧二次测量前拿到的是 0，区域就只剩卡顶上方那 40dp，整只宠物被顶到屏幕外 ——
        // 换锚点后「不显示宠物」就是这么来的。给一个最小卡高，布局稳定后自然回到真实高度。
        int cardH = Math.max(anchor.getHeight(), Ui.dp(getContext(), 56));
        int hgt = cardH + Ui.dp(getContext(), 40);
        if (w <= 0 || hgt <= 0) return;
        int left = a[0];
        int top = a[1] - Ui.dp(getContext(), 40);

        int baseX = me[0] - getLeft();
        int baseY = me[1] - getTop();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        if (lp == null) return;
        int nl = left - baseX, nt = top - baseY;
        if (lp.leftMargin == nl && lp.topMargin == nt && lp.width == w && lp.height == hgt) return;
        lp.leftMargin = nl;
        lp.topMargin = nt;
        lp.width = w;
        lp.height = hgt;
        setLayoutParams(lp);
    }

    /** View 顶 40dp 是"卡上方"的空白，卡体从 40dp 开始。 */
    private float cardTop() {
        // 2.30.310：宠物直接住在卡里时，没有「卡上方那 40dp 气泡留白」——
        // 卡顶就是自己的顶。不这么分，脚下位置会算成 40dp + 卡高，整只被画到
        // 自己的框外，框外一律不绘制，看着就是「装了也没有」。
        if (route()) return stT;                    // 路线模式：站点顶就是自己的「卡顶」
        if (anchor != null && getParent() == anchor) return 0f;
        return Ui.dp(getContext(), 40);
    }

    private void ensureFrames() {
        if (frames != null) return;
        frames = new Bitmap[3];
        for (int i = 0; i < 3; i++) {
            try {
                InputStream in = getContext().getAssets().open("pets/" + style + "/f" + i + ".png");
                frames[i] = BitmapFactory.decodeStream(in);
                in.close();
            } catch (Throwable ignored) {
                frames[i] = null;
            }
        }
        // 2.30.130：正面直立帧 + 真实宽高比
        frontFrames = new Bitmap[2];
        for (int i2 = 0; i2 < 2; i2++) {
            InputStream in2 = null;
            try {
                in2 = getContext().getAssets().open("pets/" + style + "/g" + i2 + ".png");
                frontFrames[i2] = BitmapFactory.decodeStream(in2);
            } catch (Throwable ignored) {
            } finally {
                // 2.30.137：这条流原来没关，反复换角色会一直占 fd
                try {
                    if (in2 != null) in2.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (frontFrames[0] == null) frontFrames = null;
        if (couple) {
            pairRun = new Bitmap[2];
            pairHold = new Bitmap[2];
            for (int i3 = 0; i3 < 2; i3++) {
                pairRun[i3] = asset("pets/pairs/" + style + "/r" + i3 + ".png");
                pairHold[i3] = asset("pets/pairs/" + style + "/h" + i3 + ".png");
            }
            pairHug = asset("pets/pairs/" + style + "/hug.png");
            if (pairRun[0] == null || pairHold[0] == null) {
                pairRun = null;      // 这套角色没做情侣版（bunny/fox/旧三只）→ 退回单只
                pairHold = null;
                pairHug = null;
                couple = false;
            }
        }
        Bitmap shape = pairRun != null && pairRun[0] != null ? pairRun[0] : frames[0];
        if (shape != null && shape.getHeight() > 0) {
            aspect = (float) shape.getWidth() / (float) shape.getHeight();
        }
    }

    private Bitmap asset(String path) {
        try {
            InputStream in = getContext().getAssets().open(path);
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean pair() {
        return couple && pairRun != null;
    }

    /** 这趟走多快：12~36 dp/s 随机。走一阵、做一次动作之后重新掷一次。 */
    private void rollSpeed() {
        speed = Ui.dp(getContext(), 12 + (float) Math.random() * 24);
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth();
        if (w <= 0) return;
        if (style == null || "none".equals(style)) return;
        if (anchor == null) return;
        // 2.30.312：框高优先。原来只问锚点，锚点量出十几 dp 时整只缩到指甲盖大，
        // 脚却还是按锚点高度落位 —— 真机上就是「卡外面挂着一小撮，看不见腿」。
        int cardH = boxH();
        if (cardH <= 0) return;
        ensureFrames();
        if (frames == null) return;

        float cTop = cardTop();
        float rh = roleH(cardH);
        float rw = rh * 36f / 40f;

        // 帧：走路按固定步频切 f1/f0（每 190ms 一步），做动作用 f0，打招呼时蹦 f2
        long tn = now();
        boolean facing = act == FACE && frontFrames != null && !pair();
        Bitmap faceBm = null;
        if (facing) {
            faceBm = frontFrames[((int) (tn / 320)) % 2];
            if (faceBm == null) faceBm = frontFrames[0];
        }
        int fi;
        if (act == GREET) {
            fi = ((int) (tn / 220) % 2 == 0) ? 2 : 0;
        } else if (act == WALK) {
            fi = ((int) (tn / 190) % 2 == 0) ? 1 : 0;
        } else {
            fi = 0;
        }
        // 2.30.131：情侣素材优先 —— 抱抱用 hug、牵手用 h0/h1 慢帧、其余（含追跑）用 r0/r1 快帧
        Bitmap pairBm = null;
        if (pair()) {
            if (act == HUG && pairHug != null) {
                pairBm = pairHug;
            } else if (act == HOLD && pairHold != null && pairHold[0] != null) {
                pairBm = pairHold[((int) (tn / 220)) % 2];
            } else if (pairRun[0] != null) {
                pairBm = pairRun[((int) (tn / 150)) % 2];
            }
        }
        Bitmap bm = pairBm != null ? pairBm : (faceBm != null ? faceBm : frames[Math.max(0, Math.min(2, fi))]);
        if (bm == null) bm = frames[0];
        if (bm == null) return;

        float bob = act == GREET ? (float) Math.abs(Math.sin(phase * 2.2f)) * Ui.dp(getContext(), 2f)
                : (facing ? ((int) (tn / 260) % 2 == 0 ? 0f : Ui.dp(getContext(), 1f))
                : (pairBm != null && act == HUG ? 0f
                : (pairBm != null && (int) (tn / 150) % 2 == 0 ? 0f : (pairBm != null ? Ui.dp(getContext(), 1f) : 0f))));
        // 2.30.313：换站飞行中脚位在两块框之间插值，并带一个抛物线抬升（跳过去，不是滑过去）
        float footY;
        if (hopping) {
            float ht = hopT();
            footY = hopY0 + (hopY1 - hopY0) * ht
                    - (float) Math.sin(Math.PI * ht) * Ui.dp(getContext(), 14);
        } else {
            footY = cTop + cardH - Ui.dp(getContext(), 3) - bob;   // 脚贴框内底
        }
        float cx = px < 0 ? w * 0.5f : px;

        // 2.30.136：坐下时角色整体抬到凳面，起手 300ms 有个落座回弹
        boolean sit = act == SIT;
        float benchH = sit ? rh * 0.30f : 0f;
        float benchTop = footY - benchH;
        float settle = sit ? Math.max(0f, 1f - (tn - actAt) / 300f) * Ui.dp(getContext(), 3f) : 0f;
        float charBottom = sit ? benchTop + Ui.dp(getContext(), 1.5f) - settle : footY;
        float charTop = charBottom - rh;

        // 2.30.128：宽度按位图真实宽高比算。原来写死 36/40，猫狗这类侧身宽矮的素材会被压扁。
        float asp = bm.getHeight() > 0 ? (float) bm.getWidth() / (float) bm.getHeight() : aspect;
        rw = rh * asp;
        dst.set(cx - rw / 2f, charTop, cx + rw / 2f, charBottom);

        // 2.30.127：去掉角色外面那圈描边（像给贴图套了个方框）。深色下靠脚下一小块淡影立住，
        // 影是一枚很小的椭圆，不带任何边框。
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.withAlpha(accent, 0x2E));
        p.setAlpha((int) (255 * alpha));
        r.set(cx - rw * 0.46f, footY - Ui.dp(getContext(), 1f),
                cx + rw * 0.46f, footY + Ui.dp(getContext(), 2f));
        cv.drawOval(r, p);
        p.setAlpha(255);

        // ---------- 2.30.136：小凳子（坐面 + 两条腿），淡入淡出，动作结束就收回
        if (sit) {
            float bIn = Math.min(1f, (tn - actAt) / 240f);
            float bOut = tn > actUntil - 520 ? Math.max(0f, (actUntil - tn) / 520f) : 1f;
            float ba = Math.min(bIn, bOut);
            if (ba > 0.02f) {
                int aa = (int) (255 * ba * alpha);
                int lw = Math.max(1, (int) Math.max(Ui.dp(getContext(), 2f), rw * 0.10f));
                float bwFace = Math.max(Ui.dp(getContext(), 14f), rw * 1.06f);
                float bRadius = benchH * 0.52f;
                // 腿
                p.setStyle(Paint.Style.FILL);
                p.setColor((benchLeg & 0x00FFFFFF) | (aa << 24));
                r.set(cx - rw * 0.36f, benchTop + benchH * 0.5f, cx - rw * 0.36f + lw, footY);
                cv.drawRoundRect(r, lw * 0.45f, lw * 0.45f, p);
                r.set(cx + rw * 0.36f - lw, benchTop + benchH * 0.5f, cx + rw * 0.36f, footY);
                cv.drawRoundRect(r, lw * 0.45f, lw * 0.45f, p);
                // 坐面
                p.setColor((benchFace & 0x00FFFFFF) | (aa << 24));
                r.set(cx - bwFace / 2f, benchTop, cx + bwFace / 2f, benchTop + benchH);
                cv.drawRoundRect(r, bRadius, bRadius, p);
                // 坐面一条细亮边（物件可以带轮廓，角色身上不加）
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, Ui.dp(getContext(), 1f)));
                p.setColor((benchLine & 0x00FFFFFF) | (Math.min(255, (int) (aa * 0.55f)) << 24));
                cv.drawRoundRect(r, bRadius, bRadius, p);
                p.setStyle(Paint.Style.FILL);
            }
        }

        cv.save();
        if (dir < 0 && faceBm == null) {   // 向左走就水平镜像（正面帧不镜像）
            cv.scale(-1f, 1f, cx, footY - rh / 2f);
        }
        // 2.30.129：半透明开关。paint 上套 alpha，角色和那块脚影一起淡下去，画完还原成 255。
        int pa = (int) (255 * alpha);
        p.setAlpha(pa);
        cv.drawBitmap(bm, null, dst, p);
        p.setAlpha(255);
        cv.restore();

        // ---------- 动作符号
        long t = now();
        if (act != WALK && act != IDLE) {
            float in = Math.min(1f, (t - actAt) / 180f);
            float out = t > actUntil - 260 ? Math.max(0f, (actUntil - t) / 260f) : 1f;
            float al = Math.min(in, out);
            if (al > 0.02f) {
                if (act == ASK && (say == null || "?".equals(say))) {
                    // 问号直接画在头顶，不做气泡
                    bold.setColor((ink & 0x00FFFFFF) | ((int) (al * 235) << 24));
                    bold.setTextSize(rh * 0.72f);
                    bold.setFakeBoldText(true);
                    float qx = cx + rw * 0.42f;
                    float qy = charTop - rh * 0.18f + (float) Math.sin(phase * 1.6f) * Ui.dp(getContext(), 2);
                    cv.drawText("?", qx, qy, bold);
                }
                if (act == CHAT && quiet) {
                    // 安静模式也不冒话：只在头顶点一个小点当"我在看你"
                    p.setColor(Ui.withAlpha(accent, (int) (al * 0x99)));
                    cv.drawCircle(cx + rw * 0.38f, charTop - Ui.dp(getContext(), 4),
                            Ui.dp(getContext(), 1.8f), p);
                }
            }
        }
        // 2.30.135：气泡不再挂在动作上 —— 走路、牵手、站着都冒，5 秒换一句
        if (say != null && !(act == ASK && "?".equals(say))) {
            float sIn = Math.min(1f, (t - sayAt) / 150f);
            float sOut = t > sayUntil - 320 ? Math.max(0f, (sayUntil - t) / 320f) : 1f;
            float sa = Math.min(sIn, sOut);
            if (sa > 0.02f) {
                drawBubble(cv, say, cx, charTop - Ui.dp(getContext(), 2), sa, rw);
            }
        }
    }

    /** 头顶气泡：以角色中心为锚点，往上展开，左右自适应防出 View。 */
    private void drawBubble(Canvas cv, String text, float cx, float baseY, float alpha, float rw) {
        float padH = Ui.dp(getContext(), 7);
        float bh = Ui.dp(getContext(), 20);
        p.setTextSize(Ui.dp(getContext(), 10.5f));
        float tw = p.measureText(text);
        while (tw + padH * 2 > getWidth() - Ui.dp(getContext(), 12) && p.getTextSize() > Ui.dp(getContext(), 8f)) {
            p.setTextSize(p.getTextSize() * 0.92f);
            tw = p.measureText(text);
        }
        float bw = Math.min(getWidth() - Ui.dp(getContext(), 12), tw + padH * 2);
        float bx = cx - bw / 2f;
        if (bx < Ui.dp(getContext(), 4)) bx = Ui.dp(getContext(), 4);
        if (bx + bw > getWidth() - Ui.dp(getContext(), 4)) bx = getWidth() - Ui.dp(getContext(), 4) - bw;
        float by = baseY - bh - Ui.dp(getContext(), 4);
        if (by < Ui.dp(getContext(), 2)) by = Ui.dp(getContext(), 2);

        p.setColor((bubbleBg & 0x00FFFFFF) | ((int) (alpha * 242) << 24));
        r.set(bx, by, bx + bw, by + bh);
        cv.drawRoundRect(r, bh / 2.2f, bh / 2.2f, p);
        // 小尾巴朝下指着脑袋
        path.reset();
        path.moveTo(cx - Ui.dp(getContext(), 3), by + bh);
        path.lineTo(cx + Ui.dp(getContext(), 1), by + bh + Ui.dp(getContext(), 5));
        path.lineTo(cx + Ui.dp(getContext(), 4), by + bh);
        path.close();
        cv.drawPath(path, p);

        p.setColor((bubbleText & 0x00FFFFFF) | ((int) (alpha * 255) << 24));
        p.setTextAlign(Paint.Align.LEFT);
        float ty = by + bh / 2f - (p.descent() + p.ascent()) / 2f;
        cv.drawText(text, bx + (bw - tw) / 2f, ty, p);
    }
}
