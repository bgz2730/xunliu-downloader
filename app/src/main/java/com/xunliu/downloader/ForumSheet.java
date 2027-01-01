package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 站内「作者讨论区」论坛。
 *
 * 以前点讨论区只能跳 GitHub 网页（软件里再套一层网页，登录、发帖都别扭）。
 * 这一版把作者的 discussion 直接搬进软件：
 *  · 话题列表：编号、标题、进行中/已关闭、评论数、最后活跃时间、正文摘要；
 *  · 点开话题 = 聊天窗口：每条评论一个气泡（头像 + 昵称 + 时间 + 正文），
 *    自己发的是右侧主题色气泡，别人是左侧浅色气泡；
 *  · 底部输入框可以直接在软件内盖楼（登录后），发完立刻出现在列表里；
 *  · 顶部「发起话题」可以新开一个讨论（登录后）。
 *
 * 数据走 GitHub 公开接口，匿名也能看；发言需要登录 token。
 */
public final class ForumSheet {

    private ForumSheet() {
    }

    public static void open(final Activity a, final String login, final String repoFull) {
        if (a == null || a.isFinishing()) return;
        final Dialog d = new Dialog(a);
        View root = build(a, login, repoFull, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        }, true);
        if (root == null) return;
        // 2.30.369：原来手抄一遍穿透卡的窗口参数，现在直接走 Sheet.pierce ——
        // 宽高/贴底/圆角/把手只认 Sheet 里那一份常量，改一处全应用跟着变
        root.setId(R.id.card);
        d.setContentView(root);
        Sheet.pierce(d, a, R.id.card);
        Ui.showSafe(d);
        Anim.popIn(root);
    }

    /**
     * 2.30.338：把讨论区整块做成一枚 View，交给外层的卡去换内容 —— 外卡（宽度/圆角/描边/把手）
     * 一点不动，只是卡里从作者页换成了讨论区。cardSkin=false 时自己不画卡皮，因为外层那张卡
     * 已经画过一遍了，再画就是双层描边。
     */
    public static View build(final Activity a, final String login, final String repoFull,
                             final Runnable onClose) {
        return build(a, login, repoFull, onClose, false);
    }

    static View build(final Activity a, final String login, final String repoFull,
                      final Runnable onClose, final boolean cardSkin) {
        if (a == null || a.isFinishing()) return null;
        final String owner = login == null ? "" : login.trim();
        final LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        // 2.30.219：照稿换 32dp 圆角白卡 + 1px 淡紫描边
        // 2.30.288：卡皮换成全应用那一份 —— 上两角 28dp 圆弧、下两角直角、跟搜索卡同色同描边
        if (cardSkin) Sheet.pierceCard(a, root);
        root.setPadding(0, 0, 0, 0);

        // ---------- 顶部 ----------
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(a, 20), Ui.dp(a, 10), Ui.dp(a, 20), Ui.dp(a, 14));
        root.addView(bar);

        FrameLayout ava = new FrameLayout(a);
        int as = Ui.dp(a, 44);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(as, as);
        alp.rightMargin = Ui.dp(a, 12);
        bar.addView(ava, alp);
        avatar(ava, "", owner.isEmpty() ? "?" : owner);

        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(titles);

        final TextView title = new TextView(a);
        title.setText("讨论区");
        title.setTextSize(18f);
        title.setTextColor(0xFF1B1630);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        titles.addView(title);

        final TextView sub = new TextView(a);
        sub.setText(owner.isEmpty() ? "" : "@" + owner);
        sub.setTextSize(12f);
        sub.setTextColor(0xFF7C7492);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(a, 2), 0, 0);
        titles.addView(sub);

        TextView close = new TextView(a);
        close.setText("✕");
        close.setTextSize(15f);
        close.setGravity(Gravity.CENTER);
        close.setIncludeFontPadding(false);
        close.setTextColor(0xFF6E6390);
        int cs = Ui.dp(a, 32);
        close.setLayoutParams(new LinearLayout.LayoutParams(cs, cs));
        GradientDrawable cb = new GradientDrawable();
        cb.setShape(GradientDrawable.OVAL);
        cb.setColor(0xFFF5F2FF);
        close.setBackground(cb);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClose != null) onClose.run();
            }
        });
        bar.addView(close);

        // 头部下的 1px 分隔（稿：border-bottom #F2EFFA）
        View headLine = new View(a);
        headLine.setBackgroundColor(0xFFF2EFFA);
        root.addView(headLine, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));

        // ---------- 工具条 ----------
        LinearLayout tools = new LinearLayout(a);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(Ui.dp(a, 20), Ui.dp(a, 12), Ui.dp(a, 20), Ui.dp(a, 12));
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        final TextView backChip = new TextView(a);
        backChip.setText("‹ 话题");
        backChip.setTextSize(11.5f);
        backChip.setTextColor(Ui.col(a, R.color.accent));
        backChip.setPadding(Ui.dp(a, 11), Ui.dp(a, 6), Ui.dp(a, 11), Ui.dp(a, 6));
        backChip.setBackground(Ui.subtle(a, Ui.R_BTN));
        backChip.setVisibility(View.GONE);
        tools.addView(backChip);

        final TextView tabChip = new TextView(a);
        tabChip.setText("正在读取话题…");
        tabChip.setTextSize(12.5f);
        tabChip.setTextColor(0xFF7C7492);
        tabChip.setPadding(0, 0, 0, 0);
        tabChip.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        tools.addView(tabChip);

        final TextView newBtn = new TextView(a);
        newBtn.setText("＋ 发起话题");
        newBtn.setTextSize(12.5f);
        newBtn.setIncludeFontPadding(false);
        newBtn.getPaint().setFakeBoldText(true);
        newBtn.setTextColor(Color.WHITE);
        newBtn.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
        newBtn.setBackground(Ui.gradient(a, 999f, 0xFF7C5CFF, 0xFF9D7FFF));
        Ui.elev(newBtn, 3);
        Anim.press(newBtn, 0.94f);
        tools.addView(newBtn);

        // ---------- 内容区 ----------
        final ScrollView sc = new ScrollView(a);
        sc.setVerticalScrollBarEnabled(false);
        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), Ui.dp(a, 16));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1f);
        slp.topMargin = Ui.dp(a, 4);
        root.addView(sc, slp);

        // ---------- 底部输入 ----------
        final LinearLayout composer = new LinearLayout(a);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), Ui.dp(a, 12));
        composer.setVisibility(View.GONE);
        root.addView(composer);

        final EditText input = new EditText(a);
        input.setHint("在软件里直接发言…");
        input.setTextSize(12.5f);
        input.setTextColor(Ui.textPrimary(a));
        input.setHintTextColor(Ui.textHint(a));
        input.setBackground(Ui.subtle(a, Ui.R_BTN));
        input.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        input.setMaxLines(4);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1f);
        composer.addView(input, ilp);

        final TextView send = new TextView(a);
        send.setText("发送");
        send.setTextSize(12f);
        send.setTextColor(Color.WHITE);
        send.setGravity(Gravity.CENTER);
        send.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 10));
        send.setBackground(Ui.gradient(a, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        LinearLayout.LayoutParams snd = new LinearLayout.LayoutParams(-2, -2);
        snd.leftMargin = Ui.dp(a, 8);
        composer.addView(send, snd);
        Anim.press(send, 0.94f);


        // 有 token 但还不知道自己是谁：先问一次 /user，自己发的气泡才能靠右
        if (GithubApi.hasToken(a) && TextUtils.isEmpty(Prefs.loginOf(a))) {
            Gh.get(a, "/user", new Gh.Cb() {
                @Override
                public void on(String body, String error) {
                    try {
                        JSONObject o = new JSONObject(body == null ? "{}" : body);
                        String me = o.optString("login", "");
                        if (!me.isEmpty()) Prefs.setLoginOf(a, me);
                    } catch (Throwable ignored) {
                    }
                }
            });
        }

        final String[] repoNow = {TextUtils.isEmpty(repoFull) ? "" : repoFull};
        final int[] openNumber = {0};

        // ---------- 话题列表 ----------
        final Runnable[] loadThreads = new Runnable[1];
        loadThreads[0] = new Runnable() {
            @Override
            public void run() {
                openNumber[0] = 0;
                composer.setVisibility(View.GONE);
                backChip.setVisibility(View.GONE);
                newBtn.setVisibility(View.VISIBLE);
                tabChip.setText("正在读取话题…");
                title.setText("讨论区");
                sub.setText(owner.isEmpty() ? "" : "@" + owner
                        + (repoNow[0].isEmpty() ? "" : " · " + shortName(repoNow[0])));
                body.removeAllViews();
                body.addView(skeleton(a, 3));

                resolveRepo(a, owner, repoNow[0], new RepoCb() {
                    @Override
                    public void onRepo(final String full) {
                        if (a.isFinishing()) return;
                        repoNow[0] = full;
                        sub.setText("@" + owner + " · " + shortName(full));
                        Gh.get(a, "/repos/" + full + "/issues?state=all&sort=updated"
                                + "&direction=desc&per_page=20", new Gh.Cb() {
                            @Override
                            public void on(String text, String error) {
                                if (a.isFinishing()) return;
                                body.removeAllViews();
                                if (error != null || text == null) {
                                    body.addView(empty(a, "话题读取失败：" + (error == null ? "网络异常" : error),
                                            "点这里重试", new View.OnClickListener() {
                                                @Override
                                                public void onClick(View v) {
                                                    loadThreads[0].run();
                                                }
                                            }));
                                    tabChip.setText("读取失败");
                                    return;
                                }
                                List<JSONObject> list = new ArrayList<>();
                                try {
                                    JSONArray arr = new JSONArray(text);
                                    for (int i = 0; i < arr.length(); i++) {
                                        JSONObject o = arr.optJSONObject(i);
                                        if (o == null || o.optJSONObject("pull_request") != null) continue;
                                        list.add(o);
                                    }
                                } catch (Throwable ignored) {
                                }
                                tabChip.setText(list.size() + " 个话题 · 内置社区");
                                if (list.isEmpty()) {
                                    body.addView(empty(a, "这个仓库还没有讨论",
                                            "点右上「发起话题」开第一贴", null));
                                    return;
                                }
                                for (int i = 0; i < list.size(); i++) {
                                    View card = threadCard(a, list.get(i), full, new View.OnClickListener() {
                                        @Override
                                        public void onClick(View v) {
                                            int num = (Integer) v.getTag();
                                            openThread(num);
                                        }

                                        private void openThread(int num) {
                                            openNumber[0] = num;
                                            showThread(a, body, composer, backChip, newBtn, title, sub,
                                                    tabChip, full, num, loadThreads[0]);
                                        }
                                    });
                                    body.addView(card);
                                    if (Anim.ON) Anim.slideIn(card, false, 24L * Math.min(i, 8));
                                }
                            }
                        });
                    }

                    @Override
                    public void onFail(String error) {
                        body.removeAllViews();
                        body.addView(empty(a, error, "重试", new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                loadThreads[0].run();
                            }
                        }));
                    }
                });
            }
        };

        backChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadThreads[0].run();
            }
        });

        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String full = repoNow[0];
                if (TextUtils.isEmpty(full)) {
                    Tip.show(a, "得先确定一个仓库才能发起话题");
                    return;
                }
                if (!GithubApi.hasToken(a)) {
                    needLogin(a);
                    return;
                }
                newThreadDialog(a, full, loadThreads[0]);
            }
        });

        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String text = input.getText().toString().trim();
                if (text.isEmpty()) {
                    Tip.show(a, "写点什么再发");
                    return;
                }
                if (!GithubApi.hasToken(a)) {
                    needLogin(a);
                    return;
                }
                send.setEnabled(false);
                send.setText("发送中");
                final String full = repoNow[0];
                GithubApi.comment(a, full, openNumber[0], text, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String msg, String error) {
                        send.setEnabled(true);
                        send.setText("发送");
                        if (error != null) {
                            Tip.show(a, "发送失败：" + error, true);
                            return;
                        }
                        input.setText("");
                        try {
                            InputMethodManager imm = (InputMethodManager)
                                    a.getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                        } catch (Throwable ignored) {
                        }
                        Tip.show(a, "已发言", true);
                        showThread(a, body, composer, backChip, newBtn, title, sub, tabChip,
                                full, openNumber[0], loadThreads[0]);
                    }
                });
            }
        });

        loadThreads[0].run();
        return root;
    }

    // ------------------------------------------------------------------ 话题详情

    private static void showThread(final Activity a, final LinearLayout body, final LinearLayout composer,
                                   final TextView backChip, final TextView newBtn, final TextView title,
                                   final TextView sub, final TextView tabChip, final String full,
                                   final int number, final Runnable back) {
        backChip.setVisibility(View.VISIBLE);
        newBtn.setVisibility(View.GONE);
        composer.setVisibility(GithubApi.hasToken(a) ? View.VISIBLE : View.GONE);
        title.setText("#" + number);
        sub.setText("@" + ownerOf(full) + " · " + shortName(full));
        body.removeAllViews();
        body.addView(skeleton(a, 3));
        if (Anim.ON) {
            body.setAlpha(0.6f);
            body.animate().alpha(1f).setDuration(Anim.MID).start();
        }

        Gh.get(a, "/repos/" + full + "/issues/" + number, new Gh.Cb() {
            @Override
            public void on(String text, String error) {
                if (a.isFinishing()) return;
                body.removeAllViews();
                JSONObject issue = null;
                try {
                    issue = new JSONObject(text == null ? "{}" : text);
                } catch (Throwable ignored) {
                }
                if (error != null || issue == null || issue.optInt("number", 0) == 0) {
                    body.addView(empty(a, "话题打不开：" + (error == null ? "没拿到内容" : error),
                            "返回列表", new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    back.run();
                                }
                            }));
                    return;
                }
                title.setText("#" + number + " " + issue.optString("title"));
                tabChip.setText("open".equals(issue.optString("state")) ? "进行中" : "已关闭");

                // 首楼：作者正文
                JSONObject user = issue.optJSONObject("user");
                body.addView(bubble(a, user == null ? "" : user.optString("login"),
                        user == null ? "" : user.optString("avatar_url"),
                        issue.optString("body"), parse(issue.optString("created_at")), false, true));

                // 评论
                Gh.get(a, "/repos/" + full + "/issues/" + number + "/comments?per_page=100",
                        new Gh.Cb() {
                            @Override
                            public void on(String json, String err) {
                                if (a.isFinishing()) return;
                                if (json == null || err != null) {
                                    body.addView(note(a, "评论没取到：" + (err == null ? "" : err)));
                                    return;
                                }
                                try {
                                    JSONArray arr = new JSONArray(json);
                                    if (arr.length() == 0) {
                                        body.addView(note(a, "还没有人回复 · 在下面说第一句"));
                                    }
                                    // 2.30.340：自己的登录名一次取好。以前每读一条评论就 myLogin(a) 两遍，
                                    // 一个 100 条的帖子往 SharedPreferences 里读 200 次，滚起来发涩。
                                    final String me = myLogin(a);
                                    for (int i = 0; i < arr.length(); i++) {
                                        JSONObject o = arr.optJSONObject(i);
                                        if (o == null) continue;
                                        JSONObject u = o.optJSONObject("user");
                                        String login = u == null ? "" : u.optString("login");
                                        String avatar = u == null ? "" : u.optString("avatar_url");
                                        boolean mine = !TextUtils.isEmpty(me) && me.equalsIgnoreCase(login);
                                        View b = bubble(a, login, avatar, o.optString("body"),
                                                parse(o.optString("created_at")), mine, false);
                                        body.addView(b);
                                        if (Anim.ON) Anim.slideIn(b, mine, 20L * Math.min(i, 10));
                                    }
                                } catch (Throwable t) {
                                    body.addView(note(a, "评论解析失败"));
                                }
                                scToBottom(body);
                            }
                        });
            }
        });
    }

    private static void scToBottom(LinearLayout body) {
        try {
            View parent = (View) body.getParent();
            if (parent instanceof ScrollView) {
                final ScrollView s = (ScrollView) parent;
                s.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        s.fullScroll(View.FOCUS_DOWN);
                    }
                }, 80);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 一条聊天气泡：别人在左（浅底），自己在右（主题渐变）。 */
    private static View bubble(Activity a, String login, String avatarUrl, String text,
                               long when, boolean mine, boolean first) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.bottomMargin = Ui.dp(a, first ? 12 : 10);
        wrap.setLayoutParams(wlp);

        if (!mine) {
            FrameLayout av = new FrameLayout(a);
            int s = Ui.dp(a, 28);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(s, s);
            alp.rightMargin = Ui.dp(a, 8);
            alp.topMargin = Ui.dp(a, 2);
            wrap.addView(av, alp);
            avatar(av, avatarUrl, TextUtils.isEmpty(login) ? "?" : login);
        }

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                Math.min((int) (a.getResources().getDisplayMetrics().widthPixels * 0.72),
                        Ui.dp(a, 360)), -2);
        wrap.addView(col, clp);

        TextView name = new TextView(a);
        String who = TextUtils.isEmpty(login) ? "GitHub 用户" : login;
        if (first) who = who + " · 楼主";
        name.setText(who + "  " + ago(when));
        name.setTextSize(9.5f);
        name.setTextColor(Ui.textTertiary(a));
        name.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), Ui.dp(a, 4));
        col.addView(name);

        TextView b = new TextView(a);
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) t = "（空内容）";
        b.setText(t);
        b.setTextSize(12.5f);
        b.setLineSpacing(Ui.dp(a, 3), 1f);
        b.setTextIsSelectable(true);
        if (mine) {
            b.setTextColor(Color.WHITE);
            b.setBackground(Ui.gradient(a, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        } else {
            b.setTextColor(Ui.textPrimary(a));
            b.setBackground(Ui.subtle(a, Ui.R_BTN));
        }
        b.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        col.addView(b);
        return wrap;
    }

    // ------------------------------------------------------------------ 列表卡片

    private static View threadCard(Activity a, JSONObject o, String full, View.OnClickListener click) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        // 稿：18dp 圆角 + 淡紫描边 + #FAF9FF 底
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setCornerRadius(Ui.dp(a, 18));
        cardBg.setColor(0xFFFAF9FF);
        cardBg.setStroke(Math.max(1, Ui.dp(a, 1.5f)), 0xFFECE7FC);
        card.setBackground(cardBg);
        card.setPadding(Ui.dp(a, 14), Ui.dp(a, 14), Ui.dp(a, 14), Ui.dp(a, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 10);
        card.setLayoutParams(lp);
        Anim.press(card, 0.99f);
        card.setTag(o.optInt("number"));
        card.setOnClickListener(click);

        final int n = o.optInt("number");
        final boolean open = "open".equals(o.optString("state"));

        // 顶行：编号胶囊 + 右侧状态胶囊（稿：状态 margin-left:auto）
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView num = new TextView(a);
        num.setText("#" + n);
        num.setTextSize(12f);
        num.setIncludeFontPadding(false);
        num.getPaint().setFakeBoldText(true);
        num.setTextColor(0xFF7C5CFF);
        GradientDrawable numBg = new GradientDrawable();
        numBg.setShape(GradientDrawable.RECTANGLE);
        numBg.setCornerRadius(Ui.dp(a, 6));
        numBg.setColor(0xFFEFEAFF);
        num.setBackground(numBg);
        num.setPadding(Ui.dp(a, 7), Ui.dp(a, 2), Ui.dp(a, 7), Ui.dp(a, 2));
        top.addView(num, new LinearLayout.LayoutParams(-2, -2));

        View spacer = new View(a);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView state = new TextView(a);
        state.setText(open ? "进行中" : "已关闭");
        state.setTextSize(11f);
        state.setIncludeFontPadding(false);
        state.getPaint().setFakeBoldText(true);
        state.setTextColor(open ? 0xFF178A4C : 0xFF7D7691);
        GradientDrawable stBg = new GradientDrawable();
        stBg.setShape(GradientDrawable.RECTANGLE);
        stBg.setCornerRadius(Ui.dp(a, 999));
        stBg.setColor(open ? 0xFFE8F8EE : 0xFFF0EEF6);
        state.setBackground(stBg);
        state.setPadding(Ui.dp(a, 9), Ui.dp(a, 3), Ui.dp(a, 9), Ui.dp(a, 3));
        top.addView(state, new LinearLayout.LayoutParams(-2, -2));

        // 标题：整行独占（稿里不再和编号挤一行）
        String titleText = o.optString("title", "");
        boolean hasTitle = !TextUtils.isEmpty(titleText);
        TextView t = new TextView(a);
        t.setText(hasTitle ? titleText : "（这条话题没有标题）");
        t.setTextSize(14.5f);
        t.setTextColor(hasTitle ? 0xFF1B1630 : 0xFF8E87A3);
        t.getPaint().setFakeBoldText(true);
        t.setMaxLines(3);
        t.setLineSpacing(Ui.dp(a, 2), 1.35f);
        t.setPadding(0, Ui.dp(a, 6), 0, 0);
        card.addView(t);

        String bodyText = o.optString("body", "").replace("\r", "").replace("\n", " ").trim();
        if (!bodyText.isEmpty()) {
            TextView preview = new TextView(a);
            preview.setText(bodyText);
            preview.setTextSize(12.5f);
            preview.setTextColor(0xFF6C6580);
            preview.setMaxLines(2);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setLineSpacing(Ui.dp(a, 2), 1.45f);
            preview.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 10));
            card.addView(preview);
        }

        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(0, bodyText.isEmpty() ? Ui.dp(a, 10) : 0, 0, 0);
        card.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        TextView meta = new TextView(a);
        JSONObject u = o.optJSONObject("user");
        String login = u == null ? "" : u.optString("login");
        String who = login.isEmpty() ? "匿名" : login;
        int replies = o.optInt("comments", 0);
        meta.setText(who + " · " + replies + " 条回复 · " + ago(parse(o.optString("updated_at"))));
        meta.setTextSize(12f);
        meta.setTextColor(0xFF8E87A3);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        foot.addView(meta);

        TextView enter = new TextView(a);
        enter.setText("进入讨论 ›");
        enter.setTextSize(12f);
        enter.setIncludeFontPadding(false);
        enter.getPaint().setFakeBoldText(true);
        enter.setTextColor(0xFF7C5CFF);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, -2);
        elp.leftMargin = Ui.dp(a, 8);
        foot.addView(enter, elp);
        return card;
    }

    // ------------------------------------------------------------------ 发新贴

    private static void newThreadDialog(final Activity a, final String full, final Runnable done) {
        final Dialog d = new SheetDialog(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.sheetBg(a, SheetKit.R));
        int p = Ui.dp(a, 18);
        box.setPadding(p, Ui.dp(a, 16), p, Ui.dp(a, 14));

        TextView title = new TextView(a);
        title.setText("在 @" + ownerOf(full) + " 发起话题");
        title.setTextSize(15f);
        title.setTextColor(Ui.textPrimary(a));
        title.getPaint().setFakeBoldText(true);
        box.addView(title);

        final EditText t = input(a, "标题");
        box.addView(t);
        final EditText b = input(a, "正文（可选，支持 Markdown）");
        b.setMinLines(4);
        box.addView(b);

        TextView go = new TextView(a);
        go.setText("发布");
        go.setTextSize(12.5f);
        go.setTextColor(Color.WHITE);
        go.setGravity(Gravity.CENTER);
        go.setBackground(Ui.gradient(a, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = Ui.dp(a, 12);
        box.addView(go, glp);
        Anim.press(go, 0.97f);

        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(Ui.dp(a, 380),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 36)), -2);
        }
        Ui.showSafe(d);
        Anim.popIn(box);

        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String titleText = t.getText().toString().trim();
                if (titleText.isEmpty()) {
                    Tip.show(a, "标题不能是空的");
                    return;
                }
                go.setText("发布中…");
                GithubApi.createIssue(a, full, titleText, b.getText().toString(),
                        new GithubApi.Callback<Integer>() {
                            @Override
                            public void onResult(Integer num, String error) {
                                if (error != null) {
                                    Tip.show(a, "发布失败：" + error, true);
                                    go.setText("发布");
                                    return;
                                }
                                d.dismiss();
                                Tip.show(a, "话题已发布 #" + num, true);
                                if (done != null) done.run();
                            }
                        });
            }
        });
    }

    private static EditText input(Activity a, String hint) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setTextSize(12.5f);
        e.setTextColor(Ui.textPrimary(a));
        e.setHintTextColor(Ui.textHint(a));
        e.setBackground(Ui.subtle(a, Ui.R_BTN));
        e.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 10);
        e.setLayoutParams(lp);
        return e;
    }

    // ------------------------------------------------------------------ 小工具

    private interface RepoCb {
        void onRepo(String full);

        void onFail(String error);
    }

    /** 没指定仓库时，用作者最近更新的那个仓库。 */
    private static void resolveRepo(final Activity a, final String login, String repo,
                                    final RepoCb cb) {
        if (!TextUtils.isEmpty(repo)) {
            cb.onRepo(repo);
            return;
        }
        Gh.get(a, "/users/" + login + "/repos?sort=updated&per_page=1&type=owner", new Gh.Cb() {
            @Override
            public void on(String text, String error) {
                try {
                    JSONArray arr = new JSONArray(text == null ? "[]" : text);
                    if (arr.length() > 0) {
                        cb.onRepo(arr.getJSONObject(0).optString("full_name"));
                        return;
                    }
                } catch (Throwable ignored) {
                }
                cb.onFail(error == null ? "这位作者没有公开仓库" : error);
            }
        });
    }

    private static String myLogin(Context c) {
        return Prefs.loginOf(c);
    }

    private static void needLogin(Activity a) {
        MenuSheet.confirm(a, "登录后才能发言",
                "浏览话题不需要登录。想直接在软件里盖楼，先在「我的 → 账号」里填一个 GitHub Token"
                        + "（只读就够看，发言要 repo 或 public_repo 权限）。",
                "知道了", null);
    }

    /** 2.30.64：骨架灰块换成转圈——一块浅色块容易被当成「内容已经来了」。 */
    private static View skeleton(Activity a, int n) {
        LoadingView lv = new LoadingView(a);
        lv.setText(n > 1 ? "正在加载列表…" : "正在加载…");
        return lv;
    }

    private static View note(Activity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textTertiary(a));
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 14));
        return t;
    }

    private static View empty(Activity a, String msg, String action, View.OnClickListener click) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, Ui.dp(a, 36), 0, Ui.dp(a, 30));
        TextView t = new TextView(a);
        t.setText(msg);
        t.setTextSize(11.5f);
        t.setTextColor(Ui.textSecondary(a));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        if (action != null) {
            TextView btn = new TextView(a);
            btn.setText(action);
            btn.setTextSize(11.5f);
            btn.setTextColor(Ui.col(a, R.color.accent));
            btn.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = Ui.dp(a, 10);
            btn.setLayoutParams(lp);
            btn.setBackground(Ui.subtle(a, Ui.R_BTN));
            if (click != null) btn.setOnClickListener(click);
            box.addView(btn);
        }
        return box;
    }

    /** 头像：先字母块，图下到再替换。 */
    private static void avatar(final FrameLayout box, final String url, final String name) {
        final Activity act = box.getContext() instanceof Activity
                ? (Activity) box.getContext() : null;
        box.removeAllViews();
        final TextView letter = new TextView(box.getContext());
        String ch = TextUtils.isEmpty(name) ? "?" : name.substring(0, 1).toUpperCase(Locale.US);
        letter.setText(ch);
        letter.setTextSize(18f);
        letter.setIncludeFontPadding(false);
        letter.getPaint().setFakeBoldText(true);
        letter.setTextColor(Color.WHITE);
        letter.setGravity(Gravity.CENTER);
        // 稿：44dp 头像位，14dp 圆角方块（不再用正圆）
        letter.setBackground(Ui.bubble(box.getContext(), 14,
                Theme.accentFrom(box.getContext()), Theme.accentTo(box.getContext())));
        box.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        if (TextUtils.isEmpty(url)) return;
        Bitmap cached = ImageLoader.cached(url);
        if (cached != null) {
            ImageView iv = new ImageView(box.getContext());
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(squareAvatar(act, cached));
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(Bitmap bmp) {
                if (bmp == null) return;
                ImageView iv = new ImageView(box.getContext());
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageDrawable(squareAvatar(act, bmp));
                box.removeAllViews();
                box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            }
        });
    }

    /** 头像按 14dp 圆角裁（稿里的 .avatar 是方角块，不是圆）。 */
    private static android.graphics.drawable.Drawable squareAvatar(Activity act, Bitmap bmp) {
        if (act == null || bmp == null) return null;
        androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(
                        act.getResources(), bmp);
        d.setCornerRadius(Ui.dp(act, 14));
        d.setAntiAlias(true);
        return d;
    }

    private static String ownerOf(String full) {
        if (full == null || full.isEmpty() || full.startsWith("\u0000")) return "";
        int i = full.indexOf('/');
        return i > 0 ? full.substring(0, i) : full;
    }

    private static String shortName(String full) {
        if (full == null) return "";
        int i = full.indexOf('/');
        return i > 0 ? full.substring(i + 1) : full;
    }

    private static long parse(String iso) {
        if (iso == null || iso.length() < 19) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(iso.substring(0, 19)).getTime();
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String ago(long t) {
        if (t <= 0) return "";
        long d = System.currentTimeMillis() - t;
        if (d < 60_000) return "刚刚";
        if (d < 3_600_000) return (d / 60_000) + " 分钟前";
        if (d < 86_400_000L) return (d / 3_600_000) + " 小时前";
        if (d < 30 * 86_400_000L) return (d / 86_400_000L) + " 天前";
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(t));
    }
}
