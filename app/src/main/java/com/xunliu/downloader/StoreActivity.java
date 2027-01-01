package com.xunliu.downloader;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** GitHub 商店：搜仓库 → 挑 Release 安装包 → 站内直接下载，全部不跳浏览器。 */
public class StoreActivity extends AppCompatActivity implements DownloadEngine.Listener {

    private static final int BTN_FROM = 0xFF5B93F8;
    private static final int BTN_TO = 0xFF3B7BF6;

    private DownloadEngine engine;
    private StoreAdapter adapter;
    private final List<Repo> items = new ArrayList<>();

    private RecyclerView repoList;
    private EditText searchInput;
    private TextView label;
    private TextView hint;
    private TextView clearSearch;
    private ScrollView scroll;
    private View content;
    private View miniBar;
    private TextView miniName;
    private TextView miniState;
    private ChunkBar miniProgress;

    private String lastTaskId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_store);
        Backdrop.install(this);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
        Ui.bars(this, Prefs.dark(this));

        engine = DownloadEngine.get(this);
        engine.setListener(this);

        content = findViewById(R.id.content);
        scroll = findViewById(R.id.scroll);
        hookScrollGlass();   // 2.30.163：滚动时暂停背景极光
        repoList = findViewById(R.id.repoList);
        searchInput = findViewById(R.id.searchInput);
        label = findViewById(R.id.label);
        hint = findViewById(R.id.hint);
        clearSearch = findViewById(R.id.clearSearch);
        miniBar = findViewById(R.id.miniBar);
        miniName = findViewById(R.id.miniName);
        miniState = findViewById(R.id.miniState);
        miniProgress = findViewById(R.id.miniProgress);

        searchInput.setBackground(Ui.subtle(this, Ui.R_BTN));
        findViewById(R.id.searchBtn).setBackground(Ui.gradient(this, Ui.R_BTN, BTN_FROM, BTN_TO));
        miniBar.setBackground(Ui.glass(this, Ui.R_CARD));
        miniBar.setElevation(Ui.dp(this, 12f));

        repoList.setLayoutManager(new LinearLayoutManager(this));
        repoList.setItemAnimator(null);
        repoList.setNestedScrollingEnabled(false);
        adapter = new StoreAdapter(this, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                openAssets(repo);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                Intent i = new Intent(StoreActivity.this, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, repo.owner);
                i.putExtra(AuthorActivity.EXTRA_REPO, repo.fullName);
                startActivity(i);
            }
        });
        repoList.setAdapter(adapter);

        showCurated();
        applyInsets();

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.searchBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSearch();
            }
        });

        searchInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    doSearch();
                    return true;
                }
                return false;
            }
        });

        clearSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchInput.setText("");
                hideKeyboard();
                showCurated();
            }
        });

        miniBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    /** 2.30.163：滚动时暂停背景极光动画（同首页那套）。 */
    private void hookScrollGlass() {
        if (scroll == null) return;
        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int x, int y, int ox, int oy) {
                if (y == oy) return;
                Backdrop.setScrolling(true);
                scroll.removeCallbacks(glassResume);
                scroll.postDelayed(glassResume, 140);
            }
        });
    }

    private final Runnable glassResume = new Runnable() {
        @Override
        public void run() {
            Backdrop.setScrolling(false);
        }
    };

    private void applyInsets() {
        View rootView = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(rootView, new OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat insets) {
                androidx.core.graphics.Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                content.setPadding(Ui.dp(StoreActivity.this, 20), bars.top + Ui.dp(StoreActivity.this, 12),
                        Ui.dp(StoreActivity.this, 20), Ui.dp(StoreActivity.this, 150));
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) miniBar.getLayoutParams();
                lp.bottomMargin = bars.bottom + Ui.dp(StoreActivity.this, 16);
                miniBar.setLayoutParams(lp);
                return insets;
            }
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    // ------------------------------------------------------------ 列表

    private void showCurated() {
        items.clear();
        items.addAll(curated());
        adapter.notifyDataSetChanged();
        label.setText("玩机资源");
        clearSearch.setVisibility(View.GONE);
        hint.setText("root / LSPosed 共 " + items.size() + " 个项目 · 点开看版本更新摘要，站内直接下");
        // 2.30.150：这条在 onCreate 里被调用，此时列表还没 measure 完，
        // smoothScrollTo 会起一个 OverScroller 动画，和转场首帧抢同一个 draw 周期（draw 22ms）。
        // 改成下一帧瞬时归位：转场那帧只做窗口动画，滚动不掺进来。
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, 0);
            }
        });
    }

    /** 玩机专区：root / KernelSU / LSPosed 相关的真实仓库（版本和文件名实时取 Release）。 */
    private List<Repo> curated() {
        List<Repo> list = new ArrayList<>();
        list.add(Repo.of("topjohnwu/Magisk", "Magisk：系统级 root 与模块管理器，APK 为管理器"));
        list.add(Repo.of("LSPosed/LSPosed", "LSPosed：基于 Zygisk 的 Xposed 框架，发的是模块 zip"));
        list.add(Repo.of("JingMatrix/Vector", "Vector：LSPosed 活跃维护分支，同样为模块 zip"));
        list.add(Repo.of("LSPosed/LSPatch", "LSPatch：免 root 给应用打 Xposed 补丁"));
        list.add(Repo.of("tiann/KernelSU", "KernelSU：内核级 root，APK 是管理器"));
        list.add(Repo.of("KernelSU-Next/KernelSU-Next", "KernelSU Next：社区维护分支，特性更新更勤"));
        list.add(Repo.of("bmax121/APatch", "APatch：基于内核补丁的 root 方案"));
        list.add(Repo.of("Dr-TSNG/ZygiskNext", "Zygisk Next：给 KernelSU/APatch 补 Zygisk 环境"));
        list.add(Repo.of("Dr-TSNG/Hide-My-Applist", "Hide My Applist：Xposed 模块，按规则隐藏应用列表"));
        list.add(Repo.of("RikkaApps/Shizuku", "Shizuku：免 root 授权 App 调用系统接口"));
        list.add(Repo.of("vvb2060/KeyAttestation", "KeyAttestation：查看设备密钥认证状态"));
        return list;
    }

    private void doSearch() {
        final String q = searchInput.getText().toString().trim();
        if (TextUtils.isEmpty(q)) {
            toast("先输入要搜的软件名");
            return;
        }
        hideKeyboard();
        hint.setText("正在搜索 “" + q + "” …");
        runSearch(q, android.os.SystemClock.uptimeMillis(), 0);
    }

    /**
     * 搜索 + **静默重试窗口**（2.30.163）。
     *
     * <p>以前网络抖一下就把红字糊到用户脸上（「搜索失败：… 再点一次」），用户的第一反应是
     * 「这软件不行」而不是「网不行」。GitApps 1.8 的做法是
     * `wait until it is full before displaying the loading failure` —— 失败不立刻报，
     * 在窗口内自己再试，等窗口跑满才承认失败。
     *
     * <p>窗口 2.5 秒 / 最多 3 次，每次间隔 700ms（够一次 DNS + 握手，又不至于让用户觉得卡住）。
     * 窗口内的界面文案保持「正在搜索」，不是「失败」。
     *
     * <p>窗口跑满仍然失败时**不动列表**：旧结果留在屏幕上，比清空成一片白好得多。
     */
    private void runSearch(final String q, final long t0, final int attempt) {
        GithubClient.search(q, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (isFinishing() || isDestroyed()) return;
                if (error == null) {
                    applySearchResult(q, data);
                    return;
                }
                long elapsed = android.os.SystemClock.uptimeMillis() - t0;
                if (attempt < 2 && elapsed < 2500) {
                    hint.setText("正在搜索 “" + q + "” …");
                    scroll.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            runSearch(q, t0, attempt + 1);
                        }
                    }, 700);
                    return;
                }
                hint.setText("搜索失败：" + error + "\n再点一次「搜索」可重试");
            }
        });
    }

    private void applySearchResult(String q, List<Repo> data) {
        items.clear();
        if (data != null) items.addAll(data);
        adapter.notifyDataSetChanged();
        label.setText("搜索结果");
        label.setBackground(Ui.chip(StoreActivity.this, Ui.R_BTN));
        clearSearch.setVisibility(View.VISIBLE);
        if (items.isEmpty()) {
            hint.setText("没搜到 “" + q + "”，换个关键词试试");
        } else {
            hint.setText("“" + q + "” 共 " + items.size()
                    + " 个结果 · 点开有版本摘要，可直接下");
        }
        scroll.smoothScrollTo(0, 0);
    }

    // ------------------------------------------------------------ 下载

    /** 打开「全部版本」弹窗：顶部是作者信息，下面是所有历史版本。 */
    private void openAssets(final Repo repo) {
        RepoSheet.open(this, repo, new RepoSheet.OnStart() {
            @Override
            public void onStart(Asset a, Task t) {
                // 2.30.421：软件内下载后的迷你条刷新与滚动，都兜住
                try {
                    lastTaskId = t == null ? null : t.id;
                    updateMini();
                } catch (Throwable e) {
                    try {
                        com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                                "dl.inapp.mini", "迷你进度条刷新抛异常（已兜住）", e);
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    scroll.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                scroll.smoothScrollTo(0, scroll.getHeight());
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        });
    }

    // ------------------------------------------------------------ 实时进度

    @Override
    public void onChanged() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                updateMini();
            }
        });
    }

    private void updateMini() {
        Task t = null;
        if (lastTaskId != null) {
            for (Task x : engine.getTasks()) {
                if (lastTaskId.equals(x.id)) {
                    t = x;
                    break;
                }
            }
        }
        if (t == null) {
            miniBar.setVisibility(View.GONE);
            return;
        }
        miniBar.setVisibility(View.VISIBLE);
        miniName.setText(t.name);
        miniState.setText(statusText(t));
        miniProgress.setFlow(t.sizeUnknown() && t.status == Task.RUNNING);
        miniProgress.setProgress(t.size > 0 ? (float) t.done / t.size : 0f);
        miniProgress.setFailed(t.status == Task.ERROR);
    }

    private String statusText(Task t) {
        switch (t.status) {
            case Task.RUNNING:
                String sp = Fmt.speed(t.speed);
                if (t.sizeUnknown()) return (sp.isEmpty() ? "连接中" : sp) + " · 已下 " + Fmt.size(t.done);
                return (sp.isEmpty() ? "连接中" : sp) + " · " + t.progress() + "%";
            case Task.PAUSED:
                if (t.sizeUnknown()) return "已暂停 · 已下 " + Fmt.size(t.done);
                return "已暂停 · " + t.progress() + "%";
            case Task.DONE:
                return "✓ 已完成";
            case Task.ERROR:
                return "✕ 失败";
            default:
                return "等待中";
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine.setListener(this);
        updateMini();
    }

    @Override
    protected void onDestroy() {
        engine.setListener(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------ 杂项

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            searchInput.clearFocus();
        } catch (Exception ignored) {
        }
    }

    private void toast(String s) {
        Tip.show(this, s);
    }
}
