package com.xunliu.downloader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.CompoundButton;
import android.widget.Switch;

/**
 * 2.30.59：自绘开关。
 *
 * 为什么不用 SwitchCompat：
 *  1. 系统/AppCompat 的轨道高度、滑块比例跟字号挂钩，用户调大字体（fontScale 1.3+）时
 *     轨道会被顶高、滑块被裁，设置页整排高度跟着抖；
 *  2. 它只有「滑块平移」一种状态变化，没有颜色过渡、没有按压缩放，观感跟这套玻璃风格不搭。
 *
 * 这个 View 全部按 dp 自绘，跟字体缩放无关：
 *  - 轨道 46×26dp、滑块 20dp 圆（描边 1dp 半透明白），开=accent、关=#D8DEE9，颜色按进度插值；
 *  - 切换走 260ms：位移用 Overshoot(1.35) 轻弹一下，颜色用 Decelerate 先走完；
 *  - 支持点按与直接拖动滑块，拖动时跟手、松手按 0.5 阈值落定；
 *  - 对外的接口照 CompoundButton 来（setChecked / isChecked / setOnCheckedChangeListener），
 *    回调里给的是内部一个不进视图树的 Switch，调用方代码不用改签名。
 */
public class ToggleView extends View {

    private static final int W_DP = 44;
    private static final int H_DP = 25;
    private static final int GAP_DP = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();
    private android.graphics.Shader trackShader;
    private float shW = -1f, shH = -1f;
    private int shFrom = 0, shTo = 0;
    private final android.widget.CompoundButton host;

    private boolean on;
    private float p;              // 0=关 1=开
    private float press;          // 0=未按 1=按住
    private ValueAnimator anim;
    private CompoundButton.OnCheckedChangeListener listener;

    private boolean touching;
    private float downX;
    private boolean downOn;       // 按下那一刻的状态，用于点按判定

