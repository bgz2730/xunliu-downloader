package com.xunliu.downloader;

import android.os.Bundle;

/**
 * 2.30.298：搜索页的宿主 Activity。
 *
 * 为什么要有这一层：搜索本身是一张 Dialog（{@link SearchSheet}），而 Dialog 是依附在宿主窗口上的
 * 子窗口 —— 键盘一弹，系统按宿主窗口的 softInputMode 重排，运行时改 Dialog 自己的属性根本压不住
 * （ADJUST_NOTHING、吃 IME 内距、拉回窗口位置、改宿主窗口属性，四种都在真机上被打回过）。
 * 只有写在 AndroidManifest 里的 windowSoftInputMode 是系统建窗时就读的，改不动。
 *
 * 所以这里做一个透明宿主，manifest 里钉死 adjustNothing，页面本体仍是 SearchSheet 那套。
 */
public class SearchActivity extends androidx.appcompat.app.AppCompatActivity {

    /** 关键词。 */
    public static final String EXTRA_Q = "q";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String q = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_Q);
        SearchSheet.open(this, q == null ? "" : q, new Runnable() {
            @Override
            public void run() {
            }
        });
    }
}
