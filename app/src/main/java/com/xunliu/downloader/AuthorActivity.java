package com.xunliu.downloader;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import android.widget.LinearLayout;

import com.xunliu.downloader.log.Track;

import java.util.ArrayList;
import java.util.List;

/** 作者主页：头像、简介、关注数据，以及 TA 名下可以下载的仓库。 */
public class AuthorActivity extends AppCompatActivity {
    /** 作者头像地址：主页小窗的标题位置也显示同一张头像。 */
    private String avaUrl = "";

    /** 2.30.338：卡壳内叠层 —— 外卡（窗口宽高 / 圆角 / 描边 / 把手）一点不动，
     *  点「GitHub 主页」「讨论区」只把卡里的内容换掉，关上再换回作者页。 */
    private android.widget.FrameLayout innerPane;
    private ProfileSheet.Embed innerWeb;


    public static final String EXTRA_LOGIN = "login";
    public static final String EXTRA_REPO = "repo";
    /** 作者来自哪个平台："gh"（默认）或 "ge"。页内所有请求、外链、按钮都按它分流。 */
    public static final String EXTRA_SOURCE = "source";
    /** 2.30.268：从资源详情里点作者进来 —— 不带自己的标题条，直接当一层内容卡盖上去。 */
    public static final String EXTRA_EMBED = "embed";
    private boolean embed = false;

    /** 这位作者是 Gitee 上的：资料/仓库走 Gitee 接口，链接指向 gitee.com。 */
    private boolean ge;

    private final List<Repo> items = new ArrayList<>();
    /** 全部 / 软件（APK） / 源码 · 库，作者仓库按类型归类。 */
    private final List<Repo> allItems = new ArrayList<>();
    /** 作者资源搜索关键词（只在这位作者的仓库里过滤，不发请求）。 */
    private String keyword = "";
    private String typeFilter = "全部";
    private StoreAdapter adapter;
    private View content;
    private String login;
    /** 仓库行容器（不是 RecyclerView，见 onCreate 里的注释）。 */
    private LinearLayout repoBox;
    /** 正在逐帧塞行；还有新一批要画就记个脏标记，塞完再重画一次。 */
    private final java.util.concurrent.atomic.AtomicBoolean rendering =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    /** 2.30.340：行对象池。以前每次重画都 onCreateViewHolder 重新 inflate + 重载头像，
     *  打一个字、补一次 tag、1.2 秒后的补刷各重建一遍 51 行 —— 卡，而且头像会跟着重来。 */
    private final java.util.List<StoreAdapter.VH> rowPool = new java.util.ArrayList<>();
    private volatile boolean renderDirty = false;
    private volatile int renderGen = 0;
    /** 2.30.462：仓库列表状态 —— 区分「还在加载」「请求失败」「真的一个仓库都没有」，别再一律说没仓库。 */
    private boolean reposLoaded = false;
    private String reposError = null;
    /** 2.30.462：上一次预热翻译队列的筛选组合（关键词+分类+条数），只换筛选词条数没变也要重灌。 */
    private String prewarmedKey = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        setContentView(R.layout.activity_author);
        // 作者主页做成「和讨论区一样的浮窗」：底部浮起、圆角玻璃卡、高度封顶，
        // 不再是一整页翻过去，也不跳任何浏览器
        sheetWindow();
        Ui.bars(this, Prefs.dark(this));
        Backdrop.install(this);
        setupAsCard();
        setupInnerPane();

        // 2.30.268：嵌入模式 = 外层不动（还是底下那张资源详情），只把作者内容换上来。
        // 所以自己那套标题条（返回/关闭/分隔线）整条不画，不然就是「翻了一页」。
        embed = getIntent().getBooleanExtra(EXTRA_EMBED, false);
        if (embed) {
            // 页头不整条拿掉：留一枚 ✕ 收这一层，但去掉「‹ 作者主页」这套独立页面的样子，
            // 高度压到 40dp、分隔线不画 —— 看着就是底下那张卡自己长出来的一块内容。
            View h = findViewById(R.id.header);
            if (h != null) {
                View backV = findViewById(R.id.back);
                if (backV != null) backV.setVisibility(View.GONE);
                if (h instanceof android.view.ViewGroup
                        && ((android.view.ViewGroup) h).getChildCount() > 1) {
                    View titleV = ((android.view.ViewGroup) h).getChildAt(1);
                    if (titleV instanceof TextView) {
                        ((TextView) titleV).setText("");
                        ((TextView) titleV).setTextSize(0f);
                    }
                }
                android.view.ViewGroup.LayoutParams hlp = h.getLayoutParams();
                if (hlp != null) {
                    hlp.height = Ui.dp(this, 40);
                    h.setLayoutParams(hlp);
                }
            }
            View hl = findViewById(R.id.headerLine);
            if (hl != null) hl.setVisibility(View.GONE);
            // 统计格从两排（3+2）收成一排，关注/正在关注并进下面那行小字 —— 卡片矮一截
            View r2 = findViewById(R.id.statsRow2);
            if (r2 != null) r2.setVisibility(View.GONE);
            // 关这一层已经由 setupAsCard 的「点卡外暗区」兜着，卡内点击必须保持不冒泡
            // （这里再挂个 finish 会把整张卡变成关闭按钮）
            // 卡宽/卡位交给 setupAsCard 那套（2.30.269 已照资源详情卡对齐），这里不再改 padding
        }