    public ToggleView(Context c) {
        super(c);
        // 2.30.316：滑块的 2dp 柔和投影靠 setShadowLayer 画，而硬件层只支持文字阴影 ——
        // 不换软件层的话那颗圆的阴影在真机上根本不出现（设计稿有、屏幕没有）。
        // 这块只有 56×32dp，走软件层代价可以忽略。
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        // 回调载体：只为了让调用方拿到的还是 CompoundButton
        host = new Switch(c);
        host.setChecked(false);
        // 默认不自己吃点击：设置页是「整行可点、开关只做展示」，跟原来 setClickable(false) 的口径一致
        setClickable(false);
        setFocusable(false);
        setContentDescription("");
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ==== 对外接口（对齐 CompoundButton 语义）====

    public CompoundButton host() {
        return host;
    }

    public boolean isChecked() {
        return on;
    }

    /** 程序设置：只改外观，不回调（跟原 SwitchCompat 的调用约定保持一致） */
    public void setChecked(boolean checked) {
        if (on == checked) {
            // 同值再设一遍不要把正在跑的动画打断成突跳
            if (anim == null || !anim.isRunning()) p = checked ? 1f : 0f;
            invalidate();
            return;
        }
        on = checked;
        host.setChecked(checked);
        animateTo(checked ? 1f : 0f);
    }

    /** 用户操作后要通知的地方 */
    public void setOnCheckedChangeListener(CompoundButton.OnCheckedChangeListener l) {
        listener = l;
    }

    private void userSet(boolean checked) {
        if (on == checked) {
            animateTo(checked ? 1f : 0f);
            return;
        }
        on = checked;
        host.setChecked(checked);
        animateTo(checked ? 1f : 0f);
        if (listener != null) listener.onCheckedChanged(host, checked);
    }

    private void animateTo(float target) {
        if (anim != null) anim.cancel();
        final float from = p;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(260);
        anim.setInterpolator(new DecelerateInterpolator(1.6f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = (float) a.getAnimatedValue();
                float eased = 1f - (1f - f) * (1f - f);
                p = from + (target - from) * eased;
                // 只有「从这头到那头」的完整切换才在末段补一点过冲，避免来回拨时抽搐
                if (Math.abs(target - from) > 0.5f && f > 0.8f) {
                    float over = (f - 0.8f) / 0.2f;
                    p = target - (target - p) * (1f - over * 0.14f);
                }
                invalidate();
            }
        });
        anim.start();
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        setMeasuredDimension(dp(W_DP), dp(H_DP));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = dp(W_DP), h = dp(H_DP);
        float r = h / 2f;
        track.set(0, 0, w, h);

        int off = Ui.col(getContext(), R.color.switch_off);
        int acc = Ui.col(getContext(), R.color.accent);
        // 2.30.226：开态照稿走主题渐变（accentFrom → accentTo），关态还是那枚灰紫底
        int from = Theme.accentFrom(getContext());
        int to = Theme.accentTo(getContext());
        paint.setColor(blend(off, from, p));
        paint.setAlpha((int) (0xE0 + 0x1F * p));
        cv.drawRoundRect(track, r, r, paint);

        if (p > 0.01f) {
            // 2.30.368：渐变只跟宽高与主题色有关，缓存住；原来动画每帧 new 一个 LinearGradient
            if (trackShader == null || shW != w || shH != h || shFrom != from || shTo != to) {
                trackShader = new android.graphics.LinearGradient(
                        0, 0, w, h, from, to, android.graphics.Shader.TileMode.CLAMP);
                shW = w;
                shH = h;
                shFrom = from;
                shTo = to;
            }
            paint.setShader(trackShader);
            paint.setAlpha((int) (255 * p));
            cv.drawRoundRect(track, r, r, paint);
            paint.setShader(null);
            // 一层淡淡的同色外扩，看着像「亮起来」
            paint.setColor(acc);
            paint.setAlpha((int) (34 * p));
            cv.drawRoundRect(track, r, r, paint);
        }

        // 滑块：20dp 圆，按下时半径 +1.2dp；位置从左 3dp 内边到右内边
        float thumbBase = dp(9.5f);
        float grow = dp(1.2f) * press;
        float rad = thumbBase + grow;
        float left = dp(GAP_DP) + thumbBase;
        float right = w - dp(GAP_DP) - thumbBase;
        // 过冲时 p 可能略超 1，这里夹一下再算位置，圆本身不会被裁出轨道
        float px = left + (right - left) * Math.max(-0.06f, Math.min(1.06f, p));

        paint.setColor(0x00000000);
        paint.clearShadowLayer();
        paint.setShadowLayer(dp(2.2f), 0, dp(1.2f), 0x33000000);
        paint.setColor(Color.WHITE);
        cv.drawCircle(px, h / 2f, rad, paint);
        paint.clearShadowLayer();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(0.8f));
        paint.setColor(0x1A000000);
        cv.drawCircle(px, h / 2f, rad, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private static int blend(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
        int br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
        return Color.argb(255,
                (int) (ar + (br - ar) * t),
                (int) (ag + (bg - ag) * t),
                (int) (ab + (bb - ab) * t));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isClickable()) return false;   // 让事件冒到整行，交给行的 onClick
        float w = dp(W_DP);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                downX = e.getX();
                downOn = on;
                pressTo(1f);
                // 按在滑块附近就直接跟手，按在别处先记着，松手当点击
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!touching) return false;
                if (Math.abs(e.getX() - downX) > dp(4)) {
                    float left = dp(GAP_DP) + dp(9.5f);
                    float right = w - dp(GAP_DP) - dp(9.5f);
                    float v = (e.getX() - left) / Math.max(1f, (right - left));
                    p = Math.max(0f, Math.min(1f, v));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!touching) return false;
                touching = false;
                pressTo(0f);
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    boolean moved = Math.abs(e.getX() - downX) > dp(4);
                    if (moved) {
                        userSet(p >= 0.5f);
                    } else {
                        userSet(!downOn);
                    }
                } else {
                    animateTo(on ? 1f : 0f);
                }
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void pressTo(float v) {
        press = v;
        invalidate();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.45f);
    }
}
