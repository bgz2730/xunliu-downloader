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
        avatar.setBackground(Ui.gradient(act, 16f, 0xFF7CD3FF, 0xFF2C9AF0));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(act, 46), Ui.dp(act, 46));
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
        accountState.setTextSize(14f);
        accountState.setTextColor(Ui.textPrimary(act));
        accountState.getPaint().setFakeBoldText(true);
        texts.addView(accountState);

        tokenState = new TextView(act);
        tokenState.setTextSize(10.5f);
        tokenState.setTextColor(Ui.textTertiary(act));
        tokenState.setPadding(0, Ui.dp(act, 3), 0, 0);
        tokenState.setLineSpacing(Ui.dp(act, 2), 1f);
        texts.addView(tokenState);

        LinearLayout acts = new LinearLayout(act);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setPadding(0, Ui.dp(act, 12), 0, 0);
        acc.addView(acts);

        acts.addView(button("在软件内获取令牌", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.startActivity(new Intent(act, TokenWebActivity.class));
            }
        }));
        View gap = new View(act);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 8), 1));
        acts.addView(gap);
        acts.addView(button("粘贴令牌", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                paste();
            }
        }));
        col.addView(acc);

        // 官方那几个「动手」的功能：建仓库、改资料、退出
        LinearLayout tools = new LinearLayout(act);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.bottomMargin = Ui.dp(act, 10);
        tools.setLayoutParams(tlp);
        tools.addView(button("＋ 新建仓库", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RepoManager.createRepo(act);
            }
        }));
        tools.addView(spacer());
        tools.addView(button("编辑资料", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RepoManager.editProfile(act);
            }
        }));
        tools.addView(spacer());
        tools.addView(button("复制主页链接", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String login = GithubApi.user(act);
                if (TextUtils.isEmpty(login)) {
                    Tip.show(act, "先登录再复制");
                    return;
                }
                copy("https://github.com/" + login);
            }
        }));
        tools.addView(spacer());
        tools.addView(button("退出登录", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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
        }));
        col.addView(tools);

        // 第二排：从仓库这条线直接做「上传 / 打包」，不用再回首页绕一圈
        LinearLayout tools2 = new LinearLayout(act);
        tools2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(-1, -2);
        t2lp.bottomMargin = Ui.dp(act, 10);
        tools2.setLayoutParams(t2lp);
        tools2.addView(button("上传源码", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.startActivity(new android.content.Intent(act, UploadActivity.class));
            }
        }));
        tools2.addView(spacer());
        tools2.addView(button("权限自检", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkScopes();
            }
        }));
        tools2.addView(spacer());
        tools2.addView(button("LSP 模块", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SearchSheet.open(act, "LSPosed 模块", null);
            }
        }));
        tools2.addView(spacer());
        tools2.addView(button("刷新账号", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refresh();
                Tip.show(act, "已刷新");
            }
        }));
        col.addView(tools2);

        // --- 我的仓库
        LinearLayout repos = card();
        LinearLayout rh = new LinearLayout(act);
        rh.setOrientation(LinearLayout.HORIZONTAL);
        rh.setGravity(Gravity.CENTER_VERTICAL);
        repos.addView(rh);
        TextView rt = new TextView(act);
        rt.setText("我的仓库");
        rt.setTextSize(13.5f);
        rt.setTextColor(Ui.textPrimary(act));
        rt.getPaint().setFakeBoldText(true);
        rt.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        rh.addView(rt);
        TextView re = new TextView(act);
        re.setText("刷新");
        re.setTextSize(11f);
        re.setTextColor(Ui.col(act, R.color.accent));
        re.setPadding(Ui.dp(act, 10), Ui.dp(act, 4), Ui.dp(act, 10), Ui.dp(act, 4));
        re.setBackground(Ui.chip(act, 999f));
        re.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        });
        rh.addView(re);

        repoBox = new LinearLayout(act);
        repoBox.setOrientation(LinearLayout.VERTICAL);
        repoBox.setPadding(0, Ui.dp(act, 8), 0, 0);
        repos.addView(repoBox);
        col.addView(repos);

        TextView foot = new TextView(act);
        foot.setText("登录后接口额度 5000 次/小时，关注与作者动态可以更勤地查；不登录只能匿名 60 次/小时。");
        foot.setTextSize(9.5f);
        foot.setTextColor(Ui.textHint(act));
        foot.setPadding(Ui.dp(act, 6), Ui.dp(act, 10), Ui.dp(act, 6), 0);
        foot.setLineSpacing(Ui.dp(act, 2), 1f);
        col.addView(foot);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.softGlass(act, 20f));
        int p = Ui.dp(act, 14);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(act, 10);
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
            b.setBackground(Ui.gradient(act, 999f, 0xFF7CD3FF, 0xFF2C9AF0));
        } else {
            b.setTextColor(Ui.textSecondary(act));
            b.setBackground(Ui.chip(act, 999f));
        }
        b.setOnClickListener(l);
        return b;
    }

    void refresh() {
        boolean has = GithubApi.hasToken(act);
        if (!has) {
            accountState.setText("还没登录 GitHub");
            tokenState.setText("登录后能看自己的仓库、额度也升到 5000 次/小时；关注和作者动态会查得更勤。");
            avatar.setImageDrawable(null);
        } else {
            String u = GithubApi.user(act);
            accountState.setText(TextUtils.isEmpty(u) ? "已登录" : "@" + u);
            tokenState.setText("令牌已保存 · 正在读取账号信息…");
            avatar.setImageDrawable(null);
            avatar.setBackground(Ui.gradient(act, 16f, 0xFF7CD3FF, 0xFF2C9AF0));
        }
        load();
    }

    private void load() {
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
                                fillRepos(body, error);
                            }
                        });
                    }
                });
    }

    /** 把账号 + 数量合成一行；数字还没到就先写「正在读取」。 */
    private void paintStat() {
        if (tokenState == null) return;
        String who = TextUtils.isEmpty(statLogin) ? "已登录" : "@" + statLogin;
        StringBuilder sb = new StringBuilder(who);
        if (statRepos >= 0) sb.append(" · 公开仓库 ").append(statRepos).append(" 个");
        if (statFollowers >= 0) sb.append(" · 关注者 ").append(statFollowers).append(" 个");
        sb.append(" · 额度 5000 次/小时");
        tokenState.setText(sb.toString());
    }

    private void fillRepos(String body, String error) {
        if (repoBox == null) return;
        repoBox.removeAllViews();
        if (body == null || body.trim().isEmpty()) {
            repoBox.addView(hint(error == null ? "没有读到仓库" : "读不到仓库：" + error));
            return;
        }
        try {
            JSONArray arr = new JSONArray(body);
            statRepos = arr.length();      // 顶部数字跟列表走，不再用 public_repos 这个另一口径
            paintStat();
            if (arr.length() == 0) {
                repoBox.addView(hint("还没有仓库，去 GitHub 页面上传一个吧"));
                return;
            }
            for (int i = 0; i < arr.length(); i++) {
                final JSONObject o = arr.getJSONObject(i);
                final String full = o.optString("full_name");
                final String desc = Js.clean(o.optString("description"));   // 2.16.11: JSON null 不再显示字面量 null
                final int stars = o.optInt("stargazers_count");
                LinearLayout r = new LinearLayout(act);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setBackground(Ui.subtle(act, 14f));
                int p = Ui.dp(act, 11);
                r.setPadding(p, p, p, p);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = Ui.dp(act, 6);
                r.setLayoutParams(lp);
                Anim.press(r, 0.985f);

                LinearLayout t = new LinearLayout(act);
                t.setOrientation(LinearLayout.VERTICAL);
                t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
                TextView n = new TextView(act);
                n.setText(full);
                n.setTextSize(12.5f);
                n.setTextColor(Ui.textPrimary(act));
                n.getPaint().setFakeBoldText(true);
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                t.addView(n);
                {
                    TextView d = new TextView(act);
                    d.setText(TextUtils.isEmpty(desc) ? "无描述" : desc);
                    d.setTextSize(9.5f);
                    d.setTextColor(Ui.textTertiary(act));
                    d.setSingleLine(true);
                    d.setEllipsize(TextUtils.TruncateAt.END);
                    d.setPadding(0, Ui.dp(act, 2), 0, 0);
                    t.addView(d);
                }
                r.addView(t);

                TextView s = new TextView(act);
                s.setText("★ " + stars);
                s.setTextSize(9.5f);
                s.setTextColor(Ui.textHint(act));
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
                        RepoSheet.open(act, repoObj, null);
                        return true;
                    }
                });
                r.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        RepoManager.openRepo(act, repoObj);
                    }
                });
                repoBox.addView(r);
            }
        } catch (Exception e) {
            repoBox.addView(hint("解析仓库列表失败"));
        }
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
