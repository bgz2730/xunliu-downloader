package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 「我的 GitHub」页内面板：柔光玻璃卡片 + 官方那套功能（看自己、管令牌、翻仓库）。
 * 令牌在软件内拿：开内置网页登录 GitHub 生成，回来点一下就存好，不跳浏览器。
 */
final class GithubPane {

    private final Activity act;
    private final LinearLayout col;
    private LinearLayout repoBox;
    private TextView accountState;
    private TextView tokenState;
    /** 顶部统计：@login · 公开仓库 N 个 · 关注者 M 个。N 用列表实际条数，避免「2 个」却列了 3 个。 */
    private String statLogin = "";
    private int statRepos = -1;
    private int statFollowers = -1;
    private ImageView avatar;
    /** 未登录才显示「在软件内获取令牌 / 粘贴令牌」这一行；登录后收进「更多」。 */
    private LinearLayout tokenRow;
    /** 仓库列表容器（整张玻璃卡，行间 1dp 分割线）。 */
    private LinearLayout repoCard;
    private TextView repoHead;
    /** 已登录时那两枚等宽胶囊（上传源码 / 刷新）；未登录用 tokenRow 顶上。 */
    private LinearLayout mainRow;
    /** 手动刷新的节流：右上圆钮与卡内「刷新」共用一个时间戳，800ms 内只打一轮。 */
    private long lastRefreshAt = 0L;
    /** 请求代次：重叠的刷新只认最后一轮结果，旧的直接丢弃。 */
    private int loadToken = 0;