        content = findViewById(R.id.content);
        // 2.30.215：照稿的 .profile-card —— 纯白 + 1px 淡粉边 + 20dp 圆角，不再用玻璃底
        // 2.30.270：作者卡外面那层 20dp 大框去掉 —— 资源详情卡里没有「卡中卡」，
        // 多这一层框，两张卡摆一起就是两个不同的东西。
        findViewById(R.id.profileCard).setBackground(null);
        findViewById(R.id.profileCard).setPadding(0, Ui.dp(this, 6), 0, 0);
        // 头像：稿里是 68dp 圆 + 3dp 白边，白边用 padding 让出
        View av0 = findViewById(R.id.avatar);
        if (av0 != null) {
            av0.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
            av0.setBackground(Ui.solid(this, 99f, Ui.isDark(this) ? 0xFF262B33 : 0xFFFFFFFF));
        }
        // 顶栏：返回与关闭都是圆底字钮，底下一根 1px 淡粉分隔
        View backV = findViewById(R.id.back);
        if (backV != null) {
            backV.setBackground(Ui.solid(this, 99f, Ui.isDark(this) ? 0xFF262B33 : 0xFFF5EFF3));
        }
        View closeV = findViewById(R.id.closeBtn);
        if (closeV != null) {
            closeV.setBackground(Ui.solid(this, 99f, Ui.isDark(this) ? 0xFF262B33 : 0xFFF5EFF3));
            closeV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }
        View line = findViewById(R.id.headerLine);
        if (line != null) {
            line.setBackgroundColor(Ui.isDark(this) ? 0x14FFFFFF : 0xFFF2E8EE);
        }

        login = getIntent().getStringExtra(EXTRA_LOGIN);
        if (TextUtils.isEmpty(login)) {
            finish();
            return;
        }
        ge = Repo.GE.equals(getIntent().getStringExtra(EXTRA_SOURCE));

