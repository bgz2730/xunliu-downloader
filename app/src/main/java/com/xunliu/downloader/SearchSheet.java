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
    /** 首屏最多铺多少条，剩下的滑到底再补（README 里叫「滚动加载更多」）。 */
    private static final int PAGE = 24;

    private SearchSheet() {
    }

    public static void open(final Activity act, final String query, final Runnable onFound) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_search);
        Sheet.style(d, act, R.id.card);

        final TextView title = d.findViewById(R.id.searchTitle);
        final TextView sub = d.findViewById(R.id.searchSub);
        final ProgressBar loading = d.findViewById(R.id.searchLoading);
        final RecyclerView list = d.findViewById(R.id.searchList);
        final EditText input = d.findViewById(R.id.searchInput);
        final View go = d.findViewById(R.id.searchGo);
        final LinearLayout authorBox = d.findViewById(R.id.searchAuthor);
        final LinearLayout suggestBox = d.findViewById(R.id.searchSuggest);
        final HorizontalScrollView suggestScroll = d.findViewById(R.id.searchSuggestScroll);

        input.setBackground(Ui.subtle(act, Ui.R_BTN));
        go.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));

        final boolean openGe = Repo.GE.equals(platLoad(act));
        title.setText("搜索 · " + query + (openGe ? " · Gitee" : " · GitHub"));
        sub.setText("正在 " + (openGe ? "Gitee" : "GitHub") + " 里找…");
        loading.setVisibility(View.VISIBLE);
        input.setText(query);
        input.setSelection(input.getText().length());

        int h = Math.round(act.getResources().getDisplayMetrics().heightPixels * 0.5f);
        ViewGroupLp.apply(list, h);

        // ---------- 平台选择：GitHub / Gitee，必须选一个，两边结果绝不混 ----------
        // 为什么做成"选中即锁定"：需求是"必须勾选一个"，所以点已选中的那个不响应，永远有一个平台是开着的。
        final String[] plat = {platLoad(act)};
        final LinearLayout platBar = new LinearLayout(act);
        platBar.setOrientation(LinearLayout.HORIZONTAL);
        final TextView chipGh = platChip(act, "GitHub");
        final TextView chipGe = platChip(act, "Gitee");
        LinearLayout.LayoutParams chipLp1 = new LinearLayout.LayoutParams(-2, -2);
        chipLp1.rightMargin = Ui.dp(act, 8);
        platBar.addView(chipGh, chipLp1);
        platBar.addView(chipGe, new LinearLayout.LayoutParams(-2, -2));
        View platCol = (View) list.getParent();
        if (platCol instanceof LinearLayout) {
            LinearLayout col0 = (LinearLayout) platCol;
            int at0 = col0.indexOfChild(list);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
            plp.topMargin = Ui.dp(act, 8);
            col0.addView(platBar, at0, plp);
        }
        paintPlat(act, plat[0], chipGh, chipGe);

        // 排序条：相关度 / 星标最多 / 最近更新 / Fork 最多（都是 GitHub 官方那套口径）
        final String[] sort = {"rel"};
        final android.widget.HorizontalScrollView sortScroll = new android.widget.HorizontalScrollView(act);
        sortScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout sortBar = new LinearLayout(act);
        sortBar.setOrientation(LinearLayout.HORIZONTAL);
        sortScroll.addView(sortBar);
        View contentCol = (View) list.getParent();
        if (contentCol instanceof LinearLayout) {
            LinearLayout col = (LinearLayout) contentCol;
            int at = col.indexOfChild(list);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = Ui.dp(act, 8);
            col.addView(sortScroll, at, slp);
        }

        // ---------- 筛选（2.28.0）：语言 / 最少星　—— 直接翻成 GitHub qualifier，
        // 本地打分只吃原始关键词，不把 `language:java` 当成词算分（照 GitApps「过滤与打分分离」）
        final String[] extra = {""};
        final android.widget.HorizontalScrollView filterScroll =
                new android.widget.HorizontalScrollView(act);
        filterScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout filterBar = new LinearLayout(act);
        filterBar.setOrientation(LinearLayout.HORIZONTAL);
        filterScroll.addView(filterBar);
        final String[] langSel = {""};
        final int[] starsSel = {0};
        final TextView[] fLang = new TextView[1];
        final TextView[] fStars = new TextView[1];
        final Runnable paintFilters = new Runnable() {
            @Override
            public void run() {
                if (fLang[0] != null) {
                    fLang[0].setText("语言：" + (langSel[0].isEmpty() ? "不限" : langSel[0]));
                    fLang[0].setBackground(Ui.chip(act, Ui.R_BTN));
                }
                if (fStars[0] != null) {
                    fStars[0].setText("星标：" + (starsSel[0] <= 0 ? "不限" : "≥" + starsSel[0]));
                    fStars[0].setBackground(Ui.chip(act, Ui.R_BTN));
                }
                StringBuilder sb = new StringBuilder();
                if (!langSel[0].isEmpty()) sb.append(" language:").append(langSel[0]);
                if (starsSel[0] > 0) sb.append(" stars:>=").append(starsSel[0]);
                extra[0] = sb.toString().trim();
            }
        };
        fLang[0] = platChip(act, "语言：不限");
        fStars[0] = platChip(act, "星标：不限");
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
        flp.rightMargin = Ui.dp(act, 8);
        filterBar.addView(fLang[0], flp);
        filterBar.addView(fStars[0], new LinearLayout.LayoutParams(-2, -2));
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
                final String[] opts = {"不限", "≥ 50", "≥ 500", "≥ 5,000", "≥ 20,000"};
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
        View filterCol = (View) list.getParent();
        if (filterCol instanceof LinearLayout) {
            LinearLayout col = (LinearLayout) filterCol;
            int at = col.indexOfChild(list);
            LinearLayout.LayoutParams flp2 = new LinearLayout.LayoutParams(-1, -2);
            flp2.topMargin = Ui.dp(act, 6);
            col.addView(filterScroll, at, flp2);
        }

        final List<Repo> items = new ArrayList<>();
        list.setLayoutManager(new LinearLayoutManager(act));
        list.setItemAnimator(null);
        list.setNestedScrollingEnabled(true);
        list.setHasFixedSize(true);
        list.setItemViewCacheSize(12);
        final StoreAdapter adapter = new StoreAdapter(act, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                d.dismiss();
                RepoSheet.open(act, repo, null);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                d.dismiss();
                RepoSheet.open(act, repo, null);
            }
        });
        adapter.setShowCategory(false);
        list.setAdapter(adapter);

        // 切平台：清空当前结果，避免两个平台的条目混在一张列表里
        chipGh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("gh".equals(plat[0])) return;
                plat[0] = "gh";
                platSave(act, "gh");
                paintPlat(act, plat[0], chipGh, chipGe);
                sortScroll.setVisibility(View.VISIBLE);
                items.clear();
                FULL.clear();
                adapter.notifyDataSetChanged();
                sub.setText("已切到 GitHub，点搜索查 GitHub 资源");
            }
        });
        chipGe.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("ge".equals(plat[0])) return;
                plat[0] = "ge";
                platSave(act, "ge");
                paintPlat(act, plat[0], chipGh, chipGe);
                sortScroll.setVisibility(View.GONE);
                items.clear();
                FULL.clear();
                adapter.notifyDataSetChanged();
                sub.setText("已切到 Gitee，点搜索查 Gitee 资源");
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

        d.findViewById(R.id.searchClose).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
        // 2.30.67 修「弧度角穿模」：结果列表原来是 wrap_content 无限长，卡片一超屏就被
        // 窗口从下沿直切一刀 —— 底部圆角整个看不见，看着就像方角捅出来。
        // 这里量一次：卡片超屏就把列表高度压到「剩余空间」，让列表自己在卡片里滚，
        // 卡片底边和圆角就始终留在屏幕内。
        final View card = d.findViewById(R.id.card);
        if (card != null) {
            card.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.84f);
                        int cardH = card.getHeight();
                        if (cardH > maxH) {
                            int over = cardH - maxH;
                            int lh = list.getHeight();
                            int newH = Math.max(Ui.dp(act, 140), lh - over);
                            android.view.ViewGroup.LayoutParams lp = list.getLayoutParams();
                            lp.height = newH;
                            list.setLayoutParams(lp);
                            list.setNestedScrollingEnabled(true);
                            list.setClipToPadding(true);
                            list.setOverScrollMode(View.OVER_SCROLL_NEVER);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }

        final Runnable[] run = new Runnable[1];
        final View.OnClickListener goClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String q = input.getText().toString().trim();
                if (q.isEmpty()) {
                    Tip.show(act, "先输入要搜的名字");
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
                final String q = input.getText().toString().trim();
                if (q.isEmpty()) return;
                final String p = plat[0];
                final boolean ge = "ge".equals(p);
                title.setText("搜索 · " + q + (ge ? " · Gitee" : " · GitHub"));
                sub.setText("正在 " + (ge ? "Gitee" : "GitHub") + " 里找…");
                loading.setVisibility(View.VISIBLE);
                authorBox.setVisibility(View.GONE);
                sortScroll.setVisibility(ge ? View.GONE : View.VISIBLE);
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
                            sub.setText(limited ? ApiCache.hint() : "搜索失败：" + error);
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
                        applySort(act, items, kw, sort, list, adapter, sortBar, sub);
                        sub.setText(FULL.isEmpty()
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
                        if (!items.isEmpty()) {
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
        run[0].run();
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

    /** 同一作者只要有一条命中关键词，他名下其他资源也一起往上抬，看得出来源。 */
    private static void boostByOwner(List<Repo> items, String kw) {
        if (items == null || items.size() < 2 || TextUtils.isEmpty(kw)) return;
        Map<String, Integer> bestOfOwner = new LinkedHashMap<>();
        for (Repo r : items) {
            String o = r.owner == null ? "" : r.owner;
            int sc = score(r, kw);
            Integer cur = bestOfOwner.get(o);
            if (cur == null || sc > cur) bestOfOwner.put(o, sc);
        }
        final Map<String, Integer> boost = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : bestOfOwner.entrySet()) {
            int sc = e.getValue() == null ? 0 : e.getValue();
            if (sc > 0) boost.put(e.getKey(), Math.max(60, sc / 2));
        }
        final String q = kw;
        java.util.Collections.sort(items, new java.util.Comparator<Repo>() {
            @Override
            public int compare(Repo a, Repo b) {
                int sa = score(a, q) + nz(boost.get(a.owner)) + Math.min(a.stars, 300) / 10;
                int sb = score(b, q) + nz(boost.get(b.owner)) + Math.min(b.stars, 300) / 10;
                return sb - sa;
            }

            private int nz(Integer v) {
                return v == null ? 0 : v;
            }
        });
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
        c.setTextSize(11f);
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(act, 14), Ui.dp(act, 6), Ui.dp(act, 14), Ui.dp(act, 6));
        c.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        return c;
    }

    /** 选中态用平台品牌色填充，未选中态是淡玻璃 —— 一眼能看出这次搜的是哪家。 */
    private static void paintPlat(Activity act, String cur, TextView gh, TextView ge) {
        boolean g = Repo.GE.equals(cur);
        gh.setBackground(g ? Ui.subtle(act, Ui.R_BTN)
                : Ui.gradient(act, Ui.R_BTN, 0xFF24292F, 0xFF57606A));
        gh.setTextColor(g ? Ui.textSecondary(act) : 0xFFFFFFFF);
        ge.setBackground(!g ? Ui.subtle(act, Ui.R_BTN)
                : Ui.gradient(act, Ui.R_BTN, 0xFFC71D23, 0xFFE2454B));
        ge.setTextColor(!g ? Ui.textSecondary(act) : 0xFFFFFFFF);
    }

    /** 没令牌时当场填：保存后自动重跑这一次搜索，不用再点一遍。 */
    static void askGiteeToken(final Activity act, final Runnable after) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_input);
        Sheet.style(d, act, R.id.card);
        Ui.clipRound(d.findViewById(R.id.card), 28f);
        ((TextView) d.findViewById(R.id.inputTitle)).setText("填 Gitee 私人令牌（可选）");
        ((TextView) d.findViewById(R.id.inputSub)).setText(
                "软件已内置一个令牌，搜索和下载源码包开箱可用。\n"
                        + "这里填自己的会覆盖内置（想搜自己的私有仓库就填，gitee.com → 头像 → 设置 → 私人令牌，"
                        + "勾 projects 读权限）。只存本机，不上传。");
        final EditText et = d.findViewById(R.id.input1);
        et.setHint("粘贴私人令牌");
        et.setBackground(Ui.subtle(act, Ui.R_BTN));
        final TextView tip = d.findViewById(R.id.inputTip);
        TextView go = d.findViewById(R.id.inputGo);
        go.setText("保存并搜索");
        go.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFFC71D23, 0xFFE2454B));
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = et.getText().toString().trim();
                if (t.length() < 8) {
                    tip.setVisibility(View.VISIBLE);
                    tip.setText("令牌太短，确认复制完整了");
                    return;
                }
                GiteeClient.saveToken(act, t);
                d.dismiss();
                Tip.show(act, "已保存，正在用 Gitee 再搜一次");
                if (after != null) after.run();
            }
        });
        d.findViewById(R.id.inputCancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        Ui.showSafe(d);
    }

    private static void feed(final Activity act, final RecyclerView list,
                             final StoreAdapter adapter, final List<Repo> items) {
        final int gen = ++FEED_GEN;
        items.clear();
        adapter.notifyDataSetChanged();
        list.post(new Runnable() {
            @Override
            public void run() {
                if (gen != FEED_GEN) return;
                append(adapter, items, 12);
                list.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != FEED_GEN) return;
                        append(adapter, items, Math.min(12, PAGE - items.size()));
                    }
                }, 16);
            }
        });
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

    /** 滚动加载更多：一次补一页 PAGE 条。 */
    private static void loadMore(StoreAdapter adapter, List<Repo> items) {
        append(adapter, items, PAGE);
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
        if ("downloads".equals(sort[0]) && !FULL.isEmpty()) {
            // 下载量官方没给搜索排序，只能自己去每个仓库的 releases 里累加前 8 个
            final int limit = Math.min(FULL.size(), 8);
            final java.util.Map<String, Long> dl = new java.util.concurrent.ConcurrentHashMap<>();
            final java.util.concurrent.atomic.AtomicInteger left =
                    new java.util.concurrent.atomic.AtomicInteger(limit);
            sub.setText("正在统计下载量（前 " + limit + " 个）…");
            for (int i = 0; i < limit; i++) {
                final Repo r = FULL.get(i);
                GithubClient.releases(r, new GithubClient.Callback<java.util.List<Release>>() {
                    @Override
                    public void onResult(java.util.List<Release> data, String error) {
                        long sum = 0;
                        if (data != null) {
                            for (Release rel : data) sum += rel.downloads();
                        }
                        dl.put(r.fullName, sum);
                        if (left.decrementAndGet() == 0) {
                            act.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    java.util.Collections.sort(FULL, new java.util.Comparator<Repo>() {
                                        @Override
                                        public int compare(Repo a, Repo b) {
                                            Long x = dl.get(a.fullName), y = dl.get(b.fullName);
                                            long vx = x == null ? -1 : x, vy = y == null ? -1 : y;
                                            if (vx != vy) return vy > vx ? 1 : -1;
                                            return b.stars - a.stars;
                                        }
                                    });
                                    feed(act, list, adapter, items);
                                    sub.setText("按下载量排序 · 已统计 " + limit + " 个仓库的发行文件");
                                }
                            });
                        }
                    }
                });
            }
            paintSortBar(act, sort, sortBar, items, kw, list, adapter, sub);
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
                    if ("forks".equals(mode)) return b.forks - a.forks;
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

    /** 排序条只建一次：以后点只换选中样式，不再整条拆了重画（这就是之前一点就卡、标签像丢了的原因）。 */
    private static void paintSortBar(final Activity act, final String[] sort,
                                     final LinearLayout sortBar, final List<Repo> items,
                                     final String kw, final RecyclerView list,
                                     final StoreAdapter adapter, final TextView sub) {
        final String[][] modes = {{"rel", "默认"}, {"stars", "星标最多"},
                {"dl", "下载最多"}, {"forks", "Fork 最多"}};
        if (sortBar.getChildCount() != modes.length) {
            sortBar.removeAllViews();
            for (final String[] m : modes) {
                TextView c = new TextView(act);
                c.setTextSize(11f);
                c.setGravity(Gravity.CENTER);
                c.setPadding(Ui.dp(act, 12), Ui.dp(act, 5), Ui.dp(act, 12), Ui.dp(act, 5));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = Ui.dp(act, 7);
                c.setLayoutParams(lp);
                c.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (m[0].equals(sort[0])) return;
                        if ("dl".equals(m[0]) && !Dl.ready(FULL)) {
                            Tip.show(act, "正在统计下载量…");
                            Dl.fill(act, FULL, 12, new Dl.Done() {
                                @Override
                                public void onDone() {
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
        }
        for (int i = 0; i < sortBar.getChildCount(); i++) {
            TextView c = (TextView) sortBar.getChildAt(i);
            boolean on = modes[i][0].equals(sort[0]);
            c.setText(modes[i][1]);
            c.setAlpha(1f);
            c.setBackground(on ? Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6)
                    : Ui.softGlass(act, 999f));
            c.setTextColor(on ? 0xFFFFFFFF : Ui.textSecondary(act));
            c.getPaint().setFakeBoldText(on);
            c.invalidate();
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
