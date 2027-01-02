package com.xunliu.downloader;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.io.InputStream;
import java.util.HashMap;

/**
 * 2.30.139：AI 入口的「小模型」——摆在窗口上的 3D 手办小人「小G」。
 *
 * <p>素材（assets/models/maid/，统一 220×360 画布、脚底对齐）：
 * front 站立 / waveD 抬手 / wave1 举高 / wave2 最高张开 / wave3 落回胸前 / bowMid 微躬 / bow 深躬。
 *
 * <p>2.30.141：
 * <ul>
 *   <li>去掉转台。原来四角度硬切（0/90/180/270）看着就是「一怔一怔地转」，现在改成序列帧，
 *       每帧之间按时间做溶接（old 实、new 渐显），抬手→举高→放开→落回是连续的，不再是一转。</li>
 *   <li>站立时重心左右倒（±1.3° 倾斜 + 0.7dp 横移），挥手时朝举手那侧再倾 2°。</li>
 *   <li>透明度跟随设置里的「半透明」开关（跟宠物共用 pet_alpha），打开就是 0.55，能透出底下卡片。</li>
 * </ul>
 */
public final class AiModel extends View {

    private static final String PREF = "float_hub";

    /** 挥手序列：站立 → 抬手 → 举高 → 最高张开 → 落回 → 站立。 */
    private static final String[] SEQ_WAVE = {"front", "waveD", "wave1", "wave2", "wave1", "waveD", "front"};
    /** 鞠躬序列：站立 → 微躬 → 深躬 → 微躬 → 站立。 */

    /** 挥手各帧的时刻（起手慢、上扬快、落回慢，节奏才不僵）。 */
    private static final long[] T_WAVE = {0L, 110L, 240L, 370L, 620L, 790L, 980L};
    /** 鞠躬各帧的时刻。 */

    /** 半透明档：跟宠物系统同一个开关、同一个值（Pet.applyPrefs 里也是 0.55）。 */
    private static final float DIM = 0.55f;

    private static final int S_IDLE = 0;
    private static final int S_WAVE = 1;      // 只剩一个动作：打招呼（挥手）

    private static final String[] NEED = {"front", "waveD", "wave1", "wave2", "wave3", "bowMid", "bow",
            "left", "back", "right"};

    /** 2.30.357：开场第一句 —— 报名字，说清楚是这软件的 AI 助手。 */
    private static final String[] HELLO = {
            "我是小G，AI 助手",
            "小G 报到，有事喊我",
            "我是小G，软件的 AI 助手",
            "小G 在，我管搜和下载",
    };

    /** 2.30.357：跟完第一句之后的暖心话，随机挑一条。 */
    private static final String[] WARM = {
            "别熬太晚，早点睡",
            "下载我盯着呢",
            "天冷，多穿一件",
            "找不到就问我",
            "卡住就歇一会儿",
            "咖啡凉了换一杯",
            "累了就放下手机",
            "亮度调低点，护眼",
            "新版本我看过了",
            "有事随时喊，我不睡",
            "慢慢来，不差几分钟",
            "下完记得验一遍",
            "眼睛离远一点",
            "忙完给自己半小时",
            "弄坏了重来就行",
            "困就睡，下载不跑",
            "手别一直攥着手机",
            "想问就问，不嫌烦",
            "一天一点也算进度",
            "有事没事点我一下",
            "别一口气装十个",
            "饭点到了，先吃饭",
            "外面风大，围巾带上",
            "我在这儿，不用急",
            "这会儿也别硬撑",
            "东西多了容易乱，慢慢挑",
            "刚才那步没成，再来一次",
    };

    /** 小G 默认站哪：屏幕右侧（0.94），底栏设置那一侧上方。 */
    private static final float HOME_X = 0.94f;
    private static final String HOME_KEY = "ai_home";
    private static final String HOME_V2 = "right";

    /** 隔一阵子没人理，自己嘟囔一句暖心话（不做动作，只说话）。 */
    private static final long IDLE_SAY_MS = 26000L;

    private final Activity act;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final RectF dst = new RectF();
    private final Path path = new Path();
    private final HashMap<String, Bitmap> frames = new HashMap<String, Bitmap>();

    private long born = 0;
    private long lastT = 0;
    private long nextSayAt = 0;
    private long actStart = 0;
    private long sayUntil = 0;
    private long alphaAt = 0;
    private String say = null;
    private String nextSay = null;        // 排队的第二句（介绍完接暖心话）
    private static long lastGreetAt = 0;  // 跨实例：换 Activity 也共用一次冷却
    private static final long GREET_GAP_MS = 75000L;
    private float phase = 0f;
    private float modelAlpha = 1f;
    private boolean running = false;
    private boolean held = false;
    private int st = S_IDLE;

