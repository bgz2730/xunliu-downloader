package com.xunliu.downloader;

import android.os.Bundle;

import com.xunliu.downloader.log.Track;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * 我的关注。
 * · 顶部按类型筛（全部 / APK / IPA），同类型优先展示；
 * · 每条用系统权限去查本机到底装没装、装的是哪个版本（不限于在本软件里下的）；
 * · 查不准的给一个「可下载」提示，点一下能从本机应用列表里挑一个绑定，之后走精确查询。
 */
public class FollowActivity extends AppCompatActivity {

    private LinearLayout list;
    private LinearLayout filters;
    private View empty;
    private TextView summary;
    private android.widget.ScrollView scroll;
    private String typeFilter = "全部";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Auth.gate(this)) return;
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_follow);
        Backdrop.install(this);
        // 这页不做整页浮入：build() 会反复 removeAllViews，进场 alpha 动画一旦中途被打断，
        // 内容就永远停在 alpha=0，用户看到的就是「关注页偶发整页空白」（2.20.0 修过一次又复现）。
        // 内容直接就位，只保留一次隐性兜底：600ms 后把这块里所有子 View 的 alpha/位移强制复位。
        revealGuard();
        Ui.bars(this, Prefs.dark(this));

        final View bar = findViewById(R.id.bar);
        final View rootView = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(rootView,
                new androidx.core.view.OnApplyWindowInsetsListener() {
                    @Override
                    public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                            View v, androidx.core.view.WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets b = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                        bar.setPadding(Ui.dp(FollowActivity.this, 12),
                                b.top + Ui.dp(FollowActivity.this, 6),
                                Ui.dp(FollowActivity.this, 16), Ui.dp(FollowActivity.this, 4));
                        // 底部 = 130dp + 系统导航栏：滚到底最后一条完整露出，不被悬浮导航/搜索圆钮压住
                        if (scroll != null) {
                            scroll.setPadding(Ui.dp(FollowActivity.this, 16), 0,
                                    Ui.dp(FollowActivity.this, 16),
                                    Ui.dp(FollowActivity.this, 130) + b.bottom);
                        }
                        return insets;
                    }
                });

        list = findViewById(R.id.list);
        // 整页只有一张玻璃卡：#CCFFFFFF / 24dp / 1dp #66FFFFFF 边，卡内 4dp 18dp 内边距
        list.setBackgroundResource(R.drawable.bg_glass_card);
        list.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 8));
        list.setClipToPadding(false);
        filters = findViewById(R.id.filters);
        empty = findViewById(R.id.empty);
        summary = findViewById(R.id.summary);
        scroll = findViewById(R.id.scroll);
        if (scroll != null) scroll.setClipToPadding(false);

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.recheck).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("FollowActivity", "立即检查更新");
                checkNow();
            }
        });
        buildFilters();
        ensureRemotes();
        summary.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                diagnose();
                return true;
            }
        });
    }

    private boolean remoting = false;

    /**
     * 补齐「作者最新版本」：关注时没记 tag、或者检查还没跑过的，这里主动问一次 GitHub，
     * 否则版本比不了，页面上就永远只会显示「可下载」，看不到「可更新」。
     */
    private void ensureRemotes() {
        if (remoting) return;
        final List<Follows.Item> need = new ArrayList<>();
        for (Follows.Item it : Follows.all(this)) {
            if ("IPA".equals(kindOf(it))) continue;
            if (TextUtils.isEmpty(it.remote())) need.add(it);
        }
        if (need.isEmpty()) return;
        remoting = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    for (final Follows.Item it : need) {
                        GithubClient.release(it.repo(), new GithubClient.Callback<Release>() {
                            @Override
                            public void onResult(Release rel, String error) {
                                if (rel == null || TextUtils.isEmpty(rel.tag)) return;
                                Follows.markLatest(FollowActivity.this, it.full, rel.tag);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!isFinishing()) build();
                                    }
                                });
                            }
                        });
                    }
                } catch (Throwable ignored) {
                }
                remoting = false;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) build();
                    }
                });
            }
        }, "follow-remotes").start();
    }

    /** 长按顶部统计：把「看到几个应用、匹配到哪个包、为什么」摊开，方便排错。 */
    private void diagnose() {
        int[] n = Detect.counts(this);
        StringBuilder sb = new StringBuilder();
        sb.append("本机可扫到应用 ").append(n[0]).append(" 个（第三方 ").append(n[1]).append(" 个）");
        sb.append("\n下载目录里的安装包 ").append(LocalPacks.all(this).size()).append(" 个");
        sb.append("\n本地索引（仓库→真实包名）").append(PkgIndex.size(this)).append(" 条\n");
        for (Follows.Item it : Follows.all(this)) {
            String remote = Ver.strip(it.remote());
            Detect.Result r = Detect.of(this, it.repo(), it, remote);
            LocalPacks.Pack lp = LocalPacks.find(this, it.name, it.full);
            sb.append("\n· ").append(it.name)
                    .append(remote.isEmpty() ? "（作者版本未知）" : "（作者最新 " + Ver.show(remote, "?") + "）");
            if (r.exists()) {
                sb.append("\n   本机：").append(r.pkg).append(" ").append(Ver.show(r.ver, "?"))
                        .append(" · 可信度 ").append(r.score)
                        .append(r.why.isEmpty() ? "" : " · " + r.why);
                if (!remote.isEmpty()) {
                    sb.append("\n   比较：").append(Ver.cmp(remote, r.ver) > 0 ? "本机偏旧，可更新"
                            : (Ver.cmp(remote, r.ver) == 0 ? "已是最新" : "本机更新"));
                }
            } else {
                String idx = PkgIndex.pkg(this, it.full);
                sb.append("\n   本机：未匹配到已安装应用")
                        .append(idx.isEmpty() ? "（索引里还没有这个仓库的包名）"
                                : "（索引包名 " + idx + "，系统里没装）");
            }
            if (lp != null) sb.append("\n   本地包：").append(lp.name).append(" v").append(lp.ver);
        }
        sb.append("\n\n判定规则（1.79 起）：只认硬信号——应用名全等、只多一个已知后缀、包名某一段就是仓库名，或命中两个以上关键词；"
                + "只有一个词重合、名字只是有点像的，一律判「本机未匹配」。iOS / Swift 工程不参与安卓匹配。"
                + "\n如果某个应用明明装了却没认出来，长按那一条 →「手动指定本机已安装的应用」，绑定一次以后就准了。");
        MenuSheet.text(this, "本机识别诊断", sb.toString(), "清掉误记的包名并重扫", new Runnable() {
            @Override
            public void run() {
                // 以前被宽匹配写进去的「仓库=包名」记忆可能一直是错的，这里一键清空重新认
                Follows.clearLearnedPkg(FollowActivity.this);
                Detect.invalidate();
                LocalPacks.invalidate();
                Detect.warm(getApplicationContext(), new Runnable() {
                    @Override
                    public void run() {
                        build();
                        if (!isFinishing()) diagnose();
                    }
                });
            }
        });
    }

    private void buildFilters() {
        filters.removeAllViews();
        final String[] types = {"全部", "APK", "IPA"};
        for (final String t : types) {
            TextView chip = new TextView(this);
            chip.setText(t);
            chip.setTextSize(12f);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setMinHeight(Ui.dp(this, 32));
            chip.setPadding(Ui.dp(this, 16), Ui.dp(this, 7), Ui.dp(this, 16), Ui.dp(this, 7));
            boolean on = typeFilter.equals(t);
            // 选中：实心 #3B7BF6 白字；未选：#A8FFFFFF 半透明白 + #31465A 文字；都是 999dp 全圆角
            chip.setTextColor(on ? 0xFFFFFFFF : 0xFF31465A);
            chip.setBackground(on ? Ui.solid(this, 999f, 0xFF3B7BF6)
                    : Ui.solid(this, 999f, 0xA8FFFFFF));
            if (on) chip.getPaint().setFakeBoldText(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    typeFilter = t;
                    buildFilters();
                    build();
                }
            });
            filters.addView(chip);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Follows.learn(this);
        Detect.invalidate();
        LocalPacks.invalidate();
        // 应用清单在后台读，读完自动重建列表：主线程读包会在机型多的手机上顿一下
        Detect.warm(getApplicationContext(), new Runnable() {
            @Override
            public void run() {
                if (!isFinishing()) build();
            }
        });
        build();
        // 本地索引补建：关注里还没有包名的仓库，后台去仓库源码里读 applicationId，
        // 读完重建一次，这些条目就能从「可下载」变成「已安装 / 可更新」
        try {
            java.util.List<Repo> rs = new java.util.ArrayList<>();
            for (Follows.Item it : Follows.all(this)) rs.add(it.repo());
            PkgIndex.buildAll(getApplicationContext(), rs, new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) build();
                }
            });
        } catch (Throwable ignored) {
        }
        if (UpdateWatch.due(this)) {
            UpdateWatch.round(getApplicationContext(), new UpdateWatch.Done() {
                @Override
                public void onDone(int updates, String error) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            build();
                        }
                    });
                }
            });
        }
        startLoop();
    }

    private final android.os.Handler loop = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable tick;
    private boolean ticking = false;

    /** 这页开着的时候也自动刷：15 秒看一眼，到点就查，查完就地重建列表。 */
    private void startLoop() {
        if (ticking) return;
        ticking = true;
        tick = new Runnable() {
            @Override
            public void run() {
                if (!ticking) return;
                if (ChatFeed.due(FollowActivity.this)) {
                    ChatFeed.check(getApplicationContext(), null);
                }
                if (UpdateWatch.due(FollowActivity.this)) {
                    UpdateWatch.round(getApplicationContext(), new UpdateWatch.Done() {
                        @Override
                        public void onDone(int updates, String error) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    build();
                                }
                            });
                        }
                    });
                }
                loop.postDelayed(this, 15000);
            }
        };
        loop.postDelayed(tick, 3000);
    }

    private void stopLoop() {
        ticking = false;
        loop.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopLoop();
    }

    private void checkNow() {
        Tip.show(this, "正在检查版本与作者动态…");
        UpdateWatch.forceNext();
        UpdateWatch.round(this, new UpdateWatch.Done() {
            @Override
            public void onDone(int updates, String error) {
                build();
                if (isFinishing()) return;
                int[] st = stats();
                Tip.show(FollowActivity.this, "检查完成：已安装 " + st[0] + " · 可更新 " + st[1]
                        + " · 可下载 " + st[2], true);
            }
        });
    }

    private String watchText() {
        // 2.16.11：59 秒以前会被算成「每 0 分钟」，这里交给 Fmt 统一处理
        if (!Prefs.autoCheck(this)) return "仅手动检查";
        long gap = UpdateWatch.intervalMs(this);
        if (gap <= 0) return "仅手动检查";
        return Fmt.everyGap(gap);
    }

    /** {已安装, 可更新, 可下载} */
    private int[] stats() {
        int ins = 0, upd = 0, dl = 0;
        for (Follows.Item it : Follows.all(this)) {
            if ("IPA".equals(kindOf(it))) continue;
            Detect.Result r = Detect.of(this, it.repo(), it, it.remote());
            if (r.exists() && r.evidence) {
                ins++;
                if (!TextUtils.isEmpty(it.remote()) && Ver.cmp(it.remote(), r.ver) > 0) upd++;
            } else {
                dl++;
            }
        }
        return new int[]{ins, upd, dl};
    }

    private List<Follows.Item> sorted() {
        List<Follows.Item> all = Follows.all(this);
        List<Follows.Item> out = new ArrayList<>();
        for (Follows.Item it : all) {
            if (typeFilter.equals("全部") || typeFilter.equals(kindOf(it))
                    || "全部".equals(kindOf(it))) out.add(it);
        }
        // 设置里勾了「可更新排最前」：本机装的是旧版 / 本地包比作者旧的那些提到最上面
        if (Prefs.followFirstUpdate(this)) {
            List<Follows.Item> up = new ArrayList<>();
            List<Follows.Item> rest = new ArrayList<>();
            for (Follows.Item it : out) {
                if (needsUpdate(it)) up.add(it);
                else rest.add(it);
            }
            up.addAll(rest);
            out = up;
        }
        if (!"全部".equals(typeFilter)) return out;
        // 全部里也把 APK / IPA 这类能直接装的排前面
        List<Follows.Item> head = new ArrayList<>();
        List<Follows.Item> tail = new ArrayList<>();
        for (Follows.Item it : out) {
            if ("APK".equals(kindOf(it)) || "IPA".equals(kindOf(it))) head.add(it);
            else tail.add(it);
        }
        head.addAll(tail);
        return head;
    }

    /** 这一条是不是「本机能更新」（含本地安装包待更新）。 */
    private boolean needsUpdate(Follows.Item it) {
        try {
            if ("IPA".equals(kindOf(it))) return false;
            String remote = it.remote();
            if (TextUtils.isEmpty(remote)) return false;
            Detect.Result r = Detect.of(this, it.repo(), it, remote);
            if (r.exists() && r.evidence && !TextUtils.isEmpty(r.ver)
                    && Ver.cmp(remote, r.ver) > 0) return true;
            LocalPacks.Pack lp = LocalPacks.find(this, it.name, it.full);
            return lp != null && !TextUtils.isEmpty(lp.ver) && Ver.cmp(remote, lp.ver) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String kindOf(Follows.Item it) {
        if (!TextUtils.isEmpty(it.kind)) return it.kind;
        return "其他";
    }

    private String lastSig = "";
    /** 识别没就绪时的自轮询：warm 的回调不保证回来，靠自己按 250ms 看缓存。 */
    private boolean warmPolling = false;

    /** 识别没就绪：每 250ms 看一次缓存，最多 24 次（≈6 秒），好了就重画。 */
    private void pollWarm(final int round) {
        if (isFinishing()) {
            warmPolling = false;
            return;
        }
        if (Detect.cached()) {
            warmPolling = false;
            build();
            return;
        }
        if (round >= 24) {
            warmPolling = false;
            if (list.getChildCount() == 1) {
                list.removeAllViews();
                TextView fail = new TextView(this);
                fail.setText("读不到已安装应用列表：请确认已授予「查询已安装应用」权限，或下拉刷新重试。");
                fail.setTextSize(12.5f);
                fail.setTextColor(Ui.textSecondary(this));
                fail.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), 0, Ui.dp(this, 10));
                list.addView(fail);
            }
            return;
        }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                pollWarm(round + 1);
            }
        }, 250);
    }

    /**
     * 显形兜底：把 content 里所有子孙的 alpha / 位移 / 缩放强制复位。
     *
     * 关注页会反复 build()，任何一次进场动画被打断（窗口还没 attach、动画被 cancel、
     * 重建时子 View 被换掉）都可能把内容留在 alpha=0 —— 表现就是「点进关注偶尔一片空白」。
     * 这里不依赖动画的 withEndAction，直接两段延时硬复位，并把「复位时确实有东西是隐藏的」
     * 记进日志（follow.reveal.fix），下次再有类似问题日志能直接指认。
     */
    private void revealGuard() {
        final View content = findViewById(android.R.id.content);
        if (content == null) return;
        final int[] delays = {260, 620, 1500};
        for (final int delay : delays) {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (isFinishing()) return;
                    int fixed = reveal(content);
                    if (fixed > 0) {
                        try {
                            org.json.JSONObject d = new org.json.JSONObject();
                            d.put("fixed", fixed);
                            d.put("atMs", delay);
                            d.put("rows", list == null ? -1 : list.getChildCount());
                            com.xunliu.downloader.log.Logx.eventWarn("ux", "follow.reveal.fix",
                                    "关注页有 " + fixed + " 个 View 停在半透明/位移状态，已复位", d);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, delay);
        }
    }

    /** 递归复位，返回被修过的 View 个数。 */
    private static int reveal(View v) {
        if (v == null) return 0;
        int n = 0;
        try {
            // 只复位「透明度/位移/缩放」，不动 visibility：empty 这类占位 View 本来就要 GONE
            if (v.getAlpha() < 0.999f) {
                v.animate().cancel();
                v.setAlpha(1f);
                n++;
            }
            if (v.getTranslationY() != 0f) {
                v.setTranslationY(0f);
                n++;
            }
            if (v.getScaleX() != 1f || v.getScaleY() != 1f) {
                v.setScaleX(1f);
                v.setScaleY(1f);
                n++;
            }
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) n += reveal(g.getChildAt(i));
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    private void build() {
        // 应用清单还没读好就先别急着画：否则每条都会去主线程扫包，列表还会显示「本机未找到」
        if (!Detect.cached()) {
            summary.setText("正在识别本机已安装应用与下载目录里的安装包…");
            // 以前这里直接 return：列表是空的、empty 也是 GONE，整页就只剩背景（日志里
            // page.enter FollowActivity 之后没有任何列表事件，就是这条路径）。先铺个占位。
            if (list.getChildCount() == 0) {
                TextView wait = new TextView(this);
                wait.setText("正在读取本机已安装的应用…");
                wait.setTextSize(12.5f);
                wait.setTextColor(Ui.textSecondary(this));
                wait.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), 0, Ui.dp(this, 14));
                list.addView(wait);
            }
            // warm 的回调不保证一定回来（并发 warm 可能被合并），所以自己再按 250ms 轮询最多 24 次
            if (!warmPolling) {
                warmPolling = true;
                pollWarm(0);
            }
            Detect.warm(getApplicationContext(), null);
            return;
        }
        List<Follows.Item> items = sorted();

        // 统计与摘要每次都重算：以前把签名判断放在前面，装完应用回来签名没变就直接返回，
        // 顶部那行「已安装 / 可更新 / 可下载」永远是旧的（甚至一直是 0），看起来像「没有统计」。
        int ins = 0, upd = 0, dl = 0, packUpd = 0;
        StringBuilder sg = new StringBuilder(items.size() + "|");
        for (Follows.Item it : items) {
            Detect.Result r = Detect.of(this, it.repo(), it, it.remote());
            boolean sure = r.exists() && r.evidence;
            String remote = Ver.strip(it.remote());
            boolean ios = "IPA".equals(kindOf(it));
            if (!ios) {
                if (sure) {
                    ins++;
                    if (!TextUtils.isEmpty(remote) && Ver.cmp(remote, r.ver) > 0) upd++;
                } else {
                    LocalPacks.Pack lp = LocalPacks.find(this, it.name, it.full);
                    if (lp != null && !TextUtils.isEmpty(remote) && Ver.cmp(remote, lp.ver) > 0) {
                        packUpd++;
                        upd++;
                    } else {
                        dl++;
                    }
                }
            }
            sg.append(it.full).append(':').append(it.tag).append(':')
                    .append(it.latestTag).append(':').append(it.ts)
                    .append(':').append(sure ? "1" : "0").append(r.ver).append(';');
        }
        paintSummary(items.size(), ins, upd, dl, packUpd);

        String sig = sg.toString();
        if (sig.equals(lastSig) && list.getChildCount() > 0) return;
        boolean firstPaint = lastSig.isEmpty();
        lastSig = sig;
        list.removeAllViews();
        if (items.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            return;
        }
        empty.setVisibility(View.GONE);

        int i = 0;
        for (final Follows.Item it : items) {
            View r = row(it);
            if (i > 0) {
                // 卡内行之间 1dp #33B4C6D7 细线（不是每条一张卡，也没有大间距）
                View line = new View(this);
                line.setBackgroundColor(0x33B4C6D7);
                line.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
                list.addView(line);
            }
            list.addView(r);
            i++;
        }
        // 整页内容就位后由 revealGuard 统一保底显形；这里只记录一行，方便日志核对有没有画出来
        revealGuard();
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("rows", list.getChildCount());
            d.put("total", items.size());
            com.xunliu.downloader.log.Logx.event("ux", "follow.render",
                    "关注页渲染 " + list.getChildCount() + " 行", d);
        } catch (Throwable ignored) {
        }
    }

    /** 副标题：一行说清「N 个关注 · M 个可更新 · 每 6 小时自动检查」，不再有第二行「盯着 xxx」。 */
    private void paintSummary(int total, int ins, int upd, int dl, int packUpd) {
        if (total <= 0) {
            summary.setText("还没有关注 · 在资源面板点「关注」就能跟进作者的新版本");
            summary.setTextSize(12f);
            return;
        }
        String head = total + " 个关注 · " + upd + " 个可更新 · " + watchText();
        android.text.SpannableString sp = new android.text.SpannableString(head);
        try {
            highlight(sp, head, upd + " 个可更新", 0xFF3B7BF6);
        } catch (Throwable ignored) {
        }
        summary.setText(sp);
        summary.setTextSize(12f);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }

    private static void highlight(android.text.SpannableString sp, String all, String part, int color) {
        int i = all.indexOf(part);
        if (i < 0) return;
        sp.setSpan(new android.text.style.ForegroundColorSpan(color), i, i + part.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                i, i + part.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private View row(final Follows.Item it) {
        final String kindNow = kindOf(it);
        final boolean ios = "IPA".equals(kindNow);
        final Detect.Result ins = ios ? new Detect.Result() : Detect.of(this, it.repo(), it, it.remote());
        final boolean iosNewer = ios && !TextUtils.isEmpty(it.latestTag)
                && !TextUtils.isEmpty(it.tag) && Ver.cmp(it.latestTag, it.tag) > 0;
        final String remote = Ver.strip(it.remote());
        // 只认「实证」：包名来自安装包 / 本地索引 / 手动指定。名字像不算。
        final boolean insSure = ins.exists() && ins.evidence;
        final boolean noRes = RepoVer.noRes(it.full);
        final boolean canUpdate = insSure && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, ins.ver) > 0;
        // 本机 >= 作者最新：显示「已安装 · 已是最新」，绝不出现「本机 v2.19.0 · 最新 v2.18.4」这种矛盾
        final boolean upToDate = insSure && !canUpdate;
        // 本机没装、但下过旧版本的安装包（apk/apks/xapk/zip）：作者发新版一样算可更新
        final LocalPacks.Pack pack = ios ? null : LocalPacks.find(this, it.name, it.full);
        final boolean packUpdate = pack != null && !canUpdate && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, pack.ver) > 0;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackgroundColor(0x00000000);      // 行透明：玻璃底在整张 list 上
        card.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        card.setClickable(true);
        Anim.press(card, 0.98f);

        // 头像：统一 46dp 圆形；网络图 centerCrop + 圆裁剪，没图/失败用首字母柔和渐变圆兜底
        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(this);
        int side = Ui.dp(this, 46);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(this, 12);
        iconBox.setLayoutParams(ilp);
        int[] cs = it.repo().colors();
        iconBox.setBackground(Ui.gradient(this, 999f, cs[0], cs[1]));
        TextView letter = new TextView(this);
        letter.setText(TextUtils.isEmpty(it.name) ? "G" : it.name.substring(0, 1).toUpperCase());
        letter.setTextSize(16f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(android.view.Gravity.CENTER);
        iconBox.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setVisibility(View.GONE);
        iconBox.addView(avatar, new android.widget.FrameLayout.LayoutParams(-1, -1));
        bindAvatar(it, avatar, letter);
        card.addView(iconBox);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView name = new TextView(this);
        name.setText(it.name);
        name.setTextSize(15f);
        name.setTextColor(Ui.col(this, R.color.ink_card));   // #111827
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);

        // 副标题只留一行：本机 vX · 最新 vY（长版本号如 Shizuku fix01… 单行省略）
        TextView meta = new TextView(this);
        StringBuilder sb = new StringBuilder();
        if (noRes) {
            sb.append("作者没上传安装包");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (ios) {
            sb.append("iOS 包");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (canUpdate) {
            sb.append("本机 ").append(Ver.show(ins.ver, "?"))
                    .append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (upToDate) {
            sb.append("本机 ").append(Ver.show(ins.ver, "?")).append(" · 已是最新");
        } else if (ins.exists()) {
            // 认出来但证据不够硬（名字只像了一半）：不写「已安装」，只提示可确认
            sb.append("疑似本机 ").append(Ver.show(ins.ver, "?")).append(" · 长按可指定");
        } else if (pack != null) {
            sb.append("本地包 ").append(Ver.show(pack.ver, "?"))
                    .append("（").append(pack.ext().toUpperCase(java.util.Locale.US)).append("）");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (!TextUtils.isEmpty(remote)) {
            sb.append("最新 ").append(Ver.show(remote, "?")).append(" · 长按可指定");
        } else {
            sb.append("等待检查作者版本…");
        }
        meta.setText(sb.toString());
        meta.setTextSize(12f);
        meta.setTextColor(Ui.textSecondary(this));
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(this, 3), 0, 0);
        texts.addView(meta);
        card.addView(texts);

        // 右侧徽标：缩小、柔和（浅色底 + 彩色文字），圆角 999dp
        TextView tag = new TextView(this);
        String badgeText;
        int badgeTextColor, badgeFill;
        if (iosNewer) {
            badgeText = "有新版本";
            badgeTextColor = 0xFF2563EB;
            badgeFill = softFill(0xFFEAF2FF, 0x2A2563EB);
        } else if (ios) {
            badgeText = "iOS 包";
            badgeTextColor = 0xFF667085;
            badgeFill = softFill(0xFFEEF2F6, 0x2A98A2B3);
        } else if (canUpdate) {
            badgeText = "可更新";
            badgeTextColor = 0xFF16803C;
            badgeFill = softFill(0xFFE7F7EE, 0x2A16A34A);
        } else if (noRes) {
            badgeText = "无资源";
            badgeTextColor = 0xFF667085;
            badgeFill = softFill(0xFFEEF2F6, 0x2A98A2B3);
        } else if (packUpdate) {
            badgeText = "本地包可更新";
            badgeTextColor = 0xFFB45309;
            badgeFill = softFill(0xFFFFF4E5, 0x2AF59E0B);
        } else if (insSure) {
            badgeText = "已安装";
            badgeTextColor = 0xFF667085;
            badgeFill = softFill(0xFFEEF2F6, 0x2A98A2B3);
        } else {
            badgeText = "可下载";
            badgeTextColor = 0xFF667085;
            badgeFill = softFill(0xFFEEF2F6, 0x2A98A2B3);
        }
        tag.setText(badgeText);
        tag.setTextSize(11f);
        tag.setSingleLine(true);
        tag.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        tag.setTextColor(badgeTextColor);
        tag.setBackground(Ui.solid(this, 999f, badgeFill));
        if (canUpdate || packUpdate || iosNewer) tag.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(this, 10);
        card.addView(tag, tlp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("FollowActivity", "关注条目 " + it.name);
                if (noRes) {
                    try {
                        android.content.Intent i = new android.content.Intent(FollowActivity.this, AuthorActivity.class);
                        i.putExtra(AuthorActivity.EXTRA_LOGIN, it.owner);
                        i.putExtra(AuthorActivity.EXTRA_REPO, it.full);
                        startActivity(i);
                    } catch (Throwable ignored) {
                    }
                    return;
                }
                if (!ios && !ins.exists() && askBind(it)) return;
                try {
                    RepoSheet.open(FollowActivity.this, it.repo(), null);
                } catch (Throwable e) {
                    Tip.show(FollowActivity.this, "打开资源出错，稍后再试");
                }
            }
        });
        card.setOnLongClickListener(new android.view.View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                // 没匹配上本机应用时，长按直接给「搜索 + 挑应用」——这是最常做的一件事；
                // 匹配上了才弹原来的菜单（手动指定 / 取消关注）。
                if (!ios && !insSure) {
                    pickApp(it);
                } else {
                    menu(it);
                }
                return true;
            }
        });
        return card;
    }

    /** 浅色徽标底：深色模式给同色系的低透明版本，避免一大块饱和色。 */
    private int softFill(int light, int dark) {
        try {
            return Ui.isDark(this) ? dark : light;
        } catch (Throwable t) {
            return light;
        }
    }

    /** 长按：手动指定已安装应用 / 取消关注。 */
    private void menu(final Follows.Item it) {
        MenuSheet.show(this, it.name,
                new String[]{"手动指定本机已安装的应用", "取消关注"},
                new String[]{"带搜索，应用名和仓库名对不上时用这个", "从关注列表移除"},
                new MenuSheet.Pick() {
                    @Override
                    public void onPick(int which) {
                        if (which == 0) {
                            pickApp(it);
                        } else {
                            Follows.remove(FollowActivity.this, it.full);
                            build();
                        }
                    }
                });
    }

    /** 自动识别不到时：列候选，点一下就绑定；返回 true 表示已把弹窗接管。 */
    private boolean askBind(final Follows.Item it) {
        final List<Detect.Result> cands = Detect.candidates(this, it.repo(), it.remote(), 6);
        if (cands.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("本机没找到 " + it.name)
                    .setMessage("要么确实没装，要么应用名和仓库名对不上。\n\n"
                            + "可以点「手动指定」从本机应用里挑一个，之后都按这个包名精确比较版本。")
                    .setNegativeButton("先去下载", null)
                    .setPositiveButton("手动指定", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            pickApp(it);
                        }
                    }).show();
            return true;
        }
        final String[] labels = new String[cands.size()];
        final String[] descs = new String[cands.size()];
        for (int i = 0; i < cands.size(); i++) {
            Detect.Result r = cands.get(i);
            labels[i] = (TextUtils.isEmpty(r.label) ? r.pkg : r.label)
                    + "  v" + (TextUtils.isEmpty(r.ver) ? "?" : r.ver);
            descs[i] = r.pkg + " · 可信度 " + r.score;
        }
        MenuSheet.show(this, "这是本机的 " + it.name + " 吗？", labels, descs, new MenuSheet.Pick() {
            @Override
            public void onPick(int which) {
                Follows.bind(FollowActivity.this, it.full, cands.get(which).pkg);
                Tip.show(FollowActivity.this, "已绑定，以后按这个包名检查");
                build();
            }
        });
        return true;
    }

    /**
     * 从本机应用里挑一个（只列第三方应用）：带搜索框，输入应用名或包名就能定位。
     *
     * 场景：仓库叫 NinebotDebug、本机应用叫「九号出行」，名字对不上，自动识别永远认不出。
     * 以前只能在一长串应用里翻，现在两个字就能筛出来；选完写进 PkgIndex（src=manual），
     * 以后按包名精确比版本，不再靠猜。
     */
    private void pickApp(final Follows.Item it) {
        String bound = "";
        try {
            bound = PkgIndex.pkg(this, it.full);
            if (!"manual".equals(PkgIndex.src(this, it.full))) bound = "";
        } catch (Throwable ignored) {
        }
        PickAppSheet.show(this, it.full, it.name, bound,
                new Runnable() {
                    @Override
                    public void run() {
                        build();          // 绑定已写入，重画列表即可
                    }
                },
                bound.isEmpty() ? null : new Runnable() {
                    @Override
                    public void run() {
                        Tip.show(FollowActivity.this, "已恢复自动识别");
                        build();
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        Follows.remove(FollowActivity.this, it.full);
                        build();
                    }
                });
    }

    /** 圆形头像：网络图按 centerCrop 填满再圆裁剪；缩放后仍清晰（filterBitmap）。 */
    private android.graphics.drawable.Drawable roundCrop(android.graphics.Bitmap bmp) {
        androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(getResources(), bmp);
        d.setCircular(true);
        d.setAntiAlias(true);
        d.setFilterBitmap(true);
        d.setGravity(android.view.Gravity.FILL);   // 填满 = centerCrop，不拉伸变形
        return d;
    }

    private void bindAvatar(final Follows.Item it, final ImageView iv, final TextView letter) {
        String url = TextUtils.isEmpty(it.avatar)
                ? ("https://github.com/" + it.owner + ".png?size=120") : it.avatar;
        if (TextUtils.isEmpty(it.owner)) return;
        android.graphics.Bitmap cached = ImageLoader.cached(url);
        if (cached != null) {
            iv.setImageDrawable(roundCrop(cached));
            iv.setVisibility(View.VISIBLE);
            letter.setVisibility(View.GONE);
            return;
        }
        iv.setTag(url);
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(android.graphics.Bitmap bmp) {
                if (bmp == null || iv.getTag() == null || !iv.getTag().equals(url)) return;
                iv.setImageDrawable(roundCrop(bmp));
                iv.setVisibility(View.VISIBLE);
                letter.setVisibility(View.GONE);
            }
        });
    }
}
