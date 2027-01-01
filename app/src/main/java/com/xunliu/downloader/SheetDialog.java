package com.xunliu.downloader;

import android.app.Activity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * 2.30.318：全应用只有这一种窗口弹窗。
 *
 * <p>之前 41 个 {@code new Dialog} 各自为政：25 个连窗口都不钉（系统默认白方框、默认位置），
 * 9 个自己算宽高，宽度 300dp~满屏都有，圆角 12/16/26/28/32 五套，有的贴底、有的居中、
 * 有的离底 14dp —— 摆一起就是四五种长相，用户一眼看出「不是一个软件里的」。
 *
 * <p>现在一律走这个类，壳只有一份（{@link Sheet#shell}）：
 * <ul>
 *   <li>窗口宽 min(屏宽 - 2×14dp, 560dp)，水平居中；</li>
 *   <li>贴底浮起，离屏幕底 18dp；</li>
 *   <li>四角同一弧 28dp，玻璃皮（渐变体 + 顶部微光 + 1px rim）；</li>
 *   <li>同一条入场/退出动画（{@code R.anim.sheet_in/out}）、同一点外关闭、同一根 40×4 把手；</li>
 *   <li>同一套「点外面关 / 顶部往下拖关」手势。</li>
 * </ul>
 *
 * <p>用法只有一步：把 {@code new SheetDialog(act)} 换成 {@code new SheetDialog(act)}。
 * 卡就是 {@code setContentView} 的那个根 View，它的背景和圆角由壳接管，
 * 各弹层自己 setBackground 的圆角会被覆盖 —— 这才叫统一。
 */
public class SheetDialog extends android.app.Dialog {

    private final Activity host;

    /**
     * 2.30.367：true = 这个弹窗自己管外观和关闭规则（强制更新卡），壳完全不接管。
     *
     * <p>不设它的话 {@link Sheet#shell} 会把「点外面关」重新打开（{@code setCanceledOnTouchOutside(true)}），
     * 还会给卡套上自己的背景、把强制的「不可关」变成一点旁边就消失。
     * 必须在 {@code show()} 之前设。
     */
    public boolean locked;

    public SheetDialog(Activity a) {
        super(a);
        host = a;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    public SheetDialog(Activity a, int theme) {
        super(a, theme);
        host = a;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (locked) return;   // 自管弹窗：壳一步都不碰
        shell();
        // 少数老弹层在 show() 之后还会自己 setLayout/setAttributes 一次，
        // 那是历史遗留，等它改完再钉一遍，保证最后说话的是壳。
        final Window w = getWindow();
        if (w != null) {
            w.getDecorView().post(new Runnable() {
                @Override
                public void run() {
                    shell();
                }
            });
        }
    }

    private void shell() {
        if (locked) return;
        Window w = getWindow();
        if (w == null) return;
        View card = cardView(w);
        if (card == null) return;
        Sheet.shell(this, host, card);
    }

    /**
     * 卡 = 内容区第一个子 View。
     *
     * <p>但有些老弹层外面还套了一层「只有 padding、没有背景」的包装容器
     * （{@code SheetKit.show} 就是：host 留 12dp 边 → 里面才是真卡）。
     * 那种情况要往下钻到真卡，并且把包装层的左右内距清掉 ——
     * 否则壳的宽度、圆角、rim 都落在包装层上，真卡再缩 24dp，变成「卡里套卡」。
     */
    private View cardView(Window w) {
        View content = w.findViewById(android.R.id.content);
        if (!(content instanceof android.view.ViewGroup)) return null;
        android.view.ViewGroup g = (android.view.ViewGroup) content;
        View v = g.getChildCount() == 0 ? null : g.getChildAt(0);
        for (int i = 0; i < 3; i++) {
            if (!(v instanceof android.view.ViewGroup)) break;
            android.view.ViewGroup p = (android.view.ViewGroup) v;
            if (p.getChildCount() != 1 || p.getBackground() != null) break;
            View only = p.getChildAt(0);
            p.setPadding(0, 0, 0, p.getPaddingBottom());
            v = only;
        }
        return v;
    }

    /** 内容高不清的时候不猜，交给壳按 84% 可用高封顶。 */
    @Override
    public void setContentView(View v) {
        super.setContentView(v);
        if (isShowing()) shell();
    }
}
