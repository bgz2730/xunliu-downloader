package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.30.63：首页公告条的多公告轮播卡。
 *
 * 一张卡装 N 条公告，每 5.5 秒自动翻一条：
 *   旧内容向左滑走（alpha 1→0，x 0→-14dp，170ms）
 *   新内容从右侧滑入（alpha 0→1，x 14dp→0，260ms）
 * 右侧有「2/3」计数，下面一条 28dp 宽进度细线，5.5 秒线性跑满，跑完切下一条。
 *
 * 只有一条公告时不启动定时器，就是一张静态卡（和单条时视觉一样）。
 * 点卡 = 打开当前这条详情；长按 = 立刻重拉公告（交给 Activity 回调）。
 */
public class NoticeCarousel extends LinearLayout {

    public interface OnOpen {
        void open(Notice.Item it, int index, int total);
    }

    public interface OnRefresh {
        void refresh();
    }

    private static final long DWELL = 5500L;

    private final List<Notice.Item> items = new ArrayList<Notice.Item>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int index = 0;
    private boolean ticking = false;
    private boolean animating = false;

    /** 内容整体容器：切换时对它做位移+透明度动画。 */
    private LinearLayout page;
    private View stripe;
    private TextView title;
    private TextView body;
    private TextView counter;
    private View progress;
    private TextView more;
    private android.animation.ValueAnimator progAnim;
    private View pageTag;

