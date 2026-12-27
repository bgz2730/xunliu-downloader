package com.xunliu.downloader;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 链接中心：把「这个资源能拿走的链接」一次说清、分开复制。
 * <p>
 * 以前只有长按复制一个地址，根本分不清复制的是仓库、版本还是某个安装包。
 * 这里按用途分类列出来，每一项前面标清楚是干什么的：
 * 仓库主页 / 本版本发布页 / 作者主页 / 每个文件（APK、IPA、源码、其他）直链 / 本版本源码归档。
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

    /** 弹分类菜单：统一走 MenuSheet（玻璃卡 + 序号 + 圆角），不再是系统白框。 */
    public static void menu(final Activity act, final Repo repo, final Release rel) {
        final List<String> labels = new ArrayList<>();
        final List<String> descs = new ArrayList<>();
        final List<String> values = new ArrayList<>();

        String full = repo.fullName == null ? "" : repo.fullName;
        String owner = TextUtils.isEmpty(repo.owner) ? full.split("/")[0] : repo.owner;
        String tag = rel == null ? "" : (TextUtils.isEmpty(rel.tag) ? rel.name : rel.tag);

        labels.add("仓库主页 · 看全部代码");
        descs.add("复制链接，或粘贴到浏览器");
        values.add("https://github.com/" + full);

        if (rel != null) {
            labels.add("本版本发布页 · " + (TextUtils.isEmpty(tag) ? "latest" : tag));
            descs.add("这次的更新说明与全部文件");
            values.add(TextUtils.isEmpty(tag) ? "https://github.com/" + full + "/releases/latest"
                    : "https://github.com/" + full + "/releases/tag/" + tag);
        }

        labels.add("作者主页 · " + owner);
        descs.add("作者的其它资源");
        values.add("https://github.com/" + owner);

        if (rel != null) {
            int n = 0;
            for (Asset a : rel.assets) {
                n++;
                String mark = a.isApk ? "APK" : a.kind();
                String url = a.url;
                if (TextUtils.isEmpty(url) && !TextUtils.isEmpty(tag)) {
                    url = "https://github.com/" + full + "/archive/refs/tags/" + tag + ".zip";
                }
                labels.add("文件 " + n + " · " + mark + " · " + a.name);
                descs.add(a.size > 0 ? Fmt.size(a.size) : "");
                values.add(url);
            }
            if (!TextUtils.isEmpty(tag)) {
                labels.add("本版本源码归档 · 按 tag 打包");
                descs.add(tag + ".zip");
                values.add("https://github.com/" + full + "/archive/refs/tags/" + tag + ".zip");
            }
        }

        labels.add("最新版本下载页 · releases/latest");
        descs.add("复制链接");
        values.add("https://github.com/" + full + "/releases/latest");

        labels.add("用浏览器打开资源页");
        descs.add("交给系统浏览器");
        values.add("browser:https://github.com/" + full);

        MenuSheet.show(act, "复制 / 打开链接",
                labels.toArray(new String[0]), descs.toArray(new String[0]),
                new MenuSheet.Pick() {
                    @Override
                    public void onPick(int i) {
                        String v = values.get(i);
                        if (v.startsWith("browser:")) {
                            String u = v.substring(8);
                            try {
                                act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                            } catch (Throwable e) {
                                Tip.show(act, "没有可用的浏览器");
                            }
                            return;
                        }
                        copy(act, v);
                    }
                });
    }
}
