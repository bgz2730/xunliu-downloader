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
        // 2.30.201：公告从「标题一行 + 正文一行 + 进度线」的两行大卡压成单行细条。
        // padding 20dp -> 10dp，内容改横向，整体高度 76dp -> 约 40dp。
        // 2.30.213：照方案D 的说明条 —— 30dp 级细条、10dp 圆角、左右 10dp、11sp
        setPadding(dp(10), dp(6), dp(10), dp(6));
        setBackground(Ui.subtle(getContext(), 10f));

        // 左竖条：按当前那条的级别换色
        stripe = new View(getContext());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT);
        slp.rightMargin = dp(9);
        addView(stripe, slp);

        // 内容页：单行（标题 + 正文并排 + 行尾小进度线）
        page = new LinearLayout(getContext());
        page.setOrientation(HORIZONTAL);
        page.setGravity(Gravity.CENTER_VERTICAL);
        page.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        title = new TextView(getContext());
        title.setTextSize(11f);
        title.setIncludeFontPadding(false);
        title.setMaxLines(1);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Ui.col(getContext(), R.color.ink_brand));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        body = new TextView(getContext());
        body.setTextSize(11f);
        body.setIncludeFontPadding(false);
        body.setMaxLines(1);
        body.setSingleLine(true);
        body.setEllipsize(TextUtils.TruncateAt.END);
        body.setTextColor(Ui.textSecondary(getContext()));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp.leftMargin = dp(7);
        page.addView(body, blp);

        // 进度细线：只有 2dp 高，跑完就换下一条。单条公告时隐藏
        LinearLayout track = new LinearLayout(getContext());
        track.setOrientation(HORIZONTAL);
        track.setBackground(Ui.solid(getContext(), 1f, 0x223B7BF6));
        progress = new View(getContext());
        progress.setBackground(Ui.solid(getContext(), 1f, 0xFF3B7BF6));
        track.addView(progress, new LinearLayout.LayoutParams(0, dp(2), 1f));
        // 2.30.201：单行结构下这条缩成行尾一小段，46dp -> 20dp，不再独占一行
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(dp(20), dp(2));
        trackLp.leftMargin = dp(8);
        page.addView(track, trackLp);
        pageTag = track;

        addView(page);

        // 右侧：计数 + 「查看」（2.30.201：两行改一行，跟正文同一基线）
        LinearLayout side = new LinearLayout(getContext());
        side.setOrientation(HORIZONTAL);
        side.setGravity(Gravity.CENTER_VERTICAL);

        counter = new TextView(getContext());
        counter.setTextSize(10f);
        counter.setIncludeFontPadding(false);
        counter.setTextColor(Ui.textTertiary(getContext()));
        counter.setGravity(Gravity.CENTER);
        side.addView(counter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        more = new TextView(getContext());
        more.setText("查看");
        more.setTextSize(11f);
        more.setIncludeFontPadding(false);
        // 2.30.213：方案D 的「查看」是粉粗字，不是灰字
        more.setTextColor(Theme.accentDeep(getContext()));
        more.setTypeface(Typeface.DEFAULT_BOLD);
        more.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = dp(6);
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
        int lc = levelOf(it);
        // 2.30.207：口径反过来 —— info 级（「软件介绍」这种）只留标题这一截，正文收起来，
        // 点一下才展开。原来是把标题藏了、正文挤一行截断，一整条读下来是半句话。
        // warn / urgent 还是要正文，故障信息不能只留标题。
        boolean info = Notice.LEVEL_INFO.equals(it.level);
        body.setVisibility(info || line.isEmpty() ? GONE : VISIBLE);
        title.setVisibility(VISIBLE);
        stripe.setBackground(Ui.solid(getContext(), 1.5f, lc));   // 2.30.212：渐变竖条改实心，边界干净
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
