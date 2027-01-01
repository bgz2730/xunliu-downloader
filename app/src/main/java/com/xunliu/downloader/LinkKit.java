package com.xunliu.downloader;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.text.TextUtils;

/**
 * 链接中心：把「这个资源能拿走的链接」一次说清、分开复制。
 * <p>
 * 2.30.219 起弹层交给 {@link LinkSheet}（照稿重做的分组卡片），这里只留最底层的
 * 剪贴板写入和入口转发。旧版那条扁平 MenuSheet 列表已下线。
 */
public final class LinkKit {

    private LinkKit() {
    }

    public static void copy(Activity act, String text) {
        if (TextUtils.isEmpty(text)) {
            Tip.show(act, "没有可复制的链接");
            return;
        }
        ClipboardManager cp = (ClipboardManager) act.getSystemService(Activity.CLIPBOARD_SERVICE);
        if (cp != null) cp.setPrimaryClip(ClipData.newPlainText("xunliu-link", text));
        Tip.show(act, "已复制");
    }

    /** 弹「复制 / 打开链接」：快速前往 + 构建产物两组，每行一个真实直链。 */
    public static void menu(final Activity act, final Repo repo, final Release rel) {
        LinkSheet.show(act, repo, rel);
    }
}