    private OnOpen onOpen;
    private OnRefresh onRefresh;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (items.size() <= 1) return;
            flipTo((index + 1) % items.size());
            handler.postDelayed(this, DWELL);
        }
    };

    public NoticeCarousel(Context c) {
        this(c, null);
    }

    public NoticeCarousel(Context c, AttributeSet a) {
        super(c, a);
        build();
    }

    // ==================== 搭壳 ====================

    private int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    private void build() {
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(12), dp(10), dp(12), dp(10));
        setBackground(Ui.subtle(getContext(), 16f));

        // 左竖条：按当前那条的级别换色
        stripe = new View(getContext());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT);
        slp.rightMargin = dp(10);
        addView(stripe, slp);

        // 内容页（标题 + 正文 + 进度线）
        page = new LinearLayout(getContext());
        page.setOrientation(VERTICAL);
        page.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        title = new TextView(getContext());
        title.setTextSize(14f);
        title.setIncludeFontPadding(false);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Ui.col(getContext(), R.color.ink_brand));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        body = new TextView(getContext());
        body.setTextSize(12f);
        body.setIncludeFontPadding(false);
        body.setMaxLines(1);
        body.setEllipsize(TextUtils.TruncateAt.END);
        body.setTextColor(Ui.textSecondary(getContext()));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(3);
        page.addView(body, blp);

        // 进度细线：只有 2dp 高，跑完就换下一条。单条公告时隐藏
        LinearLayout track = new LinearLayout(getContext());
        track.setOrientation(HORIZONTAL);
        track.setBackground(Ui.solid(getContext(), 1f, 0x223B7BF6));
        progress = new View(getContext());
        progress.setBackground(Ui.solid(getContext(), 1f, 0xFF3B7BF6));
        track.addView(progress, new LinearLayout.LayoutParams(0, dp(2), 1f));
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(dp(46), dp(2));
        trackLp.topMargin = dp(7);
        page.addView(track, trackLp);
        pageTag = track;

        addView(page);

        // 右侧：计数 + 「查看」
        LinearLayout side = new LinearLayout(getContext());
        side.setOrientation(VERTICAL);
        side.setGravity(Gravity.CENTER_HORIZONTAL);

        counter = new TextView(getContext());
        counter.setTextSize(10.5f);
        counter.setIncludeFontPadding(false);
        counter.setTextColor(Ui.textTertiary(getContext()));
        counter.setGravity(Gravity.CENTER);
        side.addView(counter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        more = new TextView(getContext());
        more.setText("查看");
        more.setTextSize(12.5f);
        more.setIncludeFontPadding(false);
        more.setTextColor(Ui.textTertiary(getContext()));
        more.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(2);
        side.addView(more, mlp);

        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sideLp.leftMargin = dp(8);
        addView(side, sideLp);

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (items.isEmpty() || onOpen == null) return;
                onOpen.open(items.get(index), index, items.size());
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (onRefresh != null) onRefresh.refresh();
                return true;
            }
        });
        Anim.press(this, 0.985f);
    }

    // ==================== 数据 ====================

    public void setOnOpen(OnOpen l) {
        onOpen = l;
    }

    public void setOnRefresh(OnRefresh l) {
        onRefresh = l;
    }

    /** 喂数据。数量或 id 序列没变就不动当前帧，避免打断正在跑的轮播。 */
    public void setItems(List<Notice.Item> list) {
        if (list == null || list.isEmpty()) return;
        String a = sigOf(items), b = sigOf(list);
        items.clear();
        items.addAll(list);
        if (a.equals(b)) {
            bind();
            return;
        }
        if (index >= items.size()) index = 0;
        bind();
        restartTick();
    }

    private static String sigOf(List<Notice.Item> l) {
        StringBuilder sb = new StringBuilder();
        for (Notice.Item it : l) sb.append(it.id).append('|');
        return sb.toString();
    }

    private void restartTick() {
        handler.removeCallbacks(tick);
        ticking = false;
        if (items.size() > 1) {
            ticking = true;
            handler.postDelayed(tick, DWELL);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (items.size() > 1 && !ticking) {
            ticking = true;
            handler.postDelayed(tick, DWELL);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        ticking = false;
        super.onDetachedFromWindow();
    }

    /** 直接跳到某一条（不带动画），给首次绑定用。 */
    private void bind() {
        if (items.isEmpty()) return;
        final Notice.Item it = items.get(index);
        title.setText(it.title);
        String line = oneLine(it.body);
        body.setText(line);
        body.setVisibility(line.isEmpty() ? GONE : VISIBLE);
        int lc = levelOf(it);
        stripe.setBackground(Ui.gradient(getContext(), 2f, lc, withAlpha(lc, 0x00)));
        if (pageTag != null) {
            ((View) pageTag).setBackground(Ui.solid(getContext(), 1f, withAlpha(lc, 0x22)));
            progress.setBackground(Ui.solid(getContext(), 1f, lc));
        }
        counter.setText(items.size() > 1 ? (index + 1) + "/" + items.size() : "");
        counter.setVisibility(items.size() > 1 ? VISIBLE : GONE);
        if (progress != null && progress.getParent() != null) {
            ((View) progress.getParent()).setVisibility(items.size() > 1 ? VISIBLE : GONE);
        }
        startProgress();
    }

    /**
     * 换下一条，带交叉动画：整页先左滑淡出，再改成新内容从右侧淡入。
     * 动画期间屏蔽重复触发，避免快速连点把两段动画叠成残影。
     */
    private void flipTo(final int next) {
        if (animating || items.size() <= 1 || next == index) return;
        animating = true;
        final float out = dp(14);

        page.animate().cancel();
        page.animate()
                .alpha(0f)
                .translationX(-out)
                .setDuration(170L)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        index = next;
                        bind();
                        page.setTranslationX(out);
                        page.setAlpha(0f);
                        startProgress();
                        page.animate()
                                .alpha(1f)
                                .translationX(0f)
                                .setDuration(260L)
                                .withEndAction(new Runnable() {
                                    @Override
                                    public void run() {
                                        animating = false;
                                    }
                                })
                                .start();
                    }
                })
                .start();
    }

    /** 进度线：宽度从 0 长到 100%，时长跟停留时间对齐；换内容时重置。 */
    private void startProgress() {
        if (progress == null || progress.getParent() == null) return;
        if (items.size() <= 1) return;
        View track = (View) progress.getParent();
        final int full = track.getWidth();
        if (full <= 0) {
            // 首帧还没量完宽度，等布局跑完再来一次
            track.post(new Runnable() {
                @Override
                public void run() {
                    startProgress();
                }
            });
            return;
        }
        if (progAnim != null) progAnim.cancel();
        // 改宽度而不是 scaleX：weight 布局里 scaleX 会把细线的圆角拉扁
        progAnim = android.animation.ValueAnimator.ofInt(0, full);
        progAnim.setDuration(DWELL);
        progAnim.setInterpolator(new android.view.animation.LinearInterpolator());
        progAnim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(android.animation.ValueAnimator a) {
                ViewGroup.LayoutParams p = progress.getLayoutParams();
                p.width = (Integer) a.getAnimatedValue();
                progress.setLayoutParams(p);
            }
        });
        progAnim.start();
    }

    private int levelOf(Notice.Item it) {
        if (it != null && Notice.LEVEL_URGENT.equals(it.level)) return 0xFFE5484D;
        if (it != null && Notice.LEVEL_WARN.equals(it.level)) return 0xFFF0A020;
        return Ui.col(getContext(), R.color.accent);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /** 正文压成一行给横幅用：换行变空格、连续空白合一，超 60 字截断。 */
    private static String oneLine(String body) {
        if (body == null) return "";
        String s = body.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }
}
