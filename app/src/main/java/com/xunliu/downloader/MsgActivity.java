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
    private LinearLayout chipRow;
    private HorizontalScrollView chipScroll;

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
        // 目标稿：整个列表是一张玻璃卡，行与行之间靠留白和分割线，不再「一行一张卡」
        list.setBackgroundResource(R.drawable.bg_glass_card);
        list.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        list.setClipToPadding(false);
        empty = findViewById(R.id.empty);
        summary = findViewById(R.id.summary);
        chipRow = findViewById(R.id.msgChips);
        chipScroll = findViewById(R.id.msgChipScroll);
        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Anim.back(MsgActivity.this);
            }
        });
        findViewById(R.id.clear).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MenuSheet.confirm(MsgActivity.this, "清空消息列表？",
                        "会删掉全部消息和未读红点，关注列表和已装记录不受影响。",
                        "清空", new Runnable() {
                            @Override
                            public void run() {
                                Msgs.clear(MsgActivity.this);
                                build();
                                Tip.show(MsgActivity.this, "消息已清空");
                            }
                        }, "取消", null);
            }
        });
        // 全部标已读：不想看但又要清掉红点的时候用
        View allRead = findViewById(R.id.allRead);
        if (allRead != null) {
            allRead.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Msgs.markAllRead(MsgActivity.this);
                    build();
                    Tip.show(MsgActivity.this, "已全部标为已读");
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

    private void build() {
        buildChips();
        List<Msgs.M> items = Msgs.of(this, filter);
        int[] c = Msgs.counts(this);
        StringBuilder sig = new StringBuilder(filter).append('|').append(items.size());
        for (int k = 0; k < Math.min(items.size(), 3); k++) {
            sig.append(':').append(items.get(k).id).append(items.get(k).read ? "1" : "0");
        }
        String s = sig.toString();
        if (s.equals(lastSig) && list.getChildCount() > 0) return;
        lastSig = s;
        int keep = scrollY();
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
        summary.setText(items.size() + " 条" + (unread > 0 ? " · 新 " + unread + " 条" : "")
                + " · " + watchText() + " · 点开查看对应版本与更新内容");

        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        int i = 0;
        for (final Msgs.M m : items) {
            View r = Msgs.AUTHOR.equals(m.kind) ? authorCard(m) : row(m, fmt);
            if (i < 8) Anim.riseIn(r, 35L * i);
            if (i > 0) list.addView(Ui.hairline(this));
            list.addView(r);
            i++;
        }
        restoreScroll(keep);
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
        chipRow.removeAllViews();
        chips.clear();
        int[] n = Msgs.counts(this);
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
        chip.setText(count > 0 ? name + " " + count : name);
        chip.setTextSize(12f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 8);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (kind.equals(filter)) return;
                filter = kind;
                styleChips();
                Anim.bounce(chip);
                build();
            }
        });
        chipRow.addView(chip);
        chips.put(kind, chip);
    }

    private void styleChips() {
        for (java.util.Map.Entry<String, TextView> e : chips.entrySet()) {
            boolean on = e.getKey().equals(filter);
            TextView v = e.getValue();
            v.setBackground(on
                    ? Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6)
                    : Ui.subtle(this, Ui.R_BTN));
            v.setTextColor(on ? 0xFFFFFFFF : Ui.textSecondary(this));
            v.getPaint().setFakeBoldText(on);
        }
    }

    /** 交流行的头像：先铺字母色块，图下到再换圆头像。 */
    private void fillRowAvatar(android.widget.FrameLayout box, String url, String name) {
        box.removeAllViews();
        TextView letter = new TextView(this);
        String t = TextUtils.isEmpty(name) ? "G" : name.substring(0, 1).toUpperCase();
        letter.setText(t);
        letter.setTextSize(13f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        letter.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFFC6DBFF, 0xFF3B7BF6));
        box.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (TextUtils.isEmpty(url)) return;
        android.graphics.Bitmap bmp = ImageLoader.cached(url);
        if (bmp != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.subtle(this, Ui.R_BTN));
            box.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
            return;
        }
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(final android.graphics.Bitmap b) {
                if (b == null) return;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        android.widget.ImageView iv = new android.widget.ImageView(MsgActivity.this);
                        iv.setImageBitmap(b);
                        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                        box.removeAllViews();
                        box.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
                    }
                });
            }
        });
    }

    private View row(final Msgs.M m, SimpleDateFormat fmt) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(0x00000000);   // Aurora Clean：白卡 + 细边
        int pad = Ui.dp(this, 11);
        card.setPadding(pad, Ui.dp(this, 10), pad, Ui.dp(this, 10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = Ui.dp(this, 7);
        card.setLayoutParams(clp);
        card.setClickable(true);
        Anim.press(card, 0.985f);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (Msgs.CHAT.equals(m.kind)) {
            android.widget.FrameLayout ava = new android.widget.FrameLayout(this);
            int sz = Ui.dp(this, 30);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(sz, sz);
            alp.rightMargin = Ui.dp(this, 8);
            head.addView(ava, alp);
            fillRowAvatar(ava, m.avatar, m.speaker);
        }

        TextView dot = new TextView(this);
        dot.setText("●");
        dot.setTextSize(8f);
        dot.setTextColor(!m.read ? Ui.col(this, R.color.accent) : Ui.textHint(this));
        dot.setPadding(0, 0, Ui.dp(this, 7), 0);
        head.addView(dot);

        TextView title = new TextView(this);
        String sender = TextUtils.isEmpty(m.speaker) ? "GitHub 用户" : m.speaker;
        if (m.full != null && m.speaker != null && m.full.toLowerCase().startsWith(
                m.speaker.toLowerCase() + "/")) sender = m.speaker + " · 作者";
        title.setText(Html.plain(Msgs.CHAT.equals(m.kind)
                ? sender + " · " + m.title : m.title));
        title.setTextSize(13f);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Ui.textPrimary(this));
        title.getPaint().setFakeBoldText(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(title);

        if (m.isOld()) {
            TextView star = new TextView(this);
            star.setText("重点关注");
            star.setTextSize(9f);
            star.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
            star.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFFFF7A6B, 0xFFE8443A));
            star.setTextColor(0xFFFFFFFF);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = Ui.dp(this, 6);
            head.addView(star, slp);
        }

        // 类型徽章：新版本（蓝）/ 可更新（橙）/ 系统（灰）
        TextView badge = new TextView(this);
        badge.setText(m.kindName());
        badge.setTextSize(9.5f);
        badge.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
        int from, to;
        if (m.isOld()) {
            from = 0xFFFFC978;
            to = 0xFFF08A2C;
        } else if (Msgs.AUTHOR.equals(m.kind)) {
            from = 0xFFB79BFF;
            to = 0xFF7B5CE5;
        } else if (Msgs.BOT.equals(m.kind)) {
            from = 0xFF8CEBA1;
            to = 0xFF35B36A;
        } else if (m.isSystem()) {
            from = 0xFFB6C4DA;
            to = 0xFF8B9AAF;
        } else {
            from = 0xFF5B93F8;
            to = 0xFF3B7BF6;
        }
        badge.setBackground(Ui.gradient(this, Ui.R_BTN, from, to));
        badge.setTextColor(0xFFFFFFFF);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.dp(this, 6);
        head.addView(badge, blp);

        final TextView fresh = new TextView(this);
        fresh.setText("新消息");
        fresh.setTextSize(9f);
        fresh.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        fresh.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF8CEBA1, 0xFF35B36A));
        fresh.setTextColor(0xFFFFFFFF);
        fresh.setVisibility(m.read ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = Ui.dp(this, 6);
        head.addView(fresh, flp);
        card.addView(head);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.setPadding(0, Ui.dp(this, 4), 0, 0);

        TextView body = new TextView(this);
        body.setText(Html.plain(m.text));
        body.setTextSize(11f);
        body.setMaxLines(3);                     // 一条消息最多三行，剩下的点开看
        body.setEllipsize(TextUtils.TruncateAt.END);
        body.setTextColor(Ui.textSecondary(this));
        body.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        meta.addView(body);

        TextView time = new TextView(this);
        time.setText(m.time > 0 ? fmt.format(new Date(m.time)) : "");
        time.setTextSize(9.5f);
        time.setTextColor(Ui.textHint(this));
        meta.addView(time);
        card.addView(meta);

        // 更新内容介绍：作者这次写了什么（Markdown 抽成纯文本的摘要）
        final TextView[] noteRef = new TextView[1];
        final TextView[] foldRef = new TextView[1];
        if (!TextUtils.isEmpty(m.note)) {
            TextView note = new TextView(this);
            note.setText(Html.plain(m.note));
            note.setTextSize(10.5f);
            note.setTextColor(Ui.textTertiary(this));
            note.setLineSpacing(Ui.dp(this, 3), 1f);
            note.setMaxLines(3);
            note.setEllipsize(TextUtils.TruncateAt.END);
            note.setPadding(Ui.dp(this, 9), Ui.dp(this, 7), Ui.dp(this, 9), Ui.dp(this, 7));
            note.setBackground(Ui.subtle(this, Ui.R_BTN));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(this, 8);
            card.addView(note, nlp);
            noteRef[0] = note;
            if (Msgs.BOT.equals(m.kind)) {
                TextView fold = new TextView(this);
                fold.setText("展开全文 ▾");
                fold.setTextSize(10f);
                fold.setTextColor(Ui.col(this, R.color.accent));
                fold.setPadding(0, Ui.dp(this, 5), 0, 0);
                fold.getPaint().setFakeBoldText(true);
                card.addView(fold);
                foldRef[0] = fold;
            }
        }

        final boolean[] open = {false};
        final View.OnClickListener foldToggle = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open[0] = !open[0];
                if (noteRef[0] != null) {
                    noteRef[0].setMaxLines(open[0] ? 300 : 3);
                    noteRef[0].setEllipsize(open[0] ? null : TextUtils.TruncateAt.END);
                }
                if (foldRef[0] != null) foldRef[0].setText(open[0] ? "收起 ▴" : "展开全文 ▾");
            }
        };
        if (foldRef[0] != null) foldRef[0].setOnClickListener(foldToggle);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (!m.read) {
                        m.read = true;
                        Msgs.markRead(MsgActivity.this, m.id);
                        fresh.setVisibility(View.GONE);
                        dot.setTextColor(Ui.textHint(MsgActivity.this));
                    }
                    if (Msgs.BOT.equals(m.kind)) {
                        foldToggle.onClick(v);   // 播报类不跳页，点一下就是展开/收起
                        return;
                    }
                    if (Msgs.AUTHOR.equals(m.kind)) {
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
        return card;
    }
}
