package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 搜索小窗：结果直接列在浮窗里，点一条再进「版本 / 下载」。
 * 三件事：搜完顶部置顶「你可能想找的作者」、结果页还能改词再搜、边打边猜。
 */
public final class SearchSheet {

    /** 本次搜索的完整结果（排序源）。items 只保存「已经分批喂给列表的部分」，避免首帧一次建 50 行。 */
    private static final List<Repo> FULL = new ArrayList<>();
    private static int FEED_GEN = 0;
    // 2.30.321：请求代次。连搜两次（先 A 后 B）时，A 慢回来会把 B 的结果盖掉 ——
    // 标题写着 B、列表是 A，就是「搜的词和结果对不上」。现在每次搜索领一个号，
    // 回调发现号变了就整段丢掉（连 loading 都不碰，新那次会自己开关）。
    private static int SEARCH_GEN = 0;
    // 分页节流：惯性一滑到底时 onScrolled 会连着触发十几次，不加锁会把 FULL 一次全铺进来
    private static long MORE_AT = 0L;
    /** 首屏最多铺多少条，剩下的滑到底再补（README 里叫「滚动加载更多」）。 */
    private static final int PAGE = 24;

    private SearchSheet() {
    }

    public static void open(final Activity act, final String query, final Runnable onFound) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_search);
        // 2.30.237：照「深色玫瑰粉搜索」稿 —— 左右 8dp、离底 10dp、28dp 圆角大卡，
        // 高度占满屏（顶到状态栏下方 118dp），列表自己滚。不再走通用 Sheet.style。
        styleWindow(act, d);

        // 2.30.298：宿主是 SearchActivity 时，关掉搜索就一起收掉宿主，别留一层透明壳
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dlg) {
                // 2.30.460：关窗就让还在飞的搜索/铺行作废 —— 否则旧回调会写进下一次打开的搜索窗或已关的窗
                SEARCH_GEN++;
                FEED_GEN++;
                if (act instanceof SearchActivity && !act.isFinishing()) {
                    act.finish();
                    act.overridePendingTransition(0, 0);
                }
            }
        });

        final TextView title = d.findViewById(R.id.searchTitle);
        final TextView sub = d.findViewById(R.id.searchSub);
        final ProgressBar loading = d.findViewById(R.id.searchLoading);
        final RecyclerView list = d.findViewById(R.id.searchList);
        final EditText input = d.findViewById(R.id.searchInput);
        final View go = d.findViewById(R.id.searchGo);
        final LinearLayout authorBox = d.findViewById(R.id.searchAuthor);
        final LinearLayout suggestBox = d.findViewById(R.id.searchSuggest);
        final HorizontalScrollView suggestScroll = d.findViewById(R.id.searchSuggestScroll);
        final LinearLayout filtersBox = d.findViewById(R.id.searchFilters);
        final TextView clearBtn = d.findViewById(R.id.searchClear);
        final View closeBtn = d.findViewById(R.id.searchClose);
        if (closeBtn != null) {
            closeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                }
            });
        }
        if (clearBtn != null) {
            clearBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    input.setText("");
                    input.requestFocus();
                }
            });
        }

        go.setBackground(goBtn(act));

        final boolean openGe = Repo.GE.equals(platLoad(act));
        final String qInit = clean(query);
        title.setText(qInit.isEmpty() ? "搜索" : "搜索 · " + qInit);
        subText(act, sub, qInit.isEmpty()
                ? "输入关键词，搜 " + (openGe ? "Gitee" : "GitHub") + " 仓库"
                : "正在 " + (openGe ? "Gitee" : "GitHub") + " 里找…");
        loading.setVisibility(qInit.isEmpty() ? View.GONE : View.VISIBLE);
        input.setText(query);
        input.setSelection(input.getText().length());
        // 2.30.460：带词进来时文本在挂 TextWatcher 之前就 set 了，✕ 清空钮收不到回调会一直藏着
        if (clearBtn != null) clearBtn.setVisibility(
                query != null && !query.isEmpty() ? View.VISIBLE : View.GONE);


        // ---------- 2.30.290：筛选区照 HTML 稿重排 ----------
        // 稿：平台分段挪进搜索行右侧（GitHub|Gitee），筛选只剩一条横滚 chip，
        // 顺序是 默认 / 星标最多 / 下载最多 / 语言 / 星标 / Fork。
        final String[] plat = {platLoad(act)};
        final LinearLayout platBar = segGroup(act);
        platBar.setTag("platbar");   // 2.30.322：GitHub|Gitee 分段常驻，收平台时只收别的 chip
        final TextView chipGh = segItem(act, "GitHub");
        final TextView chipGe = segItem(act, "Gitee");
        platBar.addView(chipGh);
        platBar.addView(chipGe);
        paintPlat(act, plat[0], chipGh, chipGe);
        LinearLayout.LayoutParams platLp = new LinearLayout.LayoutParams(-2, Ui.dp(act, 26));
        platLp.rightMargin = Ui.dp(act, 6);

        // 排序条：默认 / 星标最多 / 下载最多 / Fork（Fork 永远排最后，语言与星标夹在中间）
        final String[] sort = {"rel"};
        final android.widget.HorizontalScrollView sortScroll = new android.widget.HorizontalScrollView(act);
        sortScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout sortBar = new LinearLayout(act);
        sortBar.setOrientation(LinearLayout.HORIZONTAL);
        sortBar.setGravity(Gravity.CENTER_VERTICAL);
        sortScroll.addView(sortBar);
        // 稿：GitHub|Gitee 分段排在筛选条最前面
        sortBar.addView(platBar, platLp);

        // 语言 / 星标：两枚下拉 chip，挂进排序条中间（paintSortBar 会把它插到第 4 位）
        final LinearLayout filterBar = new LinearLayout(act);
        filterBar.setOrientation(LinearLayout.HORIZONTAL);
        filterBar.setGravity(Gravity.CENTER_VERTICAL);
        filterBar.setTag("filtergrp");
        sortBar.addView(filterBar);
        // 语言/星标翻成 GitHub qualifier，追加到关键词后面
        final String[] extra = {""};
        final String[] langSel = {""};
        final int[] starsSel = {0};
        final TextView[] fLang = new TextView[1];
        final TextView[] fStars = new TextView[1];
        final Runnable paintFilters = new Runnable() {
            @Override
            public void run() {
                if (fLang[0] != null) {
                    fLang[0].setText(langSel[0].isEmpty() ? "语言 \u25be" : langSel[0] + " \u25be");
                    fLang[0].setBackground(fChipBg(act, !langSel[0].isEmpty()));
                    fLang[0].setTextColor(!langSel[0].isEmpty()
                            ? (Ui.isDark(act) ? 0xFF93C5FD : 0xFF2563EB)
                            : (Ui.isDark(act) ? 0xFFA0A8B5 : 0xFF475569));
                    fLang[0].getPaint().setFakeBoldText(!langSel[0].isEmpty());
                }
                if (fStars[0] != null) {
                    fStars[0].setText(starsSel[0] <= 0 ? "星标 \u25be" : "\u2265 " + starsSel[0] + " \u25be");
                    fStars[0].setBackground(fChipBg(act, starsSel[0] > 0));
                    fStars[0].setTextColor(starsSel[0] > 0
                            ? (Ui.isDark(act) ? 0xFF93C5FD : 0xFF2563EB)
                            : (Ui.isDark(act) ? 0xFFA0A8B5 : 0xFF475569));
                    fStars[0].getPaint().setFakeBoldText(starsSel[0] > 0);
                }
                StringBuilder sb = new StringBuilder();
                if (!langSel[0].isEmpty()) sb.append(" language:").append(langSel[0]);
                if (starsSel[0] > 0) sb.append(" stars:>=").append(starsSel[0]);
                extra[0] = sb.toString().trim();
            }
        };
        fLang[0] = platChip(act, "语言 \u25be");
        fStars[0] = platChip(act, "星标 \u25be");
        filterBar.addView(fLang[0], chipLp(act, true));
        filterBar.addView(fStars[0], chipLp(act, false));
        fLang[0].setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String[] langs = {"不限", "Java", "Kotlin", "Dart", "C++", "C", "Python",
                        "Go", "Rust", "TypeScript", "JavaScript"};
                MenuSheet.show(act, "语言", langs, new MenuSheet.Pick() {
                    @Override
                    public void onPick(int i) {
                        langSel[0] = i == 0 ? "" : langs[i];
                        paintFilters.run();
                        if (!input.getText().toString().trim().isEmpty()) go.performClick();
                    }
                });
            }
        });
        fStars[0].setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String[] opts = {"不限", "\u2265 50", "\u2265 500", "\u2265 5,000", "\u2265 20,000"};
                final int[] vals = {0, 50, 500, 5000, 20000};
                MenuSheet.show(act, "星标下限", opts, new MenuSheet.Pick() {
                    @Override
                    public void onPick(int i) {
                        starsSel[0] = vals[i];
                        paintFilters.run();
                        if (!input.getText().toString().trim().isEmpty()) go.performClick();
                    }
                });
            }
        });
        paintFilters.run();
        if (filtersBox != null) {
            filtersBox.addView(sortScroll, new LinearLayout.LayoutParams(-1, -2));
        }
        showPlatBar(sortBar, openGe);

        final List<Repo> items = new ArrayList<>();
        list.setLayoutManager(new LinearLayoutManager(act));
        list.setItemAnimator(null);
        list.setNestedScrollingEnabled(true);
        list.setHasFixedSize(true);

        list.setItemViewCacheSize(12);
        final StoreAdapter adapter = new StoreAdapter(act, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                // 2.30.249：这里原来先 d.dismiss() 再开面板 —— 点进去看完返回，搜索弹窗已经没了，
                // 结果全丢。现在面板直接叠在搜索弹窗上面，退回来还停在原来的结果列表上。
                RepoSheet.open(act, repo, null);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                RepoSheet.open(act, repo, null);
            }
        });
        adapter.setShowCategory(false);
        adapter.searchStyle = true;      // 2.30.237：搜索结果行按稿的深色玫瑰粉卡片画
        list.setAdapter(adapter);

        // 切平台：清空当前结果，避免两个平台的条目混在一张列表里
        chipGh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("gh".equals(plat[0])) return;
                plat[0] = "gh";
                platSave(act, "gh");
                paintPlat(act, plat[0], chipGh, chipGe);
                // 2.30.322：先亮出排序/筛选 chip；有词时不先清空列表（原来「清空→notify→再搜」
                // 两帧空白叠一起就是那一下闪），直接重搜，新结果到了整表一次换。
                showPlatBar(sortBar, false);
                String qNow = input.getText().toString().trim();
                if (qNow.isEmpty()) {
                    items.clear();
                    FULL.clear();
                    adapter.notifyDataSetChanged();
                    subText(act, sub, "已切到 GitHub，输入关键词再搜");
                } else {
                    subText(act, sub, "已切到 GitHub，重新搜索…");
                    go.performClick();
                }
            }
        });
        chipGe.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("ge".equals(plat[0])) return;
                plat[0] = "ge";
                platSave(act, "ge");
                paintPlat(act, plat[0], chipGh, chipGe);
                // 2.30.322：原来这里 sortScroll.setVisibility(GONE) —— 把装着 GitHub|Gitee 的
                // 整条横滚一起藏了，切到 Gitee 就再也看不到分段、切不回 GitHub。现在只收排序/筛选 chip。
                showPlatBar(sortBar, true);
                String qNow = input.getText().toString().trim();
                if (qNow.isEmpty()) {
                    items.clear();
                    FULL.clear();
                    adapter.notifyDataSetChanged();
                    subText(act, sub, "已切到 Gitee，输入关键词再搜");
                } else {
                    subText(act, sub, "已切到 Gitee，重新搜索…");
                    go.performClick();
                }
            }
        });
        // 滑到底部前 4 条就补一页（每页 PAGE 条）。首屏只铺 PAGE 条，
        // 不再一次把 50 行全量塞进 RecyclerView —— 那次 2130ms 的 frame.stall 就是全量铺行时绘制的。
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                if (dy <= 0) return;
                RecyclerView.LayoutManager lm = rv.getLayoutManager();
                if (!(lm instanceof LinearLayoutManager)) return;
                int last = ((LinearLayoutManager) lm).findLastVisibleItemPosition();
                if (last >= items.size() - 4) loadMore(adapter, items);
            }
        });

        d.setCanceledOnTouchOutside(true);

        // 2.30.262：搜索页那条复用底栏整段拿掉 —— 列表直接铺到卡底，底部不再挂任何东西。
        // 2.30.263：列表底边不再留固定的 20dp —— 那只会在卡底摊出一条裸空。
        // 直接贴到卡底，只让出系统手势条那么高，最后一条能顶到屏幕边。
        try {
            // 2.30.306：底部内距归零 —— 原来留着 Sheet.listBottom() 那一条，
            // 滚到底时最后一条之上空出一段灰蓝，看着像卡底下面还压着一块白底。
            // 现在跟首页商店同一个口径：列表一路穿到屏幕最下沿，最后一条被卡底裁掉半截。
            list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                    list.getPaddingRight(), 0);
            // 2.30.274：卡底穿到屏幕底了，最后一条要能被手势条上方的手指够到，底部内距留给它
        } catch (Throwable ignored) {
        }

        Ui.showSafe(d);
        // 2.30.321：从首页点搜索框进来是空词 —— 直接给光标和键盘，不用再点一次输入框。
        // 带词进来（历史 / 上次的搜索）保持原样：先看结果，键盘收起。
        // 卡位不会动：窗口是 ADJUST_NOTHING，键盘只盖住列表下半截，滚得上去。
        if (clean(query).isEmpty()) {
            input.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        input.requestFocus();
                        android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager) act.getSystemService(
                                        android.content.Context.INPUT_METHOD_SERVICE);
                        if (imm != null) {
                            imm.showSoftInput(input,
                                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }, 260);
        }
        // 2.30.255：列表高度不再由代码钉死 —— 原来 post 里算一次 `lp.height = lh - over`，
        // 钉住就撑不满卡片，卡底永远留一截空。现在交回 XML 的 weight 自己铺满，
        // 面板底下也不挂任何东西（你要求的「像主页那样没有底栏」）。
        final Runnable[] run = new Runnable[1];
        final String[] lastKey = {""};
        final View.OnClickListener goClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String q = input.getText().toString().trim();
                if (q.isEmpty()) {
                    Tip.show(act, "先输入要搜的名字");
                    input.requestFocus();      // 2.30.321：直接给光标，别让用户再点一次
                    return;
                }
                // 2.28.0：粘的是链接就直接开那一页，不再拿整段 URL 去搜（以前搜出来是一片无关结果）
                String linked = LinkParse.parse(q);
                if (linked != null) {
                    d.dismiss();
                    RepoSheet.open(act, Repo.of(linked, ""), null);
                    return;
                }
                // ui.click（INFO）：点了搜索按钮 / 键盘搜索键，记下关键词
                com.xunliu.downloader.log.Track.click("SearchSheet", "搜索 " + q);
                run[0].run();
            }
        };
        go.setOnClickListener(goClick);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent e) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    goClick.onClick(v);
                    return true;
                }
                return false;
            }
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (clearBtn != null) {
                    boolean has = s != null && s.length() > 0;
                    clearBtn.setVisibility(has ? View.VISIBLE : View.GONE);
                }
                fillSuggest(act, suggestBox, suggestScroll,
                        s == null ? "" : s.toString().trim(), input, new Runnable() {
                            @Override
                            public void run() {
                                String q = input.getText().toString().trim();
                                if (q.isEmpty()) return;
                                run[0].run();
                            }
                        });
            }
        });

        run[0] = new Runnable() {
            @Override
            public void run() {
                // 2.30.321：多空格/换行合并成一个，首尾引号去掉 —— 粘进来的词常带这些，
                // 直接丢给接口就是 0 结果，用户只会觉得「搜不出来」。
                final String q = clean(input.getText().toString());
                if (q.isEmpty()) return;
                final int gen = ++SEARCH_GEN;
                final String p = plat[0];
                final boolean ge = "ge".equals(p);
                // 2.30.460：换了关键词或切平台，排序回「默认」；同一关键词下改语言/星标筛选保留排序
                final String runKey = p + "|" + q;
                if (!runKey.equals(lastKey[0])) {
                    lastKey[0] = runKey;
                    sort[0] = "rel";
                }
                title.setText("搜索 · " + q);
                subText(act, sub, "正在 " + (ge ? "Gitee" : "GitHub") + " 里找…");
                loading.setVisibility(View.VISIBLE);
                authorBox.setVisibility(View.GONE);
                showPlatBar(sortBar, ge);
                // 说明：Gitee 搜索走的是 so.gitee.com 的公开检索接口，免令牌；令牌只在
                // 「连一条都没有 + 配了令牌」时才拿去问 v5（私有仓库只有 v5 看得到），所以这里不拦。
                final long t0 = com.xunliu.downloader.log.PerfWatch.start();
                // 顺序很重要：begin（生成 flowId）→ attach（绑到主线程）→ flow.search.start → 业务日志，
                // 这样按 flowId 搜出来第一条一定是 start，后面 search.run / net.* / flow.search.end 都带同一个 id。
                final com.xunliu.downloader.log.Trace.Flow flow =
                        com.xunliu.downloader.log.Trace.begin("搜索 " + q);
                flow.attach();   // 主线程绑定：这一段里的日志自动带 d.flowId（traceId 仍是根会话）
                try {
                    org.json.JSONObject fd = new org.json.JSONObject();
                    fd.put("kw", q);                          // 搜索关键词（写盘前自动脱敏）
                    fd.put("src", "sheet");                   // 来源：搜索面板
                    com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                            com.xunliu.downloader.log.LogEvents.FLOW_SEARCH_START, "开始搜索 " + q, fd);
                } catch (Throwable ignored) {
                }
                com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.UX, "search.run", "搜索 " + q);
                // flowId 一起传进去：请求跑在线程池里，ThreadLocal 的绑定带不过去，
                // 这样 net.start / net.done 也能挂到这次搜索上（以前那 2 秒空窗就是没有这两条）
                final GithubClient.Callback<List<Repo>> searchCb =
                        new GithubClient.Callback<List<Repo>>() {
                    @Override
                    public void onResult(List<Repo> data, String error) {
                        // 2.30.321：这一次已经不是最新那次搜索了 —— 整段丢掉，
                        // 不动 loading、不改标题、不碰列表，免得旧结果盖掉新词。
                        if (gen != SEARCH_GEN) return;
                        // 结果回到主线程的时刻：t0 → 这里是「接口 + 排队 + 解析」的总耗时
                        final long tApi = android.os.SystemClock.uptimeMillis();
                        loading.setVisibility(View.GONE);
                        com.xunliu.downloader.log.PerfWatch.stop("search", t0);
                        if (error != null) {
                            com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                                    "search.fail", "搜索失败：" + error);
                            // flow.search.end（WARN）：这次搜索失败，带上原因和耗时
                            try {
                                org.json.JSONObject ed = new org.json.JSONObject();
                                ed.put("searchApiMs", tApi - t0);   // 从点搜索到失败回来（毫秒）
                                ed.put("count", 0);                 // 结果条数
                                flow.end(com.xunliu.downloader.log.LogEvents.FLOW_SEARCH_END, false, ed, error);
                            } catch (Throwable ignored) {
                                flow.end(com.xunliu.downloader.log.LogEvents.FLOW_SEARCH_END, false, null, error);
                            }
                            // 2.30.50：限流就只说限流（还剩多久 + 怎么解），别把 403 原文甩给用户
                            boolean limited = ApiCache.limited()
                                    || error.contains("限流") || error.contains("rate limit")
                                    || error.contains("403");
                            subText(act, sub, limited ? ApiCache.hint() : "搜索失败：" + error);
                            // 2.30.460：失败不能把上一次关键词的结果留在新词标题下面（串台）
                            items.clear();
                            FULL.clear();
                            adapter.setFlagsQuiet(new java.util.HashSet<String>());
                            adapter.notifyDataSetChanged();
                            authorBox.setVisibility(View.GONE);
                            return;
                        }
                        // ↓↓↓ 主线程处理这一段：分类、打标、排序、喂列表，全在这里，单独计时
                        final long tProc0 = android.os.SystemClock.uptimeMillis();
                        items.clear();
                        if (data != null) items.addAll(data);
                        FULL.clear();
                        FULL.addAll(items);
                        RepoProbe.reset();
                        final String kw = q.toLowerCase(Locale.US);
                        for (Repo r : items) {
                            if (TextUtils.isEmpty(r.category)) r.category = Classifier.detect(r);
                        }
                        // 标签先算好，再排一次序 → 只刷新一遍列表，不会闪也不会卡
                        markLikely(act, q, items, adapter, false);
                        // 2.30.460：排序还停在「下载最多」但新结果没统计过下载量 → 先按星标兜底出屏，补齐后再重排一次
                        final boolean dlPending = !ge && "dl".equals(sort[0])
                                && FULL.size() > 1 && !Dl.ready(FULL);
                        applySort(act, items, kw, sort, list, adapter, sortBar, sub);
                        if (dlPending) {
                            final int dlGen = SEARCH_GEN;
                            Dl.fill(act, FULL, 12, new Dl.Done() {
                                @Override
                                public void onDone() {
                                    if (dlGen != SEARCH_GEN) return;
                                    applySort(act, items, kw, sort, list, adapter, sortBar, sub);
                                }
                            });
                        }
                        subText(act, sub, FULL.isEmpty()
                                ? ((ge ? "Gitee" : "GitHub") + " 上没搜到 “" + q
                                + "”，换个关键词或换平台试试")
                                : ((ge ? "Gitee" : "GitHub") + " · 共 " + FULL.size()
                                + " 个结果 · 点一条看版本"));
                        authorBox.setVisibility(View.GONE);
                        final long tProc1 = android.os.SystemClock.uptimeMillis();
                        // 收尾器：等「首帧」和「补问」都结束，才打 flow.search.end（两条日志共用同一个 flowId）
                        final Finish fin = new Finish(flow, q, t0, tApi, tProc0, tProc1, FULL.size());
                        // 首帧：feed() 已经把行排进下一帧，这里等一帧回来算 renderMs
                        try {
                            android.view.Choreographer.getInstance().postFrameCallback(
                                    new android.view.Choreographer.FrameCallback() {
                                        @Override
                                        public void doFrame(long ns) {
                                            fin.renderDone(android.os.SystemClock.uptimeMillis() - tProc1);
                                        }
                                    });
                        } catch (Throwable ignored) {
                            fin.renderDone(-1);
                        }
                        // 补问作者最新发布：属于本次搜索（同一个 flowId），等它收工再 end
                        final long probeT0 = android.os.SystemClock.uptimeMillis();
                        if (FULL.isEmpty() || ge) {
                            // Gitee 结果没有 RepoProbe（那套补问是 GitHub 接口），不占用这次搜索的收尾
                            fin.probeDone(-1);
                        } else {
                            prefetchTags(act, FULL, adapter, flow.id, new Runnable() {
                                @Override
                                public void run() {
                                    fin.probeDone(android.os.SystemClock.uptimeMillis() - probeT0);
                                }
                            });
                        }
                        // 2.30.321：这里原来判的是 items，可 items 刚被 feed() 清空、行是下一帧才塞进去的
                        // —— 于是搜索历史一次都没写进去，「历史搜索」永远停在旧词。改判 FULL（本次结果全量）。
                        if (!FULL.isEmpty()) {
                            Prefs.addHistory(act, q);
                            if (onFound != null) onFound.run();
                        }
                    }
                };
                // 二选一：一次搜索只打一个平台，结果里也只会有那一家的条目
                // 筛选只作用于远程查询式；本地打分用原始词，避免把 qualifier 当关键词算分
                final String qApi = extra[0].isEmpty() ? q : (q + " " + extra[0]);
                if (ge) {
                    GiteeClient.search(q, flow.id, searchCb);
                } else {
                    GithubClient.search(qApi, flow.id, searchCb);
                }
            }
        };
        if (!qInit.isEmpty()) {
            run[0].run();
        } else {
            loading.setVisibility(View.GONE);
        }
    }

    /**
     * 一次搜索的收尾器：等「首帧画完」和「补问收工」两件事，都到了才打 flow.search.end。
     *
     * 为什么不让 end 立刻打：补问（RepoProbe）属于这次搜索 —— 它的结果会改行右侧标签，
     * 属于「这次搜索最终的样子」。以前 end 先打、probe.start 后打，按 flowId 串起来看是断的。
     * 现在 end 一定在最后，d 里带齐各段耗时。
     *
     * 线程：主线程（两个回调都是主线程）。
     */
    private static final class Finish {
        private final com.xunliu.downloader.log.Trace.Flow flow;
        private final String kw;
        private final long t0, tApi, tProc0, tProc1;
        private final int count;
        private long renderMs = -1;
        private long probeMs = -1;
        private boolean renderOk = false;
        private boolean probeOk = false;
        private boolean closed = false;

        Finish(com.xunliu.downloader.log.Trace.Flow flow, String kw, long t0, long tApi,
               long tProc0, long tProc1, int count) {
            this.flow = flow;
            this.kw = kw;
            this.t0 = t0;
            this.tApi = tApi;
            this.tProc0 = tProc0;
            this.tProc1 = tProc1;
            this.count = count;
        }

        /** 首帧画出来的毫秒数（-1 = 没等到）。 */
        synchronized void renderDone(long ms) {
            if (closed || renderOk) return;
            renderMs = ms;
            renderOk = true;
            maybeEnd();
        }

        /** 补问收工（-1 = 没有要补问的）。 */
        synchronized void probeDone(long ms) {
            if (closed || probeOk) return;
            probeMs = ms;
            probeOk = true;
            maybeEnd();
        }

        private void maybeEnd() {
            if (closed || !renderOk || !probeOk) return;
            closed = true;
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("kw", kw);                                  // 关键词（脱敏）
                d.put("count", count);                            // 结果条数
                d.put("searchApiMs", tApi - t0);                   // 接口：点搜索 → 结果回主线程（含排队/网络/解析）
                d.put("processMs", tProc1 - tProc0);               // 主线程处理：分类 + 打标 + 排序 + 喂列表
                if (renderMs >= 0) d.put("renderMs", renderMs);    // 处理完 → 首帧画出来
                if (probeMs >= 0) d.put("probeMs", probeMs);       // 补问作者最新版本花了多久
                flow.end(com.xunliu.downloader.log.LogEvents.FLOW_SEARCH_END, true, d, null);
            } catch (Throwable t) {
                flow.end(com.xunliu.downloader.log.LogEvents.FLOW_SEARCH_END, true, null, null);
            }
        }
    }

    /** 给列表打「可能想找」标：名字 / 作者名 / 描述对上关键词的那些。 */
    private static void markLikely(Activity act, String q, List<Repo> items, StoreAdapter adapter) {
        markLikely(act, q, items, adapter, true);
    }

    private static void markLikely(Activity act, String q, List<Repo> items,
                                   StoreAdapter adapter, boolean refresh) {
        java.util.Set<String> flags = new java.util.HashSet<>();
        for (Repo r : items) {
            if (Suggest.likely(q, r)) flags.add(r.fullName);
        }
        if (refresh) adapter.setFlags(flags);
        else adapter.setFlagsQuiet(flags);
    }

    /**
     * 首屏只铺 PAGE 条，分两帧插（每帧 12 条）。
     *
     * 以前是「每帧 10 条、一直喂到全部结果」，50 条结果虽然分了 5 帧，但总量照样全进列表：
     * 一屏 50 行 × 每行 4 个 TextView，绘制期就是十几层 drawChild + 上百次 nDrawText，
     * 日志里 2130ms 的 frame.stall 就发生在搜索出结果后的首帧。
     * 现在首屏封顶 PAGE 条，其余等用户滑到底再补（loadMore），一次只多一页。
     */
    // ------------------------------------------------------------------ 平台选择

    private static String platLoad(Activity act) {
        try {
            return act.getSharedPreferences("xl_search", android.content.Context.MODE_PRIVATE)
                    .getString("plat", Repo.GH);
        } catch (Throwable t) {
            return Repo.GH;
        }
    }

    private static void platSave(Activity act, String v) {
        try {
            act.getSharedPreferences("xl_search", android.content.Context.MODE_PRIVATE)
                    .edit().putString("plat", v).apply();
        } catch (Throwable ignored) {
        }
    }

    private static TextView platChip(Activity act, String text) {
        TextView c = new TextView(act);
        c.setText(text);
        c.setTextSize(10f);
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(act, 10), 0, Ui.dp(act, 10), 0);
        c.setIncludeFontPadding(false);
        c.getPaint().setFakeBoldText(true);
        c.setTextColor(Ui.isDark(act) ? 0xFFA0A8B5 : 0xFF475569);
        c.setBackground(fChipBg(act, false));
        c.setLayoutParams(new LinearLayout.LayoutParams(-2, Ui.dp(act, 26)));
        return c;
    }

    // ================= 2.30.237 照稿的样式件 =================

    /** 窗与卡：壳走 Sheet.pierce（全应用同一把尺），配色照用户的 HTML 稿。 */
    private static void styleWindow(Activity act, Dialog d) {
        boolean dark = Ui.isDark(act);
        Sheet.pierce(d, act, R.id.card);

        // 抓手 44×3.5dp #CBD5E1
        View hd = d.findViewById(R.id.searchHandle);
        if (hd != null) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(Ui.dp(act, 2f));
            g.setColor(dark ? 0xFF4C405A : 0xFFCBD5E1);
            hd.setBackground(g);
        }

        // 关闭钮：26dp 圆 + #E2E8F0 底
        tint(d, R.id.searchClose, dark ? 0xFF232934 : 0xFFE2E8F0, 99f, act);
        tint(d, R.id.searchClear, dark ? 0xFF232934 : 0xFFE2E8F0, 99f, act);

        // 稿里没有整条分隔线，直接收掉
        View div = d.findViewById(R.id.searchDivider);
        if (div != null) {
            div.setVisibility(View.GONE);
        }

        // 输入框：白底 + 1px #CBD5E1 + 11dp 圆角
        View box = d.findViewById(R.id.searchInputBox);
        if (box != null) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setColor(dark ? 0xFF191D24 : 0xFFFFFFFF);
            g.setCornerRadius(Ui.dp(act, 13f));
            g.setStroke(Math.max(1, Ui.dp(act, 1f)), dark ? 0xFF303844 : 0xFFCBD5E1);
            box.setBackground(g);
        }
        TextView ico = d.findViewById(R.id.searchInputIco);
        if (ico != null) {
            ico.setVisibility(View.VISIBLE);
            ico.setAlpha(0.8f);
        }
        EditText in = d.findViewById(R.id.searchInput);
        if (in != null) {
            in.setTextColor(dark ? 0xFFF3F6FA : 0xFF0F172A);
            in.setHintTextColor(dark ? 0xFF7C8494 : 0xFF94A3B8);
        }
        TextView t = d.findViewById(R.id.searchTitle);
        if (t != null) t.setTextColor(dark ? 0xFFF3F6FA : 0xFF0F172A);
        TextView s2 = d.findViewById(R.id.searchSub);
        if (s2 != null) s2.setTextColor(dark ? 0xFF98A0AE : 0xFF64748B);
        TextView cl = d.findViewById(R.id.searchClose);
        if (cl != null) cl.setTextColor(dark ? 0xFFCBD5E1 : 0xFF475569);
        // 2.30.301：卡顶回到 2.30.294 那条「去更新」平行线，卡底压到物理屏底。
        // 两次都算错在同一处：
        //   2.30.299 把 NO_LIMITS 清掉 → 窗口顶落到状态栏下面，topMargin 相对窗口顶，
        //             卡顶等于多加了状态栏那一截 → 卡整体下沉；
        //   2.30.300 留了 NO_LIMITS 却又减掉 insetBottom → 卡顶等于多减了导航条那一截
        //             → 卡整体上来，压到时间和天气卡上，卡底也在屏底上方露出一条弧。
        // 现在：窗口从物理屏顶 0 开始量（NO_LIMITS 留着），topY 就是纯物理坐标，
        // 卡底 = topY + baseH = 物理屏底，下面那两角直角一直切到屏边，看得见的最初形态。
        final int screenH = act.getResources().getDisplayMetrics().heightPixels;
        final int baseH = Math.round(Ui.usableHeight(act) * 0.952f);
        final int topY = Math.max(0, screenH - baseH);
        android.view.Window dw = d.getWindow();
        if (dw != null) {
            dw.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            dw.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            dw.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            dw.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, screenH);
        }
        final View card5 = d.findViewById(R.id.card);
        if (card5 != null) {
            try {
                android.widget.FrameLayout.LayoutParams flp =
                        new android.widget.FrameLayout.LayoutParams(-1, baseH);
                flp.gravity = Gravity.TOP;
                flp.topMargin = topY;
                card5.setLayoutParams(flp);
            } catch (Throwable thr) {
                android.view.ViewGroup.LayoutParams lp = card5.getLayoutParams();
                if (lp != null) {
                    lp.height = baseH;
                    card5.setLayoutParams(lp);
                }
            }
        }
        // 上锁：show 之后再钉一次。pierce 和 XML 各有可能在首次布局时把卡位改回去，
        // 只要卡位一帧跑掉，抓手和标题就跟着错位（作者页那张卡就是被这么坑过的）。
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface dlg) {
                final View c = d.findViewById(R.id.card);
                if (c == null) return;
                c.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            android.widget.FrameLayout.LayoutParams lp =
                                    new android.widget.FrameLayout.LayoutParams(-1, baseH);
                            lp.gravity = Gravity.TOP;
                            lp.topMargin = topY;
                            c.setLayoutParams(lp);
                            android.view.Window w2 = d.getWindow();
                            if (w2 != null) {
                                w2.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                                w2.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, screenH);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
        });

        // 稿的卡底是浅灰蓝 #F4F7FB —— 白色结果卡才显得出层次；深色给 #12151A
        View card = d.findViewById(R.id.card);
        if (card != null) {
            int rr = Ui.dp(act, 28f);
            android.graphics.drawable.GradientDrawable cg = new android.graphics.drawable.GradientDrawable();
            cg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            cg.setColor(dark ? 0xFF12151A : 0xFFF4F7FB);
            cg.setStroke(Math.max(1, Ui.dp(act, 1f)), dark ? 0x1AFFFFFF : 0x0F111827);
            cg.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0});
            card.setBackground(cg);
        }
    }

    private static void tint(Dialog d, int id, int color, float radius, Activity act) {
        View v = d.findViewById(id);
        if (v == null) return;
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(Ui.dp(act, radius));
        v.setBackground(g);
    }

    /** 搜索按钮（照稿）：38×28、#2563EB、10dp 圆角、白箭头。 */
    private static android.graphics.drawable.Drawable goBtn(Activity act) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 10f));
        g.setColor(0xFF2563EB);
        return g;
    }

    /** 来源分段的外壳：999 圆角细边槽，里面两格。 */
    private static LinearLayout segGroup(Activity act) {
        boolean dark = Ui.isDark(act);
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(dark ? 0xFF191D24 : 0xFFE2E8F0);
        g.setCornerRadius(Ui.dp(act, 9f));
        g.setStroke(Math.max(1, Ui.dp(act, 1f)), dark ? 0x14FFFFFF : 0xFFE2E8F0);
        bar.setBackground(g);
        int pad = Math.max(1, Ui.dp(act, 2f));
        bar.setPadding(pad, pad, pad, pad);
        return bar;
    }

    private static TextView segItem(Activity act, String text) {
        TextView c = new TextView(act);
        c.setText(text);
        c.setTextSize(10f);
        c.setGravity(Gravity.CENTER);
        c.setIncludeFontPadding(false);
        c.setPadding(Ui.dp(act, 8), 0, Ui.dp(act, 8), 0);
        c.getPaint().setFakeBoldText(true);
        c.setLayoutParams(new LinearLayout.LayoutParams(-2, Ui.dp(act, 22)));
        return c;
    }

    /** 筛选 chip 底（照稿）：未选白底 1px #E2E8F0，选中 #EFF6FF + #BFDBFE 边，13dp 圆角。 */
    private static android.graphics.drawable.Drawable fChipBg(Activity act, boolean on) {
        boolean dark = Ui.isDark(act);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        if (on) {
            g.setColor(dark ? 0xFF132A4F : 0xFFEFF6FF);
            g.setStroke(Math.max(1, Ui.dp(act, 1f)), dark ? 0xFF1E4C8A : 0xFFBFDBFE);
        } else {
            g.setColor(dark ? 0xFF191D24 : 0xFFFFFFFF);
            g.setStroke(Math.max(1, Ui.dp(act, 1f)), dark ? 0x17FFFFFF : 0xFFE2E8F0);
        }
        g.setCornerRadius(Ui.dp(act, 13f));
        return g;
    }

    /** 副行：把平台名染成稿里的玫瑰粉，其余保持弱文字色。 */
    private static void subText(Activity act, TextView v, String s) {
        if (v == null || s == null) return;
        // 稿的副行全灰，不再给平台名单独上色
        if (true) {
            v.setText(s);
            return;
        }
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(s);
        for (String k : new String[]{"GitHub", "Gitee"}) {
            int i = s.indexOf(k);
            while (i >= 0) {
                b.setSpan(new android.text.style.ForegroundColorSpan(Theme.accent(act)), i, i + k.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = s.indexOf(k, i + k.length());
            }
        }
        v.setText(b);
    }

    /** 选中态用平台品牌色填充，未选中态是淡玻璃 —— 一眼能看出这次搜的是哪家。 */
    private static void paintPlat(Activity act, String cur, TextView gh, TextView ge) {
        // 2.30.250：这两个参数原来是反的 —— 选 GitHub 时点亮的是 Gitee，选 Gitee 时点亮 GitHub。
        // 副行写「GitHub · 共 50 个结果」、亮着的却是 Gitee，看着就像分段坏了。
        boolean isGe = Repo.GE.equals(cur);
        paintSeg(act, gh, !isGe);
        paintSeg(act, ge, isGe);
    }

    /** 分段里的一格（照稿）：选中 #2563EB 实底白字 600，未选透明 + 弱字。 */
    private static void paintSeg(Activity act, TextView v, boolean on) {
        boolean dark = Ui.isDark(act);
        android.graphics.drawable.GradientDrawable b = new android.graphics.drawable.GradientDrawable();
        b.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        b.setCornerRadius(Ui.dp(act, 7f));
        if (on) {
            b.setColor(0xFF2563EB);
            v.setTextColor(0xFFFFFFFF);
        } else {
            b.setColor(0x00000000);
            v.setTextColor(dark ? 0xFFA0A8B5 : 0xFF475569);
        }
        v.setBackground(b);
        v.getPaint().setFakeBoldText(on);
    }

    /** 筛选 chip 的排布（稿：高 26dp、右距 5dp）。 */
    private static LinearLayout.LayoutParams chipLp(Activity act, boolean withRight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(act, 26));
        if (withRight) lp.rightMargin = Ui.dp(act, 5);
        return lp;
    }

    private static void feed(final Activity act, final RecyclerView list,
                             final StoreAdapter adapter, final List<Repo> items) {
        final int gen = ++FEED_GEN;
        // 2.30.322：以前是「clear → notify(空表停一帧) → post 塞 12 条 → 16ms 再塞 12 条」
        // 三帧三样，肉眼就是一闪。现在首批直接填进 items 再一次 notify，剩下的一帧后补。
        items.clear();
        final int first = Math.min(FULL.size(), PAGE);
        for (int i = 0; i < first; i++) items.add(FULL.get(i));

        // 2.30.336：上屏前先预热首屏头像。
        // 之前是「先铺行、再等图」—— 内存里已经有的行第一帧就带照片（不闪），
        // 缓存没命中的行先是一圈空圆、图到了再「啪」地填进去（闪），于是就成了「个别闪、个别不闪」。
        // 现在最多等 140ms：这期间回来的头像已经进内存，第一帧直接带图；没回来的照旧后面补。
        final boolean[] shown = {false};
        final int[] left = {0};
        final Runnable show = new Runnable() {
            @Override
            public void run() {
                if (shown[0] || gen != FEED_GEN) return;
                shown[0] = true;
                adapter.notifyDataSetChanged();
                if (first < FULL.size()) {
                    list.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (gen != FEED_GEN) return;
                            append(adapter, items, PAGE - items.size());
                        }
                    }, 16);
                }
            }
        };
        final int warm = Math.min(items.size(), 12);
        for (int i = 0; i < warm; i++) {
            Repo r = items.get(i);
            String u = r.avatarUrl == null ? "" : r.avatarUrl;
            if (u.isEmpty() || ImageLoader.cached(u) != null) continue;
            left[0]++;
            ImageLoader.load(u, new ImageLoader.Callback() {
                @Override
                public void onLoaded(android.graphics.Bitmap bmp) {
                    if (--left[0] <= 0) list.post(show);
                }
            });
        }
        if (left[0] == 0) {
            show.run();
        } else {
            list.postDelayed(show, 140);
        }
    }

    /** 追加最多 n 条（从 items.size() 起），一次 notifyItemRangeInserted。 */
    private static void append(StoreAdapter adapter, List<Repo> items, int n) {
        if (n <= 0) return;
        int from = items.size();
        if (from >= FULL.size()) return;
        int to = Math.min(FULL.size(), from + n);
        for (int i = from; i < to; i++) items.add(FULL.get(i));
        adapter.notifyItemRangeInserted(from, to - from);
    }

    /** 滚动加载更多：一次补一页 PAGE 条。240ms 内重复触发只算一次（惯性滑动会连打十几次）。 */
    private static void loadMore(StoreAdapter adapter, List<Repo> items) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - MORE_AT < 240L) return;
        MORE_AT = now;
        append(adapter, items, PAGE);
    }

    /** 关键词清洗：合并空白、去首尾引号与零宽字符。 */
    private static String clean(String s) {
        if (s == null) return "";
        String q = s.replace('\u3000', ' ').replace("\u200b", "").trim();
        q = q.replaceAll("[\\s]+", " ");
        while (q.length() > 1 && (q.startsWith("\"") && q.endsWith("\""))) {
            q = q.substring(1, q.length() - 1).trim();
        }
        return q;
    }

    private static void applySort(final Activity act, final List<Repo> items, final String kw,
                                  final String[] sort, final RecyclerView list,
                                  final StoreAdapter adapter, final LinearLayout sortBar,
                                  final TextView sub) {
        // Gitee 的下载量统计走的是 GitHub 的 releases 接口，对 Gitee 条目没有意义：
        // 有 Gitee 结果时一律按本地相关度排（GiteeClient 已经按 名字命中 > 描述 > 星标 排好）
        if (!FULL.isEmpty() && FULL.get(0).isGitee()) {
            feed(act, list, adapter, items);
            return;
        }
        if (FULL.size() > 1) {
            final String mode = sort[0];
            java.util.Collections.sort(FULL, new java.util.Comparator<Repo>() {
                @Override
                public int compare(Repo a, Repo b) {
                    if ("stars".equals(mode)) return b.stars - a.stars;
                    if ("dl".equals(mode)) {
                        int da = a.downloads, db = b.downloads;
                        if (da != db) return db - da;
                        return b.stars - a.stars;
                    }
                    int sa = score(a, kw), sb = score(b, kw);
                    if (sa != sb) return sb - sa;
                    return b.stars - a.stars;
                }
            });
        }
        // 排序完不整表刷新：先只喂前 10 条，剩下的分帧追加，首帧就不会被 50 行绑死
        feed(act, list, adapter, items);
        paintSortBar(act, sort, sortBar, items, kw, list, adapter, sub);
    }

    /** 排序条（照稿）：默认 / 星标最多 / 下载最多 / Fork —— 语言与星标夹在第 4 位。 */
    private static void paintSortBar(final Activity act, final String[] sort,
                                     final LinearLayout sortBar, final List<Repo> items,
                                     final String kw, final RecyclerView list,
                                     final StoreAdapter adapter, final TextView sub) {
        // 稿的筛选条只有这三枚排序 chip，Fork 那枚没画，就不摆了
        final String[][] modes = {{"rel", "默认"}, {"stars", "星标最多"}, {"dl", "下载最多"}};
        if (sortBar.findViewWithTag("sortchip") == null) {
            // 语言/星标那组先摘出来，chip 建完再插回第 4 位，Fork 永远最后
            View grp = sortBar.findViewWithTag("filtergrp");
            if (grp != null) sortBar.removeView(grp);
            for (int i = 0; i < modes.length; i++) {
                final String[] m = modes[i];
                TextView c = new TextView(act);
                c.setTextSize(10f);
                c.setGravity(Gravity.CENTER);
                c.setIncludeFontPadding(false);
                c.setPadding(Ui.dp(act, 10), 0, Ui.dp(act, 10), 0);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(act, 26));
                lp.rightMargin = Ui.dp(act, 6);
                c.setLayoutParams(lp);
                c.setTag("sortchip");
                c.setTag(R.id.action, m[0]);
                c.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (m[0].equals(sort[0])) return;
                        if ("dl".equals(m[0]) && !Dl.ready(FULL)) {
                            Tip.show(act, "正在统计下载量…");
                            // 2.30.460：FULL 是同一个 static final 对象，原来的 snap != FULL 永远为假，
                            // 旧统计回来照样拿新列表重排 + 弹「已排好」。改成认请求代次 + 期间没被换排序。
                            final int dlGen = SEARCH_GEN;
                            final String modeBefore = sort[0];
                            Dl.fill(act, FULL, 12, new Dl.Done() {
                                @Override
                                public void onDone() {
                                    if (dlGen != SEARCH_GEN || !modeBefore.equals(sort[0])) return;
                                    sort[0] = m[0];
                                    applySort(act, items, kw, sort, list, adapter, sortBar, sub);
                                    Tip.show(act, "已按下载量从多到少排好");
                                }
                            });
                            return;
                        }
                        sort[0] = m[0];
                        applySort(act, items, kw, sort, list, adapter, sortBar, sub);
                    }
                });
                sortBar.addView(c);
            }
            // 位置：分段(0) 默认(1) 星标(2) 下载(3) 语言/星标(4)
            if (grp != null) sortBar.addView(grp, Math.min(4, sortBar.getChildCount()));
        }
        for (int i = 0; i < sortBar.getChildCount(); i++) {
            View child = sortBar.getChildAt(i);
            if (!"sortchip".equals(child.getTag())) continue;
            TextView c = (TextView) child;
            String mode = (String) c.getTag(R.id.action);
            boolean on = mode != null && mode.equals(sort[0]);
            String label = "rel".equals(mode) ? "默认 \u25be"
                    : "stars".equals(mode) ? "星标最多" : "下载最多";
            c.setText(label);
            c.setAlpha(1f);
            c.setBackground(fChipBg(act, on));
            c.setTextColor(on ? (Ui.isDark(act) ? 0xFF93C5FD : 0xFF2563EB)
                    : (Ui.isDark(act) ? 0xFFA0A8B5 : 0xFF475569));
            c.getPaint().setFakeBoldText(on);
            c.invalidate();
        }
        // 2.30.322：Gitee 态下（showPlatBar 在 sortBar 上记了 bit）新造的排序 chip 也收掉，
        // 不然换词再搜一次，被收起来的 chip 又冒出来。
        if (Boolean.TRUE.equals(sortBar.getTag(R.id.action))) {
            for (int i = 0; i < sortBar.getChildCount(); i++) {
                View c = sortBar.getChildAt(i);
                c.setVisibility("platbar".equals(c.getTag()) ? View.VISIBLE : View.GONE);
            }
        }
    }

    /**
     * 2.30.322：GitHub|Gitee 分段常驻，Gitee 时只收掉排序/星标/筛选 chip。
     * 以前整个 sortScroll GONE，把分段一起藏了 —— 切到 Gitee 就卡在那回不来。
     * Gitee 态记在 sortBar 的 tag(R.id.action) 上，paintSortBar 新造 chip 时照它收。
     */
    private static void showPlatBar(LinearLayout sortBar, boolean ge) {
        if (sortBar == null) return;
        sortBar.setTag(R.id.action, ge ? Boolean.TRUE : Boolean.FALSE);
        for (int i = 0; i < sortBar.getChildCount(); i++) {
            View c = sortBar.getChildAt(i);
            c.setVisibility((!ge || "platbar".equals(c.getTag())) ? View.VISIBLE : View.GONE);
        }
    }

    /** 顶上那张「你可能想找的作者」：按结果里的作者聚合，谁最对得上就推谁。 */

    /** 输入框下方的联想胶囊。 */
    private static void fillSuggest(final Activity act, final LinearLayout box,
                                    final HorizontalScrollView scroll, String q,
                                    final EditText input, final Runnable onPick) {
        box.removeAllViews();
        List<String> words = Suggest.of(act, q, 8);
        if (words.isEmpty()) {
            scroll.setVisibility(View.GONE);
            return;
        }
        for (final String w : words) {
            TextView c = new TextView(act);
            c.setText(w);
            c.setTextSize(11f);
            c.setTextColor(Ui.textSecondary(act));
            c.setSingleLine(true);
            c.setPadding(Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6));
            c.setBackground(Ui.chip(act, Ui.R_BTN));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Ui.dp(act, 7);
            c.setLayoutParams(lp);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    input.setText(w);
                    input.setSelection(w.length());
                    if (onPick != null) onPick.run();
                }
            });
            box.addView(c);
        }
        scroll.setVisibility(View.VISIBLE);
    }

    /** 匹配度打分：名字越像关键词分越高，重名同名优先，星标只做同级排序。 */
    /** 相关度：直接走 {@link SearchRank}（照 GitApps 的 fuzzyScore），和搜索接口那边的排序同一套口径。 */
    private static int score(Repo r, String kw) {
        if (r == null) return -1;
        try {
            return SearchRank.score(kw, r);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 小工具：直接给 RecyclerView 定高，避免弹窗被 50 条结果撑满屏。 */

    /**
     * 搜索出来的仓库本身不带版本号，这里给前几条「像软件」的仓库补问一次最新 Release，
     * 把 tag 记进 RepoVer：卡片就不用再点进去才知道作者发到第几版。
     * 同仓库 3 分钟内只问一次（GithubClient 有缓存），最多 6 条，匿名额度也吃得消。
     */
    private static void prefetchTags(android.content.Context act, List<Repo> items,
                                     final StoreAdapter adapter, String flowId, Runnable onDone) {
        if (items == null || items.isEmpty()) {
            if (onDone != null) onDone.run();
            return;
        }
        // 并发 4、结果合并成一次刷新；404 视为正常结果，不再重复问（细节见 RepoProbe）
        // flowId：这一轮补问属于本次搜索，probe.start / probe.done 会带同一个 id
        // onDone：补问收工（正常 / 超时 / 不用问）时回调，搜索流程靠它把 flow.search.end 放到最后
        RepoProbe.run(act, items, 6, new RepoProbe.Batch() {
            @Override
            public void onBatch() {
                try {
                    adapter.notifyDataSetChanged();
                } catch (Throwable ignored) {
                }
            }
        }, flowId, onDone);
    }

    private static final class ViewGroupLp {
        static void apply(View v, int height) {
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.height = height;
            v.setLayoutParams(lp);
        }
    }
}
