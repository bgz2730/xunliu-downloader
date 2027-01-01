package com.xunliu.downloader;

import android.app.Activity;
import android.text.TextUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 关注页 / 应用列表里的「一键更新」。
 *
 * 为什么不复用资源面板：面板要用户自己点开、翻版本、挑资产，三步才能下；
 * 关注页既然已经算出「本机 vX < 最新 vY」，直接替用户挑最合适的那一个安装包更省事。
 *
 * 挑包规则（顺序即优先级）：
 *  ① 名字带 arm64 / aarch64 的 .apk —— 现在绝大多数手机是 arm64；
 *  ② 名字不带 x86 / armeabi / mips 的 .apk（通用包或无 ABI 标注）；
 *  ③ 其它任意 .apk（只有 x86 之类的冷门包时才落到这里）。
 * 只下用户能装的文件：webOnly（Gitee 只能网页取的）直接跳过。
 */
final class QuickUpdate {

    /** 同一条资源 5 秒内只响应一次点击，避免连锁两个请求下两遍。 */
    private static final Set<String> BUSY = Collections.synchronizedSet(new HashSet<String>());

    private QuickUpdate() {
    }

    static void run(final Activity act, final Repo repo) {
        if (act == null || act.isFinishing() || repo == null) return;
        final String full = repo.fullName == null ? "" : repo.fullName;
        if (TextUtils.isEmpty(full)) return;
        if (!BUSY.add(full)) {
            Tip.show(act, "正在准备更新，别急…", false);
            return;
        }
        GithubClient.releases(repo, new GithubClient.Callback<List<Release>>() {
            @Override
            public void onResult(List<Release> data, String error) {
                try {
                    if (error != null) {
                        BUSY.remove(full);
                        Tip.show(act, "取版本失败：" + error, true);
                        return;
                    }
                    Asset pick = null;
                    for (Release r : data == null ? new java.util.ArrayList<Release>() : data) {
                        pick = choose(r.assets);
                        if (pick != null) break;
                    }
                    if (pick == null) {
                        BUSY.remove(full);
                        // 没有能直接装的包（只有源码/文档）：交回面板让用户自己挑，别什么都不做
                        RepoSheet.open(act, repo, null);
                        Tip.show(act, "没有可直接安装的包，已打开资源面板", true);
                        return;
                    }
                    Task t = DownloadEngine.get(act).addTask(pick.url,
                            repo.isGitee() ? ("gitee.com/" + full) : full,
                            pick.sha256);   // 2.30.163：一带上传发布摘要
                    BUSY.remove(full);
                    if (t != null) {
                        Tip.show(act, "已加入下载：" + pick.name, false);
                    } else {
                        Tip.show(act, "这条已经在下载队列里了", false);
                    }
                } catch (Throwable e) {
                    BUSY.remove(full);
                    Tip.show(act, "更新失败：" + e.getMessage(), true);
                }
            }
        });
    }

    /** 从一版资产里挑一个最该装的安装包，没有就返回 null。 */
    private static Asset choose(List<Asset> assets) {
        if (assets == null || assets.isEmpty()) return null;
        Asset fallback = null;
        for (Asset a : assets) {
            if (a == null || a.webOnly || TextUtils.isEmpty(a.url)) continue;
            if (!"APK".equals(a.kind())) continue;
            String n = a.name == null ? "" : a.name.toLowerCase(Locale.US);
            if (n.contains("arm64") || n.contains("aarch64") || n.contains("arm64-v8a")) return a;
            if (fallback == null && !n.contains("x86") && !n.contains("armeabi") && !n.contains("mips")) {
                fallback = a;
            }
        }
        if (fallback != null) return fallback;
        // 连通用包都没有：退而求其次给第一个 apk（总比不给强）
        for (Asset a : assets) {
            if (a != null && !a.webOnly && !TextUtils.isEmpty(a.url) && "APK".equals(a.kind())) return a;
        }
        return null;
    }
}
