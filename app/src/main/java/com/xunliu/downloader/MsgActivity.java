package com.xunliu.downloader;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * 消息中心：按类型分类（全部 / 新版本 / 可更新 / 系统）。
 * 每条消息都带作者这次发的「更新内容介绍」，点开直接回到那个资源的版本列表。
 */
public class MsgActivity extends AppCompatActivity {

    private LinearLayout list;
    private View empty;
    private TextView summary;
    private android.widget.GridLayout chipRow;

    /** 当前分类：空 = 全部。 */
    private String filter = "";
    private final LinkedHashMap<String, TextView> chips = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_msg);
        Backdrop.install(this);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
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
                        bar.setPadding(Ui.dp(MsgActivity.this, 12),
                                b.top + Ui.dp(MsgActivity.this, 6),
                                Ui.dp(MsgActivity.this, 14), Ui.dp(MsgActivity.this, 6));
                        return insets;
                    }
                });

        list = findViewById(R.id.list);
        // 2.30.220：照稿 —— 一行一张独立卡（18dp 圆角 + 淡紫描边），列表自己不再套一张大玻璃卡
        list.setBackgroundColor(0x00000000);
        list.setClipToPadding(false);
        empty = findViewById(R.id.empty);
        summary = findViewById(R.id.summary);
        chipRow = findViewById(R.id.msgChips);
        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Anim.back(MsgActivity.this);
            }
        });
        // 2.30.220：页头两枚小字（已读 / 清空）收进「⋯ → 消息管理」弹层，动作与后果写在同一行
        View more = findViewById(R.id.more);
        if (more != null) {
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<Msgs.M> all = Msgs.of(MsgActivity.this, "");
                    int unread = 0;
                    for (Msgs.M mm : all) if (!mm.read) unread++;
                    MsgAdminSheet.show(MsgActivity.this, unread, all.size(),
                            new Runnable() {
                                @Override
                                public void run() {
                                    Msgs.markAllRead(MsgActivity.this);
                                    lastSig = "";
                                    build();
                                    Tip.show(MsgActivity.this, "已全部标为已读");
                                }
                            },
                            new Runnable() {
                                @Override
                                public void run() {
                                    MenuSheet.confirm(MsgActivity.this, "清空消息列表？",
                                            "会删掉全部消息和未读红点，关注列表和已装记录不受影响。",
                                            "清空", new Runnable() {
                                                @Override
                                                public void run() {
                                                    Msgs.clear(MsgActivity.this);
                                                    lastSig = "";
                                                    build();
                                                    Tip.show(MsgActivity.this, "消息已清空");
                                                }
                                            }, "取消", null);
                                }
                            });
                }
            });
        }
        // 重新检查一遍（立刻查，不等冷却）
        View recheck = findViewById(R.id.recheck);
        if (recheck != null) {
            recheck.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Tip.show(MsgActivity.this, "正在检查关注与作者动态…");
                    UpdateWatch.forceNext();
                    UpdateWatch.round(MsgActivity.this, new UpdateWatch.Done() {
                        @Override
                        public void onDone(final int updates, final String error) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    build();
                                    Tip.show(MsgActivity.this, error != null ? "检查出错：" + error
                                                    : (updates > 0 ? "检查完成，新增 " + updates + " 条"
                                                    : "检查完成，暂无更新"));
                                }
                            });
                        }
                    });
                }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
        // 停在消息页也要活：每 8 秒看一次「该检查了吗」，到点就跑一轮，
        // 有新消息直接插到列表顶上（带「新消息」标签），不用退出再进
        startPoll();
    }

    @Override
    protected void onPause() {
        stopPoll();
        // 离开页面才算读：这样进来时还能看见哪些是新到的
        Msgs.markAllRead(this);
        super.onPause();
    }

    private android.os.Handler poll;
    private Runnable tick;
    private int lastTotal = -1;

    private void startPoll() {
        stopPoll();
        poll = new android.os.Handler(android.os.Looper.getMainLooper());
        tick = new Runnable() {
            @Override
            public void run() {
                try {
                    if (UpdateWatch.due(MsgActivity.this)) {
                        UpdateWatch.round(MsgActivity.this, new UpdateWatch.Done() {
                            @Override
                            public void onDone(final int updates, final String error) {
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        int before = displayCount();
                                        build();
                                        int after = displayCount();
                                        if (after > before && before >= 0) {
                                            Tip.show(MsgActivity.this, "收到 " + (after - before) + " 条新消息");
                                            Anim.fadeUp(list, 0);
                                        }
                                    }
                                });
                            }
                        });
                    }
                    // 作者讨论区 / issue 里有人说话：到点就抓一轮，聊天式消息会自己冒出来（带头像和昵称）
                    if (ChatFeed.due(MsgActivity.this)) {
                        ChatFeed.check(getApplicationContext(), null);
                    }
                    build();
                } catch (Throwable ignored) {
                }
                if (poll != null) poll.postDelayed(tick, 8000);
            }
        };
        poll.postDelayed(tick, 4000);
    }

    private void stopPoll() {
        if (poll != null && tick != null) poll.removeCallbacks(tick);
        poll = null;
        tick = null;
    }

    private int displayCount() {
        try {
            return Msgs.of(this, filter).size();
        } catch (Throwable e) {
            return -1;
        }
    }

    /** 不重建整页，只在签名变了的时候重建（避免每 8 秒闪一次）。 */
    private void buildQuiet() {
        try {
            build();
        } catch (Throwable ignored) {
        }
    }

    private String lastSig = "";
    /** 2.30.339：入场动画只在新一轮列表（进页 / 切分类 / 清空重画）播一次；轮询重建不再重播，免得列表往下掉一格。 */
    private boolean animateIn = true;
    /** 切分类时滚回顶部，不保留上一个分类的滚动位置。 */
    private boolean resetScroll = false;
    /** 一次最多画多少条，其余点「显示更多」再补 —— 200 条一次全建会顿一下。 */
    private int pageSize = 60;
    /** 筛选胶囊的计数签名：数字没变就不拆了重拼。 */
    private String chipSig = "";

    private void build() {
        buildChips();
        List<Msgs.M> items = Msgs.of(this, filter);
        int[] c = Msgs.counts(this);
        // 2.30.339：签名把每一条的 id + 读没读都算进去。以前只盯前 3 条 ——
        // 点开第 5 条（read 由 false 变 true），签名一点没变，列表不重建，「未读」还赖在那。
        int h = 31;
        for (Msgs.M m : items) {
            h = 31 * h + (m.id == null ? 0 : m.id.hashCode()) + (m.read ? 7 : 3);
        }
        String s = filter + "|" + items.size() + "|" + h + "|" + Math.min(pageSize, items.size());
        if (s.equals(lastSig) && list.getChildCount() > 0) return;
        lastSig = s;
        int keep = resetScroll ? 0 : scrollY();
        if (resetScroll) {
            resetScroll = false;
            View sv = scroller();
            if (sv != null) sv.scrollTo(0, 0);
        }
        list.removeAllViews();
        if (items.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            summary.setText(c[0] == 0
                    ? "关注的资源发新版、或本机装的版本落后时，会在这里提醒"
                    : "这个分类下还没有消息，切别的分类看看");
            return;
        }
        empty.setVisibility(View.GONE);
        int unread = 0;
        for (Msgs.M mm : items) if (!mm.read) unread++;
        // 稿的副行：48 条 · 5 条没看 · 每 6 小时自动检查
        summary.setText(items.size() + " 条"
                + (unread > 0 ? " · " + unread + " 条没看" : " · 都看过了")
                + " · " + watchText());

        // 分组头（稿 .group-bar）：左边一枚橙点 + 「要你动手 · N」，右边「全部标为已读 ›」
        list.addView(groupBar(unread));
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        int show = Math.min(pageSize, items.size());
        int i = 0;
        for (int k = 0; k < show; k++) {
            final Msgs.M m = items.get(k);
            View r = Msgs.AUTHOR.equals(m.kind) ? authorCard(m)
                    : Msgs.CHAT.equals(m.kind) ? chatCard(m, fmt) : row(m, fmt);
            if (animateIn && i < 8) Anim.riseIn(r, 35L * i);
            list.addView(r);
            i++;
        }
        if (show < items.size()) list.addView(moreRow(items.size() - show));
        animateIn = false;
        restoreScroll(keep);
    }

    /** 长列表尾巴：剩下多少条、点一下再补一页。 */
    private View moreRow(final int left) {
        TextView t = new TextView(this);
        t.setText("显示更多（还有 " + left + " 条）");
        t.setTextSize(12f);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.getPaint().setFakeBoldText(true);
        t.setTextColor(0xFF6C4DFF);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(this, 999));
        g.setColor(Ui.isDark(this) ? 0xFF262B33 : 0xFFF3EFFF);
        t.setBackground(g);
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 9), Ui.dp(this, 14), Ui.dp(this, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 2);
        lp.bottomMargin = Ui.dp(this, 10);
        t.setLayoutParams(lp);
        Anim.press(t, 0.98f);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pageSize += 60;
                lastSig = "";
                animateIn = false;
                build();
            }
        });
        return t;
    }

    /** 长按一条消息：问一句再删这一条，只删记录，不碰关注和已装。 */
    private void askDelete(final Msgs.M m) {
        MenuSheet.confirm(MsgActivity.this, "删除这条消息？",
                "只删这一条记录，其它消息、关注列表、已装记录都不动。",
                "删除", new Runnable() {
                    @Override
                    public void run() {
                        Msgs.remove(MsgActivity.this, m.id);
                        lastSig = "";
                        animateIn = false;
                        build();
                        Tip.show(MsgActivity.this, "已删除这条消息");
                    }
                }, "取消", null);
    }

    /** 列表顶上的分组条：橙点 + 「要你动手 · N」，右侧一键全读。 */
    private View groupBar(int unread) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 6));

        View dot = new View(this);
        android.graphics.drawable.GradientDrawable dg =
                new android.graphics.drawable.GradientDrawable();
        dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dg.setColor(0xFFFF7A59);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 7), Ui.dp(this, 7));
        dlp.rightMargin = Ui.dp(this, 6);
        bar.addView(dot, dlp);

        TextView title = new TextView(this);
        title.setText("要你动手 · " + unread);
        title.setTextSize(12f);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(0xFF6E6590);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView all = new TextView(this);
        all.setText(unread > 0 ? "全部标为已读 ›" : "都读完了");
        all.setTextSize(11.5f);
        all.setIncludeFontPadding(false);
        all.getPaint().setFakeBoldText(true);
        all.setTextColor(unread > 0 ? 0xFF6C4DFF : 0xFFA39BB8);
        all.setPadding(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(all);
        if (unread > 0) {
            all.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Msgs.markAllRead(MsgActivity.this);
                    lastSig = "";
                    build();
                    Tip.show(MsgActivity.this, "已全部标为已读");
                }
            });
        }
        return bar;
    }

    /** list 是 ScrollView 里的 LinearLayout，滚动量得问外层 ScrollView 要。 */
    private View scroller() {
        View v = findViewById(R.id.list);
        while (v != null && !(v instanceof android.widget.ScrollView)) {
            if (!(v.getParent() instanceof View)) return null;
            v = (View) v.getParent();
        }
        return v;
    }

    private int scrollY() {
        View v = scroller();
        return v == null ? 0 : v.getScrollY();
    }

    private void restoreScroll(final int y) {
        final View v = scroller();
        if (v != null && y > 0) v.post(new Runnable() {
            @Override
            public void run() {
                v.scrollTo(0, y);
            }
        });
    }

    /**
     * 作者卡：一个作者只占一个位置，标题「@名字 · 作者动态」，点标题展开 / 收起
     * 他 24 小时内的全部动静；卡片本身就带 AI 式的一句话总结。
     */
    private View authorCard(final Msgs.M m) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(0x00000000);
        int pad = Ui.dp(this, 13);
        card.setPadding(pad, Ui.dp(this, 12), pad, Ui.dp(this, 12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = 0;
        card.setLayoutParams(clp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView avatar = new TextView(this);
        avatar.setText("@");
        avatar.setTextSize(12f);
        avatar.setGravity(Gravity.CENTER);
        avatar.setTextColor(0xFFFFFFFF);
        avatar.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFFB79BFF, 0xFF7B5CE5));
        head.addView(avatar, new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 9), 0, 0, 0);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(titles, tlp);

        TextView title = new TextView(this);
        title.setText(m.installed.isEmpty() ? m.title : "@" + m.installed);
        title.setTextSize(13.5f);
        title.setTextColor(Ui.textPrimary(this));
        title.getPaint().setFakeBoldText(true);
        titles.addView(title);

        TextView sub = new TextView(this);
        sub.setText(m.text);
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.textSecondary(this));
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 2), 0, 0);
        titles.addView(sub);

        TextView arrow = new TextView(this);
        arrow.setText("▾");
        arrow.setTextSize(13f);
        arrow.setTextColor(Ui.textHint(this));
        arrow.setPadding(Ui.dp(this, 6), 0, 0, 0);
        head.addView(arrow);
        card.addView(head);

        // 展开区：每一行一条动态，点了直接去作者主页
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, Ui.dp(this, 8), 0, 0);
        body.setVisibility(View.GONE);
        if (m.note != null && !m.note.isEmpty()) {
            for (String line : m.note.split("\n")) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                if (t.startsWith("·")) t = t.substring(1).trim();
                TextView ln = new TextView(this);
                ln.setText("· " + t);
                ln.setTextSize(11f);
                ln.setTextColor(Ui.textSecondary(this));
                ln.setLineSpacing(Ui.dp(this, 3), 1f);
                ln.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
                ln.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAuthor(m);
                    }
                });
                body.addView(ln);
            }
        }
        card.addView(body);

        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "▴" : "▾");
                if (show) {
                    Anim.fadeUp(body, 0);
                }
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                openAuthor(m);
                return true;
            }
        });
        return card;
    }

    private void openAuthor(Msgs.M m) {
        if (m == null || TextUtils.isEmpty(m.installed)) {
            Tip.show(MsgActivity.this, "这条动态里没带作者名，打不开主页");
            return;
        }
        try {
            Intent i = new Intent(MsgActivity.this, AuthorActivity.class);
            i.putExtra(AuthorActivity.EXTRA_LOGIN, m.installed);
            i.putExtra(AuthorActivity.EXTRA_REPO, m.full);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    /** 当前自动检查节奏，写清楚别让人猜。 */
    private String watchText() {
        // 关掉自动检查就写「仅手动检查」；开着按真实间隔（Fmt 保证不会出现「每 0 分钟」）
        if (!Prefs.autoCheck(this)) return "仅手动检查";
        long gap = UpdateWatch.intervalMs(this);
        if (gap <= 0) return "仅手动检查";
        return Fmt.everyGap(gap);
    }

    /** 分类胶囊：全部 / 新版本 / 可更新 / 系统，带条数。 */
    private void buildChips() {
        if (chipRow == null) return;
        int[] n0 = Msgs.counts(this);
        String csig = n0[0] + "," + n0[1] + "," + n0[2] + "," + n0[3] + "," + n0[4] + "," + n0[5]
                + "|" + filter;
        // 2.30.339：每 8 秒轮询都会走到 build()，以前这里每次把 6 枚胶囊拆了重拼 ——
        // 正在按的那枚被换掉，按下去的手感也断。数字没变、选中没变就直接跳过。
        if (csig.equals(chipSig) && chipRow.getChildCount() > 0) return;
        chipSig = csig;
        chipRow.removeAllViews();
        chips.clear();
        int[] n = n0;
        addChip("", "全部", n[0]);
        addChip(Msgs.OLD, "可更新", n[1]);
        addChip(Msgs.NEW, "新版本", n[2]);
        addChip(Msgs.AUTHOR, "作者动态", n[3]);
        addChip(Msgs.CHAT, "交流", n.length > 5 ? n[5] : 0);
        addChip("bot", "机器人", n[4]);
        styleChips();
    }

    private void addChip(final String kind, String name, int count) {
        final TextView chip = new TextView(this);
        android.text.SpannableString text = new android.text.SpannableString(
                count > 0 ? name + " " + count : name);
        if (count > 0) {
            int from = name.length();
            text.setSpan(new android.text.style.RelativeSizeSpan(0.88f), from, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        chip.setText(text);
        chip.setTextSize(12f);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setIncludeFontPadding(false);
        chip.getPaint().setFakeBoldText(true);
        chip.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);

        android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams(
                android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f),
                android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = Ui.dp(this, 32);
        lp.rightMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 6);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (kind.equals(filter)) return;
                filter = kind;
                styleChips();
                Anim.bounce(chip);
                lastSig = "";
                animateIn = true;
                resetScroll = true;
                pageSize = 60;
                build();
            }
        });
        chipRow.addView(chip);
        chips.put(kind, chip);
    }

    /** 未选：白底 1px 淡紫边；选中：紫渐变 + 白字（照稿 .filter-chip / .active）。 */
    private void styleChips() {
        for (java.util.Map.Entry<String, TextView> e : chips.entrySet()) {
            boolean on = e.getKey().equals(filter);
            TextView v = e.getValue();
            if (on) {
                v.setBackground(Ui.gradient(this, 999f, 0xFF7C5CFF, 0xFF9B7EFF));
                v.setTextColor(0xFFFFFFFF);
                Ui.elev(v, 3);
            } else {
                v.setBackground(getDrawable(R.drawable.bg_msg_chip));
                v.setTextColor(0xFF5D5578);
                Ui.elev(v, 0);
            }
        }
    }

    /** 头像：先铺字母色块（颜色按消息类型），有真头像时换成 13dp 圆角图。 */
    private void fillRowAvatar(android.widget.FrameLayout box, String url, String name,
                               int from, int to, int letterColor, int strokeColor) {
        box.removeAllViews();
        TextView letter = new TextView(this);
        String t = TextUtils.isEmpty(name) ? "?" : name.substring(0, 1).toUpperCase();
        letter.setText(t);
        letter.setTextSize(16f);
        letter.setIncludeFontPadding(false);
        letter.setTextColor(letterColor);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(this, 12));
        g.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(new int[]{from, to});
        g.setStroke(Math.max(1, Ui.dp(this, 1)), strokeColor);
        letter.setBackground(g);
        box.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (TextUtils.isEmpty(url)) return;
        android.graphics.Bitmap bmp = ImageLoader.cached(url);
        if (bmp != null) {
            putAvatar(box, bmp);
            return;
        }
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(final android.graphics.Bitmap b) {
                if (b == null) return;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        // 2.30.339：列表已重建、这个格子早被换掉了，就别再往里塞
                        if (!box.isAttachedToWindow()) return;
                        putAvatar(box, b);
                    }
                });
            }
        });
    }

    private void putAvatar(android.widget.FrameLayout box, android.graphics.Bitmap bmp) {
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(
                        getResources(), bmp);
        d.setCornerRadius(Ui.dp(this, 12));
        d.setAntiAlias(true);
        iv.setImageDrawable(d);
        box.removeAllViews();
        box.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
    }

    /** 头像配色：交流类按说话人轮 5 色（紫 / 蓝 / 绿 / 琥珀 / 粉），其它按消息类型。返回 {from,to,字色,描边}。 */
    private int[] avatarTone(Msgs.M m) {
        if (Msgs.CHAT.equals(m.kind)) {
            String who = TextUtils.isEmpty(m.speaker) ? m.id : m.speaker;
            // & 0x7fffffff：Math.abs(Integer.MIN_VALUE) 还是负数，取模会掉出 switch
            int h = (who == null ? 0 : who.hashCode() & 0x7fffffff) % 4;
            switch (h) {
                case 1:
                    return new int[]{0xFFE7F2FF, 0xFFD6E8FF, 0xFF256CD6, 0xFFD2E4FF};
                case 2:
                    return new int[]{0xFFE7F8EE, 0xFFD7F2E2, 0xFF16864A, 0xFFD2EFDF};
                case 3:
                    return new int[]{0xFFFFEBF3, 0xFFFFD9E8, 0xFFC83E7A, 0xFFFFD2E3};
                default:
                    return new int[]{0xFFEFEAFF, 0xFFE3DBFF, 0xFF6C4DFF, 0xFFE2D9FF};
            }
        }
        if (Msgs.AUTHOR.equals(m.kind)) {
            return new int[]{0xFFEFEAFF, 0xFFE3DBFF, 0xFF6C4DFF, 0xFFE2D9FF};
        }
        if (Msgs.BOT.equals(m.kind)) {
            return new int[]{0xFFE7F8EE, 0xFFD7F2E2, 0xFF16864A, 0xFFD2EFDF};
        }
        if (Msgs.OLD.equals(m.kind)) {
            return new int[]{0xFFFFF4E2, 0xFFFFE9C7, 0xFFB96B06, 0xFFFFE3BA};
        }
        return new int[]{0xFFEFEAFF, 0xFFE3DBFF, 0xFF6C4DFF, 0xFFE2D9FF};
    }

    /**
     * 交流卡（稿 .card + .quote-block）：头像 + 用户名（作者挂徽标）+ 讨论区上下文，
     * 中间一块左边带紫条的引用块，底部「去讨论区看 ›」+ 翻译 / 复制。
     */
    /** 从 GitHub 链接里取 issue / discussion / pull 的真号，取不到返回空串 —— 绝不编一个号。 */
    private static String postNo(String link) {
        if (TextUtils.isEmpty(link)) return "";
        java.util.regex.Matcher mm = java.util.regex.Pattern
                .compile("/(?:issues|discussions|pull)/(\\d+)").matcher(link);
        if (mm.find()) return "#" + mm.group(1);
        return "";
    }

    /** 把正文里形如 v2.3.0+12230019 的版本串包成等宽胶囊（照稿 .code-chip）。 */
    private static CharSequence codeChip(String s) {
        if (TextUtils.isEmpty(s)) return s;
        android.text.SpannableString ss = new android.text.SpannableString(s);
        java.util.regex.Matcher mm = java.util.regex.Pattern
                .compile("v\\d+\\.\\d+(?:\\.\\d+)?(?:\\+[A-Za-z0-9]+)?").matcher(s);
        int n = 0;
        while (mm.find() && n < 3) {
            int a = mm.start(), b = mm.end();
            ss.setSpan(new android.text.style.TypefaceSpan("monospace"), a, b,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new android.text.style.ForegroundColorSpan(0xFF5B45D6), a, b,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new android.text.style.BackgroundColorSpan(0xFFECE7FF), a, b,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new android.text.style.RelativeSizeSpan(0.92f), a, b,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            n++;
        }
        return ss;
    }

    private View chatCard(final Msgs.M m, SimpleDateFormat fmt) {
        final String owner = ownerOf(m.full);
        final String repo = shortName(m.full);
        final String speaker = TextUtils.isEmpty(m.speaker) ? "GitHub 用户" : m.speaker;
        final boolean isAuthor = !TextUtils.isEmpty(owner) && owner.equalsIgnoreCase(speaker);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        android.graphics.drawable.GradientDrawable cbg =
                new android.graphics.drawable.GradientDrawable();
        cbg.setColor(0xFFFFFFFF);
        cbg.setCornerRadius(Ui.dp(this, 17));
        cbg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFECE6FB);
        card.setBackground(cbg);
        card.setPadding(Ui.dp(this, 13), Ui.dp(this, 12), Ui.dp(this, 13), Ui.dp(this, 12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(this, 9);
        card.setLayoutParams(clp);
        card.setClickable(true);
        Ui.elev(card, 1);

        android.widget.FrameLayout ava = new android.widget.FrameLayout(this);
        LinearLayout.LayoutParams alp =
                new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38));
        alp.rightMargin = Ui.dp(this, 10);
        card.addView(ava, alp);
        int[] tone = avatarTone(m);
        fillRowAvatar(ava, m.avatar, speaker, tone[0], tone[1], tone[2], tone[3]);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(body);

        // 顶行：用户名（+作者徽标）/ 讨论区上下文 · 右侧时间
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);
        body.addView(top, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout nameWrap = new LinearLayout(this);
        nameWrap.setOrientation(LinearLayout.VERTICAL);
        nameWrap.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(nameWrap);

        LinearLayout userLine = new LinearLayout(this);
        userLine.setOrientation(LinearLayout.HORIZONTAL);
        userLine.setGravity(Gravity.CENTER_VERTICAL);
        nameWrap.addView(userLine);

        TextView uname = new TextView(this);
        uname.setText(speaker);
        uname.setTextSize(14.5f);
        uname.setIncludeFontPadding(false);
        uname.getPaint().setFakeBoldText(true);
        uname.setSingleLine(true);
        uname.setEllipsize(TextUtils.TruncateAt.END);
        uname.setTextColor(0xFF1B1630);
        uname.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        userLine.addView(uname);

        if (isAuthor) {
            TextView badge = new TextView(this);
            badge.setText("作者");
            badge.setTextSize(10f);
            badge.setIncludeFontPadding(false);
            badge.setSingleLine(true);
            badge.getPaint().setFakeBoldText(true);
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(0xFF6C4DFF);
            badge.setBackground(Ui.chip(this, 999f));
            badge.setPadding(Ui.dp(this, 6), Ui.dp(this, 1), Ui.dp(this, 6), Ui.dp(this, 1));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
            blp.leftMargin = Ui.dp(this, 6);
            userLine.addView(badge, blp);
        }

        TextView ctx = new TextView(this);
        // 2.30.225：照稿 —— 「在 #4642 交流 · 仓库名」，帖号紫加粗、仓库名保持灰。
        // 帖号不编：从这条交流的 GitHub 链接里取真号，取不到就退回「在讨论区交流」。
        final String repoText = TextUtils.isEmpty(repo) ? "资源" : repo;
        final String no = postNo(m.link);
        android.text.SpannableString cs = new android.text.SpannableString(
                no.isEmpty() ? "在讨论区交流 · " + repoText : "在 " + no + " 交流 · " + repoText);
        if (!no.isEmpty()) {
            cs.setSpan(new android.text.style.ForegroundColorSpan(0xFF6C4DFF), 2, 2 + no.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            cs.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    2, 2 + no.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        ctx.setText(cs);
        ctx.setTextSize(11.5f);
        ctx.setSingleLine(true);
        ctx.setEllipsize(TextUtils.TruncateAt.END);
        ctx.setTextColor(0xFF817996);
        ctx.setPadding(0, Ui.dp(this, 2), 0, 0);
        nameWrap.addView(ctx);

        TextView when = new TextView(this);
        when.setText(m.time > 0 ? fmt.format(new Date(m.time)) : "");
        when.setTextSize(10.5f);
        when.setTypeface(android.graphics.Typeface.MONOSPACE);
        when.setIncludeFontPadding(false);
        when.setSingleLine(true);
        when.setTextColor(0xFFA098B6);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
        wlp.leftMargin = Ui.dp(this, 8);
        top.addView(when, wlp);

        // 引用块：左 3dp 紫条 + 浅紫底
        LinearLayout quote = new LinearLayout(this);
        quote.setOrientation(LinearLayout.HORIZONTAL);
        android.graphics.drawable.GradientDrawable qbg =
                new android.graphics.drawable.GradientDrawable();
        qbg.setColor(0xFFF8F6FF);
        qbg.setCornerRadius(Ui.dp(this, 10));
        qbg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFECE6FC);
        quote.setBackground(qbg);
        quote.setClipToOutline(true);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
        qlp.topMargin = Ui.dp(this, 8);
        body.addView(quote, qlp);

        View bar = new View(this);
        android.graphics.drawable.GradientDrawable bgd =
                new android.graphics.drawable.GradientDrawable();
        bgd.setColor(0xFF8B6DFF);
        bgd.setCornerRadii(new float[]{Ui.dp(this, 10), Ui.dp(this, 10), 0, 0, 0, 0,
                Ui.dp(this, 10), Ui.dp(this, 10)});
        bar.setBackground(bgd);
        quote.addView(bar, new LinearLayout.LayoutParams(Ui.dp(this, 3), -1));

        LinearLayout qbody = new LinearLayout(this);
        qbody.setOrientation(LinearLayout.VERTICAL);
        qbody.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        qbody.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        quote.addView(qbody);

        final String raw = Html.plain(TextUtils.isEmpty(m.text) ? m.title : m.text);
        final TextView[] quoteTv = new TextView[1];
        java.util.List<String> qs = splitLines(raw);
        if (qs.isEmpty()) qs.add("（这条交流没有正文，点开原帖看）");
        if (qs.size() >= 2) {
            TextView qt = new TextView(this);
            qt.setText(qs.get(0));
            qt.setTextSize(13f);
            qt.getPaint().setFakeBoldText(true);
            qt.setMaxLines(2);
            qt.setEllipsize(TextUtils.TruncateAt.END);
            qt.setTextColor(0xFF1B1630);
            qt.setLineSpacing(Ui.dp(this, 2), 1.4f);
            qbody.addView(qt);

            TextView qm = new TextView(this);
            quoteTv[0] = qm;
            qm.setText(codeChip(qs.get(1)));
            qm.setTextSize(12.5f);
            qm.setMaxLines(2);
            qm.setEllipsize(TextUtils.TruncateAt.END);
            qm.setTextColor(0xFF2B2445);
            qm.setLineSpacing(Ui.dp(this, 2), 1.45f);
            qm.setPadding(0, Ui.dp(this, 3), 0, 0);
            qbody.addView(qm);

            if (qs.size() >= 3) {
                TextView mute = new TextView(this);
                mute.setText(qs.get(2));
                mute.setTextSize(11.5f);
                mute.setSingleLine(true);
                mute.setEllipsize(TextUtils.TruncateAt.END);
                mute.setTextColor(0xFF7E7694);
                mute.setPadding(0, Ui.dp(this, 3), 0, 0);
                qbody.addView(mute);
            }
        } else {
            final TextView only = new TextView(this);
            quoteTv[0] = only;
            only.setText(codeChip(qs.get(0)));
            only.setTextSize(12.5f);
            only.setTextColor(0xFF2B2445);
            only.setLineSpacing(Ui.dp(this, 2), 1.45f);
            only.setMaxLines(3);
            only.setEllipsize(TextUtils.TruncateAt.END);
            qbody.addView(only);
        }

        // 底部：去讨论区看 › | 翻译 · 复制
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = Ui.dp(this, 8);
        body.addView(foot, flp);

        TextView go = new TextView(this);
        go.setText("查看原帖 ›");
        go.setTextSize(12f);
        go.getPaint().setFakeBoldText(true);
        go.setTextColor(0xFF6C4DFF);
        go.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ForumSheet.open(MsgActivity.this, owner, m.full);
                } catch (Throwable e) {
                    Tip.show(MsgActivity.this, "打开讨论区出错，稍后再试");
                }
            }
        });
        foot.addView(go);

        if (AutoTr.enabled(this)) {
            foot.addView(miniBtn("翻译", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (quoteTv[0] == null) return;
                    AutoTr.into(MsgActivity.this, quoteTv[0], raw);
                    Tip.show(MsgActivity.this, "正在翻译这条交流…");
                }
            }), miniLp(true));
        }
        TextView copyBtn = miniBtn("复制", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                "xunliu-chat", Html.plain(TextUtils.isEmpty(m.text) ? m.title : m.text)));
                        Tip.show(MsgActivity.this, "这条交流已复制");
                    }
                } catch (Throwable ignored) {
                }
            }
        });
        foot.addView(copyBtn, miniLp(false));

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!m.read) {
                    m.read = true;
                    Msgs.markRead(MsgActivity.this, m.id);
                }
                try {
                    ForumSheet.open(MsgActivity.this, owner, m.full);
                } catch (Throwable e) {
                    Tip.show(MsgActivity.this, "打开讨论区出错，稍后再试");
                }
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                askDelete(m);
                return true;
            }
        });
        return card;
    }

    /** 交流卡底部的小胶囊按钮。 */
    private TextView miniBtn(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11f);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.getPaint().setFakeBoldText(true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(0xFF655D82);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFFF4F2FA);
        g.setCornerRadius(Ui.dp(this, 999));
        g.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFE5DFF7);
        t.setBackground(g);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout.LayoutParams miniLp(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(this, first ? 0 : 6);
        return lp;
    }

    private View row(final Msgs.M m, SimpleDateFormat fmt) {
        // 稿 .msg-card：白底 18dp 圆角 + 1px 淡紫边 + 13dp 内边距，左 40dp 方角头像
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        android.graphics.drawable.GradientDrawable cardBg =
                new android.graphics.drawable.GradientDrawable();
        cardBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        cardBg.setCornerRadius(Ui.dp(this, 17));
        cardBg.setColor(0xFFFFFFFF);
        cardBg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFECE6FB);
        card.setBackground(cardBg);
        card.setPadding(Ui.dp(this, 13), Ui.dp(this, 12), Ui.dp(this, 13), Ui.dp(this, 12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(this, 9);
        card.setLayoutParams(clp);
        card.setClickable(true);
        Anim.press(card, 0.985f);
        Ui.elev(card, 1);

        final boolean isChat = Msgs.CHAT.equals(m.kind);
        final boolean isAuthor = Msgs.AUTHOR.equals(m.kind);
        final boolean isBot = Msgs.BOT.equals(m.kind);
        final String owner = ownerOf(m.full);
        final String repoName = shortName(m.full);
        final String shown = TextUtils.isEmpty(repoName) ? Html.plain(m.title) : repoName;

        // 左：40dp 13dp 圆角头像（交流类走真实头像，其余按类型上色 + 首字母）
        android.widget.FrameLayout ava = new android.widget.FrameLayout(this);
        LinearLayout.LayoutParams alp =
                new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38));
        alp.rightMargin = Ui.dp(this, 10);
        card.addView(ava, alp);
        int[] tone = avatarTone(m);
        fillRowAvatar(ava, isChat ? m.avatar : "", isChat ? m.speaker : shown,
                tone[0], tone[1], tone[2], tone[3]);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(body);

        // 顶行：左「仓库名 + 作者/发布时间」，右列「状态胶囊 + 收到时间」
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);
        body.addView(top, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout nameWrap = new LinearLayout(this);
        nameWrap.setOrientation(LinearLayout.VERTICAL);
        nameWrap.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(nameWrap);

        TextView name = new TextView(this);
        name.setText(shown);
        name.setTextSize(15.5f);
        name.setIncludeFontPadding(false);
        name.setTextColor(0xFF1B1630);
        name.setLetterSpacing(-0.01f);
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameWrap.addView(name);

        TextView who = new TextView(this);
        String authorLine;
        if (isChat) {
            String sp = TextUtils.isEmpty(m.speaker) ? "GitHub 用户" : m.speaker;
            authorLine = sp + " 在 " + (TextUtils.isEmpty(repoName) ? "仓库" : repoName) + " 发言"
                    + (m.time > 0 ? " · " + fmt.format(new Date(m.time)) : "");
        } else if (isAuthor) {
            authorLine = "作者 " + (TextUtils.isEmpty(m.installed) ? owner : m.installed)
                    + (m.time > 0 ? " · " + fmt.format(new Date(m.time)) + " 发布" : "");
        } else if (isBot) {
            authorLine = "机器人为你汇总" + (m.time > 0 ? " · " + fmt.format(new Date(m.time)) : "");
        } else {
            authorLine = "作者 " + (TextUtils.isEmpty(owner) ? "未知" : owner)
                    + (m.time > 0 ? " · " + fmt.format(new Date(m.time)) + " 发布" : "");
        }
        who.setText(authorLine);
        who.setTextSize(11.5f);
        who.setTextColor(0xFF857D9B);
        who.setSingleLine(true);
        who.setEllipsize(TextUtils.TruncateAt.END);
        who.setPadding(0, Ui.dp(this, 2), 0, 0);
        nameWrap.addView(who);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.leftMargin = Ui.dp(this, 8);
        top.addView(right, rlp);

        TextView pill = new TextView(this);
        pill.setText(m.kindName());
        pill.setTextSize(10.5f);
        pill.setIncludeFontPadding(false);
        pill.setSingleLine(true);
        pill.getPaint().setFakeBoldText(true);
        boolean green = isBot || Msgs.CHAT.equals(m.kind) || Msgs.NEW.equals(m.kind);
        android.graphics.drawable.GradientDrawable pbg =
                new android.graphics.drawable.GradientDrawable();
        pbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        pbg.setCornerRadius(Ui.dp(this, 999));
        pbg.setColor(green ? 0xFFE8F7EE : 0xFFEFEAFF);
        pbg.setStroke(Math.max(1, Ui.dp(this, 1)), green ? 0xFFCFF0DC : 0xFFDDD3FF);
        pill.setBackground(pbg);
        pill.setTextColor(green ? 0xFF16864A : 0xFF6C4DFF);
        pill.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        right.addView(pill);

        if (!m.read) {
            TextView unreadTag = new TextView(this);
            unreadTag.setText("未读");
            unreadTag.setTextSize(10.5f);
            unreadTag.setIncludeFontPadding(false);
            unreadTag.getPaint().setFakeBoldText(true);
            unreadTag.setTextColor(0xFFA39BB8);
            unreadTag.setPadding(0, Ui.dp(this, 4), 0, 0);
            right.addView(unreadTag);
        } else if (m.time > 0) {
            TextView when = new TextView(this);
            when.setText(fmt.format(new Date(m.time)));
            when.setTextSize(10.5f);
            when.setTypeface(android.graphics.Typeface.MONOSPACE);
            when.setIncludeFontPadding(false);
            when.setTextColor(0xFFA098B6);
            when.setPadding(0, Ui.dp(this, 3), 0, 0);
            right.addView(when);
        }

        // 版本行：本机 vX → 最新 vY（稿 .version-row）。作者动态/播报类没有本机版本，不出这一行。
        String inst = isAuthor || isBot || isChat ? "" : Ver.pretty(m.installed);
        String latest = Ver.pretty(m.ver);
        if (!TextUtils.isEmpty(inst) || !TextUtils.isEmpty(latest)) {
            LinearLayout verRow = new LinearLayout(this);
            verRow.setOrientation(LinearLayout.HORIZONTAL);
            verRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
            vlp.topMargin = Ui.dp(this, 8);
            body.addView(verRow, vlp);
            if (!TextUtils.isEmpty(inst)) {
                verRow.addView(tinyChip(inst, 0xFF7C7494, 0xFFF4F2FA, 6));
                TextView arrow = new TextView(this);
                arrow.setText("→");
                arrow.setTextSize(11f);
                arrow.setIncludeFontPadding(false);
                arrow.setTextColor(0xFFB0A8C6);
                arrow.setPadding(Ui.dp(this, 5), 0, Ui.dp(this, 5), 0);
                verRow.addView(arrow);
            }
            if (!TextUtils.isEmpty(latest)) {
                verRow.addView(tinyChip(latest, 0xFF6C4DFF, 0xFFEFEAFF, 6));
            }
        }

        // 更新内容：两行带小圆点（稿 .changelog）
        String raw = TextUtils.isEmpty(m.note) ? Html.plain(m.text) : Html.plain(m.note);
        java.util.List<String> lines = splitLines(raw);
        if (!lines.isEmpty()) {
            LinearLayout logs = new LinearLayout(this);
            logs.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
            llp.topMargin = Ui.dp(this, 7);
            body.addView(logs, llp);
            for (int k = 0; k < Math.min(lines.size(), 2); k++) {
                LinearLayout line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER_VERTICAL);
                View dotView = new View(this);
                android.graphics.drawable.GradientDrawable dg =
                        new android.graphics.drawable.GradientDrawable();
                dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                dg.setColor(0xFFA79EC2);
                dotView.setBackground(dg);
                LinearLayout.LayoutParams dlp =
                        new LinearLayout.LayoutParams(Ui.dp(this, 4), Ui.dp(this, 4));
                dlp.rightMargin = Ui.dp(this, 5);
                line.addView(dotView, dlp);
                TextView lt = new TextView(this);
                lt.setText(lines.get(k));
                lt.setTextSize(11.5f);
                lt.setLineSpacing(Ui.dp(this, 1), 1.38f);
                lt.setSingleLine(true);
                lt.setEllipsize(TextUtils.TruncateAt.END);
                lt.setTextColor(0xFF68607E);
                line.addView(lt, new LinearLayout.LayoutParams(0, -2, 1f));
                logs.addView(line);
            }
        }

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (!m.read) {
                        m.read = true;
                        Msgs.markRead(MsgActivity.this, m.id);
                    }
                    if (isBot) {
                        lastSig = "";
                        build();
                        return;   // 播报类不跳页，点一下就是看全文（列表里已展开两行）
                    }
                    if (isAuthor) {
                        Intent i = new Intent(MsgActivity.this, AuthorActivity.class);
                        i.putExtra(AuthorActivity.EXTRA_LOGIN, m.installed);
                        i.putExtra(AuthorActivity.EXTRA_REPO, m.full);
                        startActivity(i);
                        return;
                    }
                    Follows.Item it = Follows.find(MsgActivity.this, m.full);
                    if (it == null) {
                        RepoSheet.open(MsgActivity.this, Repo.of(m.full, ""), null);
                    } else {
                        RepoSheet.open(MsgActivity.this, it.repo(), null);
                    }
                } catch (Throwable e) {
                    Tip.show(MsgActivity.this, "打开资源出错，稍后再试");
                }
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                askDelete(m);
                return true;
            }
        });
        return card;
    }

    /** 版本行的小胶囊。 */
    private TextView tinyChip(String text, int color, int bg, int radiusDp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.getPaint().setFakeBoldText(true);
        t.setTextColor(color);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(this, radiusDp));
        g.setColor(bg);
        t.setBackground(g);
        t.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
        return t;
    }

    /** 把更新说明拆成一行行的短句（AUTO：按换行 / 句号 / 分号切，去掉 markdown 标记）。 */
    private static java.util.List<String> splitLines(String raw) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (TextUtils.isEmpty(raw)) return out;
        String t = raw.replace("\r", "\n");
        String[] blocks = t.split("\n");
        for (String b : blocks) {
            String line = b.trim();
            if (line.isEmpty()) continue;
            line = line.replaceAll("^[#>*\\-•\\s]+", "").trim();
            if (line.isEmpty()) continue;
            if (line.length() > 46) line = line.substring(0, 46) + "…";
            out.add(line);
            if (out.size() >= 4) break;
        }
        return out;
    }

    private static String shortName(String full) {
        if (TextUtils.isEmpty(full)) return "";
        int i = full.indexOf('/');
        return i >= 0 && i + 1 < full.length() ? full.substring(i + 1) : full;
    }

    private static String ownerOf(String full) {
        if (TextUtils.isEmpty(full)) return "";
        int i = full.indexOf('/');
        return i > 0 ? full.substring(0, i) : full;
    }
}
