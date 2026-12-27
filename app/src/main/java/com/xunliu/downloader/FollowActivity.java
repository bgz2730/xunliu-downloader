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
    private String typeFilter = "全部";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_follow);
        Backdrop.install(this);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
        Ui.bars(this, Prefs.dark(this));
        CrashGuard.install(this);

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
                                Ui.dp(FollowActivity.this, 14), Ui.dp(FollowActivity.this, 6));
                        return insets;
                    }
                });

        list = findViewById(R.id.list);
        // 目标稿：整个列表是一张玻璃卡，行与行之间靠留白和分割线，不再「一行一张卡」
        list.setBackgroundResource(R.drawable.bg_glass_card);
        list.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        list.setClipToPadding(false);
        filters = findViewById(R.id.filters);
        empty = findViewById(R.id.empty);
        summary = findViewById(R.id.summary);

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
                    .append(remote.isEmpty() ? "（作者版本未知）" : "（作者最新 v" + remote + "）");
            if (r.exists()) {
                sb.append("\n   本机：").append(r.pkg).append(" v").append(r.ver)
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

    /** 顶部一个 root 状态胶囊：点一下就去申请/复查 root。 */
    private void rootChip() {
        TextView chip = new TextView(this);
        int st = Root.state(this);
        chip.setText("root：" + Root.text(this));
        chip.setTextSize(10f);
        chip.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        chip.setTextColor(st == Root.GRANTED ? Ui.col(this, R.color.success) : Ui.textHint(this));
        chip.setBackground(Ui.chip(this, 13f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 6);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tip.show(FollowActivity.this, "正在向系统申请 root…");
                Root.request(FollowActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        Tip.show(FollowActivity.this, Root.state(FollowActivity.this) == Root.GRANTED
                                        ? "已获得最高权限，检查会更全面" : "没拿到 root，继续用普通权限", true);
                        rootChip();
                        build();
                    }
                });
            }
        });
        filters.addView(chip);
    }

    private void buildFilters() {
        filters.removeAllViews();
        final String[] types = {"全部", "APK", "IPA"};
        for (final String t : types) {
            TextView chip = new TextView(this);
            chip.setText(t);
            chip.setTextSize(11f);
            chip.setPadding(Ui.dp(this, 13), Ui.dp(this, 6), Ui.dp(this, 13), Ui.dp(this, 6));
            boolean on = typeFilter.equals(t);
            chip.setTextColor(on ? 0xFFFFFFFF : Ui.textSecondary(this));
            chip.setBackground(on ? Ui.gradient(this, 14f, 0xFF5B93F8, 0xFF3B7BF6)
                    : Ui.chip(this, 14f));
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
        // 类型胶囊重建后，root 状态胶囊要跟着补回来（否则点一次筛选就没了）
        rootChip();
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
        return Fmt.everyGap(UpdateWatch.intervalMs(this));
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

    private static String kindOf(Follows.Item it) {
        if (!TextUtils.isEmpty(it.kind)) return it.kind;
        return "其他";
    }

    private String lastSig = "";

    private void build() {
        // 应用清单还没读好就先别急着画：否则每条都会去主线程扫包，列表还会显示「本机未找到」
        if (!Detect.cached()) {
            summary.setText("正在识别本机已安装应用与下载目录里的安装包…");
            Detect.warm(getApplicationContext(), new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) build();
                }
            });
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
            // 错峰浮入：一屏关注一次性「啪」地出现太生硬
            if (firstPaint && i < 8) Anim.riseIn(r, 35L * i);
            if (i > 0) list.addView(Ui.hairline(this));   // 目标稿：卡内行之间一条 1dp 细线
            list.addView(r);
            i++;
        }
    }

    /** 顶部统计：已安装 / 可更新 / 可下载 三个数字上色 + 账号与自动检查信息。 */
    private void paintSummary(int total, int ins, int upd, int dl, int packUpd) {
        if (total <= 0) {
            summary.setText("还没有关注 · 在资源面板点「关注」就能跟进作者的新版本"
                    + "\n" + watchText());
            summary.setTextSize(11.5f);
            return;
        }
        String acct = "";
        try {
            acct = GithubApi.user(this);
        } catch (Throwable ignored) {
        }
        String head = "已安装 " + ins + " · 可更新 " + upd + " · 可下载 " + dl
                + (packUpd > 0 ? "（本地包待更新 " + packUpd + "）" : "");
        String tail = (TextUtils.isEmpty(acct) ? "未登录 · 关注仅存本机" : "跟随账号 @" + acct)
                + " · " + total + " 个关注 · " + watchText() + " · " + safeFeed();
        android.text.SpannableString sp = new android.text.SpannableString(head + "\n" + tail);
        try {
            highlight(sp, head, "已安装 " + ins, Ui.col(this, R.color.success));
            highlight(sp, head, "可更新 " + upd, 0xFF3B7BF6);
            highlight(sp, head, "可下载 " + dl, Ui.textSecondary(this));
        } catch (Throwable ignored) {
        }
        summary.setText(sp);
        summary.setTextSize(11.5f);
        summary.setLineSpacing(Ui.dp(this, 4), 1f);
    }

    private static void highlight(android.text.SpannableString sp, String all, String part, int color) {
        int i = all.indexOf(part);
        if (i < 0) return;
        sp.setSpan(new android.text.style.ForegroundColorSpan(color), i, i + part.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                i, i + part.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private String safeFeed() {
        try {
            return AuthorFeed.summary(this);
        } catch (Throwable t) {
            return "作者动态待检查";
        }
    }

    private View row(final Follows.Item it) {
        final String kindNow = kindOf(it);
        final boolean ios = "IPA".equals(kindNow);
        final Detect.Result ins = ios ? new Detect.Result() : Detect.of(this, it.repo(), it, it.remote());
        final boolean iosNewer = ios && !TextUtils.isEmpty(it.latestTag)
                && !TextUtils.isEmpty(it.tag) && Ver.cmp(it.latestTag, it.tag) > 0;
        final String remote = Ver.strip(it.remote());
        // 只有「证据确凿」才写已安装：包名是下载来的 / 手动指定过 / 名字完全一致。
        // 「有点像」的匹配只作为提示，避免把没装的写成已装。
        // 只认「实证」：包名来自安装包 / 本地索引 / 手动指定。名字像不算。
        final boolean insSure = ins.exists() && ins.evidence;
        final boolean noRes = RepoVer.noRes(it.full);
        final boolean canUpdate = insSure && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, ins.ver) > 0;
        final boolean localNewer = insSure && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, ins.ver) < 0;
        // 本机没装、但下过旧版本的安装包（apk/apks/xapk/zip）：作者发新版一样算可更新
        final LocalPacks.Pack pack = ios ? null : LocalPacks.find(this, it.name, it.full);
        final boolean packUpdate = pack != null && !canUpdate && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, pack.ver) > 0;

        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackgroundColor(0x00000000);      // 行透明：玻璃底在 list 上
        int pad = Ui.dp(this, 14);
        card.setPadding(pad, Ui.dp(this, 12), pad, Ui.dp(this, 12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = 0;
        card.setLayoutParams(clp);
        card.setClickable(true);
        Anim.press(card, 0.98f);

        if (canUpdate || packUpdate) {
            View bar = new View(this);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 3), Ui.dp(this, 38));
            blp.rightMargin = Ui.dp(this, 10);
            bar.setLayoutParams(blp);
            bar.setBackground(Ui.solid(this, 2f, Ui.col(this, R.color.success)));
            card.addView(bar);
        }

        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(this);
        int side = Ui.dp(this, 48);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(this, 12);
        iconBox.setLayoutParams(ilp);
        int[] cs = it.repo().colors();
        iconBox.setBackground(Ui.gradient(this, 999f, cs[0], cs[1]));   // 圆形头像底座
        TextView letter = new TextView(this);
        letter.setText(TextUtils.isEmpty(it.name) ? "G" : it.name.substring(0, 1).toUpperCase());
        letter.setTextSize(17f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(android.view.Gravity.CENTER);
        iconBox.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        ImageView avatar = new ImageView(this);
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
        name.setTextSize(14f);
        name.setTextColor(Ui.textPrimary(this));
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);

        TextView meta = new TextView(this);
        StringBuilder sb = new StringBuilder();
        if (noRes) {
            sb.append("作者没上传可下载的安装包 · 点开看主页");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 v").append(remote);
        } else if (ios) {
            sb.append("iOS 安装包 · 安卓本机装不了，只跟进版本");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 作者最新 v").append(remote);
        } else if (insSure) {
            // Aurora Clean：第二行只留两个版本号，状态交给右侧小徽标
            sb.append("本机 v").append(TextUtils.isEmpty(ins.ver) ? "?" : ins.ver);
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 v").append(remote);
        } else if (ins.exists()) {
            // 认出来但证据不够硬（例如名字只像了一半）：不写「已安装」，只提示可确认
            sb.append("本机疑似有同类应用 v").append(TextUtils.isEmpty(ins.ver) ? "?" : ins.ver)
                    .append(" · 长按可指定");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 作者最新 v").append(remote);
        } else if (pack != null) {
            sb.append("本机未装 · 本地包 v").append(pack.ver)
                    .append("（").append(pack.ext().toUpperCase(java.util.Locale.US)).append("）");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 作者最新 v").append(remote);
        } else if (!TextUtils.isEmpty(remote)) {
            sb.append("本机未找到 · 作者最新 v").append(remote).append(" · 认不出可长按指定");
        } else {
            sb.append("等待检查作者版本…");
        }
        meta.setText(sb.toString());
        meta.setTextSize(10.5f);
        meta.setTextColor(Ui.textTertiary(this));
        meta.setMaxLines(2);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(this, 3), 0, 0);
        texts.addView(meta);

        TextView subline = new TextView(this);
        String pkgLine;
        if (insSure && !TextUtils.isEmpty(ins.pkg)) {
            pkgLine = ins.pkg;
        } else if (!ios) {
            // 顺手把「这台机器到底扫到了多少应用」写出来：认不出时用户能判断是没装还是没扫到
            int[] cnt = Detect.counts(this);
            pkgLine = "@" + it.owner + " · 已扫描 " + cnt[0] + " 个应用（第三方 " + cnt[1] + "）";
        } else {
            pkgLine = "@" + it.owner;
        }
        subline.setText(("全部".equals(kindNow) ? "关注全部" : "关注 " + kindNow) + " · " + pkgLine);
        subline.setTextSize(9.5f);
        subline.setTextColor(Ui.textHint(this));
        subline.setPadding(0, Ui.dp(this, 2), 0, 0);
        subline.setSingleLine(true);
        subline.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(subline);
        card.addView(texts);

        TextView tag = new TextView(this);
        int tp = Ui.dp(this, 8);
        tag.setPadding(tp, Ui.dp(this, 3), tp, Ui.dp(this, 3));
        tag.setTextSize(10f);
        if (iosNewer) {
            tag.setText("有新版本");
            tag.setTextColor(0xFFFFFFFF);
            tag.setBackground(Ui.gradient(this, 11f, 0xFF9BB8FF, 0xFF5A7BF0));
            tag.getPaint().setFakeBoldText(true);
        } else if (ios) {
            tag.setText("iOS 包");
            tag.setTextColor(Ui.textTertiary(this));
            tag.setBackground(Ui.chip(this, 11f));
        } else if (canUpdate) {
            tag.setText("可更新");
            tag.setTextColor(Ui.col(this, R.color.success));
            tag.setBackground(Ui.solid(this, 8f, Ui.isDark(this) ? 0x2A16A34A : 0xFFE7F7EC));
            tag.getPaint().setFakeBoldText(true);
        } else if (noRes) {
            tag.setText("无资源");
            tag.setTextColor(Ui.textTertiary(FollowActivity.this));
            tag.setBackground(Ui.chip(FollowActivity.this, 11f));
        } else if (packUpdate) {
            tag.setText("本地包可更新");
            tag.setTextColor(Ui.col(this, R.color.warn));
            tag.setBackground(Ui.solid(this, 8f, Ui.isDark(this) ? 0x2AF59E0B : 0xFFFFF4E5));
            tag.getPaint().setFakeBoldText(true);
        } else if (insSure && localNewer) {
            tag.setText("本机较新");
            tag.setTextColor(Ui.col(this, R.color.success));
            tag.setBackground(Ui.chip(this, 11f));
        } else if (insSure) {
            tag.setText("已是最新");
            tag.setTextColor(Ui.col(this, R.color.success));
            tag.setBackground(Ui.chip(this, 11f));
        } else {
            tag.setText("可下载");
            tag.setTextColor(Ui.textTertiary(this));
            tag.setBackground(Ui.chip(this, 11f));
        }
        card.addView(tag);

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
                menu(it);
                return true;
            }
        });
        return card;
    }

    /** 长按：取消关注 / 手动指定已安装应用 / root 深度检查。 */
    private void menu(final Follows.Item it) {
        MenuSheet.show(this, it.name,
                new String[]{"手动指定本机已安装的应用", "root 深度检查（更全面）", "取消关注"},
                new String[]{"应用名和仓库名对不上时用这个", "读出被桌面隐藏的应用", "从关注列表移除"},
                new MenuSheet.Pick() {
                    @Override
                    public void onPick(int which) {
                        if (which == 0) {
                            pickApp(it);
                        } else if (which == 1) {
                            rootScan();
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
                    .setNeutralButton("root 检查", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            rootScan();
                        }
                    })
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

    /** 从本机应用里手动挑一个（只列第三方应用，按名字排）。 */
    private void pickApp(final Follows.Item it) {
        List<Detect.App> apps = Detect.apps(this);
        final List<Detect.App> pick = new ArrayList<>();
        for (Detect.App a : apps) {
            if (a.system) continue;
            pick.add(a);
        }
        java.util.Collections.sort(pick, new java.util.Comparator<Detect.App>() {
            @Override
            public int compare(Detect.App x, Detect.App y) {
                return x.label.compareToIgnoreCase(y.label);
            }
        });
        if (pick.isEmpty()) {
            Tip.show(this, "读不到已安装应用，请先给「查询已安装应用」权限", true);
            return;
        }
        final String[] labels = new String[pick.size()];
        final String[] descs = new String[pick.size()];
        for (int i = 0; i < pick.size(); i++) {
            Detect.App a = pick.get(i);
            labels[i] = (TextUtils.isEmpty(a.label) ? a.pkg : a.label)
                    + "  v" + (TextUtils.isEmpty(a.ver) ? "?" : a.ver);
            descs[i] = a.pkg;
        }
        MenuSheet.show(this, "选择本机的 " + it.name, labels, descs, new MenuSheet.Pick() {
            @Override
            public void onPick(int which) {
                Follows.bind(FollowActivity.this, it.full, pick.get(which).pkg);
                build();
            }
        });
    }

    private void rootScan() {
        MenuSheet.confirm(this, "root 深度检查",
                "系统会弹一个 root 授权框，同意后只用它把 /data/app 里被隐藏的安装列出来，"
                        + "用来认那些桌面看不到的应用。\n\n不给 root 也能正常用：普通权限已经能查到绝大多数已安装应用。",
                "去授权", new Runnable() {
                    @Override
                    public void run() {
                        Tip.show(FollowActivity.this, "正在请求 root 权限…");
                        Root.request(FollowActivity.this, new Runnable() {
                            @Override
                            public void run() {
                                Tip.show(FollowActivity.this,
                                        Root.state(FollowActivity.this) == Root.GRANTED
                                                ? ("已获得 root，多读到 " + RootScan.extras().size() + " 个包")
                                                : "未获得 root 权限，继续用普通权限检查", true);
                                Detect.invalidate();
                                rootChip();
                                build();
                            }
                        });
                    }
                }, "不用", null);
    }

    private void bindAvatar(final Follows.Item it, final ImageView iv, final TextView letter) {
        String url = TextUtils.isEmpty(it.avatar)
                ? ("https://github.com/" + it.owner + ".png?size=120") : it.avatar;
        if (TextUtils.isEmpty(it.owner)) return;
        android.graphics.Bitmap cached = ImageLoader.cached(url);
        if (cached != null) {
            iv.setImageDrawable(RepoSheet.circle(this, cached));
            iv.setVisibility(View.VISIBLE);
            letter.setVisibility(View.GONE);
            return;
        }
        iv.setTag(url);
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(android.graphics.Bitmap bmp) {
                if (bmp == null || iv.getTag() == null || !iv.getTag().equals(url)) return;
                iv.setImageDrawable(RepoSheet.circle(FollowActivity.this, bmp));
                iv.setVisibility(View.VISIBLE);
                letter.setVisibility(View.GONE);
            }
        });
    }
}