        // 仓库行不再由 RecyclerView 托管：它 wrap_content 待在 ScrollView 里时只会量到「一屏」，
        // 51 个仓库也只画 3 个 —— 改成往 LinearLayout 里逐行塞 View，行本身还是 StoreAdapter 造的，
        // 样式/点击/图标加载全复用，滚动交给外层 ScrollView。
        repoBox = findViewById(R.id.repoBox);
        // 2.30.287：content 内距已经统一到 13dp，这里不再靠负 margin 找平
        adapter = new StoreAdapter(this, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                // 已经在作者主页：无资源的仓库不再下层版本面板（点进去只会弹「没有可下载的文件」）
                if (repo != null && RepoVer.noRes(vkey(repo))) {
                    String who = repo.owner == null || repo.owner.isEmpty() ? login : repo.owner;
                    Tip.show(AuthorActivity.this, "你已经在 " + who + " 的主页了，没有可以下载的资源");
                    return;
                }
                RepoSheet.open(AuthorActivity.this, repo, null);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                // 已经在作者主页，点自己的头像不再跳
            }
        });
        adapter.inAuthorPage = true;      // 这份列表就在作者主页里：无资源时原地提示，不再叠窗
        // 2.30.285：作者资源列表直接用搜索那张卡片 —— 同一个 searchStyle 分支，
        // 卡片底、圆角、描边、胶囊、字号全部照搜索命中那行画，不再走商店/关注那套行样式。
        adapter.searchStyle = true;
        adapter.setShowCategory(false);
        // 2.30.462：适配器里补版本/索引/下载量是异步回来的，原来只 notifyDataSetChanged —— 这里不是
        // RecyclerView，notify 是空炮，卡片上的「已装 / 可更新 / 版本号」永远停在首绑那一帧。接到 onNeedRefresh 原地重绑。
        adapter.onNeedRefresh = new Runnable() {
            @Override
            public void run() {
                rebindRowsInPlace();
            }
        };
        // 2.30.462：搜索卡绑定分支只在 Detect 缓存已热时才读「已装」；冷启动直接进作者页会永远读不到。这里先热一次。
        if (!Detect.cached()) {
            Detect.warm(getApplicationContext(), new Runnable() {
                @Override
                public void run() {
                    rebindRowsInPlace();
                }
            });
        }
        // 首次进页先把加载态画出来（数据回来后会再画一次）
        renderRows();

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        // 长按名字 / 头像：复制这位作者的主页链接
        final String loginNow = getIntent().getStringExtra(EXTRA_LOGIN);
        View.OnLongClickListener copyProfile = new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (loginNow == null || loginNow.isEmpty()) return false;
                LinkKit.copy(AuthorActivity.this, ge
                        ? ("https://gitee.com/" + loginNow)
                        : ("https://github.com/" + loginNow));
                return true;
            }
        };
        View nameView = findViewById(R.id.name);
        if (nameView != null) nameView.setOnLongClickListener(copyProfile);
        View avatarView = findViewById(R.id.avatar);
        if (avatarView != null) avatarView.setOnLongClickListener(copyProfile);

        View followers = findViewById(R.id.cellFollowers);
        styleStatCells(R.id.statsRow);

        followers.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ge) {
                    Tip.show(AuthorActivity.this, "Gitee 侧暂不支持查看粉丝列表");
                    return;
                }
                Track.click("AuthorActivity", "粉丝列表");
                openConnections(true);
            }
        });
        View following = findViewById(R.id.cellFollowing);
        following.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ge) {
                    Tip.show(AuthorActivity.this, "Gitee 侧暂不支持查看关注列表");
                    return;
                }
                Track.click("AuthorActivity", "关注列表");
                openConnections(false);
            }
        });

        View discuss = findViewById(R.id.btnDiscuss);
        // 讨论区读的是 GitHub 仓库的 issues/讨论，Gitee 条目下没有对应物，直接收起这个入口
        if (ge) discuss.setVisibility(View.GONE);
        discuss.setBackground(softActionBg());            // 2.30.215：稿里二号钮 = 白底 + 1px 淡粉边
        discuss.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "作者讨论区");
                showDiscuss();
            }
        });

        View github = findViewById(R.id.btnGithub);
        github.setBackground(Ui.gradient(this, 12f, Theme.accent(this), Theme.accentDeep(this)));
        github.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "作者资料");
                if (ge) {
                    // Gitee 没有对应的资料接口可拆成小窗，站内浏览打开它的主页
                    WebActivity.open(AuthorActivity.this, "https://gitee.com/" + login, "Gitee 主页");
                    return;
                }
                // 2.30.338：不再另起一层窗。外卡不动，卡里的内容换成 GitHub 主页
                if (innerPane == null) {
                    ProfileSheet.open(AuthorActivity.this, login, avaUrl);
                    return;
                }
                closeInner();
                ProfileSheet.Embed em = ProfileSheet.build(AuthorActivity.this, login, avaUrl,
                        new Runnable() {
                            @Override
                            public void run() {
                                closeInner();
                            }
                        });
                if (em == null || em.view == null) return;
                innerWeb = em;
                showInner(em.view);
            }
        });

        String repoHint = getIntent().getStringExtra(EXTRA_REPO);
        ((TextView) findViewById(R.id.name)).setText("@" + login);
        ((TextView) findViewById(R.id.login)).setText(TextUtils.isEmpty(repoHint) ? "" : repoHint);
        ((TextView) findViewById(R.id.bio)).setText("加载中…");
        styleBio(true);

        bindSearch();
        buildTypeRow();
        loadProfile();
        loadRepos();
        applyInsets();
    }

    /** 把整页窗口收成底部浮起的卡片，视觉上和 ForumSheet 一致。 */
    private void sheetWindow() {
        try {
            android.view.Window w = getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(R.style.SheetAnim);
            // 2.30.282：窗口的宽高/位置/暗度整套由 Sheet.pierceScreen 来钉（跟搜索卡同一份数据），
            // 这里不再自己算 0.9 可用高和 12dp 底距 —— 那正是卡底留一条黑缝的来源。
            View sc = findViewById(R.id.scroll);
            if (sc != null) sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        } catch (Throwable ignored) {
        }
    }

    private void loadProfile() {
        if (ge) {
            loadProfileGe();
        } else {
            loadProfileGh();
        }
    }

    private void loadProfileGh() {
        GithubClient.user(login, new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String error) {
                applyOwner(o, error);
            }
        });
    }

    private void loadProfileGe() {
        GiteeClient.user(login, new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String error) {
                applyOwner(o, error);
            }
        });
    }

    /**
     * 2.30.340：GitHub 和 Gitee 的 Owner 落到界面上本来就该一模一样。
     * 以前是两份 60 行几乎逐字重复的代码，改一处漏一处（头像占位、简介空态、embed 小字都在两处各写一遍）。
     * 现在只有这一份，两个入口只负责取数据。
     */
    private void applyOwner(Owner o, String error) {
        final TextView errorBio = findViewById(R.id.bio);
        if (o == null) {
            // 2.30.462：失败文案原来套在「空简介胶囊」里，灰底小字像一句简介；改成正文样式，并给一句可点的重试
            styleBio(false);
            errorBio.setOnClickListener(null);
            errorBio.setText((error == null ? "作者信息取不到" : error) + " · 点这里重试");
            errorBio.setTextColor(Ui.textSecondary(this));
            errorBio.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    errorBio.setOnClickListener(null);
                    errorBio.setText("加载中…");
                    styleBio(true);
                    loadProfile();
                }
            });
            return;
        }
        errorBio.setOnClickListener(null);
        ((TextView) findViewById(R.id.name)).setText(o.display());
        ((TextView) findViewById(R.id.login)).setText("@" + o.login);
        TextView bio = findViewById(R.id.bio);
        String b = o.bio == null ? "" : o.bio.trim();
        bio.setText(b.isEmpty() ? "这位作者还没写简介" : b);
        styleBio(b.isEmpty());
        // 2.30.166：作者简介接自动翻译（先上原文，译文回来原地换）
        if (!b.isEmpty()) AutoTr.into(AuthorActivity.this, bio, b);
        ((TextView) findViewById(R.id.statRepos)).setText(Fmt.count(o.repos));
        ((TextView) findViewById(R.id.statFollowers)).setText(Fmt.count(o.followers));
        ((TextView) findViewById(R.id.statFollowing)).setText(Fmt.count(o.following));

        TextView extra = findViewById(R.id.extra);
        StringBuilder sb = new StringBuilder();
        if (o.location != null && !o.location.trim().isEmpty()) sb.append("📍 ").append(o.location.trim());
        if (o.created != null && o.created.length() >= 10) {
            if (sb.length() > 0) sb.append(" · ");   // 2.30.215：稿里地区与加入时间用圆点分隔
            sb.append("加入于 ").append(o.created.substring(0, 10));
        }
        if (embed) {
            // 2.30.268：第二排统计收掉后，这两个数改走小字，信息不丢、卡不臃肿
            if (sb.length() > 0) sb.append(" · ");
            sb.append(Fmt.count(o.followers)).append(" 关注者")
                    .append(" · ").append(Fmt.count(o.following)).append(" 正在关注");
        }
        if (sb.length() > 0) {
            extra.setText(sb.toString());
            extra.setVisibility(View.VISIBLE);
        }

        final ImageView av = findViewById(R.id.avatar);
        final String url = o.avatarUrl == null ? "" : o.avatarUrl;
        avaUrl = url;
        // 2.30.340：按归一化后的地址认「同一张脸」。以前拿原始串比，
        // 同一个人的头像换了尺寸参数就判成换了人，重画一次就闪一下。
        final String key = ImageLoader.normalize(url);
        if (TextUtils.isEmpty(key)) {
            av.setTag(null);
            av.setImageDrawable(null);   // 没头像就清干净，别留着上一位作者的图
            return;
        }
        if (key.equals(av.getTag())) return;   // 已经是这张，不重画
        av.setTag(key);
        Bitmap cached = ImageLoader.cached(key);
        if (cached != null) {
            av.setImageDrawable(RepoSheet.circle(AuthorActivity.this, cached));
            return;
        }
        ImageLoader.load(key, new ImageLoader.Callback() {
            @Override
            public void onLoaded(Bitmap bmp) {
                if (bmp == null || !key.equals(av.getTag())) return;
                av.setImageDrawable(RepoSheet.circle(AuthorActivity.this, bmp));
            }
        });
    }

    /**
     * 作者资源搜索（放大镜）：只搜这位作者自己的仓库。
     *
     * 为什么不打搜索接口：作者页的仓库本来就是整页拉全的（2.19.7 起翻页拉到底、fork 也保留），
     * 本地匹配比再发一次 search 请求快得多，而且不会把「别的作者的仓库」混进来 ——
     * 这正是「只搜索作者上传的资源」最省事也最准的做法。
     * 匹配范围：名字、描述、topics、owner/name 全名；多个关键词按空格分开，要求全部命中。
     */
    /** 2.30.166：上一次预热时的 item 数（变了才重新灌一次，别每次重画都刷队列）。 */
    private int prewarmedFor = -1;

    private void bindSearch() {
        android.widget.EditText box = findViewById(R.id.repoSearch);
        if (box == null) return;
        box.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                    try {
                        android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
                    } catch (Throwable ignored) {
                    }
                    box.clearFocus();
                    return true;
                }
                return false;
            }
        });
        box.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                String now = e == null ? "" : e.toString().trim();
                if (now.equals(keyword)) return;
                keyword = now;
                applyType();
            }
        });
    }

    /** 这条仓库是否命中当前关键词（空关键词 = 全部命中）。 */
    private boolean matchKeyword(Repo r, String kw) {
        if (kw == null || kw.isEmpty()) return true;
        String hay = ((r.name == null ? "" : r.name) + "\u0001"
                + (r.fullName == null ? "" : r.fullName) + "\u0001"
                + (r.desc == null ? "" : r.desc) + "\u0001"
                + (r.topics == null ? "" : r.topics)).toLowerCase(java.util.Locale.US);
        for (String word : kw.toLowerCase(java.util.Locale.US).split("\\s+")) {
            if (word.isEmpty()) continue;
            if (!hay.contains(word)) return false;
        }
        return true;
    }

    private void loadRepos() {
        if (ge) {
            loadReposGe();
        } else {
            loadReposGh();
        }
    }

    private void loadReposGh() {
        GithubClient.userRepos(login, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                applyRepos(data, error);
            }
        });
    }

    private void loadReposGe() {
        GiteeClient.userRepos(login, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                applyRepos(data, error);
            }
        });
    }

    /** 2.30.340：同上，仓库列表的回填口径也只有一份。 */
    private void applyRepos(List<Repo> data, String error) {
        // 2.30.462：取仓库失败原来是静默当空列表，页面写「这个作者还没有公开仓库」——失败要说失败
        if (data == null) {
            reposError = (error == null || error.trim().isEmpty()) ? "网络请求失败" : error.trim();
            reposLoaded = false;
            applyType();
            return;
        }
        reposError = null;
        reposLoaded = true;
        allItems.clear();
        allItems.addAll(data);
        applyType();

        long stars = 0;
        long forks = 0;
        for (Repo r : allItems) {
            stars += r.stars;
            forks += r.forks;
        }
        ((TextView) findViewById(R.id.statStars)).setText(Fmt.count(stars));
        ((TextView) findViewById(R.id.statForks)).setText(Fmt.count(forks));
        prefetchTags();
    }

    /** 2.30.462：异步状态回来原地重绑已有行（不拆视图、不重播动画，省得整列闪一下）。 */
    private void rebindRowsInPlace() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    rebindRowsInPlace();
                }
            });
            return;
        }
        if (repoBox == null || adapter == null) return;
        if (isFinishing() || isDestroyed()) return;
        if (rendering.get()) {
            renderDirty = true;   // 正在逐帧铺行，铺完会自己再画
            return;
        }
        int n = Math.min(rowPool.size(), items.size());
        for (int k = 0; k < n; k++) {
            try {
                adapter.onBindViewHolder(rowPool.get(k), k);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 作者页也要能显示「本机 vX → 可更新」：列表本身不带版本号，
     * 这里给前几个像软件仓库的条目补问一次最新发布，把 tag 记进 RepoVer，卡片就会自己变成「可更新」。
     * 走的是带缓存的接口（同一仓库 3 分钟内只问一次），最多 6 个，不会把匿名额度吃光。
     */
    private void prefetchTags() {
        if (ge) return;   // 补问最新版走的是 GitHub 的 releases，对 Gitee 作者页没有意义
        // 走统一的 RepoProbe：并发 4、120ms 内结果合并成一次刷新、**1.5 秒总超时兜底**。
        // 以前这里是裸循环发 6 个请求、每个回调各自 notifyDataSetChanged()：既没有收工日志
        // （日志里作者页只有 net.fail），也会让列表反复整表刷新。
        java.util.List<Repo> cand = new java.util.ArrayList<>();
        for (Repo r : allItems) {
            if (cand.size() >= 6) break;
            if (!looksLikeApp(r)) continue;
            if (!TextUtils.isEmpty(RepoVer.tag(this, r.fullName))) continue;
            cand.add(r);
        }
        if (cand.isEmpty()) return;
        RepoProbe.run(this, cand, 6, new RepoProbe.Batch() {
            @Override
            public void onBatch() {
                try {
                    rebindRowsInPlace();   // 补到 tag 之后原地重绑，卡片上的「可更新」才出得来
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 作者仓库按「软件（APK）/ 源码 · 库」归类，点一下只看这一类。 */
    private void buildTypeRow() {
        android.widget.LinearLayout row = findViewById(R.id.typeRow);
        if (row == null) return;
        row.removeAllViews();
        final String[] types = {"全部", "软件 APK", "源码 · 库"};
        for (final String t : types) {
            TextView chip = new TextView(this);
            chip.setText(t);
            // 2.30.215：照稿的 .chip —— 11sp、内距 5/11、99 圆角
            chip.setTextSize(11f);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setIncludeFontPadding(false);
            chip.setPadding(Ui.dp(this, 11), Ui.dp(this, 5), Ui.dp(this, 11), Ui.dp(this, 5));
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(lp);
            chip.setTag(t);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    typeFilter = t;
                    styleTypes();
                    applyType();
                }
            });
            row.addView(chip);
        }
        typeFilter = "全部";
        styleTypes();
    }

    private void styleTypes() {
        android.widget.LinearLayout row = findViewById(R.id.typeRow);
        if (row == null) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView chip = (TextView) row.getChildAt(i);
            String t = String.valueOf(chip.getTag());
            boolean on = t.equals(typeFilter);
            chip.setBackground(on ? Ui.solid(this, 99f, Theme.accent(this))
                    : Ui.solid(this, 99f, Ui.isDark(this) ? 0xFF262B33 : 0xFFF4EDF1));
            chip.setTextColor(on ? android.graphics.Color.WHITE
                    : (Ui.isDark(this) ? 0xFFB0A6AC : 0xFF7B6D74));
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    /**
     * 2.30.462：粗分类关键词改成按词边界匹配，且「库」关键词先判。
     * 原来用 contains：lib 会把 LibreTube/Libre 系应用误判成库；plugin-gradle 永远被 appWords 里的 plugin 抢先命中；
     * wrapper 里的 app 也算「软件」。
     */
    private static final java.util.regex.Pattern APP_RE = java.util.regex.Pattern.compile(
            "(?<![a-z0-9])(apk|app|apps|client|manager|player|launcher|keyboard|camera|browser|"
                    + "downloader|editor|module|modules|xposed|magisk|kernel|plugin|tool|tools|"
                    + "installer|root|proxy|vpn|wallpaper|note|notes|reader|recorder|monitor)(?![a-z0-9])");
    private static final java.util.regex.Pattern LIB_RE = java.util.regex.Pattern.compile(
            "(?<![a-z0-9])(library|lib|libraries|sdk|api|template|sample|example|framework|"
                    + "plugin-gradle|gradle|docs|boilerplate)(?![a-z0-9])");

    /** 粗分类：名字/简介/标签像 App 的算「软件」，其余算「源码 · 库」。 */
    static boolean looksLikeApp(Repo r) {
        String t = ((r.name == null ? "" : r.name) + " "
                + (r.desc == null ? "" : r.desc) + " "
                + (r.topics == null ? "" : r.topics)).toLowerCase(java.util.Locale.US);
        if (LIB_RE.matcher(t).find()) return false;
        if (APP_RE.matcher(t).find()) return true;
        return true;
    }

    private void applyType() {
        items.clear();
        for (Repo r : allItems) {
            if (!matchKeyword(r, keyword)) continue;      // 关键词优先：只在这位作者的仓库里筛
            if ("全部".equals(typeFilter)) items.add(r);
            else if ("软件 APK".equals(typeFilter) && looksLikeApp(r)) items.add(r);
            else if ("源码 · 库".equals(typeFilter) && !looksLikeApp(r)) items.add(r);
        }
        renderRows();   // 静态行：每次筛完直接重画，不走 RecyclerView 的 notify
        // 2.30.462：异步补状态（已装/版本/下载量）改由 adapter.onNeedRefresh 原地重绑，不再 1.2 秒盲刷一遍整列
        TextView label = findViewById(R.id.repoCount);
        if (label != null) {
            // 「全部」时直接报实际拉到多少个（不再上限 30、不再丢 fork），分类时才显示 x/总数
            // 2.30.215：照稿 —— 左边标题固定「TA 的仓库」，右边一枚小字「共 N 个」
            label.setText("TA 的仓库");
            TextView total = findViewById(R.id.repoTotal);
            if (total != null) {
                if (reposError != null && allItems.isEmpty()) {
                    total.setText("取不到");
                } else if (!reposLoaded && allItems.isEmpty()) {
                    total.setText("加载中…");
                } else if (!keyword.isEmpty()) {
                    total.setText("命中 " + items.size() + " / 共 " + allItems.size() + " 个");
                } else if ("全部".equals(typeFilter)) {
                    total.setText("共 " + allItems.size() + " 个");
                } else {
                    total.setText(items.size() + " / 共 " + allItems.size() + " 个");
                }
            }
        }
    }

    /**
     * 把 items 里的仓库画成行，塞进 repoBox。
     *
     * 为什么不用 RecyclerView：它 wrap_content 待在 ScrollView 里时，只会按「父容器剩多少高」去量，
     * 一屏刚好 3 行 —— 51 个仓库也只显示 3 个，而且因为没有自己的滚动区，还滚不动。
     * 现在行是普通子 View，容器高度随内容长，滚动交给外层 ScrollView。
     *
     * 逐帧塞（每帧 8 行），避免 51 行一次 inflate 卡主线程；中途来了新数据就重画。
     */
    private void renderRows() {
        if (repoBox == null || adapter == null) return;
        // 2.30.166：作者名下几十个仓库的英文描述，先按前 20 条灌进翻译队列（低优先级、去重），
        // 用户往下滚时直接命中译文，不用一行一行等回包。
        String preKey = keyword + "|" + typeFilter + "|" + items.size();
        if (!preKey.equals(prewarmedKey)) {
            prewarmedKey = preKey;
            prewarmedFor = items.size();
            java.util.List<String> ds = new ArrayList<>();
            for (int k = 0; k < items.size() && k < 40; k++) {
                try {
                    final String d = items.get(k).desc;
                    if (d != null && !d.isEmpty()) ds.add(d);
                } catch (Throwable ignored) {
                }
            }
            AutoTr.prewarmAll(this, ds, 20);
        }
        if (!rendering.compareAndSet(false, true)) {
            renderDirty = true;   // 正在画：记一笔，画完再画一次
            return;
        }
        final int gen = ++renderGen;
        renderDirty = false;
        repoBox.removeAllViews();
        final int[] i = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    if (gen == renderGen) rendering.set(false);
                    return;
                }
                if (gen != renderGen) {   // 又被重画了一次：这轮作废
                    rendering.set(false);
                    return;
                }
                int n = 0;
                while (i[0] < items.size() && n < 8) {
                    try {
                        StoreAdapter.VH vh;
                        if (i[0] < rowPool.size()) {
                            vh = rowPool.get(i[0]);
                        } else {
                            vh = adapter.onCreateViewHolder(repoBox, 0);
                            rowPool.add(vh);
                        }
                        adapter.onBindViewHolder(vh, i[0]);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                        repoBox.addView(vh.itemView, lp);
                    } catch (Throwable ignored) {
                    }
                    i[0]++;
                    n++;
                }
                if (i[0] < items.size()) {
                    repoBox.postDelayed(step[0], 8);
                } else {
                    // 多出来的行对象放掉，下次行数变少时不占内存
                    while (rowPool.size() > items.size()) {
                        rowPool.remove(rowPool.size() - 1);
                    }
                    if (items.isEmpty()) showEmpty();
                    else showAllNoResTip();
                    rendering.set(false);
                    if (renderDirty) renderRows();
                }
            }
        };
        step[0].run();
    }

    /** 「无资源」缓存键：跟 RepoSheet/StoreAdapter 保持同一套（Gitee 带平台前缀）。 */
    private static String vkey(Repo r) {
        return r == null ? "" : (r.isGitee() ? ("gitee.com/" + r.fullName) : (r.fullName == null ? "" : r.fullName));
    }

    /**
     * 2.30.143：这一屏的仓库里一个能下的都没有 —— 顶部先摆一句话，
     * 省得用户一个个点过去才发现全是「暂无安装包」。
     */
    private void showAllNoResTip() {
        if (repoBox == null || items.isEmpty()) return;
        boolean anyOk = false;
        for (Repo r : items) {
            if (!RepoVer.noRes(vkey(r))) {
                anyOk = true;
                break;
            }
        }
        if (anyOk) return;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(Ui.dp(this, 14));
        bg.setColor(Ui.isDark(this) ? 0x22FFFFFF : 0x0A000000);
        row.setBackground(bg);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));

        TextView t = new TextView(this);
        t.setText("这位作者名下暂时没有可下载的资源（只放了源码）。\n你已经在 TA 的主页里了，不用再点进去。");
        t.setTextSize(11.5f);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        t.setTextColor(Ui.textSecondary(this));
        row.addView(t);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 8);
        repoBox.addView(row, 0, lp);
    }

    /** 空态：加载中 / 取失败 / 这个作者什么都没有 / 搜索没命中 / 这一类没有仓库，分别给不同的话。 */
    private void showEmpty() {
        if (repoBox == null) return;
        TextView t = new TextView(this);
        String msg;
        // 2.30.462：先判加载/失败，再判筛选 —— 原来一进页数据还没回来就闪一句「这个作者还没有公开仓库。」
        if (allItems.isEmpty() && reposError != null) {
            msg = "仓库列表没取到：" + reposError + "\n点这里重试";
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    reposError = null;
                    reposLoaded = false;
                    renderRows();
                    loadRepos();
                }
            });
        } else if (allItems.isEmpty() && !reposLoaded) {
            msg = "正在加载 TA 的仓库…";
        } else if (allItems.isEmpty()) {
            msg = "这个作者还没有公开仓库。";
        } else if (!keyword.isEmpty()) {
            msg = "TA 没有名字/描述里带「" + keyword + "」的仓库。\n换个更短的关键词试试，或者清空搜索看全部 " + allItems.size() + " 个。";
        } else {
            msg = "这一类下没有仓库，切回「全部」看看。";
        }
        t.setText(msg);
        t.setTextSize(12.5f);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        t.setTextColor(Ui.textSecondary(this));
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16));
        repoBox.addView(t);
    }

    private void openConnections(boolean followers) {
        Intent i = new Intent(this, FollowersActivity.class);
        i.putExtra(FollowersActivity.EXTRA_LOGIN, login);
        i.putExtra(FollowersActivity.EXTRA_FOLLOWERS, followers);
        startActivity(i);
    }

    /**
     * 讨论区：直接在软件里开一个论坛窗口（话题列表 + 聊天式回复 + 站内发言），
     * 不再跳 GitHub 网页 —— 网页版还得登录，中文输入、返回、深色都别扭。
     */
    private void showDiscuss() {
        String full = getIntent().getStringExtra(EXTRA_REPO);
        if (TextUtils.isEmpty(full)) {
            for (Repo r : allItems) {
                if (r.fullName != null && !r.fullName.isEmpty()) {
                    full = r.fullName;
                    break;
                }
            }
        }
        // 2.30.338：讨论区也长在这张卡里 —— 外卡不动，内容换成讨论区
        if (innerPane == null) {
            ForumSheet.open(this, login, full);
            return;
        }
        closeInner();
        View v = ForumSheet.build(this, login, full, new Runnable() {
            @Override
            public void run() {
                closeInner();
            }
        });
        showInner(v);
    }

    /** 在 setupAsCard 之后挂上卡内叠层：铺满整张卡、不透明底、插在把手下面（不盖住那根条）。 */
    private void setupInnerPane() {
        View rootView = findViewById(R.id.root);
        if (!(rootView instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup host = (android.view.ViewGroup) rootView;
        innerPane = new android.widget.FrameLayout(this);
        innerPane.setVisibility(View.GONE);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        // 得自己有不透明底：下面那层作者页还活着，底一透就是两层内容叠印
        g.setColor(Ui.isDark(this) ? 0xFF14171C : 0xFFFFFFFF);
        innerPane.setBackground(g);
        innerPane.setClickable(true);
        int at = host.getChildCount();
        if (at > 0 && "grabber".equals(host.getChildAt(at - 1).getTag())) at--;
        host.addView(innerPane, at, new android.view.ViewGroup.LayoutParams(-1, -1));
    }

    private void showInner(View content) {
        if (innerPane == null || content == null) return;
        innerPane.removeAllViews();
        innerPane.addView(content, new android.widget.FrameLayout.LayoutParams(-1, -1));
        innerPane.setVisibility(View.VISIBLE);
        innerPane.setAlpha(0f);
        innerPane.animate().alpha(1f).setDuration(140).start();
    }

    private void closeInner() {
        if (innerWeb != null) {
            innerWeb.destroy();
            innerWeb = null;
        }
        if (innerPane != null) {
            innerPane.removeAllViews();
            innerPane.setVisibility(View.GONE);
        }
    }

    @Override
    public void onBackPressed() {
        if (innerPane != null && innerPane.getVisibility() == View.VISIBLE) {
            if (innerWeb != null && innerWeb.goBack()) {
                try {
                    innerWeb.web.goBack();
                } catch (Throwable ignored) {
                }
                return;
            }
            closeInner();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        closeInner();
        super.onDestroy();
    }

    /** 站内浏览，不跳浏览器。 */
    private void open(String url) {
        WebActivity.open(this, url, "站内浏览");
    }


    /**
     * 作者主页浮窗化：不占满整屏，做成一张盖在下面页面上的卡片；
     * 点卡片外的暗区或按返回键就关掉这一层，回到上一层（比如资源详情弹窗）。
     */
    private void setupAsCard() {
        // 2.30.282：作者主页整张卡换成搜索卡那张皮 —— 数据只有一份，全在 Sheet 里：
        // 14dp 左右留白 / 最宽 560dp / 卡高 = 可用高 84% / 卡底贴屏幕物理底（无底栏）/
        // 上两角 28dp 圆弧 + 下两角直角 + 子内容一起裁。作者资源列表跟搜索列表一样从卡底穿出去。
        Sheet.pierceScreen(this, R.id.root);

        View rootView = findViewById(R.id.root);
        if (rootView != null) {
            rootView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // 卡片内部点击不冒泡到外面的关闭逻辑
                }
            });
        }
        // 点卡外暗区 = 关掉这一层
        try {
            getWindow().getDecorView().setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 浮窗模式：窗口本身已经在屏幕中间，不需要再吃系统栏 inset。 */
    private void applyInsets() {
        // 2.30.215：照稿 —— 滚动区内距 14 / 16 / 28（原来 20/12/20/40 会盖掉 XML 里的值）
        // 2.30.287：左右 16 -> 13，跟搜索列表/详情卡滚动区同一个内距口径，
        // 三张卡里的东西左边缘落在同一条竖线上
        content.setPadding(Ui.dp(this, 13), Ui.dp(this, 14),
                Ui.dp(this, 13), Sheet.listBottom(this));
    }

    /** 把统计格子做成独立小卡：一块块数据牌，比裸数字更清楚。 */
    private void styleStatCells(int rowId) {
        // 2.30.215：照稿的 .stat-box —— 浅底 + 1px 细边 + 13dp 圆角；上排三格、下排两格都吃这套。
        // 内距与格间距交给 XML（9/4 + 8dp），这里只管皮肤，别再改 margin 把 XML 的间距冲掉。
        for (int rid : new int[]{R.id.statsRow, R.id.statsRow2}) {
            View row = findViewById(rid);
            if (!(row instanceof android.view.ViewGroup)) continue;
            android.view.ViewGroup g = (android.view.ViewGroup) row;
            for (int i = 0; i < g.getChildCount(); i++) {
                View cell = g.getChildAt(i);
                android.graphics.drawable.GradientDrawable bg =
                        new android.graphics.drawable.GradientDrawable();
                bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                bg.setCornerRadius(Ui.dp(this, 13f));
                bg.setColor(Ui.isDark(this) ? 0xFF1D2229 : 0xFFFAF6F8);
                bg.setStroke(Ui.dp(this, 1f),
                        Ui.isDark(this) ? 0x1FFFFFFF : 0xFFF1E6EC);
                cell.setBackground(bg);
            }
        }
    }

    /** 作者主卡的底：稿里是纯白 + 1px 淡粉边 + 20dp 圆角。 */
    private android.graphics.drawable.Drawable authorCardBg() {
        // 2.30.470：作者主卡/仓库卡外框圆角跟主题配色走
        int accent = Theme.accent(this);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        Ui.isDark(this) ? new int[]{Theme.mix(0xFF171A20, accent, 0.11f),
                                Theme.mix(0xFF171A20, accent, 0.05f)}
                                : new int[]{Theme.mix(0xFFFFFFFF, accent, 0.035f),
                                        Theme.mix(0xFFFFFFFF, accent, 0.10f)});
        g.setCornerRadius(Ui.dp(this, 20f));
        g.setStroke(Ui.dp(this, 1f), Ui.isDark(this)
                ? Ui.withAlpha(Theme.mix(0xFFFFFFFF, accent, 0.45f), 0x3D)
                : Ui.withAlpha(Theme.mix(0xFFFFFFFF, accent, 0.42f), 0xF0));
        return g;
    }

    /** 二号操作钮的底：白底 + 1px 淡粉边 + 12dp 圆角。 */
    private android.graphics.drawable.Drawable softActionBg() {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(this, 12f));
        g.setColor(Ui.isDark(this) ? 0xFF1D2229 : 0xFFFFFFFF);
        g.setStroke(Ui.dp(this, 1f),
                Ui.isDark(this) ? 0x26FFFFFF : 0xFFECDDE5);
        return g;
    }

    /** 简介：空的时候收成一枚浅底胶囊（稿里的 .bio-empty），有内容就还原成正文。 */
    private void styleBio(boolean empty) {
        TextView bio = findViewById(R.id.bio);
        if (bio == null) return;
        if (empty) {
            bio.setTextSize(11f);
            bio.setTextColor(Ui.textTertiary(this));
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(Ui.dp(this, 99f));
            g.setColor(Ui.isDark(this) ? 0xFF262B33 : 0xFFF8F3F6);
            bio.setBackground(g);
            bio.setPadding(Ui.dp(this, 10), Ui.dp(this, 3),
                    Ui.dp(this, 10), Ui.dp(this, 3));
        } else {
            bio.setTextSize(11.5f);
            bio.setTextColor(Ui.textSecondary(this));
            bio.setBackground(null);
            bio.setPadding(0, 0, 0, 0);
        }
    }
}