    private int accent;
    private int bubbleBg, bubbleText;

    public AiModel(Activity a) {
        super(a);
        this.act = a;
        setClickable(true);
        setFocusable(false);
        accent = Theme.accent(a);
        // 2.30.169：真正的元凶在这儿。166/167/168 三版全改在 Pet.java 上 ——
        // 屏幕上说话的那只小G是这个悬浮手办 AiModel（FloatHub 挂的），跟 Pet 挂件是两个类。
        // 原来这里 92% 白底 + textSecondary（深色下 values-night 是 #D9FFFFFF，85% 白）
        // → 白底配 85% 白字，怎么都看不清。改成固定深墨底 + 纯白字：
        // 不判 isDark、不读 text_primary，主题变了也只影响那 20% 强调色染色。
        bubbleBg = Ui.alphaOver(0xFF10151A, Theme.accent(a), 0.20f);
        bubbleText = 0xFFFFFFFF;
        bp.setFilterBitmap(true);
        bp.setTextAlign(Paint.Align.CENTER);
        p.setFilterBitmap(true);
        moveHomeOnce();     // 2.30.359：上版被挪到左边，装这版清一次，回右侧
        load();
    }

    /** 2.30.447：小G 手办皮肤库 —— 默认 maid，其余 5 套素材在 assets/models/<key>/。 */
    public static final String[] MODEL_KEYS = {"maid", "shiro", "momo", "kuro", "kin", "sora",
            "miko", "luna", "cyber", "hana", "midori",
            "butler", "knight", "ninja", "gakuen", "wuxia"};
    public static final String[] MODEL_NAMES = {"原版小G", "白羽", "桃桃", "黑猫", "金穗", "苍蓝",
            "绯月", "紫苑", "霓虹", "糖棠", "森语",
            "墨执", "银骑", "疾影", "青衿", "龙渊"};
    public static final String[] MODEL_DESCS = {
            "经典银发蓝瞳，蓝白女仆装",
            "白发蓝眼，浅蓝女仆装",
            "粉色双马尾，粉白女仆装",
            "黑短发猫耳，黑白女仆装",
            "金色长发绿眼，奶黄女仆装",
            "蓝色短发，深蓝女仆装",
            "棕黑长发红瞳，红白巫女风",
            "紫发紫瞳，尖顶星星魔女帽",
            "银灰挑染青，赛博机能风",
            "橙色双丸子头，红金中华风",
            "绿发精灵耳，白绿花瓣裙",
            "黑短发金瞳，黑燕尾执事装",
            "金发蓝瞳，银甲蓝披风骑士",
            "深蓝刺猬头红瞳，忍者装红围巾",
            "棕发绿瞳，针织背心学院风",
            "黑长发高马尾红瞳，黑红武侠装"
    };
    private static final String MODEL_KEY = "ai_model";
    private static final String DEFAULT_MODEL = "maid";

    /** 当前选的小G 手办模型 key，缺省/未知回退原版 maid。 */
    public static String modelKey(Context c) {
        try {
            String k = sp(c).getString(MODEL_KEY, DEFAULT_MODEL);
            for (String m : MODEL_KEYS) if (m.equals(k)) return k;
        } catch (Throwable ignored) {
        }
        return DEFAULT_MODEL;
    }

    public static String modelName(String key) {
        for (int i = 0; i < MODEL_KEYS.length; i++) {
            if (MODEL_KEYS[i].equals(key)) return MODEL_NAMES[i];
        }
        return MODEL_NAMES[0];
    }

    public static void setModelKey(Context c, String key) {
        String use = DEFAULT_MODEL;
        for (String m : MODEL_KEYS) if (m.equals(key)) use = m;
        sp(c).edit().putString(MODEL_KEY, use).apply();
    }

    /** 切换皮肤后让窗口里挂着的小G 立即重载素材，不用杀进程。 */
    public static void reloadIn(Activity a) {
        try {
            if (a == null || !(a.getWindow().getDecorView() instanceof ViewGroup)) return;
            View v = ((ViewGroup) a.getWindow().getDecorView()).findViewWithTag("floatAi");
            if (v instanceof AiModel) {
                AiModel m = (AiModel) v;
                m.load();
                m.say = null;
                m.nextSay = null;
                m.sayUntil = 0L;
                m.invalidate();
            }
        } catch (Throwable ignored) {
        }
    }

