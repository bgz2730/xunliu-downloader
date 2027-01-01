package com.xunliu.downloader;

import android.app.Activity;
import android.content.Context;
import android.webkit.WebView;

import com.xunliu.downloader.log.Logx;

/**
 * 渲染进程阵亡的处理（2.30.419）。
 *
 * <p>Android 8.0 起 WebView 的渲染进程是独立进程：系统内存紧张、开了太多 WebView、
 * 或者 Chromium 自己崩了，渲染进程会被干掉。这时 {@code WebViewClient.onRenderProcessGone}
 * 必须返回 true 表示「我自己处理了」—— 返回 false / 不重写，系统会把**整个 App 进程**一起杀，
 * 用户看到的就是毫无征兆的闪退，而且崩在 native，Java 崩溃日志里什么都没有。
 *
 * <p>这就是「很多用户闪退但拿不到堆栈」最典型的一类：不是我们代码抛异常，是渲染进程死了连带整包。
 * 处理方式：记一条 web.gone，把承载它的页面收掉，App 继续活着。
 */
public final class WebSafe {

    private WebSafe() {
    }

    /** 在 onRenderProcessGone 里调用，返回值直接当成 onRenderProcessGone 的返回值（true = 别杀进程）。 */
    public static boolean gone(WebView w) {
        try {
            Logx.eventWarn(Logx.CRASH, "web.gone",
                    "渲染进程被系统回收，页面已收，进程保留", null);
        } catch (Throwable ignored) {
        }
        try {
            Context c = w == null ? null : w.getContext();
            if (w != null) {
                if (w.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) w.getParent()).removeView(w);
                }
                w.destroy();
            }
            if (c instanceof Activity) {
                Activity a = (Activity) c;
                if (!a.isFinishing()) a.finish();
            }
        } catch (Throwable ignored) {
        }
        return true;    // 关键：绝不能返回 false，否则系统连进程一起杀
    }
}
