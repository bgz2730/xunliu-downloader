package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 全局自动翻译（2.30.51）：列表/卡片里的英文描述、更新说明，进来就自动转中文。
 *
 * <p>为什么单独一层而不是各处直接调 {@link Tr}：
 * <ul>
 *   <li>列表一次画十几行，逐行翻译就是十几个请求 —— 这里把原文攒成小批，250ms 一批最多 8 条，
 *       并且同一条原文只入队一次（去重靠 {@link #WANT}）；</li>
 *   <li>行 View 会被 RecyclerView 复用，回包时必须核对「这个 TextView 现在要的还是不是这条原文」，
 *       否则会把上一行的译文写到这一行（{@link #EXPECT} 就是干这个的）；</li>
 *   <li>已经是中文、或以凭据形态（token/key）出现的段直接不翻，原文照留。</li>
 * </ul>
 * 开关是设置里的「全局自动翻译」，默认开；关掉后所有 {@link #into} 立刻退回原文。
 */
public final class AutoTr {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> WANT = new LinkedHashSet<>();
    private static final Map<String, String> DONE = new HashMap<>();
    private static final WeakHashMap<View, String> EXPECT = new WeakHashMap<>();
    private static Context appCtx;
    private static boolean pumping;

    private AutoTr() {
    }

    public static boolean enabled(Context c) {
        try {
            return Prefs.autoTr(c);
        } catch (Throwable e) {
            return true;
        }
    }

    /**
     * 把一个 TextView 接到自动翻译上：先立刻显示原文（不闪空行），译文回来再原地替换。
     * 关掉开关时就是纯 setText，行为跟以前完全一样。
     */
    public static void into(final Context c, final TextView tv, final String src) {
        if (tv == null) return;
        final String s = src == null ? "" : src;
        if (appCtx == null && c != null) appCtx = c.getApplicationContext();
        if (!enabled(c) || s.trim().isEmpty() || Tr.isChinese(s) || Tr.looksLikeCredential(s)) {
            EXPECT.remove(tv);
            tv.setText(s);
            return;
        }
        String hit = DONE.get(s);
        if (hit != null) {
            EXPECT.remove(tv);
            tv.setText(hit);
            return;
        }
        EXPECT.put(tv, s);
        tv.setText(s);
        enqueue(s);
    }

    /**
     * 2.30.163：预翻译入口（照 GitApps 1.8 的
     * `preloaded card descriptions are translated ahead at low priority`）。
     *
     * <p>和 {@link #into} 的区别：into 是「这个 TextView 要显示这句」，一屏一屏地翻；
     * 这里是「这批卡片的描述先翻好放着」，等用户滚到那儿直接命中 {@code DONE}，不再等网络。
     * 走同一个 pump 队列，所以天然是低优先级、串行、去重，不会跟正在显示的翻译抢。
     */
    public static void prewarm(Context c, String s) {
        if (s == null) return;
        String v = s.trim();
        if (v.isEmpty() || v.length() < 6) return;        // 太短的多半是「v1.2.3」这种，翻了也是它
        if (appCtx == null && c != null) appCtx = c.getApplicationContext();
        if (!enabled(c) || Tr.isChinese(v) || Tr.looksLikeCredential(v)) return;
        if (DONE.containsKey(v)) return;
        enqueue(v);
    }

    /** 批量预热（首屏卡片描述一次灌进去，内部自己去重）。 */
    public static void prewarmAll(Context c, java.util.List<String> list, int cap) {
        if (list == null || list.isEmpty()) return;
        int n = 0;
        for (String s : list) {
            if (n >= cap) break;
            prewarm(c, s);
            n++;
        }
    }

    private static void enqueue(String s) {
        boolean added;
        synchronized (WANT) {
            added = WANT.add(s);
        }
        if (!added) return;
        if (pumping) return;
        pumping = true;
        MAIN.postDelayed(pump, 250);
    }

    private static final Runnable pump = new Runnable() {
        @Override
        public void run() {
            List<String> batch = new ArrayList<>();
            synchronized (WANT) {
                java.util.Iterator<String> it = WANT.iterator();
                while (it.hasNext() && batch.size() < 8) {
                    batch.add(it.next());
                    it.remove();
                }
            }
            if (batch.isEmpty()) {
                pumping = false;
                return;
            }
            final Context ctx = appCtx;
            Tr.lines(ctx, batch, new Tr.Cb() {
                @Override
                public void onLines(List<String> lines, boolean translated) {
                    if (!translated) return;
                    apply(batch, lines);
                }
            });
            // 还有剩的就接着排下一批（Tr 的请求本身在它自己的线程池里跑）
            boolean more;
            synchronized (WANT) {
                more = !WANT.isEmpty();
            }
            if (more) {
                MAIN.postDelayed(pump, 260);
            } else {
                pumping = false;
            }
        }
    };

    /** 回包上屏：只改「现在仍然要这条原文」的 View，复用行不会串内容。 */
    private static void apply(final List<String> src, final List<String> zh) {
        if (src == null || zh == null) return;
        final Map<String, String> pairs = new HashMap<>();
        for (int i = 0; i < src.size() && i < zh.size(); i++) {
            String a = src.get(i);
            String b = zh.get(i);
            if (a == null || b == null) continue;
            if (!b.equals(a)) {
                DONE.put(a, b);
                pairs.put(a, b);
            }
        }
        if (pairs.isEmpty()) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    for (Map.Entry<View, String> e : EXPECT.entrySet()) {
                        View v = e.getKey();
                        if (v == null) continue;
                        String want = e.getValue();
                        String got = pairs.get(want);
                        if (got != null && v instanceof TextView) {
                            ((TextView) v).setText(got);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 手动「译一下」用（详情页的按钮也走这条，保证口径一致）。 */
    public static void once(Context c, String src, Tr.One cb) {
        if (src == null || src.trim().isEmpty() || Tr.isChinese(src)) {
            if (cb != null) cb.onText("", "");
            return;
        }
        String hit = DONE.get(src);
        if (hit != null) {
            if (cb != null) cb.onText(hit, "缓存");
            return;
        }
        Tr.translateAsync(c, src, cb);
    }
}