    private void load() {
        frames.clear();
        String key = modelKey(act);
        for (String n : NEED) {
            Bitmap b = asset("models/" + key + "/" + n + ".png");
            if (b == null && !DEFAULT_MODEL.equals(key)) {
                b = asset("models/" + DEFAULT_MODEL + "/" + n + ".png");
            }
            if (b != null) frames.put(n, b);
        }
    }

    private Bitmap asset(String path) {
        InputStream in = null;
        try {
            in = getContext().getAssets().open(path);
            return BitmapFactory.decodeStream(in);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private Bitmap fr(String n) {
        Bitmap b = frames.get(n);
        if (b == null) b = frames.get("front");
        return b;
    }

    /**
     * 2.30.359：只迁一次 —— 2.30.358 把默认位挪到了左边，位置记在 {@code ai_x / ai_y} 里。
     * 装这版先把旧坐标清掉，让小G 回到右侧原位；之后再拖照旧记，不会再迁。
     */
    private void moveHomeOnce() {
        try {
            SharedPreferences s = sp(act);
            if (HOME_V2.equals(s.getString(HOME_KEY, ""))) return;
            s.edit().remove("ai_x").remove("ai_y").putString(HOME_KEY, HOME_V2).apply();
        } catch (Throwable ignored) {
        }
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 默认摆位：贴右边、导航胶囊上方一列，跟原来那颗球共用位置记忆（ai_x / ai_y）。 */
    public FrameLayout.LayoutParams lpFor(final android.view.ViewGroup decor) {
        int w = Ui.dp(act, 78);
        int h = Ui.dp(act, 118);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = Gravity.TOP | Gravity.START;
        int dw = decor.getWidth();
        int dh = decor.getHeight();
        if (dw <= 0 || dh <= 0) {
            dw = act.getResources().getDisplayMetrics().widthPixels;
            dh = Ui.usableHeight(act);
        }
        float rx = sp(act).getFloat("ai_x", HOME_X);
        lp.leftMargin = clamp((int) (rx * (dw - w)), 0, Math.max(0, dw - w));
        if (sp(act).contains("ai_y")) {
            lp.topMargin = clamp((int) (sp(act).getFloat("ai_y", 0.8f) * (dh - h)),
                    0, Math.max(0, dh - h));
        } else {
            lp.topMargin = clamp(dh - h - Ui.dp(act, 150), 0, Math.max(0, dh - h));
        }
        lp.setMargins(lp.leftMargin, lp.topMargin, 0, 0);
        return lp;
    }

    /**
     * 2.30.357：打招呼 —— 挥手 + 两句台词（先报「我是小G，这软件的 AI 助手」，再跟一句暖心话）。
     *
     * <p>入口有三处：自己刚挂上去（onAttachedToWindow）、每次回到 Activity（FloatHub 调）、
     * 用户轻点一下。75 秒内只打一次，来回切页面不会念个没完。
     */
    public void greet() {
        long t = android.os.SystemClock.uptimeMillis();
        if (t - lastGreetAt < GREET_GAP_MS) return;
        lastGreetAt = t;
        st = S_WAVE;
        actStart = t;
        say = HELLO[(int) (Math.random() * HELLO.length)];
        nextSay = WARM[(int) (Math.random() * WARM.length)];
        sayUntil = t + 3000L;
        nextSayAt = t + IDLE_SAY_MS;
        postInvalidateOnAnimation();
    }

    /** 外部拿不到实例时的入口：在当前窗口里找到那只小G 让它打招呼。 */
    public static void greetIn(Activity a) {
        try {
            if (a == null || !(a.getWindow().getDecorView() instanceof ViewGroup)) return;
            View v = ((ViewGroup) a.getWindow().getDecorView()).findViewWithTag("floatAi");
            if (v instanceof AiModel) ((AiModel) v).greet();
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        long t = android.os.SystemClock.uptimeMillis();
        running = true;
        lastT = t;
        born = t;
        alphaAt = 0;
        born = t;
        say = null;
        nextSay = null;
        sayUntil = 0;
        nextSayAt = t + IDLE_SAY_MS;
        greet();                  // 2.30.357：一露面先打招呼（介绍 + 一句暖心话）
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (frames.isEmpty()) return;

        long t = android.os.SystemClock.uptimeMillis();
        float dt = lastT == 0 ? 0f : Math.min(0.05f, (t - lastT) / 1000f);
        lastT = t;
        phase += dt * 1.6f;

        // 半透明：跟设置里的「半透明」开关走，跟宠物同一个键，改了立刻生效
        if (t - alphaAt > 400L) {
            alphaAt = t;
            modelAlpha = Prefs.petAlpha(act) ? DIM : 1f;
        }

        // ---------- 2.30.357：只剩打招呼这一个动作
        if (held && st != S_IDLE) {
            st = S_IDLE;                       // 一按住就停
        } else if (st != S_IDLE && t - actStart > T_WAVE[T_WAVE.length - 1] + 260) {
            st = S_IDLE;
        }

        // ---------- 台词队列：第一句介绍，第二句暖心话，播完切下一条
        if (say != null && t >= sayUntil) {
            say = nextSay;
            nextSay = null;
            sayUntil = say == null ? 0L : t + 2800L;
        }
        // 闲下来一阵子没人碰，自己冒一句暖心话（不做动作）
        if (!held && st == S_IDLE && say == null && t > nextSayAt) {
            say = WARM[(int) (Math.random() * WARM.length)];
            sayUntil = t + 2600L;
            nextSayAt = t + IDLE_SAY_MS;
        }

        // ---------- 取帧：只有挥手序列，其它时候站着
        Bitmap now;
        float u = 0f;
        if (st == S_WAVE) {
            long el = Math.max(0L, t - actStart);
            int idx = 0;
            for (int i2 = 0; i2 < T_WAVE.length; i2++) {
                if (el >= T_WAVE[i2]) idx = i2;
            }
            now = fr(SEQ_WAVE[Math.min(idx, SEQ_WAVE.length - 1)]);
            u = Math.min(1f, el / (float) Math.max(1L, T_WAVE[T_WAVE.length - 1]));
        } else {
            now = fr("front");
        }
        if (now == null) return;

        // ---------- 布局：上面留气泡区，下面是模型
        float areaTop = Ui.dp(getContext(), 26);
        float groundY = h - Ui.dp(getContext(), 5);
        float bob = (float) Math.sin(phase) * Ui.dp(getContext(), 1.1f);
        float tilt = (float) Math.sin(phase * 0.65f) * 1.3f;
        float sway = (float) Math.sin(phase * 0.65f) * Ui.dp(getContext(), 0.7f);

        // 打招呼时带一点左右晃；别的动作都删了，站姿只走呼吸
        float aDx = 0f, aDy = 0f, aRot = 0f, aSx = 1f, aSy = 1f;
        if (st == S_WAVE) {
            aRot = (float) Math.sin(u * Math.PI * 2) * 4.5f;
            aDx = (float) Math.sin(u * Math.PI * 2) * Ui.dp(getContext(), 2.2f);
            tilt -= 1.8f;
        }

        float mh = groundY - areaTop - Ui.dp(getContext(), 2) - bob;
        if (mh <= 0) return;
        float cx = w * 0.5f;

        // 脚下一小块投影：模型要"立得住"，半透明时一起淡
        float pw = w * 0.44f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.withAlpha(accent, (int) (0x30 * modelAlpha)));
        r.set(cx - pw / 2f, groundY - Ui.dp(getContext(), 3), cx + pw / 2f, groundY + Ui.dp(getContext(), 2));
        cv.drawOval(r, p);

        float asp = now.getHeight() > 0 ? (float) now.getWidth() / (float) now.getHeight() : 0.61f;
        float mw = Math.min(w * 0.98f, mh * asp);
        dst.set(cx - mw / 2f, groundY - mh, cx + mw / 2f, groundY);

        // 入场：0.86 → 1.0
        float grow = Math.min(1f, (t - born) / 260f);
        if (grow < 1f) {
            float s = 0.86f + 0.14f * grow;
            dst.set(cx - mw * s / 2f, groundY - mh * s, cx + mw * s / 2f, groundY);
        }

        cv.save();
        // 先按动作缩放 / 旋转（pivot 都在脚底），再叠呼吸的位移
        if (aSx != 1f || aSy != 1f) cv.scale(aSx, aSy, cx, groundY);
        float rotAll = tilt + aRot;
        if (rotAll != 0f) cv.rotate(rotAll, cx, groundY);
        float dxAll = sway + aDx;
        if (dxAll != 0f) cv.translate(dxAll, 0f);
        if (aDy != 0f) cv.translate(0f, aDy);

        int solid = (int) (255 * modelAlpha);
        p.setAlpha(solid);
        cv.drawBitmap(now, null, dst, p);
        p.setAlpha(255);
        cv.restore();

        // ---------- 头顶气泡：动作名或打招呼
        if (say != null && t < sayUntil) {
            float a = Math.min(1f, (sayUntil - t) / 300f);
            drawBubble(cv, say, cx, dst.top - Ui.dp(getContext(), 2), a);
        }

        if (running) postInvalidateOnAnimation();
    }

    /** 头顶胶囊气泡：自适应宽度、不出 View、尾巴朝下指着脑袋。 */
    private void drawBubble(Canvas cv, String text, float cx, float baseY, float alpha) {
        float padH = Ui.dp(getContext(), 7);
        float bh = Ui.dp(getContext(), 19);
        bp.setTextSize(Ui.dp(getContext(), 9.5f));
        float tw = bp.measureText(text);
        float maxW = getWidth() - Ui.dp(getContext(), 8);
        while (tw + padH * 2 > maxW && bp.getTextSize() > Ui.dp(getContext(), 7.5f)) {
            bp.setTextSize(bp.getTextSize() * 0.9f);
            tw = bp.measureText(text);
        }
        float bw = Math.min(maxW, tw + padH * 2);
        float bx = Math.max(Ui.dp(getContext(), 3),
                Math.min(cx - bw / 2f, getWidth() - Ui.dp(getContext(), 3) - bw));
        float by = Math.max(Ui.dp(getContext(), 1), baseY - bh - Ui.dp(getContext(), 3));

        p.setStyle(Paint.Style.FILL);
        p.setColor((bubbleBg & 0x00FFFFFF) | ((int) (alpha * 240) << 24));
        r.set(bx, by, bx + bw, by + bh);
        cv.drawRoundRect(r, bh / 2.2f, bh / 2.2f, p);

        path.reset();
        path.moveTo(cx - Ui.dp(getContext(), 3), by + bh);
        path.lineTo(cx + Ui.dp(getContext(), 1), by + bh + Ui.dp(getContext(), 4));
        path.lineTo(cx + Ui.dp(getContext(), 4), by + bh);
        path.close();
        cv.drawPath(path, p);

        bp.setColor((bubbleText & 0x00FFFFFF) | ((int) (alpha * 255) << 24));
        float ty = by + bh / 2f - (bp.descent() + bp.ascent()) / 2f;
        cv.drawText(text, bx + bw / 2f, ty, bp);
    }

    // ---------------- 触摸：拖动 / 轻点

    private float downRawX, downRawY;
    private int downL, downT;
    private boolean moved;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        if (lp == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = e.getRawX();
                downRawY = e.getRawY();
                downL = lp.leftMargin;
                downT = lp.topMargin;
                moved = false;
                held = true;
                Anim.press(this, 0.94f);
                return true;
            case MotionEvent.ACTION_MOVE: {
                int dx = (int) (e.getRawX() - downRawX);
                int dy = (int) (e.getRawY() - downRawY);
                if (Math.abs(dx) > Ui.dp(getContext(), 6) || Math.abs(dy) > Ui.dp(getContext(), 6)) moved = true;
                if (moved) {
                    View parent = (View) getParent();
                    int pw = parent != null ? parent.getWidth() : getResources().getDisplayMetrics().widthPixels;
                    int ph = parent != null ? parent.getHeight() : Ui.usableHeight(act);
                    lp.leftMargin = clamp(downL + dx, 0, Math.max(0, pw - getWidth()));
                    lp.topMargin = clamp(downT + dy, 0, Math.max(0, ph - getHeight()));
                    setLayoutParams(lp);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                held = false;
                Anim.press(this, 1f);
                if (!moved && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    // 点一下先抬手打个招呼（冷却有点长时不重复），再开窗
                    if (android.os.SystemClock.uptimeMillis() - lastGreetAt > 15000L) greet();
                    try {
                        AiSheet.open(act);
                    } catch (Throwable ignored) {
                    }
                } else if (moved) {
                    View parent = (View) getParent();
                    int pw = parent != null ? parent.getWidth() : getResources().getDisplayMetrics().widthPixels;
                    int ph = parent != null ? parent.getHeight() : Ui.usableHeight(act);
                    float rx = (pw - getWidth()) > 0 ? lp.leftMargin / (float) (pw - getWidth()) : 0f;
                    float ry = (ph - getHeight()) > 0 ? lp.topMargin / (float) (ph - getHeight()) : 0f;
                    sp(act).edit().putFloat("ai_x", Math.max(0f, Math.min(1f, rx)))
                            .putFloat("ai_y", Math.max(0f, Math.min(1f, ry))).apply();
                }
                return true;
        }
        return super.onTouchEvent(e);
    }
}
