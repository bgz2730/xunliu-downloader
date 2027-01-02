package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.30.451：底栏「分类」页 —— 按 12 个一级类 + 二级子类 + 通用查询词，专门聚合 GitHub 资源。
 *
 * <p>一级页：2 列大卡（图标 + 类名 + 说明 + 子类数量），点进去是二级页：
 * 返回 + 类名 + 「换一批」+ 横滑子类胶囊 + RecyclerView（复用 StoreAdapter 的 item_repo 卡片），
 * 点卡片走 RepoSheet 下载面板，点作者进 AuthorActivity。查询按子类切换，全用 GitHub Search API。
 */
final class CategoryPane {

    private static final class Cat {
        final String name;
        final String icon;
        final String desc;
        final String[] subs;
        final String[] queries;
        final String[] base;
        final String[] topics;

        Cat(String name, String icon, String desc, String[] subs, String[] queries, String[] base, String[] topics) {
            this.name = name;
            this.icon = icon;
            this.desc = desc;
            this.subs = subs;
            this.queries = queries;
            this.base = base;
            this.topics = topics;
        }
    }

    private static final Cat[] CATS = {
            new Cat("安卓应用与安装包", "📦", "APK、Xposed/LSPosed、KernelSU/Magisk 模块、Root 工具、ROM/GSI、内核",
                    new String[]{"APK 成品", "Xposed/LSPosed 模块", "KernelSU/Magisk 模块", "Root 工具", "ROM/GSI/Recovery", "内核与系统源码"},
                    new String[]{
                            "android apk open source stars:>50",
                            "lsposed module xposed android stars:>30",
                            "magisk module kernelsu zygisk stars:>30",
                            "android root magisk superuser stars:>30",
                            "android recovery twrp stars:>30",
                            "android kernel aosp source stars:>100"},
                    new String[]{"android apk open source stars:>80", "android root magisk lsposed stars:>50", "android mod tool apk stars:>100"}, new String[]{"android", "apk", "root"}),
            new Cat("手机系统与玩机", "📱", "终端、文件管理、系统监控、启动器、输入法、自动化快捷键、备份迁移",
                    new String[]{"终端", "文件管理", "系统监控", "启动器", "输入法", "自动化/快捷方式", "备份迁移"},
                    new String[]{
                            "android terminal emulator termux stars:>50",
                            "android file manager open source stars:>50",
                            "android system monitor battery stars:>30",
                            "android launcher open source stars:>50",
                            "android keyboard ime open source stars:>50",
                            "android automation tasker stars:>30",
                            "android backup restore app stars:>30"},
                    new String[]{"android system tool open source stars:>80", "android utility app open source stars:>50"}, new String[]{"android", "android-app", "foss"}),
            new Cat("开发框架与库", "🧩", "Kotlin/Java、Compose/UI、Flutter/RN、前端组件、后端框架、SDK、数据库",
                    new String[]{"Kotlin/Java", "Compose/UI", "Flutter/RN", "前端组件", "后端框架", "SDK/依赖", "数据库"},
                    new String[]{
                            "android kotlin library stars:>100",
                            "jetpack compose ui library stars:>100",
                            "flutter react native library stars:>100",
                            "frontend component ui framework stars:>100",
                            "backend framework server stars:>100",
                            "android sdk library stars:>100",
                            "database engine orm stars:>100"},
                    new String[]{"android library kotlin stars:>200", "open source framework library stars:>200"}, new String[]{"android-library", "kotlin", "library"}),
            new Cat("AI 与模型", "🤖", "LLM 推理、微调训练、Agent/RAG、TTS/ASR、图像视频生成、OCR、数据集",
                    new String[]{"LLM 推理", "微调训练", "Agent/RAG", "TTS/ASR", "图像/视频生成", "OCR", "Prompt/教程", "数据集/权重"},
                    new String[]{
                            "llm inference engine local stars:>100",
                            "llm fine tuning training stars:>100",
                            "ai agent rag framework stars:>100",
                            "text to speech asr speech recognition stars:>100",
                            "stable diffusion image video generation stars:>100",
                            "ocr text recognition stars:>100",
                            "awesome prompt engineering llm stars:>50",
                            "dataset llm model weights stars:>50"},
                    new String[]{"ai llm open source stars:>300", "machine learning model inference stars:>200"}, new String[]{"llm", "ai", "machine-learning"}),
            new Cat("下载与网络", "🌐", "下载器、BT/磁力、代理/VPN、内网穿透、DNS/测速、抓包、GitHub 加速/镜像",
                    new String[]{"下载器", "BT/磁力", "代理/VPN", "内网穿透", "DNS/测速", "抓包", "GitHub 加速/镜像"},
                    new String[]{
                            "android downloader open source stars:>50",
                            "bittorrent magnet client stars:>50",
                            "vpn proxy client open source stars:>50",
                            "tunnel nat reverse proxy stars:>50",
                            "dns speed test network tool stars:>50",
                            "packet capture http proxy stars:>50",
                            "github proxy mirror acceleration stars:>30"},
                    new String[]{"android downloader stars:>50", "android network tool stars:>50"}, new String[]{"downloader", "proxy", "networking"}),
            new Cat("逆向与安全", "🔐", "反编译、Frida/Hook、IDA/Ghidra、脱壳签名、抓包分析、漏洞 PoC、渗透加密",
                    new String[]{"反编译", "Frida/Hook", "IDA/Ghidra", "脱壳/签名", "抓包分析", "漏洞 PoC", "渗透/加密"},
                    new String[]{
                            "android decompiler apk reverse stars:>50",
                            "frida hook android script stars:>50",
                            "ghidra plugin ida stars:>50",
                            "android apk unpack sign stars:>30",
                            "http capture proxy analysis stars:>50",
                            "cve poc exploit stars:>100",
                            "pentest security tool stars:>100"},
                    new String[]{"reverse engineering security tool stars:>150", "android reverse engineering stars:>50"}, new String[]{"reverse-engineering", "security", "pentest"}),
            new Cat("媒体与创作", "🎬", "播放器、剪辑转码、图像处理、阅读漫画、音乐音频、录屏直播、字幕",
                    new String[]{"播放器", "剪辑/转码", "图像处理", "阅读/漫画", "音乐/音频", "录屏/直播", "字幕"},
                    new String[]{
                            "android video player open source stars:>50",
                            "android video editor ffmpeg stars:>50",
                            "image editor processing open source stars:>50",
                            "manga reader ebook reader stars:>50",
                            "music player audio open source stars:>50",
                            "screen recorder android stars:>50",
                            "subtitle editor srt tool stars:>30"},
                    new String[]{"media player open source stars:>100", "android media app stars:>50"}, new String[]{"media-player", "video", "image"}),
            new Cat("游戏与模拟器", "🎮", "模拟器、游戏引擎、独立游戏、Mod/金手指、资源解包、联机服务端",
                    new String[]{"模拟器", "游戏引擎", "独立游戏", "Mod/金手指", "资源解包", "联机服务端"},
                    new String[]{
                            "emulator retro game stars:>100",
                            "game engine 2d 3d stars:>100",
                            "indie game open source stars:>50",
                            "game mod trainer cheat stars:>30",
                            "game asset unpack extract stars:>30",
                            "game server private server stars:>50"},
                    new String[]{"game emulator open source stars:>150", "open source game stars:>100"}, new String[]{"emulator", "game", "gamedev"}),
            new Cat("自动化与效率", "⚡", "脚本爬虫、RPA/工作流、定时任务、笔记知识库、待办日历、同步备份、dotfiles",
                    new String[]{"脚本/爬虫", "RPA/工作流", "定时任务", "笔记/知识库", "待办/日历", "同步备份", "dotfiles"},
                    new String[]{
                            "web scraper script automation stars:>100",
                            "rpa workflow automation stars:>50",
                            "cron scheduler task automation stars:>50",
                            "note knowledge base markdown stars:>100",
                            "todo calendar app stars:>100",
                            "sync backup tool stars:>50",
                            "dotfiles config stars:>100"},
                    new String[]{"automation script productivity stars:>150", "open source productivity tool stars:>100"}, new String[]{"automation", "productivity", "workflow"}),
            new Cat("文档与学习", "📚", "教程指南、电子书、课程视频、Awesome 清单、面试算法、论文白皮书",
                    new String[]{"教程/指南", "电子书", "课程/视频", "Awesome 清单", "面试/算法", "论文/白皮书"},
                    new String[]{
                            "tutorial guide awesome stars:>100",
                            "ebook book pdf open source stars:>50",
                            "course video lecture programming stars:>50",
                            "awesome list curated stars:>500",
                            "interview algorithm leetcode stars:>200",
                            "paper reading list stars:>50"},
                    new String[]{"awesome list stars:>500", "tutorial learning resource stars:>100"}, new String[]{"awesome-list", "tutorial", "learning"}),
            new Cat("自建服务与隐私", "🏠", "Docker Compose、NAS/存储、HomeAssistant、博客/CMS、论坛图床、监控告警",
                    new String[]{"Docker Compose", "NAS/存储", "HomeAssistant", "博客/CMS", "论坛/图床", "监控告警"},
                    new String[]{
                            "docker compose selfhosted stars:>100",
                            "nas storage self hosted stars:>50",
                            "home assistant integration stars:>50",
                            "blog cms open source stars:>100",
                            "forum image hosting self hosted stars:>50",
                            "monitoring alert prometheus stars:>100"},
                    new String[]{"self hosted docker open source stars:>200", "homelab docker compose stars:>50"}, new String[]{"self-hosted", "docker", "homelab"}),
            new Cat("主题与素材", "🎨", "图标包、壁纸、字体、动态壁纸开机动画、Emoji 音效、3D 模型、规则集词库",
                    new String[]{"图标包", "壁纸", "字体", "动态壁纸/开机动画", "Emoji/音效", "3D 模型", "规则集/词库"},
                    new String[]{
                            "icon pack android open source stars:>30",
                            "wallpaper android open source stars:>30",
                            "font open source chinese font stars:>50",
                            "android live wallpaper stars:>30",
                            "emoji sound effects stars:>20",
                            "3d model asset free stars:>50",
                            "adblock filter rule list stars:>100"},
                    new String[]{"android icon pack wallpaper stars:>30", "free assets fonts icons stars:>50"}, new String[]{"icon-pack", "wallpaper", "fonts"})
    };