    GithubPane(Activity act) {
        this.act = act;
        col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(act, 6), 0, 0);
        build();
    }

    View view() {
        return col;
    }

    /** 仓库列表右上「刷新」也会把账号信息一起重读。 */
    void reload() {
        refresh();
    }

    private void build() {
        // --- 账号
        LinearLayout acc = card();
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        acc.addView(row);

        avatar = new ImageView(act);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(Ui.gradient(act, 16f, 0xFF5B93F8, 0xFF3B7BF6));
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                int w = Math.max(v.getWidth(), 1), h = Math.max(v.getHeight(), 1);
                o.setRoundRect(0, 0, w, h, Ui.dp(act, 16));
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(act, 50), Ui.dp(act, 50));
        alp.rightMargin = Ui.dp(act, 12);
        row.addView(avatar, alp);
        avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String login = GithubApi.user(act);
                if (TextUtils.isEmpty(login)) {
                    Tip.show(act, "先粘贴令牌登录，才能看自己的主页");
                    return;
                }
                android.content.Intent i = new android.content.Intent(act, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, login);
                act.startActivity(i);
            }
        });

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(texts);

        accountState = new TextView(act);
        accountState.setTextSize(15f);
        accountState.setTextColor(Ui.textPrimary(act));
        accountState.getPaint().setFakeBoldText(true);
        texts.addView(accountState);

        tokenState = new TextView(act);
        tokenState.setTextSize(10.5f);
        tokenState.setTextColor(Ui.textTertiary(act));
        tokenState.setPadding(0, Ui.dp(act, 3), 0, 0);
        tokenState.setLineSpacing(Ui.dp(act, 2), 1f);
        tokenState.setSingleLine(true);
        tokenState.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(tokenState);

        // 右侧「切换」：浅玻璃小胶囊，换账号 / 重新登录
        TextView sw = new TextView(act);
        sw.setText("切换");
        sw.setTextSize(12f);
        sw.setTextColor(Ui.col(act, R.color.accent_dark));
        sw.setGravity(Gravity.CENTER);
        sw.setPadding(Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6));
        sw.setBackgroundResource(R.drawable.bg_pill_glass_blue);
        sw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAccount();
            }
        });
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(-2, -2);
        swlp.leftMargin = Ui.dp(act, 8);
        row.addView(sw, swlp);

        // 已登录：上传源码（主）+ 刷新（次），等宽两枚 40dp 胶囊
        LinearLayout mainRow = new LinearLayout(act);
        this.mainRow = mainRow;
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        mainRow.setPadding(0, Ui.dp(act, 12), 0, 0);
        acc.addView(mainRow);
        TextView up = pill("上传源码", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.startActivity(new Intent(act, UploadActivity.class));
            }
        });
        mainRow.addView(up, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));
        View mgap = new View(act);
        mgap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 10), 1));
        mainRow.addView(mgap);
        TextView re = pill("刷新", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshNow();
            }
        });
        mainRow.addView(re, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));

        // 未登录：同一行位置换成「在软件内获取令牌 + 粘贴令牌」
        LinearLayout acts = new LinearLayout(act);
        tokenRow = acts;
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setPadding(0, Ui.dp(act, 12), 0, 0);
        acts.setVisibility(View.GONE);          // 默认收起：未登录时才由 refresh() 打开
        acc.addView(acts);
        acts.addView(pill("在软件内获取令牌", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.startActivity(new Intent(act, TokenWebActivity.class));
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));
        View gap = new View(act);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 10), 1));
        acts.addView(gap);
        acts.addView(pill("粘贴令牌", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                paste();
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));

        // 第三行：整条浅色胶囊 —— 低频操作从这一条进菜单，卡外不再单独摆按钮行
        TextView moreBar = new TextView(act);
        moreBar.setText("更多：新建仓库 / 编辑资料 / 复制链接 / 权限自检 / 退出 ›");
        moreBar.setTextSize(12f);
        moreBar.setTextColor(0xFF475467);
        moreBar.setSingleLine(true);
        moreBar.setEllipsize(TextUtils.TruncateAt.END);
        moreBar.setGravity(Gravity.CENTER_VERTICAL);
        moreBar.setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10));
        moreBar.setBackground(Ui.subtle(act, 999f));
        moreBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                more();
            }
        });
        LinearLayout.LayoutParams mblp = new LinearLayout.LayoutParams(-1, -2);
        mblp.topMargin = Ui.dp(act, 12);
        acc.addView(moreBar, mblp);
        col.addView(acc);

        // --- 我的仓库：分区标题只留左边一个，右侧不再挂「刷新」
        LinearLayout rh = new LinearLayout(act);
        rh.setOrientation(LinearLayout.HORIZONTAL);
        rh.setGravity(Gravity.CENTER_VERTICAL);
        rh.setPadding(Ui.dp(act, 2), Ui.dp(act, 4), 0, Ui.dp(act, 10));
        col.addView(rh);
        final TextView rt = new TextView(act);
        rt.setText("我的仓库");
        rt.setTextSize(12.5f);
        rt.setTextColor(Ui.textSoft(act));
        rt.getPaint().setFakeBoldText(true);
        rt.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        rh.addView(rt);
        this.repoHead = rt;

        repoCard = new LinearLayout(act);
        repoCard.setOrientation(LinearLayout.VERTICAL);
        repoCard.setBackground(Ui.auroraCard(act, 24f));   // #CCFFFFFF / 1dp #66FFFFFF / 24dp
        repoCard.setElevation(Ui.dp(act, 3));
        repoCard.setPadding(Ui.dp(act, 18), Ui.dp(act, 8), Ui.dp(act, 18), Ui.dp(act, 8));
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(-1, -2);
        rclp.bottomMargin = Ui.dp(act, 10);
        col.addView(repoCard, rclp);
        repoBox = new LinearLayout(act);
        repoBox.setOrientation(LinearLayout.VERTICAL);
        repoCard.addView(repoBox);
        // 空态 / 提示也放进这张卡里，不再单独一张小卡
        repoBox.setTag("repoBox");
    }

    /** 卡片内的等宽胶囊：主按钮蓝底白字，次按钮半透明白玻璃 + 深灰字，都是 999dp。 */
    private TextView pill(String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(13f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.getPaint().setFakeBoldText(true);
            b.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        } else {
            b.setTextColor(0xFF475467);
            b.setBackgroundResource(R.drawable.bg_pill_glass_blue);
        }
        b.setOnClickListener(l);
        return b;
    }

    /** 右上圆形刷新 + 卡内「刷新」共用这一个入口：800ms 内重复点击只算一次，不会连发两轮请求。 */
    void refreshNow() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefreshAt < 800) return;
        lastRefreshAt = now;
        refresh();
        Tip.show(act, "已刷新");
    }

    /** 「切换」：换账号 / 重新登录。 */
    private void switchAccount() {
        final String[] items = {"重新登录（在软件内获取令牌）", "粘贴新的令牌", "退出登录"};
        final android.app.Dialog d = new android.app.Dialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(act, 20f));
        int p = Ui.dp(act, 16);
        wrap.setPadding(p, Ui.dp(act, 12), p, Ui.dp(act, 12));
        TextView h = new TextView(act);
        h.setText("切换账号");
        h.setTextSize(13.5f);
        h.setTextColor(Ui.textPrimary(act));
        h.getPaint().setFakeBoldText(true);
        h.setPadding(0, 0, 0, Ui.dp(act, 6));
        wrap.addView(h);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView t = new TextView(act);
            t.setText(items[i]);
            t.setTextSize(13f);
            t.setTextColor(idx == 2 ? Ui.col(act, R.color.danger) : Ui.textPrimary(act));
            t.setPadding(Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (idx == 0) act.startActivity(new Intent(act, TokenWebActivity.class));
                    else if (idx == 1) paste();
                    else logout();
                }
            });
            wrap.addView(t);
            if (i != items.length - 1) {
                View line = new View(act);
                line.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(act, 0.6f))));
                line.setBackgroundColor(Ui.lineColor(act));
                wrap.addView(line);
            }
        }
        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(Ui.dp(act, 300),
                    act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 56)), -2);
        }
        d.show();
    }

    /** 「更多」：低频/危险操作都收在这里，主界面只留两个高频动作。 */
    private void more() {
        final String[] items = {"新建仓库", "编辑资料", "复制链接", "权限自检", "退出登录"};
        final android.app.Dialog d = new android.app.Dialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(act, 20f));
        int p = Ui.dp(act, 16);
        wrap.setPadding(p, Ui.dp(act, 12), p, Ui.dp(act, 12));
        TextView h = new TextView(act);
        h.setText("更多操作");
        h.setTextSize(13.5f);
        h.setTextColor(Ui.textPrimary(act));
        h.getPaint().setFakeBoldText(true);
        h.setPadding(0, 0, 0, Ui.dp(act, 6));
        wrap.addView(h);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView t = new TextView(act);
            t.setText(items[i]);
            t.setTextSize(13f);
            t.setTextColor("退出登录".equals(items[i])
                    ? Ui.col(act, R.color.danger) : Ui.textPrimary(act));
            t.setPadding(Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    switch (idx) {
                        case 0: RepoManager.createRepo(act); break;
                        case 1: RepoManager.editProfile(act); break;
                        case 2: {
                            String login = GithubApi.user(act);
                            if (TextUtils.isEmpty(login)) { Tip.show(act, "先登录再复制"); return; }
                            copy("https://github.com/" + login);
                            break;
                        }
                        case 3: checkScopes(); break;
                        case 4: logout(); break;
                        default: break;
                    }
                }
            });
            wrap.addView(t);
            if (i != items.length - 1) {
                View line = new View(act);
                line.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(act, 0.6f))));
                line.setBackgroundColor(Ui.lineColor(act));
                wrap.addView(line);
            }
        }
        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(Ui.dp(act, 300),
                    act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 56)), -2);
        }
        d.show();
    }

    /** 退出登录（清本机令牌，不动账号）。 */
    private void logout() {
        RepoManager.confirm(act, "退出登录？", "只是清掉本机保存的令牌，不影响 GitHub 账号。",
                new Runnable() {
                    @Override
                    public void run() {
                        GithubApi.logout(act);
                        refresh();
                        Tip.show(act, "已退出登录");
                    }
                });
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.auroraCard(act, 24f));   // #CCFFFFFF / 1dp #66FFFFFF / 24dp 圆角
        c.setElevation(Ui.dp(act, 3));               // 轻阴影
        int p = Ui.dp(act, 16);                      // 内边距 16dp
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(act, 12);
        c.setLayoutParams(lp);
        return c;
    }

    /** 令牌权限自检：缺 workflow 就直说，并给一键补授权的路。 */
    void checkScopes() {
        Tip.show(act, "正在读取令牌权限…");
        GithubApi.scopes(act, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String result, String error) {
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String login = result == null ? "" : result;
                        String scopes = "";
                        int bar = login.indexOf('|');
                        if (bar > 0) {
                            scopes = login.substring(bar + 1);
                            login = login.substring(0, bar);
                        }
                        boolean hasRepo = scopes.contains("repo");
                        boolean hasWf = scopes.contains("workflow");
                        String text = "账号：" + login
                                + "\n当前权限：" + (scopes.trim().isEmpty() ? "（空）" : scopes)
                                + "\n\n· repo：" + (hasRepo ? "有（建库/传文件/删文件）" : "缺（只能读）")
                                + "\n· workflow：" + (hasWf ? "有（能写 Actions 编译脚本）"
                                : "缺（写 .github/workflows 会被 404）");
                        new android.app.AlertDialog.Builder(act)
                                .setTitle("令牌权限自检")
                                .setMessage(text + (hasWf ? "" : "\n\n补授权后云端打包才能用。"))
                                .setPositiveButton(hasWf ? "知道了" : "去补授权",
                                        new android.content.DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(android.content.DialogInterface d, int w) {
                                                if (hasWf) return;
                                                android.content.Intent i =
                                                        new android.content.Intent(act, TokenWebActivity.class);
                                                i.putExtra(TokenWebActivity.EXTRA_SCOPE, "repo,workflow");
                                                act.startActivity(i);
                                            }
                                        })
                                .setNegativeButton("关闭", null)
                                .show();
                    }
                });
            }
        });
    }

    void copy(String text) {
        android.content.ClipboardManager cp = (android.content.ClipboardManager)
                act.getSystemService(Activity.CLIPBOARD_SERVICE);
        cp.setPrimaryClip(android.content.ClipData.newPlainText("link", text));
        Tip.show(act, "链接已复制");
    }

    private View spacer() {
        View v = new View(act);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 8), 1));
        return v;
    }

    private TextView button(String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(11.5f);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(act, 14), Ui.dp(act, 8), Ui.dp(act, 14), Ui.dp(act, 8));
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        } else {
            b.setTextColor(Ui.textSecondary(act));
            b.setBackground(Ui.chip(act, 999f));
        }
        b.setOnClickListener(l);
        return b;
    }

    void refresh() {
        boolean has = GithubApi.hasToken(act);
        if (tokenRow != null) tokenRow.setVisibility(has ? View.GONE : View.VISIBLE);
        if (mainRow != null) mainRow.setVisibility(has ? View.VISIBLE : View.GONE);
        if (!has) {
            accountState.setText("还没登录 GitHub");
            tokenState.setText("登录后能看自己的仓库、额度也升到 5000 次/小时；关注和作者动态会查得更勤。");
            avatar.setImageDrawable(null);
        } else {
            String u = GithubApi.user(act);
            accountState.setText(TextUtils.isEmpty(u) ? "已登录" : "@" + u);
            tokenState.setText("令牌已保存 · 正在读取账号信息…");
            avatar.setImageDrawable(null);
            avatar.setBackground(Ui.gradient(act, 16f, 0xFF5B93F8, 0xFF3B7BF6));
        }
        load();
    }

    private void load() {
        final int token = ++loadToken;
        if (!GithubApi.hasToken(act)) {
            repoBox.removeAllViews();
            repoBox.addView(hint("登录后这里会列出你的仓库，点开就能直接下载发行版。"));
            return;
        }
        Gh.get(act, "https://api.github.com/user", new Gh.Cb() {
            @Override
            public void on(String body, String error) {
                try {
                    if (body != null) {
                        JSONObject o = new JSONObject(body);
                        final String login = o.optString("login");
                        final String url = o.optString("avatar_url");
                        final int followers = o.optInt("followers");
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (token != loadToken) return;   // 过期的响应直接丢
                                accountState.setText("@" + login);
                                statLogin = login;
                                statFollowers = followers;
                                paintStat();
                                ImageLoader.load(url, new ImageLoader.Callback() {
                                    @Override
                                    public void onLoaded(Bitmap bmp) {
                                        if (bmp != null && avatar != null) {
                                            avatar.setBackground(null);
                                            avatar.setImageBitmap(bmp);
                                        }
                                    }
                                });
                            }
                        });
                    } else if (error != null) {
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                tokenState.setText("读不到账号信息：" + error);
                            }
                        });
                    }
                } catch (Exception ignored) {
                }
            }
        });
        Gh.get(act, "https://api.github.com/user/repos?per_page=8&sort=updated&affiliation=owner",
                new Gh.Cb() {
                    @Override
                    public void on(String body, String error) {
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (token != loadToken) return;
                                fillRepos(body, error);
                            }
                        });
                    }
                });
    }

    /** 把账号 + 数量合成一行；数字还没到就先写「正在读取」。 */
    private void paintStat() {
        if (tokenState == null) return;
        // @login 已经在标题行（accountState）里了，这行只放「仓库 / 关注者 / 额度」，不再重复一遍 @名
        StringBuilder sb = new StringBuilder();
        if (statRepos >= 0) sb.append("公开仓库 ").append(statRepos);
        if (statFollowers >= 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("关注者 ").append(statFollowers);
        }
        if (sb.length() > 0) sb.append(" · ");
        sb.append("额度 5000 次/小时");
        tokenState.setText(sb.toString());
    }

    private void fillRepos(String body, String error) {
        if (repoBox == null) return;
        repoBox.removeAllViews();
        if (body == null || body.trim().isEmpty()) {
            statRepos = -1;          // 读不到就把顶部数字撤掉，别留上一次的旧值
            paintStat();
            repoBox.addView(hint(error == null ? "没有读到仓库" : "读不到仓库：" + error));
            return;
        }
        try {
            JSONArray arr = new JSONArray(body);
            if (arr.length() == 0) {
                statRepos = 0;
                if (repoHead != null) repoHead.setText("我的仓库（0）");
                paintStat();
                repoBox.addView(hint("还没有仓库，去 GitHub 页面上传一个吧"));
                return;
            }
            int added = 0;
            for (int i = 0; i < arr.length(); i++) {
                final JSONObject o = arr.getJSONObject(i);
                final String full = o.optString("full_name");
                final String desc = Js.clean(o.optString("description"));   // 2.16.11: JSON null 不再显示字面量 null
                final int stars = o.optInt("stargazers_count");
                // 行本身透明：玻璃底在整张 repoCard 上；行与行之间是 1dp #33B4C6D7 细线
                LinearLayout r = new LinearLayout(act);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setBackgroundColor(0x00000000);
                int p = Ui.dp(act, 12);
                r.setPadding(0, Ui.dp(act, 14), 0, Ui.dp(act, 14));
                r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
                Anim.press(r, 0.985f);

                LinearLayout t = new LinearLayout(act);
                t.setOrientation(LinearLayout.VERTICAL);
                t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
                TextView n = new TextView(act);
                n.setText(full);
                n.setTextSize(15f);
                n.setTextColor(Ui.textPrimary(act));
                n.getPaint().setFakeBoldText(true);
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                t.addView(n);
                {
                    TextView d = new TextView(act);
                    d.setText(TextUtils.isEmpty(desc) ? "无描述" : desc);
                    d.setTextSize(12f);
                    d.setTextColor(Ui.textTertiary(act));
                    d.setSingleLine(true);
                    d.setEllipsize(TextUtils.TruncateAt.END);
                    d.setPadding(0, Ui.dp(act, 2), 0, 0);
                    t.addView(d);
                }
                r.addView(t);

                TextView s = new TextView(act);
                s.setText("★ " + stars + " ›");
                s.setTextSize(10.5f);
                s.setTextColor(Ui.textHint(act));
                s.setPadding(Ui.dp(act, 8), 0, 0, 0);
                r.addView(s);

                final Repo repoObj = Repo.of(full, desc);
                r.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        RepoManager.openRepo(act, repoObj);
                    }
                });
                r.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        // 长按：看资源 / 文件管理 / 复制链接 / 删除仓库（删仓库前会自检 delete_repo 权限）
                        RepoManager.repoMenu(act, repoObj, new Runnable() {
                            @Override
                            public void run() {
                                reload();
                            }
                        });
                        return true;
                    }
                });
                r.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        RepoManager.openRepo(act, repoObj);
                    }
                });
                if (added > 0) repoBox.addView(divider());
                repoBox.addView(r);
                added++;
            }
            // 顶部「公开仓库 N 个」= 列表里真正渲染出来的条数（解析失败的条目不算）
            statRepos = added;
            if (repoHead != null) repoHead.setText("我的仓库（" + added + "）");
            paintStat();
        } catch (Exception e) {
            statRepos = -1;
            paintStat();
            repoBox.addView(hint("解析仓库列表失败"));
        }
    }

    /** 行间分割线：1dp #33B4C6D7（与关注页同一支颜色）。 */
    private View divider() {
        View v = new View(act);
        v.setBackgroundColor(0x33B4C6D7);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(act, 1f))));
        return v;
    }

    private TextView hint(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textTertiary(act));
        t.setLineSpacing(Ui.dp(act, 2), 1f);
        t.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 4));
        return t;
    }

    /** 粘贴令牌：一个玻璃小窗，存进去就立刻验证。 */
    private void paste() {
        final LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.sheetBg(act, 24f));
        int p = Ui.dp(act, 18);
        box.setPadding(p, p, p, p);

        TextView title = new TextView(act);
        title.setText("粘贴 GitHub 令牌");
        title.setTextSize(15f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        box.addView(title);

        TextView sub = new TextView(act);
        sub.setText("到「获取令牌」页面生成后复制，粘到这里；只要勾了 repo 就能下载和发版。");
        sub.setTextSize(10f);
        sub.setTextColor(Ui.textTertiary(act));
        sub.setPadding(0, Ui.dp(act, 5), 0, Ui.dp(act, 12));
        sub.setLineSpacing(Ui.dp(act, 2), 1f);
        box.addView(sub);

        final EditText in = new EditText(act);
        in.setHint("ghp_…");
        in.setTextSize(12f);
        in.setTextColor(Ui.textPrimary(act));
        in.setHintTextColor(Ui.textHint(act));
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        in.setBackground(Ui.subtle(act, 14f));
        in.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        in.setText(GithubApi.token(act));
        box.addView(in);

        final android.app.Dialog d = new android.app.Dialog(act);
        LinearLayout acts = new LinearLayout(act);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setPadding(0, Ui.dp(act, 14), 0, 0);
        acts.addView(button("取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        }));
        View gap = new View(act);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 8), 1));
        acts.addView(gap);
        acts.addView(button("保存并验证", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = in.getText().toString().trim();
                if (t.isEmpty()) {
                    Tip.show(act, "先粘一个令牌进来");
                    return;
                }
                GithubApi.verify(act, t, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String login, String error) {
                        if (login == null || login.trim().isEmpty()) {
                            Tip.show(act, "验证失败：" + (error == null ? "令牌无效" : error), true);
                            return;
                        }
                        GithubApi.saveToken(act, t, login.trim());
                        UpdateWatch.forceNext();
                        d.dismiss();
                        refresh();
                        Tip.show(act, "已登录 @" + login.trim());
                    }
                });
            }
        }));
        box.addView(acts);

        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Ui.dp(act, 320), -2);
        }
        d.show();
    }
}