    private final Activity act;
    private final FrameLayout root;
    private ScrollView overview;
    private LinearLayout detail;
    private TextView dTitle;
    private TextView dState;
    private LinearLayout chipRow;
    private EditText searchEt;
    private String extraKw = "";
    private RecyclerView list;
    private StoreAdapter adapter;
    private final List<Repo> items = new ArrayList<>();

    private int catIdx = -1;
    private int subIdx = 0;
    private int page = 0;
    private int reqSeq = 0;
    private boolean loading = false;
    private boolean exhausted = false;
    private Runnable pendingLoad;
    /** 「全部」每批聚合的子类关键词条数（3 条 × 50 条 ≈ 150 条，够一屏还有余）。 */
    private static final int ALL_BATCH = 3;

    CategoryPane(Activity act, FrameLayout parent) {
        this.act = act;
        this.root = new FrameLayout(act);
        root.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        parent.addView(root);
        buildOverview();
        buildDetail();
        showOverview();
    }

    View view() {
        return root;
    }

    private int dp(float v) {
        return Ui.dp(act, v);
    }

    private void buildOverview() {
        overview = new ScrollView(act);
        overview.setFillViewport(true);
        overview.setClipToPadding(false);
        overview.setVerticalScrollBarEnabled(false);
        overview.setBackground(Ui.pageBg(act));
        root.addView(overview, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(22), dp(18), dp(140) + Ui.insetBottom(act));
        overview.addView(col, new ScrollView.LayoutParams(-1, -2));

        TextView title = new TextView(act);
        title.setText("资源分类");
        title.setTextSize(24f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setLetterSpacing(-0.03f);
        title.setIncludeFontPadding(false);
        col.addView(title);

        TextView sub = new TextView(act);
        sub.setText("12 个一级类 · 点进去按子类筛 GitHub 仓库");
        sub.setTextSize(11f);
        sub.setTextColor(Ui.textTertiary(act));
        sub.setPadding(0, dp(4), 0, dp(14));
        col.addView(sub);

        android.widget.GridLayout grid = new android.widget.GridLayout(act);
        grid.setColumnCount(2);
        col.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        int cellW = (int) ((act.getResources().getDisplayMetrics().widthPixels - dp(36) - dp(10)) / 2f);
        for (int i = 0; i < CATS.length; i++) {
            final int idx = i;
            final Cat c = CATS[i];
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(20));
            boolean dark = Ui.isDark(act);
            bg.setColor(dark ? 0xFF171A20 : 0xFFFFFFFF);
            bg.setStroke(dp(1), dark ? Ui.withAlpha(Theme.accent(act), 0x3D) : 0xFFECE6FB);
            card.setBackground(bg);
            Ui.elev(card, 1);
            card.setPadding(dp(13), dp(12), dp(13), dp(12));

            TextView icon = new TextView(act);
            icon.setText(c.icon);
            icon.setTextSize(24f);
            icon.setIncludeFontPadding(false);
            card.addView(icon);

            TextView nm = new TextView(act);
            nm.setText(c.name);
            nm.setTextSize(13.5f);
            nm.setTextColor(Ui.textPrimary(act));
            nm.getPaint().setFakeBoldText(true);
            nm.setSingleLine(true);
            nm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = dp(6);
            card.addView(nm, nlp);

            TextView ds = new TextView(act);
            ds.setText(c.desc);
            ds.setTextSize(10f);
            ds.setTextColor(Ui.textTertiary(act));
            ds.setLineSpacing(dp(2), 1.1f);
            ds.setLines(2);
            ds.setMaxLines(2);
            ds.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
            dlp.topMargin = dp(4);
            card.addView(ds, dlp);

            TextView cnt = new TextView(act);
            cnt.setText(c.subs.length + " 个子类 ›");
            cnt.setTextSize(10f);
            cnt.getPaint().setFakeBoldText(true);
            cnt.setTextColor(Ui.col(act, R.color.accent));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.topMargin = dp(7);
            card.addView(cnt, clp);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openCat(idx);
                }
            });
            Anim.press(card, 0.98f);

            android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
            glp.width = cellW;
            glp.height = -2;
            glp.columnSpec = android.widget.GridLayout.spec(i % 2);
            glp.rowSpec = android.widget.GridLayout.spec(i / 2);
            glp.setMargins(dp(3), dp(3), dp(3), dp(5));
            grid.addView(card, glp);
        }
    }

    private void buildDetail() {
        detail = new LinearLayout(act);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setBackground(Ui.opaquePageBg(act));
        detail.setPadding(0, dp(2), 0, 0);
        detail.setVisibility(View.GONE);
        root.addView(detail, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(14), dp(4), dp(14), dp(6));
        detail.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView back = new TextView(act);
        back.setText("‹");
        back.setTextSize(26f);
        back.setIncludeFontPadding(false);
        back.setTextColor(Ui.textPrimary(act));
        back.setPadding(dp(2), 0, dp(10), dp(2));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showOverview();
            }
        });
        head.addView(back, new LinearLayout.LayoutParams(-2, -2));

        dTitle = new TextView(act);
        dTitle.setTextSize(20f);
        dTitle.setTextColor(Ui.textPrimary(act));
        dTitle.getPaint().setFakeBoldText(true);
        dTitle.setSingleLine(true);
        dTitle.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(dTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView refresh = new TextView(act);
        refresh.setText("换一批");
        refresh.setTextSize(11.5f);
        refresh.setSingleLine(true);
        refresh.setIncludeFontPadding(false);
        refresh.getPaint().setFakeBoldText(true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setTextColor(Ui.col(act, R.color.accent));
        GradientDrawable rbg = new GradientDrawable();
        rbg.setCornerRadius(dp(99));
        rbg.setColor(Ui.alphaOver(Theme.cardTop(act), Theme.accent(act), 0.08f));
        rbg.setStroke(dp(1), Ui.withAlpha(Theme.accent(act), 0x33));
        refresh.setBackground(rbg);
        refresh.setPadding(dp(10), dp(5), dp(10), dp(5));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Cat c = CATS[catIdx];
                page++;
                if (subIdx > 0 && page >= 10) page = 0;   // 子类最多翻 10 批（500 条），再绕回第 1 批
                if (subIdx == 0) {
                    int batches = extraKw.isEmpty()
                            ? Math.max(1, (allPool().size() + ALL_BATCH - 1) / ALL_BATCH) : 1;
                    if (page >= batches) page = 0;
                }
                exhausted = false;
                scheduleLoad();
            }
        });
        Anim.press(refresh, 0.96f);
        head.addView(refresh, new LinearLayout.LayoutParams(-2, -2));

        HorizontalScrollView hsv = new HorizontalScrollView(act);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        hsv.setPadding(dp(14), 0, dp(14), dp(8));
        detail.addView(hsv, new LinearLayout.LayoutParams(-1, -2));

        chipRow = new LinearLayout(act);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(chipRow, new HorizontalScrollView.LayoutParams(-2, -2));

        LinearLayout searchRow = new LinearLayout(act);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(14), 0, dp(14), dp(6));
        detail.addView(searchRow, new LinearLayout.LayoutParams(-1, -2));

        searchEt = new EditText(act);
        searchEt.setHint("在当前分类里加关键词筛（英文更准，如 offline / kotlin）");
        searchEt.setHintTextColor(Ui.textTertiary(act));
        searchEt.setTextColor(Ui.textPrimary(act));
        searchEt.setTextSize(12f);
        searchEt.setSingleLine(true);
        searchEt.setImeOptions(3);
        searchEt.setBackground(null);
        searchEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable ebg = new GradientDrawable();
        ebg.setCornerRadius(dp(14));
        ebg.setColor(dark2());
        ebg.setStroke(dp(1), Ui.isDark(act) ? 0xFF2B3140 : 0xFFECE6FB);
        searchEt.setBackground(ebg);
        searchRow.addView(searchEt, new LinearLayout.LayoutParams(0, -2, 1f));
        searchEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                applyKeyword();
                return true;
            }
        });

        TextView doSearch = new TextView(act);
        doSearch.setText("筛选");
        doSearch.setTextSize(12f);
        doSearch.setIncludeFontPadding(false);
        doSearch.getPaint().setFakeBoldText(true);
        doSearch.setTextColor(Color.WHITE);
        doSearch.setGravity(Gravity.CENTER);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setCornerRadius(dp(14));
        sbg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        sbg.setColors(new int[]{Theme.accentFrom(act), Theme.accentTo(act)});
        doSearch.setBackground(sbg);
        doSearch.setPadding(dp(14), dp(8), dp(14), dp(8));
        doSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyKeyword();
            }
        });
        Anim.press(doSearch, 0.96f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = dp(7);
        searchRow.addView(doSearch, slp);

        dState = new TextView(act);
        dState.setTextSize(11.5f);
        dState.setTextColor(Ui.textTertiary(act));
        dState.setPadding(dp(18), dp(6), dp(18), dp(4));
        dState.setLineSpacing(dp(2), 1.1f);
        detail.addView(dState, new LinearLayout.LayoutParams(-1, -2));

        list = new RecyclerView(act);
        list.setLayoutManager(new LinearLayoutManager(act));
        list.setClipToPadding(false);
        list.setItemAnimator(null);
        list.setPadding(dp(12), dp(2), dp(12), dp(120) + Ui.insetBottom(act));
        list.setBackgroundColor(Color.TRANSPARENT);
        adapter = new StoreAdapter(act, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(final Repo repo) {
                RepoSheet.open(act, repo, new RepoSheet.OnStart() {
                    @Override
                    public void onStart(Asset a, Task t) {
                        try {
                            act.startActivity(new Intent(act, DownloadsActivity.class));
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }

            @Override
            public void onAuthorClick(Repo repo) {
                Intent i = new Intent(act, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, repo.owner);
                i.putExtra(AuthorActivity.EXTRA_REPO, repo.fullName);
                act.startActivity(i);
            }
        });
        adapter.setShowCategory(false);
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                if (dy <= 0 || loading || exhausted || items.size() < 12 || !canLoadMore()) return;
                LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
                if (lm == null) return;
                int last = lm.findLastVisibleItemPosition();
                if (last >= adapter.getItemCount() - 6) loadMore();
            }
        });
        detail.addView(list, new LinearLayout.LayoutParams(-1, -1));
    }

    private int dark2() {
        return Ui.isDark(act) ? 0xFF1C212A : 0xFFFFFFFF;
    }

    private void applyKeyword() {
        if (catIdx < 0 || searchEt == null) return;
        String kw = searchEt.getText() == null ? "" : searchEt.getText().toString().trim();
        if (kw.equals(extraKw) && !items.isEmpty()) return;
        extraKw = kw;
        page = 0;
        exhausted = false;
        scheduleLoad();
    }

    private void showOverview() {
        reqSeq++;
        if (pendingLoad != null) {
            root.removeCallbacks(pendingLoad);
            pendingLoad = null;
        }
        loading = false;
        // 2.30.465：筛选框有焦点时点返回，键盘会留在桌面上盖住总览页，这里顺手收掉
        try {
            if (searchEt != null) {
                searchEt.clearFocus();
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) act.getSystemService(
                                android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(searchEt.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
        overview.setVisibility(View.VISIBLE);
        detail.setVisibility(View.GONE);
    }

    private void openCat(int idx) {
        catIdx = idx;
        subIdx = 0;
        page = 0;
        extraKw = "";
        if (searchEt != null) searchEt.setText("");
        Cat c = CATS[idx];
        dTitle.setText(c.name);
        buildChips();
        overview.setVisibility(View.GONE);
        detail.setVisibility(View.VISIBLE);
        list.scrollToPosition(0);
        exhausted = false;
        load();
    }

    private void buildChips() {
        chipRow.removeAllViews();
        Cat c = CATS[catIdx];
        boolean dark = Ui.isDark(act);
        int accent = Theme.accent(act);
        for (int i = -1; i < c.subs.length; i++) {
            final int si = i == -1 ? 0 : i + 1;
            String label = i == -1 ? "全部" : c.subs[i];
            boolean sel = si == subIdx;
            TextView chip = new TextView(act);
            chip.setText(label);
            chip.setTextSize(11.5f);
            chip.setSingleLine(true);
            chip.setIncludeFontPadding(false);
            chip.getPaint().setFakeBoldText(sel);
            chip.setGravity(Gravity.CENTER);
            chip.setTextColor(sel ? Color.WHITE : (dark ? 0xFFC9C0DE : 0xFF4A5368));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(99));
            if (sel) {
                g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                g.setColors(new int[]{Theme.accentFrom(act), Theme.accentTo(act)});
            } else {
                g.setColor(dark ? 0xFF20252E : 0xFFFFFFFF);
                g.setStroke(dp(1), dark ? Ui.withAlpha(accent, 0x3D) : 0xFFECE6FB);
            }
            chip.setBackground(g);
            chip.setPadding(dp(11), dp(6), dp(11), dp(6));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (subIdx == si) return;
                    subIdx = si;
                    page = 0;
                    exhausted = false;
                    buildChips();
                    scheduleLoad();
                }
            });
            Anim.press(chip, 0.96f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(7);
            chipRow.addView(chip, lp);
        }
    }

    private static String stripStars(String q) {
        return q.replaceAll("\\s*stars:>\\d+", "").trim();
    }

    private void scheduleLoad() {
        if (pendingLoad != null) root.removeCallbacks(pendingLoad);
        pendingLoad = new Runnable() {
            @Override
            public void run() {
                pendingLoad = null;
                load();
            }
        };
        root.postDelayed(pendingLoad, 220);
    }

    private String queryForPage(int p) {
        Cat c = CATS[catIdx];
        String q;
        if (subIdx == 0) {
            q = c.base[Math.floorMod(p, c.base.length)];
        } else {
            q = c.queries[Math.min(subIdx - 1, c.queries.length - 1)];
        }
        q = stripStars(q);
        if (!extraKw.isEmpty()) q = q + " " + extraKw;
        return q;
    }

    private int apiPageFor(int p) {
        Cat c = CATS[catIdx];
        if (subIdx == 0) return p / Math.max(1, c.base.length) + 1;
        return p + 1;
    }

    private boolean canLoadMore() {
        if (catIdx < 0) return false;
        if (subIdx > 0) return page < 9;                       // 子类：最多 10 批 500 条
        if (!extraKw.isEmpty()) return false;                  // 全部 + 筛选：一次把全部子类词筛完
        int batches = Math.max(1, (allPool().size() + ALL_BATCH - 1) / ALL_BATCH);
        return page < batches - 1;                             // 全部：按子类关键词池分批聚合
    }

    /** 2.30.457：「全部」不再只轮 2~3 个基础词，而是把本类所有子类查询词都纳入池子分批聚合。 */
    private List<String> allPool() {
        Cat c = CATS[catIdx];
        List<String> out = new ArrayList<>();
        for (String q : c.queries) addPool(out, stripStars(q));
        for (String q : c.base) addPool(out, stripStars(q));
        return out;
    }

    private void addPool(List<String> out, String q) {
        String full = extraKw.isEmpty() ? q : q + " " + extraKw;
        if (!full.isEmpty() && !out.contains(full)) out.add(full);
    }

    private String topicQuery(int p) {
        Cat c = CATS[catIdx];
        if (c.topics == null || c.topics.length == 0) return null;
        String t = c.topics[Math.floorMod(p, c.topics.length)];
        return extraKw.isEmpty() ? "topic:" + t : "topic:" + t + " " + extraKw;
    }

    private String fallbackQuery(int p) {
        Cat c = CATS[catIdx];
        if (subIdx == 0 && c.base.length < 2) return null;
        String q = stripStars(c.base[(p + 1) % c.base.length]);
        return extraKw.isEmpty() ? q : q + " " + extraKw;
    }

    private void load() {
        doLoad(false);
    }

    private void loadMore() {
        if (catIdx < 0 || loading || exhausted || !canLoadMore()) return;
        doLoad(true);
    }

    private boolean isRateLimited(String err) {
        if (err == null) return false;
        String e = err.toLowerCase();
        return e.contains("403") || e.contains("429") || e.contains("rate") || e.contains("限流");
    }

    private void doLoad(final boolean append) {
        if (catIdx < 0) return;
        final int seq = ++reqSeq;
        loading = true;
        if (!append) {
            exhausted = false;
            items.clear();
            adapter.notifyDataSetChanged();
            dState.setOnClickListener(null);
            // 2.30.465：换一批 / 切子类 / 改筛选都是整批换结果，原来不滚回顶部——
            // 上一轮如果滑到第 30 条，新结果只有 10 条时会停在半空/中段。这里统一回顶。
            if (list != null) list.scrollToPosition(0);
        }
        final int targetPage = append ? page + 1 : page;
        if (subIdx == 0) {
            loadAll(seq, append, targetPage);
            return;
        }
        Cat c = CATS[catIdx];
        String subName = c.subs[Math.min(subIdx - 1, c.subs.length - 1)];
        if (append) {
            dState.setText("正在加载第 " + (targetPage + 1) + " 批「" + subName + "」…");
        } else {
            dState.setText("正在第 " + (targetPage + 1) + " 批找「" + subName + "」相关的 GitHub 仓库…");
        }
        final String q = queryForPage(targetPage);
        final int pg = apiPageFor(targetPage);
        GithubClient.searchPage(q, pg, "cat-" + catIdx + "-" + subIdx + "-" + targetPage,
                new GithubClient.Callback<List<Repo>>() {
                    @Override
                    public void onResult(List<Repo> data, String error) {
                        if (seq != reqSeq) return;
                        if (append) {
                            int before = items.size();
                            List<Repo> add = new ArrayList<>();
                            if (data != null) {
                                for (Repo r : data) {
                                    if (r == null || r.fullName == null) continue;
                                    boolean dup = false;
                                    for (Repo old : items) {
                                        if (r.fullName.equals(old.fullName)) { dup = true; break; }
                                    }
                                    if (!dup) add.add(r);
                                }
                            }
                            loading = false;
                            if (add.isEmpty()) {
                                if (error != null && !error.trim().isEmpty()) {
                                    // 2.30.465：原来这里先 exhausted=true 再挂「点这里重试」，
                                    // 但 loadMore() 开头就查 exhausted，点上去直接 return —— 重试是死的。
                                    // 失败不置 exhausted，点提示重试同一批。
                                    exhausted = false;
                                    dState.setText("加载失败：" + error + " · 点这里重试");
                                    dState.setOnClickListener(new View.OnClickListener() {
                                        @Override
                                        public void onClick(View v) {
                                            exhausted = false;
                                            loadMore();
                                        }
                                    });
                                } else if (data == null || data.isEmpty()) {
                                    exhausted = true;
                                    dState.setOnClickListener(null);
                                    dState.setText("已到底 · 共 " + before + " 个仓库 · 关键词：" + q);
                                } else {
                                    // 2.30.465：这一页全是前面出现过的仓库（新仓库插入导致页偏移），
                                    // 不算到底，推进页码让下一批继续可拉。
                                    page = targetPage;
                                    dState.setOnClickListener(null);
                                    dState.setText("本批 " + data.size() + " 条与已加载重复 · 已加载 "
                                            + items.size() + " 个仓库 · 继续下滑加载更多");
                                }
                                return;
                            }
                            items.addAll(add);
                            adapter.notifyDataSetChanged();
                            page = targetPage;
                            dState.setOnClickListener(null);
                            dState.setText("已加载 " + items.size() + " 个仓库 · 第 " + (targetPage + 1)
                                    + " 批 · 关键词：" + q + " · 继续下滑加载更多");
                            return;
                        }
                        final Map<String, Repo> merged = new LinkedHashMap<>();
                        if (data != null) {
                            for (Repo r : data) if (r != null && r.fullName != null) merged.put(r.fullName, r);
                        }
                        if (merged.size() >= 20 || isRateLimited(error)) {
                            finish(seq, merged, q, targetPage, false, error);
                            return;
                        }
                        // 2.30.454：作者没把仓库写进描述/打 topic 时，主关键词搜不到。
                        // 先放宽到 README 里搜（in:name,description,readme），还少再用 topic 兜底。
                        final String wide = q + " in:name,description,readme";
                        dState.setText("「" + q + "」找到 " + merged.size()
                                + " 个，正在放宽到 README 里再搜一层（照顾没写描述的仓库）…");
                        GithubClient.searchPage(wide, pg, "cat-wide-" + catIdx + "-" + subIdx + "-" + targetPage,
                                new GithubClient.Callback<List<Repo>>() {
                                    @Override
                                    public void onResult(List<Repo> more, String err2) {
                                        if (seq != reqSeq) return;
                                        if (more != null) {
                                            for (Repo r : more) {
                                                if (r != null && r.fullName != null && !merged.containsKey(r.fullName)) {
                                                    merged.put(r.fullName, r);
                                                }
                                            }
                                        }
                                        if (seq != reqSeq) return;
                                        final String tq = topicQuery(targetPage);
                                        boolean needTopic = tq != null && !tq.equals(q)
                                                && !isRateLimited(err2)
                                                && ((subIdx == 0 && merged.size() < 20) || merged.size() < 3);
                                        if (!needTopic) {
                                            finish(seq, merged, q, targetPage, true,
                                                    error != null ? error : err2);
                                            return;
                                        }
                                        dState.setText("再用话题标签补一层（topic:" + CATS[catIdx]
                                                .topics[Math.floorMod(targetPage, CATS[catIdx].topics.length)] + "）…");
                                        GithubClient.searchPage(tq, 1,
                                                "cat-topic-" + catIdx + "-" + subIdx + "-" + targetPage,
                                                new GithubClient.Callback<List<Repo>>() {
                                                    @Override
                                                    public void onResult(List<Repo> tmore, String err3) {
                                                        if (seq != reqSeq) return;
                                                        if (tmore != null) {
                                                            for (Repo r : tmore) {
                                                                if (r != null && r.fullName != null
                                                                        && !merged.containsKey(r.fullName)) {
                                                                    merged.put(r.fullName, r);
                                                                }
                                                            }
                                                        }
                                                        finish(seq, merged, q, targetPage, true,
                                                                error != null ? error : (err2 != null ? err2 : err3));
                                                    }
                                                });
                                    }
                                });
                    }
                });
    }

    /** 把一批搜索结果并进 merged（按 fullName 去重）。 */
    private static void putAll(Map<String, Repo> target, List<Repo> data) {
        if (data == null) return;
        for (Repo r : data) {
            if (r != null && r.fullName != null) target.put(r.fullName, r);
        }
    }

    /**
     * 「全部」聚合：
     * - 无筛选：每批并发 2 条子类词（每条 50），滑到底 / 换一批继续下一批，直到覆盖本类全部子类词；
     * - 有筛选词：一次把本类全部子类词都带上筛选词筛完，主查询命中 <3 条时自动放宽 README 再搜
     *   （修 2.30.457「子类搜得到、全部搜不到」：子类走了 README 放宽，全部没走）。
     */
    private void loadAll(final int seq, final boolean append, final int targetPage) {
        final List<String> pool = allPool();
        final boolean filtered = !extraKw.isEmpty();
        final int batches = filtered ? 1
                : Math.max(1, (pool.size() + ALL_BATCH - 1) / ALL_BATCH);
        if (!filtered && targetPage >= batches) {
            loading = false;
            exhausted = true;
            if (append) {
                dState.setOnClickListener(null);
                dState.setText("已到底 · 共 " + items.size() + " 个仓库 · 已覆盖本类全部 "
                        + pool.size() + " 条子类关键词");
            } else {
                finish(seq, new LinkedHashMap<String, Repo>(), "全部子类词聚合", targetPage, false, null);
            }
            return;
        }
        final List<String> tasks = filtered
                ? new ArrayList<>(pool)
                : new ArrayList<>(pool.subList(targetPage * ALL_BATCH,
                        Math.min(pool.size(), targetPage * ALL_BATCH + ALL_BATCH)));
        if (filtered) {
            dState.setText("正在本类全部 " + tasks.size() + " 条子类词里筛「" + extraKw
                    + "」（命中少时自动放宽到 README）…");
        } else if (append) {
            dState.setText("正在加载第 " + (targetPage + 1) + "/" + batches + " 批「全部」：子类词 "
                    + tasks.size() + " 条…");
        } else {
            dState.setText("正在第 " + (targetPage + 1) + "/" + batches + " 批聚合「全部」：子类词 "
                    + tasks.size() + " 条（共 " + pool.size() + " 条子类查询词）…");
        }

        final Map<String, Repo> merged = new LinkedHashMap<>();
        final String[] firstErr = {null};
        final boolean[] hitLimit = {false};
        final int[] cursor = {0};
        final int[] active = {0};
        final int[] left = {tasks.size()};
        final int MAXW = 2;
        final Runnable[] pump = new Runnable[1];
        final Runnable[] done = new Runnable[1];

        done[0] = new Runnable() {
            @Override
            public void run() {
                if (seq != reqSeq) return;
                String label = filtered
                        ? (extraKw + " · " + tasks.size() + " 条子类词筛选")
                        : (tasks.get(0) + (tasks.size() > 1 ? " 等 " + tasks.size() + " 条子类词聚合" : ""));
                if (merged.isEmpty() && firstErr[0] == null) {
                    // 2.30.465：原来固定 topicQuery(0)，第 2 批以后提示写的是 targetPage 的 topic、
                    // 实际查的却是第 0 个 topic，提示与请求不一致。改成同一页的 topic。
                    final String tq = topicQuery(targetPage);
                    if (tq != null) {
                        dState.setText("子类词没命中，再用话题标签 topic:" + CATS[catIdx]
                                .topics[Math.floorMod(targetPage, CATS[catIdx].topics.length)] + " 补一层…");
                        final String flabel = label;
                        GithubClient.searchPage(tq, 1, "cat-all-topic-" + catIdx + "-" + targetPage,
                                new GithubClient.Callback<List<Repo>>() {
                                    @Override
                                    public void onResult(List<Repo> tmore, String err3) {
                                        if (seq != reqSeq) return;
                                        putAll(merged, tmore);
                                        deliverAll(seq, append, targetPage, merged, flabel,
                                                err3 != null ? err3 : firstErr[0], pool.size(), filtered);
                                    }
                                });
                        return;
                    }
                }
                String err = hitLimit[0] ? "部分关键词被限流，点提示重试补齐" : firstErr[0];
                deliverAll(seq, append, targetPage, merged, label, err, pool.size(), filtered);
            }
        };

        pump[0] = new Runnable() {
            @Override
            public void run() {
                while (active[0] < MAXW && cursor[0] < tasks.size()) {
                    final int idx = cursor[0]++;
                    final String q = tasks.get(idx);
                    final String tag = "cat-all-" + catIdx + "-" + targetPage + "-" + idx;
                    active[0]++;
                    GithubClient.searchPage(q, 1, tag, new GithubClient.Callback<List<Repo>>() {
                        @Override
                        public void onResult(List<Repo> data, String error) {
                            if (seq != reqSeq) return;
                            putAll(merged, data);
                            if (error != null) {
                                if (firstErr[0] == null) firstErr[0] = error;
                                if (isRateLimited(error)) hitLimit[0] = true;
                            }
                            boolean low = data == null || data.size() < 3;
                            if (!low || isRateLimited(error)) {
                                finishOne();
                                return;
                            }
                            // 关键：全部里每条子类词命中少时也放宽 README（子类页一直有这一步）
                            GithubClient.searchPage(q + " in:name,description,readme", 1, tag + "-w",
                                    new GithubClient.Callback<List<Repo>>() {
                                        @Override
                                        public void onResult(List<Repo> more, String err2) {
                                            if (seq != reqSeq) return;
                                            putAll(merged, more);
                                            if (err2 != null) {
                                                if (firstErr[0] == null) firstErr[0] = err2;
                                                if (isRateLimited(err2)) hitLimit[0] = true;
                                            }
                                            finishOne();
                                        }
                                    });
                        }

                        private void finishOne() {
                            if (seq != reqSeq) return;
                            active[0]--;
                            left[0]--;
                            if (left[0] == 0) {
                                done[0].run();
                            } else {
                                pump[0].run();
                            }
                        }
                    });
                }
            }
        };
        pump[0].run();
    }

    private void deliverAll(int seq, boolean append, int targetPage, Map<String, Repo> merged,
                            String label, String err, int poolSize, boolean filtered) {
        if (seq != reqSeq) return;
        if (!append) {
            finish(seq, merged, label, targetPage, true, err);
            return;
        }
        int before = items.size();
        List<Repo> add = new ArrayList<>();
        for (Repo r : merged.values()) {
            boolean dup = false;
            for (Repo old : items) {
                if (r.fullName.equals(old.fullName)) { dup = true; break; }
            }
            if (!dup) add.add(r);
        }
        loading = false;
        final boolean failed = err != null && !err.trim().isEmpty();
        if (add.isEmpty()) {
            if (failed) {
                // 2.30.465：原来 append 失败也当「已到底」收工且把点击监听清掉，限流一抖就永远
                // 停在「已覆盖全部关键词」。失败不置 exhausted，可点提示重试同一批。
                exhausted = false;
                dState.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // 重试走 doLoad(true)：loadMore 的 canLoadMore 在 page 未推进时成立
                        exhausted = false;
                        if (catIdx >= 0 && !loading && canLoadMore()) doLoad(true);
                    }
                });
                dState.setText("加载失败：" + err + " · 点这里重试");
            } else if (merged.isEmpty()) {
                exhausted = true;
                dState.setOnClickListener(null);
                dState.setText("已到底 · 共 " + before + " 个仓库 · 已覆盖本类全部 "
                        + poolSize + " 条子类关键词");
            } else {
                // 这一批结果全与已加载重复：不算到底，页号推进，下一批还能拉
                page = targetPage;
                dState.setOnClickListener(null);
                dState.setText("本批结果与已加载重复 · 已加载 " + items.size()
                        + " 个仓库 · 继续下滑加载更多");
            }
            return;
        }
        items.addAll(add);
        adapter.notifyDataSetChanged();
        page = targetPage;
        dState.setOnClickListener(null);
        dState.setText("已加载 " + items.size() + " 个仓库 · 第 " + (targetPage + 1)
                + " 批 · 子类词聚合" + (failed ? " · " + err : "")
                + " · 继续下滑加载更多");
    }

    private void finish(int seq, Map<String, Repo> merged, final String q, int pg, boolean expanded, String error) {
        if (seq != reqSeq) return;
        loading = false;
        items.clear();
        items.addAll(merged.values());
        adapter.notifyDataSetChanged();
        if (items.isEmpty()) {
            dState.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load();
                }
            });
            dState.setText(error == null || error.trim().isEmpty()
                    ? "没搜到这个子类的仓库 · 点这里或右上角「换一批」换个关键词"
                    : "没拉到数据：" + error + " · 点这里重试或右上角「换一批」");
        } else {
            page = pg;
            dState.setOnClickListener(null);
            boolean noMore = subIdx == 0 && !extraKw.isEmpty();
            String msg = "找到 " + items.size() + " 个仓库 · 第 " + (pg + 1) + " 批 · 关键词：" + q
                    + (expanded ? "（已合并同类关键词）" : "")
                    + (noMore ? " · 点卡片看详情和下载" : " · 滑到底自动加载更多");
            // 2.30.465：有结果但个别关键词被限流/失败时，原来 error 被直接丢掉，看着像完整结果；
            // 补一句提示并允许点一下重来补齐（2.30.458 承诺的「限流可点重试补齐」之前没落到 UI）。
            String er = error == null ? "" : error.trim();
            if (!er.isEmpty()) {
                msg = msg + " · " + er;
                dState.setText(msg + "（点这里重试）");
                dState.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        load();
                    }
                });
            } else {
                dState.setText(msg);
            }
        }
    }
}