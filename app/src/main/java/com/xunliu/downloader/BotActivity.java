package com.xunliu.downloader;

import android.app.Activity;
import android.os.Looper;
import android.content.Intent;
import android.app.Dialog;
import android.os.Bundle;

import java.io.File;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.List;

/**
 * 迅灵 · GitHub 助手小窗：用当前已登录的 GitHub 账号（本地 Token）直接调用官方接口。
 * 没有中转、没有第三方服务，全部走 api.github.com。
 */
public class BotActivity extends Activity {

    private static final String PREF = "xunliu_bot";
    private static final int REQ_UPLOAD = 9101;
    private String pendingDir = "";
    private String sessionId = "";
    private final java.util.List<Repo> lastRepos = new java.util.ArrayList<>();
    private LinearLayout msgList;
    private ScrollView scroll;
    private EditText input;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_bot);
        Ui.bars(this, Prefs.dark(this));   // 2.30.87：系统栏同色，底部不再有黑条
        Backdrop.install(this);
        msgList = findViewById(R.id.msgList);
        scroll = findViewById(R.id.scroll);
        input = findViewById(R.id.input);
        input.setBackground(Ui.cardSolid(this, Ui.R_CARD));
        input.setTextColor(Ui.textPrimary(this));
        input.setHintTextColor(Ui.textHint(this));

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        View send = findViewById(R.id.send);
        send.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ask(input.getText().toString());
            }
        });

        View cfg = findViewById(R.id.botCfg);
        cfg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askBackend();
            }
        });
        sessionId = getSharedPreferences(PREF, MODE_PRIVATE).getString("session_id", "");
        if (sessionId == null) sessionId = "";
        refreshSub();
        styleBadge();
        buildChips();
        buildSuggest();

        applyInsets();
        if (!restoreHistory()) {
            addHeroArt();
            bot("我是迅灵，这台手机上的 GitHub 助手，用的是你现在登录的账号。\n"
                + "可以直接说：\n· 我的仓库\n· 构建状态\n· 触发编译\n· 有没有新版本\n· 我是谁\n"
                + "· 列文件 / 看文件 / 新建文件 / 删文件 / 上传文件\n· 帮助");
        }
        buildGuide();
        loadAccountName();
    }

    /**
     * 能力表：迅灵真能执行的指令 + 触发关键词。
     * 能力面板（首屏）和输入建议（边打字边弹）都读这一张表，
     * 所以「迅灵说它能做什么」和「我打几个字它推荐什么」永远是同一套东西。
     * 格式：{按钮名, 实际发出的指令, 关键词(用 | 分隔)}
     */
    private static final String[][] CAP = {
            {"我的关注", "我的关注", "关注|追更|作者动态|动态"},
            {"查作者", "作者 ", "作者|这个人|查作者"},
            {"看构建", "构建状态", "构建|状态|ci|actions|编译状态|构建成功"},
            {"看日志", "日志", "日志|报错|错误|log|失败原因"},
            {"最近提交", "最近提交", "提交|commit|最近改"},
            {"议题", "议题列表", "议题|issue|问题"},
            {"开议题", "开议题 ", "提议题|开issue"},
            {"通知", "通知", "通知|消息|动态"},
            {"我的仓库", "我的仓库", "我的仓库|仓库|repo|项目|作品"},
            {"仓库信息", "仓库信息", "仓库信息|仓库详情|仓库设置"},
            {"分支", "分支列表", "分支|branch"},
            {"PR", "PR列表", "pr列表|pr|合并请求"},
            {"合并 PR", "合并 ", "合并|merge"},
            {"贡献者", "贡献者", "贡献者|contributor|开发的人"},
            {"语言统计", "语言统计", "语言|统计|占比"},
            {"列文件", "列文件", "列文件|文件列表|ls|目录"},
            {"看文件", "看文件 ", "看文件|读文件|源码|代码内容"},
            {"新建文件", "新建文件 ", "新建文件|保存文件|写文件"},
            {"上传文件", "上传文件 ", "上传文件|上传|传上去"},
            {"删文件", "删文件 ", "删文件|删除文件"},
            {"权限", "权限", "权限|token|令牌|scope|授权"},
            {"源码检查", "源码检查", "源码检查|检查源码|工程结构"},
            {"输出状态", "输出状态", "输出状态|打包状态|解包状态|产物"},
            {"搜资源", "搜仓库 magisk", "搜仓库|搜资源|找资源|资源|搜一下仓库"},
            {"搜代码", "搜代码 ", "搜代码|搜索代码|找代码"},
            {"搜用户", "搜用户 ", "搜用户|搜索用户|找人"},
            {"搜话题", "搜话题 ", "搜话题|话题|topic"},
            {"百度一下", "百度 ", "百度|网搜|搜索网页|网页搜索|查资料"},
            {"star 列表", "star列表", "star列表|星标列表|我收藏的"},
            {"star 仓库", "star ", "star|星标|收藏"},
            {"版本列表", "版本列表", "版本列表|release|发行版"},
            {"发版", "发版 ", "发版|发布版本|打tag"},
            {"下载第一个", "下载 1", "下载|下这个|装上"},
            {"下载源码", "下载源码", "源码包|下载源码|要源码"},
            {"改简介", "改简介 ", "简介|描述|description"},
            {"改官网", "改官网 ", "官网|主页地址|homepage"},
            {"改仓库名", "改仓库名 ", "改名|重命名|仓库名"},
            {"设为私有", "设为私有", "私有|private"},
            {"设为公开", "设为公开", "公开|public"},
            {"设话题", "设话题 ", "设话题|打标签|topics"},
            {"协作者", "协作者", "协作者|合作者|collaborator"},
            {"触发编译", "触发编译", "触发编译|编译|打包|cloud build"},
            {"重跑", "重跑", "重跑|重新运行|再跑一次"},
            {"取消运行", "取消运行", "取消运行|停止构建|cancel"},
            {"删仓库", "删仓库", "删仓库|删除仓库"},
            {"工作流", "工作流", "工作流|workflow|流水线"},
            {"产物列表", "产物", "产物|artifact|工件|编译出来的东西"},
            {"下载产物", "下载产物", "下载产物|取产物|拿apk"},
            {"接口限额", "限额", "限额|rate|配额|还能用几次"},
            {"热门仓库", "热门仓库", "热门|trending|热门仓库|榜单|最近火的"},
            {"作者最新", "作者最新 ", "最新更新|最近更新|更新了什么|作者最新|他最近"},
            {"未读消息", "未读", "未读|新消息|有几条消息"},
            {"联网问答", "问 ", "问一下|问问|联网|联网问答|查一下网上"},
            {"全部帮助", "帮助", "帮助|能做什么|指令|怎么用|help"}
    };

    /** 指令要不要用户再补参数（点了以后填进输入框，不直接发）。 */
    private boolean needArg(String cmd) {
        return cmd.endsWith(" ");
    }

    /**
     * 首屏「能力面板」：分组列出能做的事，点一下就发出去。
     * 目的：用户不用背指令，也知道迅灵到底能干什么。
     */
    private void buildGuide() {
        if (msgList.findViewWithTag("guide") != null) return;   // 每次进页面只挂一份，不然会越叠越多
        LinearLayout card = new LinearLayout(this);
        card.setTag("guide");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.cardSolid(this, Ui.R_CARD));
        int p = Ui.dp(this, 14);
        card.setPadding(p, Ui.dp(this, 13), p, Ui.dp(this, 13));

        final TextView title = new TextView(this);
        title.setText("我能做什么 · 点一下直接发  ▾");
        title.setTextSize(13f);
        title.setTextColor(Ui.textPrimary(this));
        title.getPaint().setFakeBoldText(true);
        card.addView(title);

        TextView tip = new TextView(this);
        tip.setText("共 " + CAP.length + " 项能力，带 … 的点了会先填进输入框，补个名字再发");
        tip.setTextSize(10f);
        tip.setTextColor(Ui.textHint(this));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 3);
        card.addView(tip, tlp);

        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body);

        View.OnClickListener fold = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                title.setText(show ? "我能做什么 · 点一下直接发  ▾" : "我能做什么 · 点一下直接发  ▸");
            }
        };
        title.setOnClickListener(fold);

        // 按主题分行：构建 / 资源 / 仓库 / 文件 / 设置 / 下载
        int[][] rows = {
                {0, 1, 2, 3, 6},
                {21, 22, 23, 24, 25},
                {7, 8, 9, 10, 11, 12},
                {13, 14, 15, 16, 17},
                {18, 19, 20, 31},
                {26, 27, 28, 29, 30},
                {32, 33, 34, 35, 36, 37, 38},
                {39, 40, 41, 42},
                {43, 44, 45, 46, 47}
        };
        for (int[] g : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 9);
            row.setLayoutParams(rlp);
            java.util.LinkedHashSet<Integer> seenIdx = new java.util.LinkedHashSet<>();
            for (int idx : g) {
                if (idx >= CAP.length || !seenIdx.add(idx)) continue;
                final String[] it = CAP[idx];
                TextView chip = new TextView(this);
                chip.setText(it[0]);
                chip.setTextSize(11f);
                chip.setTextColor(Ui.textSecondary(this));
                chip.setBackground(Ui.chip(this, Ui.R_BTN));
                chip.setPadding(Ui.dp(this, 11), Ui.dp(this, 6), Ui.dp(this, 11), Ui.dp(this, 6));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(this, 7);
                chip.setLayoutParams(lp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (needArg(it[1])) {          // 需要补参数：先填输入框
                            input.setText(it[1]);
                            input.setSelection(it[1].length());
                            input.requestFocus();
                            return;
                        }
                        ask(it[1]);
                    }
                });
                row.addView(chip);
            }
            body.addView(row);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        lp.bottomMargin = Ui.dp(this, 2);
        msgList.addView(card, 0, lp);
    }

    /**
     * 输入建议：输入框里出现能力表中的关键词，就弹一排「你可能想发」，
     * 点一下直接发（需参数的填进输入框）。词全部来自 CAP，迅灵说什么就能推什么。
     */
    private void buildSuggest() {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = Ui.dp(this, 14);
        rlp.topMargin = Ui.dp(this, 6);
        row.setLayoutParams(rlp);
        View chipScroll = findViewById(R.id.chipScroll);
        if (chipScroll == null || !(chipScroll.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) chipScroll.getParent();
        parent.addView(row, parent.indexOfChild(chipScroll) + 1);

        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                String t = s == null ? "" : s.toString().trim().toLowerCase();
                row.removeAllViews();
                if (t.isEmpty()) {
                    row.setVisibility(View.GONE);
                    return;
                }
                java.util.List<Integer> hit = new java.util.ArrayList<>();
                java.util.List<Integer> score = new java.util.ArrayList<>();
                for (int i = 0; i < CAP.length; i++) {
                    int sc = matchScore(t, CAP[i]);
                    if (sc > 0) {
                        hit.add(i);
                        score.add(sc);
                    }
                }
                // 按分数从高到低，最多 4 条
                for (int i = 0; i < hit.size(); i++) {
                    for (int j = i + 1; j < hit.size(); j++) {
                        if (score.get(j) > score.get(i)) {
                            int a1 = hit.get(i), a2 = hit.get(j), b1 = score.get(i), b2 = score.get(j);
                            hit.set(i, a2);
                            hit.set(j, a1);
                            score.set(i, b2);
                            score.set(j, b1);
                        }
                    }
                }
                int added = 0;
                for (int i = 0; i < hit.size() && added < 4; i++) {
                    final String cmd = CAP[hit.get(i)][1];
                    TextView chip = new TextView(BotActivity.this);
                    chip.setText(cmd.trim() + (needArg(cmd) ? " …" : ""));
                    chip.setTextSize(10.5f);
                    chip.setTextColor(Ui.col(BotActivity.this, R.color.accent));
                    chip.setBackground(Ui.chip(BotActivity.this, Ui.R_BTN));
                    chip.setPadding(Ui.dp(BotActivity.this, 10), Ui.dp(BotActivity.this, 5),
                            Ui.dp(BotActivity.this, 10), Ui.dp(BotActivity.this, 5));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = Ui.dp(BotActivity.this, 6);
                    chip.setLayoutParams(lp);
                    chip.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (needArg(cmd)) {
                                input.setText(cmd);
                                input.setSelection(cmd.length());
                                input.requestFocus();
                            } else {
                                ask(cmd);
                            }
                        }
                    });
                    row.addView(chip);
                    added++;
                }
                row.setVisibility(added == 0 ? View.GONE : View.VISIBLE);
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
    }

    /** 命中打分：关键词完全相同 4 分、指令相同 3 分、包含关键词 2 分、关键词包含输入 1 分。 */
    private int matchScore(String t, String[] cap) {
        int best = 0;
        if (t.equals(cap[1].trim().toLowerCase())) return 5;
        String[] keys = cap[2].split("\\|");
        for (String k : keys) {
            if (k.isEmpty()) continue;
            if (t.contains(k)) best = Math.max(best, 2 + Math.min(k.length(), 3));
            else if (k.contains(t) && t.length() >= 1) best = Math.max(best, 1);
        }
        return best;
    }

    /** 头部那个渐变「机」徽章。 */
    /** 欢迎插画：让首屏不是一大段文字。 */
    private void addHeroArt() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.art_bot);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(Ui.isDark(this) ? 0xFF232830 : 0xFFFFFFFF);
        iv.setClipToOutline(true);
        iv.setBackground(Ui.solid(this, Ui.R_BTN, 0xFFFFFFFF));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 128));
        lp.topMargin = Ui.dp(this, 2);
        lp.bottomMargin = Ui.dp(this, 4);
        msgList.addView(iv, lp);
    }

    private void styleBadge() {
        TextView av = findViewById(R.id.botAvatar);
        av.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF8FD6FF, 0xFF7C6BF0));
    }

    /** 输入框上方的快捷指令胶囊，点一下直接发。 */
    private void buildChips() {
        LinearLayout row = findViewById(R.id.chips);
        if (row == null) return;
        final String[][] items = {
                {"状态", "构建状态"}, {"日志", "日志"}, {"仓库", "我的仓库"},
                {"资源", "搜仓库 magisk"}, {"帮助", "帮助"}
        };
        int h = Ui.dp(this, 8), v = Ui.dp(this, 7);
        for (final String[] it : items) {
            TextView chip = new TextView(this);
            chip.setText(it[0]);
            chip.setTextSize(11.5f);
            chip.setTextColor(Ui.textSecondary(this));
            chip.setBackground(Ui.chip(this, Ui.R_BTN));
            chip.setPadding(Ui.dp(this, 13), v, Ui.dp(this, 13), v);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = h;
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    ask(it[1]);
                }
            });
            row.addView(chip);
        }
    }

    private String backend() {
        String s = getSharedPreferences(PREF, MODE_PRIVATE).getString("backend", "");
        return s == null ? "" : s.trim();
    }

    private void refreshSub() {
        TextView sub = findViewById(R.id.botSub);
        String b = backend();
        String mode = b.isEmpty()
                ? (CopilotChat.githubToken(this).isEmpty() ? "本地指令 + 官方接口"
                : "迅灵运行时（官方 API）")
                : "后端 coding-agent · " + b;
        sub.setText("当前账号：" + (GithubApi.hasToken(this) ? "已登录" : "未登录")
                + "｜通道：" + mode + "（点右上「后端」可改）");
    }

    /** 配后端地址：你的服务端以 coding-agent 模式跑，App 只做前端。 */
    private void askBackend() {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_backend);
        CenterSheet.adoptWhite(this, d, d.findViewById(R.id.card), 0);

        final EditText et = d.findViewById(R.id.backendInput);
        et.setText(backend());
        et.setBackground(Ui.subtle(this, Ui.R_BTN));

        TextView cancel = d.findViewById(R.id.cancelBtn);
        cancel.setBackground(Ui.subtle(this, Ui.R_BTN));
        TextView save = d.findViewById(R.id.saveBtn);
        save.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));

        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(PREF, MODE_PRIVATE).edit()
                        .putString("backend", et.getText().toString().trim()).apply();
                d.dismiss();
                refreshSub();
                bot(backend().isEmpty() ? "已切回本地模式。" : "已接上后端：" + backend());
            }
        });
        Ui.showSafe(d);
    }

    /** 把整句话发给自己的后端（coding-agent 模式），失败就退回本地指令。 */
    private void askBackendThenLocal(final String q) {
        final String url = backend();
        if (url.isEmpty()) {
            askCopilotThenLocal(q);
            return;
        }
        bot("正在问后端（coding-agent）…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String reply = null;
                String err = null;
                java.net.HttpURLConnection c = null;
                try {
                    org.json.JSONObject body = new org.json.JSONObject();
                    body.put("prompt", q);
                    body.put("message", q);           // 旧后端兼容
                    body.put("sessionId", sessionId.isEmpty() ? org.json.JSONObject.NULL : sessionId);
                    body.put("mode", "coding-agent");
                    body.put("app", "xunliu");
                    body.put("version", AppConfig.VERSION_NAME);
                    body.put("repo", UpdateChecker.repo(BotActivity.this));
                    body.put("github_login", "");
                    c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setRequestMethod("POST");
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(30000);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setRequestProperty("Accept", "application/json");
                    c.setRequestProperty("User-Agent", "XunLiu-Android");
                    c.getOutputStream().write(body.toString().getBytes("UTF-8"));
                    int code = c.getResponseCode();
                    java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    if (in != null) {
                        byte[] buf = new byte[4096];
                        int r;
                        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                        in.close();
                    }
                    String text = new String(bo.toByteArray(), "UTF-8");
                    if (code >= 400) {
                        err = "HTTP " + code + (text.isEmpty() ? "" : "：" + text);
                    } else {
                        reply = parseReply(text);
                        String sid = parseSessionId(text);
                        if (sid != null) {
                            sessionId = sid;      // 之后每轮都带上，后端据此续接同一会话
                            getSharedPreferences(PREF, MODE_PRIVATE).edit()
                                    .putString("session_id", sid).apply();
                        }
                        if (reply == null || reply.trim().isEmpty()) err = "后端返回内容为空";
                    }
                } catch (Exception e) {
                    err = e.getMessage() == null ? e.toString() : e.getMessage();
                } finally {
                    if (c != null) c.disconnect();
                }
                final String fr = reply;
                final String fe = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (fr != null) {
                            bot(fr.trim());
                        } else if (fe != null && fe.contains("会话不存在") && !sessionId.isEmpty()) {
                            sessionId = "";
                            getSharedPreferences(PREF, MODE_PRIVATE).edit()
                                    .remove("session_id").apply();
                            bot("后端会话已失效，已开新会话重试一次。");
                            askBackendThenLocal(q);
                        } else {
                            bot("后端没应答（" + fe + "），先用本地指令处理这句话。");
                            route(q);
                        }
                    }
                });
            }
        }).start();
    }

    /** 判断是不是内置指令，是就别再去问迅灵，省掉一轮等待。 */
    /** 我的关注有新资源/新版本时，聊天页也主动说一声（只说上次之后新增的）。 */
    private void pushFollowNews() {
        try {
            long seen = getSharedPreferences(PREF, MODE_PRIVATE).getLong("seen_news", 0L);
            long now = System.currentTimeMillis();
            if (seen == 0L) {
                getSharedPreferences(PREF, MODE_PRIVATE).edit().putLong("seen_news", now).apply();
                return;
            }
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (Msgs.M m : Msgs.all(this)) {
                if (m.time <= seen) continue;
                if (!(Msgs.NEW.equals(m.kind) || Msgs.OLD.equals(m.kind) || Msgs.AUTHOR.equals(m.kind)))
                    continue;
                n++;
                sb.append("· ").append(m.title).append('\n');
                if (n >= 6) break;
            }
            if (n > 0) {
                bot("关注里有 " + n + " 条新动态：\n" + sb
                        + "\n想看细节说「我的关注」，想查某个人说「作者 名字」。");
            }
            getSharedPreferences(PREF, MODE_PRIVATE).edit().putLong("seen_news", now).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 热门仓库：跟 GitHub 手机版首页 Popular 同口径（近期活跃 + 高星）。 */
    private void hotRepos() {
        bot("正在取 GitHub 热门…");
        Trending.hot(new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String err) {
                if (data == null || data.isEmpty()) {
                    bot("这次没拿到热门列表（" + (err == null ? "接口空返回" : err) + "），稍后再试。");
                    return;
                }
                StringBuilder sb = new StringBuilder("🔥 热门仓库（" + data.size() + " 个）：");
                int i = 0;
                for (Repo r : data) {
                    if (++i > 12) break;
                    sb.append("\n\n").append(i).append(". ").append(r.fullName)
                            .append("  ★ ").append(r.stars);
                    if (!TextUtils.isEmpty(r.desc)) sb.append("\n   ").append(clip(r.desc, 70));
                }
                sb.append("\n\n说「下载 1」相关仓库名可以继续看详情。");
                bot(sb.toString());
            }
        });
    }

    /** 未读消息：几条、谁发的。 */
    private void unreadSummary() {
        List<Msgs.M> all = Msgs.all(this);
        int n = 0;
        StringBuilder sb = new StringBuilder();
        for (Msgs.M m : all) {
            if (m.read) continue;
            n++;
            if (n <= 8) sb.append("· ").append(m.title).append("\n");
        }
        if (n == 0) {
            bot("没有未读消息，都是看过的。");
        } else {
            bot("有 " + n + " 条未读：\n" + sb + "\n进消息页点开就会自动标记已读。");
        }
    }

    /** 指定作者：最后一次更新时间 + 最近公开动态（推送/发版/开仓库）。 */
    private void authorLatest(final String login) {
        bot("查一下 @" + login + " 最近的动静…");
        GithubClient.api("users/" + login + "/events/public?per_page=12",
                new GithubClient.Callback<String>() {
                    @Override
                    public void onResult(String data, String err) {
                        if (data == null) {
                            bot("拿不到 @" + login + " 的动态：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            if (arr.length() == 0) {
                                bot("@" + login + " 最近没有公开动态（可能是私有仓库活动，或好久没动了）。");
                                return;
                            }
                            StringBuilder sb = new StringBuilder("@" + login + " 最近动态：");
                            int i = 0;
                            String last = "";
                            for (int k = 0; k < arr.length() && i < 8; k++) {
                                org.json.JSONObject e = arr.optJSONObject(k);
                                if (e == null) continue;
                                String type = e.optString("type", "");
                                String when = e.optString("created_at", "").replace("T", " ")
                                        .replace("Z", "");
                                if (when.length() > 16) when = when.substring(0, 16);
                                org.json.JSONObject repo = e.optJSONObject("repo");
                                String rn = repo == null ? "" : repo.optString("name", "");
                                String what;
                                if (type.startsWith("Release")) what = "发了新版本";
                                else if (type.startsWith("Push")) what = "推了代码";
                                else if (type.startsWith("Create")) what = "开/建了仓库或分支";
                                else if (type.startsWith("PullRequest")) what = "动了 PR";
                                else if (type.startsWith("Issues")) what = "处理了议题";
                                else if (type.startsWith("Watch")) what = "标了 star";
                                else what = type.replace("Event", "");
                                if (last.isEmpty()) last = when;
                                i++;
                                sb.append("\n").append(i).append(". ").append(when)
                                        .append(" · ").append(what);
                                if (!rn.isEmpty()) sb.append(" · ").append(rn);
                            }
                            sb.insert(0, "最后更新：" + last + "\n");
                            sb.append("\n想看他最新发行版说「").append(login).append(" 最新」或「作者 ")
                                    .append(login).append("」。");
                            bot(sb.toString());
                        } catch (Exception ex) {
                            bot("动态解析失败：" + ex.getMessage());
                        }
                    }
                });
    }

    /** 读本机「我的关注」：谁有新版本、谁已经装的是旧版，直接报出来。 */
    private void listFollows() {
        java.util.List<Follows.Item> items = Follows.all(this);
        if (items.isEmpty()) {
            bot("「我的关注」还是空的。在资源页点「关注」加几个，我就能帮你盯更新。");
            return;
        }
        StringBuilder sb = new StringBuilder("我的关注：" + items.size() + " 个\n");
        int up = 0;
        for (Follows.Item it : items) {
            String latest = TextUtils.isEmpty(it.latestTag) ? it.remote() : it.latestTag;
            Detect.Result d = Detect.of(this, it.repo(), it, latest);
            boolean can = d.exists() && !TextUtils.isEmpty(latest) && Ver.cmp(latest, d.ver) > 0;
            if (can) up++;
            sb.append("· ").append(it.name)
                    .append(can ? "（可更新：" + d.ver + " → " + latest + "）"
                            : (TextUtils.isEmpty(latest) ? "（暂无版本）" : "（最新 " + latest + "）"))
                    .append('\n');
        }
        sb.append("\n共 ").append(up).append(" 个可以更新。说「检查更新」我会重新拉一遍。");
        bot(sb.toString());
    }

    private static String afterWord(String q, String word) {
        int i = q.indexOf(word);
        if (i < 0) return null;
        String rest = q.substring(i + word.length()).trim();
        while (rest.startsWith(":") || rest.startsWith("：") || rest.startsWith("@")) {
            rest = rest.substring(1).trim();
        }
        int sp = rest.indexOf(' ');
        return sp > 0 ? rest.substring(0, sp) : rest;
    }

    /** 指定作者：主页信息 + 最新版本 + 最近更新日期。 */
    private void authorDigest(final String login) {
        bot("查一下 @" + login + " 最近的情况…");
        GithubClient.user(login, new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String err) {
                if (o == null || err != null) {
                    bot("没找到 @" + login + "：" + (err == null ? "账号不存在" : err));
                    return;
                }
                StringBuilder sb = new StringBuilder();
                sb.append("@").append(o.login);
                if (!o.name.isEmpty()) sb.append("（").append(o.name).append("）");
                sb.append("\n");
                if (o.bio != null && !o.bio.trim().isEmpty()) sb.append(o.bio.trim()).append('\n');
                sb.append("仓库 ").append(o.repos).append(" 个 · 关注者 ").append(o.followers);
                if (o.created != null && !o.created.isEmpty()) {
                    sb.append("\n账号创建：").append(o.created);
                }
                sb.append("\n\n说「").append(login).append(" 最新」我拉他最新的发行版。");
                bot(sb.toString());
            }
        });
    }

    private boolean isLocalCommand(String q) {
        String low = q.toLowerCase();
        String[] keys = {"帮助", "help", "我的仓库", "构建状态", "触发编译", "新版本", "更新", "版本",
                "我是谁", "账号", "登录", "列文件", "ls", "看文件", "读文件", "新建文件", "保存文件",
                "删文件", "删除文件", "上传文件", "清屏", "新会话", "copilot", "关闭",
                "仓库信息", "仓库设置", "改简介", "改官网", "改仓库名", "设为私有", "设为公开",
                "归档", "设话题", "分支列表", "删分支", "pr列表", "合并", "版本列表", "发版",
                "取消运行", "重跑", "协作者", "删仓库",
                "日志", "报错", "最近提交", "提交记录", "议题", "通知", "搜索仓库", "star", "状态",
                "搜仓库", "搜代码", "搜索代码", "搜用户", "搜索用户", "搜话题", "搜索话题", "找资源",
                "下载", "话题", "百度", "网搜", "搜一下", "网页搜索",
                "关注", "作者动态", "追更", "我的关注", "作者", "动态",
                "工作流", "产物", "工件", "workflow", "artifact", "限额", "rate",
                "热门", "trending", "未读", "新消息", "作者最新", "最新更新", "问一下", "联网"};
        for (String k : keys) if (low.contains(k)) return true;
        return false;
    }

    /** 全局记一下：这个账号没 GitHub Copilot 权益，就别每次都白等一遍 404。 */
    private static boolean copilotDead = false;

    /** 没有自建后端时，直接走 GitHub 官方对话运行时。 */
    private void askCopilotThenLocal(final String q) {
        if (CopilotChat.githubToken(this).isEmpty()) {
            bot("没登录 GitHub，迅灵用不了，先用本地指令处理。");
            route(q);
            return;
        }
        if (copilotDead) {
            route(q);
            return;
        }
        bot("迅灵正在想…");
        String repo = UpdateChecker.repo(this);
        String sys = "你是「迅流下载」安卓 App 里的 GitHub 助手，一律用简体中文回答，回答控制在 6 行以内。"
                + "当前 App 版本 " + AppConfig.VERSION_NAME + "，目标仓库 " + (repo.isEmpty() ? "未设置" : repo) + "。"
                + "用户可以让你查仓库、看 Actions 构建状态、查最新 Release、指派迅灵写代码。"
                + "如果用户的要求需要动仓库，就明确告诉他该发什么指令，例如「让迅灵修一下…」「构建状态」。";
        CopilotChat.ask(this, sys, q, new CopilotChat.Cb() {
            @Override
            public void onReply(String text, String error) {
                if (text != null) {
                    bot(text);
                } else {
                    if (error != null && (error.contains("404") || error.contains("权益"))) {
                        copilotDead = true;   // 之后直接走本地，不再刷这条提示
                        bot("这个账号没有 GitHub Copilot 权益，已固定走官方 API 通道。");
                    } else {
                        bot("迅灵没应答：" + error);
                    }
                    route(q);
                }
            }
        });
    }

    /** 兼容几种常见返回字段：reply / text / message / content / answer / data.reply。 */
    private String parseReply(String text) {
        String t = text == null ? "" : text.trim();
        if (!t.startsWith("{")) return t;
        try {
            org.json.JSONObject o = new org.json.JSONObject(t);
            String[] keys = {"reply", "text", "message", "content", "answer", "result"};
            for (String k : keys) {
                String v = o.optString(k, "");
                if (!v.isEmpty()) return v;
            }
            org.json.JSONObject d = o.optJSONObject("data");
            if (d != null) {
                for (String k : keys) {
                    String v = d.optString(k, "");
                    if (!v.isEmpty()) return v;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** 从后端响应里取 sessionId（顶层或 data 里都认）。 */
    private String parseSessionId(String text) {
        String t = text == null ? "" : text.trim();
        if (!t.startsWith("{")) return null;
        try {
            org.json.JSONObject o = new org.json.JSONObject(t);
            String v = o.optString("sessionId", "");
            if (!v.isEmpty()) return v;
            org.json.JSONObject d = o.optJSONObject("data");
            if (d != null) {
                v = d.optString("sessionId", "");
                if (!v.isEmpty()) return v;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void applyInsets() {
        View rootView = findViewById(R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(rootView, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat insets) {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout());
                v.setPadding(0, bars.top, 0, bars.bottom);
                return insets;
            }
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    // ------------------------------------------------------------ 对话

    private void ask(String text) {
        String q = text == null ? "" : text.trim();
        if (q.isEmpty()) return;
        input.setText("");
        me(q);
        if (isLocalCommand(q)) {          // 明确是内置指令：直接执行，不再绕迅灵
            route(q);
            return;
        }
        askBackendThenLocal(q);
    }

    private void route(String q) {
        q = q.trim();
        if (q.contains("关注") || q.contains("追更") || q.contains("作者动态") || q.equals("动态")) {
            listFollows();
            return;
        }
        if (q.startsWith("热门")) {
            hotRepos();
            return;
        }
        if (q.startsWith("未读")) {
            unreadSummary();
            return;
        }
        // 「作者最新 xxx」：这个作者最后更新时间 + 最近动态
        String al = afterWord(q, "作者最新");
        if (al != null && !al.isEmpty()) {
            authorLatest(al);
            return;
        }
        // 「问 xxx」：本地指令都不匹配时，直接联网搜再答
        if (q.startsWith("问") && q.length() > 1) {
            String kw = argAfter(q, "问");
            if (TextUtils.isEmpty(kw)) kw = argAfter(q, "问一下");
            webSearch(TextUtils.isEmpty(kw) ? q.substring(1).trim() : kw);
            return;
        }
        // 「作者 xxx」：直接看这个人最近发了什么、最后更新是什么时候
        String aw = afterWord(q, "作者");
        if (aw != null && !aw.isEmpty()) {
            authorDigest(aw);
            return;
        }
        while (q.startsWith("/")) q = q.substring(1).trim();
        // 简短同义词，让指令更好记
        if (q.equals("状态") || q.equals("构建") || q.equals("ci")) q = "构建状态";
        if (q.equals("仓库")) q = "我的仓库";
        if (q.equals("版本") || q.equals("更新")) q = "有没有新版本";
        if (q.equals("提交")) q = "最近提交";
        if (q.equals("issue") || q.equals("issues")) q = "议题列表";
        if (q.equals("pr") || q.equals("prs")) q = "PR列表";
        if (q.equals("star") || q.equals("星标")) q = "star仓库";
        String low = q.toLowerCase();

        if (q.startsWith("日志") || q.startsWith("报错") || q.startsWith("错误")) {
            final int num = firstNumber(q);
            if (num > 0) {
                buildLog(num);
            } else {
                final String repo0 = UpdateChecker.repo(this);
                if (TextUtils.isEmpty(repo0)) {
                    bot("先设更新通道仓库（关于 → 系统更新，长按填 owner/repo）。");
                    return;
                }
                bot("没给编号，拉最近一次运行的日志…");
                GithubApi.runs(this, repo0, new GithubApi.Callback<List<GithubApi.Run>>() {
                    @Override
                    public void onResult(List<GithubApi.Run> d, String e) {
                        if (e != null || d == null || d.isEmpty()) {
                            bot("取不到运行记录：" + (e == null ? "仓库还没有运行" : e));
                            return;
                        }
                        buildLog(d.get(0).id);
                    }
                });
            }
            return;
        }
        if (q.startsWith("最近提交") || q.startsWith("提交记录")) {
            commits();
            return;
        }
        if (q.startsWith("议题列表") || q.startsWith("issue列表")) {
            issues();
            return;
        }
        if (q.startsWith("开议题") || q.startsWith("新建议题")) {
            String t = argAfter(q, q.startsWith("开议题") ? "开议题" : "新建议题");
            if (TextUtils.isEmpty(t)) {
                bot("格式：开议题 标题写这里");
            } else {
                openIssue(t);
            }
            return;
        }
        if (q.startsWith("通知")) {
            notifications();
            return;
        }
        if (q.startsWith("下载源码")) {
            downloadSource(argAfter(q, "下载源码"));
            return;
        }
        if (q.startsWith("下载")) {
            downloadCmd(argAfter(q, "下载"));
            return;
        }
        if (q.startsWith("话题")) {
            topicRepos(argAfter(q, "话题"));
            return;
        }
        if (q.startsWith("百度") || q.startsWith("网搜") || q.startsWith("搜一下")
                || q.startsWith("搜索网页") || q.startsWith("网页搜索")) {
            String kw = q;
            for (String k : new String[]{"网页搜索", "搜索网页", "百度", "网搜", "搜一下"}) {
                if (kw.startsWith(k)) {
                    kw = argAfter(kw, k);
                    break;
                }
            }
            webSearch(kw);
            return;
        }
        if (q.startsWith("搜索代码") || q.startsWith("搜代码")) {
            searchCode(argAfter(q, q.startsWith("搜索代码") ? "搜索代码" : "搜代码"));
            return;
        }
        if (q.startsWith("搜索用户") || q.startsWith("搜用户")) {
            searchUsers(argAfter(q, q.startsWith("搜索用户") ? "搜索用户" : "搜用户"));
            return;
        }
        if (q.startsWith("搜索话题") || q.startsWith("搜话题")) {
            searchTopics(argAfter(q, q.startsWith("搜索话题") ? "搜索话题" : "搜话题"));
            return;
        }
        if (q.startsWith("搜索仓库") || q.startsWith("搜仓库") || q.startsWith("找资源")
                || q.startsWith("搜索资源") || q.startsWith("搜索 ") || q.startsWith("搜 ")) {
            String kw = q;
            for (String k : new String[]{"搜索仓库", "搜仓库", "找资源", "搜索资源", "搜索", "搜"}) {
                if (kw.startsWith(k)) {
                    kw = argAfter(kw, k);
                    break;
                }
            }
            searchRepos(kw);
            return;
        }
        if (q.startsWith("权限") || q.startsWith("我的权限")) {
            myPermissions();
            return;
        }
        if (q.startsWith("输出状态") || q.startsWith("解包状态") || q.startsWith("打包状态")) {
            outputState();
            return;
        }
        if (q.startsWith("源码检查") || q.startsWith("检查源码")) {
            sourceCheck();
            return;
        }
        if (q.startsWith("下载产物") || q.startsWith("取产物") || q.startsWith("下载apk产物")) {
            downloadLatestArtifact();
            return;
        }
        if (q.startsWith("产物") || q.startsWith("artifact") || q.startsWith("工件")) {
            artifactList();
            return;
        }
        if (q.startsWith("限额") || q.startsWith("rate") || q.startsWith("还能用几次")) {
            rateLimit();
            return;
        }
        if (q.startsWith("工作流") || q.startsWith("workflow") || q.startsWith("flows")) {
            workflowList();
            return;
        }
        if (q.startsWith("语言统计") || q.startsWith("语言分布")) {
            languages();
            return;
        }
        if (q.startsWith("贡献者")) {
            contributors();
            return;
        }
        if (q.startsWith("star列表")) {
            starredList();
            return;
        }
        if (q.startsWith("star仓库")) {
            setStar(true);
            return;
        }
        if (q.startsWith("取消star")) {
            setStar(false);
            return;
        }

        if (q.contains("帮助") || low.equals("help")) {
            bot("能做的事（都走官方接口，用你当前登录的账号）：\n"
                    + "· 我的仓库 —— 列出你的仓库\n"
                    + "· 构建状态（或「状态」）—— 成功率、最近 3 次的耗时/分支/提交/触发人\n"
                    + "· 日志 #234（或「报错」）—— 拉失败 job 的日志，挑报错行 + 自动诊断\n"
                    + "· 最近提交（或「提交」）—— 最近 10 条 commit\n"
                    + "· 议题列表 / 开议题 标题 / 通知\n"
                    + "· 搜索仓库 关键词（加「最热」按星数排）—— 星级/Fork/语言/最近更新/链接\n"
                    + "· 搜代码 关键词 / 搜用户 名字 / 搜话题 关键词\n"
                    + "· 话题 android —— 按 GitHub 话题找项目\n"
                    + "· 下载 1（或 下载 owner/repo）—— 直接下载最新 APK 到「迅流输出」\n"
                    + "· 百度 关键词 / 网搜 关键词 —— 国内直连网页搜索（百度，失败自动换必应）\n"
                    + "· star仓库 / 取消star\n"
                    + "· 触发编译 —— 在更新通道仓库跑一次 workflow\n"
                    + "· 有没有新版本 / 更新 —— 查官方 Release\n"
                    + "· 我是谁 —— 当前登录账号\n"
                    + "· 迅灵任务 —— 看 迅灵编码代理在做哪些活\n"
                    + "· 让迅灵修一下 xxx —— 建 issue 并指派迅灵，它自己开 PR\n"
                    + "· 迅灵进度 #12 —— 看这条任务的 PR 状态\n"
                    + "· 关闭 #12 —— 关掉这条任务\n"
                    + "· 列文件 / 列文件 app/src —— 看仓库目录\n"
                    + "· 看文件 路径 —— 读文件内容（前 2000 字）\n"
                    + "· 新建文件 路径 内容 —— 新建或覆盖文件\n"
                    + "· 删文件 路径 —— 删除仓库里的文件\n"
                    + "· 上传文件 / 上传文件 目录 —— 从手机选文件传到仓库\n"
                    + "· 仓库信息 / 仓库设置 —— 看私有性、星数、分支、你的权限\n"
                    + "· 改简介 xxx / 改官网 xxx / 改仓库名 xxx —— 改仓库设置\n"
                    + "· 设为私有 / 设为公开 / 归档 / 取消归档\n"
                    + "· 设话题 a,b,c —— 改仓库话题\n"
                    + "· 分支列表 / 删分支 名字\n"
                    + "· PR 列表 / 合并 #12\n"
                    + "· 版本列表 / 发版 v1.0.0 说明 —— 走 Releases\n"
                    + "· 取消运行 #234 / 重跑 #234 —— Actions 运行控制\n"
                    + "· 协作者 / 加协作者 用户名\n"
                    + "· 删仓库 —— 需要再说一句「确认删除仓库」\n"
                    + "· 新会话 —— 让后端重新建一个迅灵会话\n"
                    + "· 清屏 —— 清空聊天并重置会话");
            return;
        }
        if (q.contains("新会话") || q.contains("重开会话")) {
            sessionId = "";
            getSharedPreferences(PREF, MODE_PRIVATE).edit().remove("session_id").apply();
            bot("已开新会话，下一句后端会重新建 session。");
            return;
        }
        if (q.startsWith("仓库信息") || q.startsWith("仓库设置") || q.startsWith("仓库详情")) {
            repoInfo();
            return;
        }
        if (q.startsWith("改简介")) {
            patchRepo("description", argAfter(q, "改简介"));
            return;
        }
        if (q.startsWith("改官网")) {
            patchRepo("homepage", argAfter(q, "改官网"));
            return;
        }
        if (q.startsWith("改仓库名")) {
            patchRepo("name", argAfter(q, "改仓库名"));
            return;
        }
        if (q.contains("设为私有") || q.contains("设成私有")) {
            patchRepo("private", "true");
            return;
        }
        if (q.contains("设为公开") || q.contains("设成公开")) {
            patchRepo("private", "false");
            return;
        }
        if (q.contains("取消归档")) {
            patchRepo("archived", "false");
            return;
        }
        if (q.contains("归档仓库") || q.equals("归档")) {
            patchRepo("archived", "true");
            return;
        }
        if (q.startsWith("设话题") || q.startsWith("设置话题")) {
            setTopics(argAfter(q, q.startsWith("设话题") ? "设话题" : "设置话题"));
            return;
        }
        if (q.startsWith("分支列表")) {
            branches();
            return;
        }
        if (q.startsWith("删分支")) {
            deleteBranch(argAfter(q, "删分支"));
            return;
        }
        if (q.startsWith("PR列表") || q.startsWith("pr列表")) {
            pulls();
            return;
        }
        if (q.startsWith("合并")) {
            mergePull(firstNumber(q));
            return;
        }
        if (q.startsWith("版本列表") || q.startsWith("release列表")) {
            releases();
            return;
        }
        if (q.startsWith("发版")) {
            String rest = argAfter(q, "发版");
            int sp = rest.indexOf(' ');
            String tag = sp > 0 ? rest.substring(0, sp) : rest;
            String body = sp > 0 ? rest.substring(sp + 1) : "";
            createRelease(tag, body);
            return;
        }
        if (q.startsWith("取消运行")) {
            runAction(firstNumber(q), "cancel");
            return;
        }
        if (q.startsWith("重跑")) {
            runAction(firstNumber(q), "rerun-failed");
            return;
        }
        if (q.startsWith("协作者")) {
            collaborators();
            return;
        }
        if (q.startsWith("加协作者")) {
            addCollaborator(argAfter(q, "加协作者"));
            return;
        }
        if (q.startsWith("确认删除仓库")) {
            deleteRepoNow();
            return;
        }
        if (q.startsWith("删仓库")) {
            bot("⚠️ 这会永久删除仓库 " + (UpdateChecker.repo(this).isEmpty() ? "（还没选仓库）" : UpdateChecker.repo(this))
                    + "，不可恢复。\n真要删就再发一句「确认删除仓库」。");
            return;
        }
        if (q.contains("清屏")) {
            msgList.removeAllViews();
            clearHistory();
            sessionId = "";
            getSharedPreferences(PREF, MODE_PRIVATE).edit().remove("session_id").apply();
            bot("已清屏，聊天记录和会话上下文都清了。");
            return;
        }
        if (q.contains("我是谁") || q.contains("账号") || q.contains("登录")) {
            whoAmI();
            return;
        }
        if (q.contains("新版本") || q.contains("更新") || q.contains("release") || q.contains("版本")) {
            checkRelease();
            return;
        }
        if (q.startsWith("列文件") || low.equals("ls") || low.startsWith("ls ")) {
            String dir = q.replaceFirst("^(列文件|ls)", "").trim();
            listFiles(dir);
            return;
        }
        if (q.startsWith("看文件") || q.startsWith("读文件")) {
            String path = q.replaceFirst("^(看文件|读文件)", "").trim();
            if (path.isEmpty()) bot("要读哪个文件？说「看文件 app/build.gradle」。");
            else readFile(path);
            return;
        }
        if (q.startsWith("新建文件") || q.startsWith("保存文件")) {
            String rest = q.replaceFirst("^(新建文件|保存文件)", "").trim();
            int sp = rest.indexOf(' ');
            if (sp <= 0) {
                bot("格式：新建文件 路径 内容\n例如：新建文件 docs/readme.md 这是说明");
                return;
            }
            writeFile(rest.substring(0, sp).trim(), rest.substring(sp + 1));
            return;
        }
        if (q.startsWith("删文件") || q.startsWith("删除文件")) {
            String path = q.replaceFirst("^(删文件|删除文件)", "").trim();
            if (path.isEmpty()) bot("要删哪个文件？说「删文件 旧目录/a.txt」。");
            else removeRepoFile(path);
            return;
        }
        if (q.startsWith("上传文件")) {
            pendingDir = q.replaceFirst("^上传文件", "").trim();
            pickUpload();
            return;
        }
        if (low.startsWith("关闭")) {
            int n = firstNumber(q);
            if (n <= 0) bot("要关哪条？说「关闭 #12」。");
            else closeTask(n);
            return;
        }
        if (q.contains("copilot") || q.contains("机器人代理") || q.contains("编码代理")) {
            String rest = q.replaceFirst("(?i)copilot", "").replace("机器人代理", "")
                    .replace("编码代理", "").trim();
            if (rest.contains("进度") || rest.contains("状态")) {
                int n = firstNumber(rest);
                if (n > 0) taskDetail(n);
                else listCopilot();
                return;
            }
            if (rest.startsWith("让") || rest.startsWith("帮我") || rest.startsWith("修")
                    || rest.startsWith("改") || rest.startsWith("做") || rest.startsWith("写")) {
                copilotDo(rest);
                return;
            }
            if (rest.isEmpty() || rest.contains("任务") || rest.contains("列表")) {
                listCopilot();
                return;
            }
            copilotDo(rest);
            return;
        }
        if (q.contains("构建") || q.contains("编译") || q.contains("actions")) {
            if (q.contains("触发") || q.contains("重新") || q.contains("跑")) dispatchBuild();
            else buildState();
            return;
        }
        if (q.contains("仓库") || q.contains("repo")) {
            myRepos();
            return;
        }
        bot("没听懂这句。试试点「帮助」，或者直接说：我的仓库 / 构建状态 / 有没有新版本。");
    }

    private void whoAmI() {
        if (!GithubApi.hasToken(this)) {
            bot("现在没登录。去「GitHub」页登录，登录后我就能用你的账号调官方接口了。");
            return;
        }
        bot("正在用官方接口查当前账号…");
        GithubApi.profile(this, new GithubApi.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String err) {
                if (err != null || o == null) {
                    bot("查账号失败：" + (err == null ? "空结果" : err));
                    return;
                }
                bot("当前登录：" + o.login
                        + (TextUtils.isEmpty(o.name) ? "" : "（" + o.name + "）")
                        + "\n公开仓库 " + o.repos + " · 关注者 " + o.followers
                        + "\n接口：api.github.com（官方）");
            }
        });
    }

    private void myRepos() {
        if (!GithubApi.hasToken(this)) {
            bot("需要先登录 GitHub（官方 Token 只存在你手机上）。");
            return;
        }
        bot("正在拉你的仓库…");
        GithubApi.myReposFull(this, new GithubApi.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String err) {
                if (err != null) {
                    bot("拉取失败：" + err);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot("这个账号下还没有仓库。");
                    return;
                }
                StringBuilder sb = new StringBuilder("你的仓库（" + data.size() + " 个，显示前 8 个）：");
                for (int i = 0; i < data.size() && i < 8; i++) {
                    Repo r = data.get(i);
                    sb.append("\n· ").append(r.fullName).append(" ★").append(r.stars);
                }
                bot(sb.toString());
            }
        });
    }

    private void buildState() {
        final String repo = UpdateChecker.repo(this);
        if (TextUtils.isEmpty(repo)) {
            bot("还没设更新通道仓库。\n修法：对着「关于 → 系统更新」卡片长按，填 owner/repo（例如 bgz2730/888），"
                    + "之后我就能查它的 Actions、拉日志、重跑。");
            return;
        }
        bot("正在查 " + repo + " 的 Actions 运行记录…");
        GithubApi.runs(this, repo, new GithubApi.Callback<List<GithubApi.Run>>() {
            @Override
            public void onResult(List<GithubApi.Run> data, String err) {
                if (err != null) {
                    bot("查询失败：" + err + "\n可能原因：Token 过期、没有该仓库读权限，或仓库名填错。");
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot(repo + " 还没有 Actions 运行记录。\n"
                            + "要么这个仓库没配 workflow（看 .github/workflows/），要么还没跑过。发「触发编译」可以手动跑一次。");
                    return;
                }
                int ok = 0, fail = 0, running = 0;
                for (GithubApi.Run r : data) {
                    if ("completed".equals(r.status)) {
                        if ("success".equals(r.conclusion)) ok++;
                        else fail++;
                    } else running++;
                }
                StringBuilder sb = new StringBuilder();
                sb.append("📊 ").append(repo).append(" · Actions 概况\n");
                sb.append("最近 ").append(data.size()).append(" 次：成功 ").append(ok)
                        .append(" · 失败 ").append(fail).append(" · 进行中 ").append(running);
                GithubApi.Run top = data.get(0);
                sb.append("\n最近一次：").append(top.cn());
                long cost = minutesBetween(top.createdAt, top.updatedAt);
                if (cost > 0) sb.append("，耗时约 ").append(cost).append(" 分钟");
                if (!top.branch.isEmpty()) sb.append("，分支 ").append(top.branch);
                if (!top.actor.isEmpty()) sb.append("，由 ").append(top.actor).append(" 触发");
                sb.append("\n");

                int n = Math.min(3, data.size());
                for (int i = 0; i < n; i++) {
                    GithubApi.Run r = data.get(i);
                    sb.append("\n").append(i == 0 ? "①" : (i == 1 ? "②" : "③")).append(" ").append(r.cn());
                    if (r.attempt > 1) sb.append("（第 ").append(r.attempt).append(" 次尝试）");
                    sb.append("\n   #").append(r.id);
                    if (!r.title.isEmpty()) sb.append(" · ").append(r.title);
                    sb.append("\n   分支 ").append(r.branch.isEmpty() ? "?" : r.branch);
                    if (!r.event.isEmpty()) sb.append(" · 事件 ").append(r.event);
                    if (!r.actor.isEmpty()) sb.append(" · ").append(r.actor);
                    if (!r.sha.isEmpty()) sb.append("\n   提交 ").append(shortSha(r.sha));
                    if (!r.commitMsg.isEmpty()) sb.append(" “").append(clip(r.commitMsg, 40)).append("”");
                    long m = minutesBetween(r.createdAt, r.updatedAt);
                    sb.append("\n   时间 ").append(fmtTime(r.createdAt));
                    if (m > 0) sb.append(" · 耗时约 ").append(m).append(" 分钟");
                    if ("failure".equals(r.conclusion)) sb.append("\n   ⚠️ 失败了：发「日志 #").append(r.id).append("」看报错");
                    sb.append("\n   ").append(r.url);
                }
                if (data.size() > 3) sb.append("\n\n（只列最近 3 次，完整列表去 Actions 页）");
                sb.append("\n\n可用：日志 #id · 重跑 #id · 取消运行 #id · 触发编译");
                bot(sb.toString());
            }
        });
    }

    private String shortSha(String sha) {
        return sha == null ? "" : (sha.length() > 7 ? sha.substring(0, 7) : sha);
    }

    private String clip(String t, int max) {
        if (t == null) return "";
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    /** ISO 时间差，单位分钟；拿不到就返回 0。 */
    private static final java.text.SimpleDateFormat ISO;
    private static final java.text.SimpleDateFormat LOCAL;

    static {
        ISO = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        ISO.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        LOCAL = new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA);
        LOCAL.setTimeZone(java.util.TimeZone.getDefault());
    }

    private long minutesBetween(String from, String to) {
        try {
            long a, b;
            synchronized (ISO) {
                a = ISO.parse(from.substring(0, 19) + "Z").getTime();
                b = ISO.parse(to.substring(0, 19) + "Z").getTime();
            }
            long min = (b - a) / 60000L;
            return min < 0 ? 0 : min;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 转成本地时间「12-25 20:31」。 */
    private String fmtTime(String iso) {
        try {
            java.util.Date d;
            synchronized (ISO) {
                d = ISO.parse(iso.substring(0, 19) + "Z");
            }
            synchronized (LOCAL) {
                return LOCAL.format(d);
            }
        } catch (Exception e) {
            return iso;
        }
    }

    // ---------------------------------------------------------- 运行日志 / 报错诊断

    private void buildLog(final long runId) {
        final String repo = UpdateChecker.repo(this);
        if (TextUtils.isEmpty(repo)) {
            bot("先设更新通道仓库（关于 → 系统更新，长按填 owner/repo）。");
            return;
        }
        bot("正在拉 #" + runId + " 的 job 列表…");
        api("GET", "/repos/" + repo + "/actions/runs/" + runId + "/jobs?per_page=20", null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("取 job 失败：" + err);
                    return;
                }
                long jobId = 0;
                String jobName = "";
                String concl = "";
                int steps = 0;
                String failedStep = "";
                try {
                    org.json.JSONArray arr = new org.json.JSONObject(data).optJSONArray("jobs");
                    if (arr == null || arr.length() == 0) {
                        bot("这次运行还没有 job 记录。");
                        return;
                    }
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject j = arr.getJSONObject(i);
                        String cj = j.optString("conclusion");
                        if (jobId == 0 || "failure".equals(cj)) {
                            jobId = j.optLong("id");
                            jobName = j.optString("name");
                            concl = cj;
                            org.json.JSONArray st = j.optJSONArray("steps");
                            if (st != null) {
                                steps = st.length();
                                for (int k = 0; k < st.length(); k++) {
                                    org.json.JSONObject stp = st.getJSONObject(k);
                                    if ("failure".equals(stp.optString("conclusion"))) {
                                        failedStep = stp.optString("name");
                                        break;
                                    }
                                }
                            }
                        }
                        if ("failure".equals(cj)) break;
                    }
                } catch (Exception e) {
                    bot("解析 job 失败：" + e);
                    return;
                }
                StringBuilder head = new StringBuilder("🧾 #" + runId + " · " + jobName
                        + "（" + ("failure".equals(concl) ? "失败" : concl.isEmpty() ? "已完成" : concl) + "）");
                if (steps > 0) head.append("\n步骤 ").append(steps).append(" 个");
                if (!failedStep.isEmpty()) head.append("，卡在「").append(failedStep).append("」");
                bot(head.toString());
                if (jobId == 0) {
                    bot("没找到可读日志的 job。");
                    return;
                }
                bot("正在下载日志…");
                GithubApi.jobLog(BotActivity.this, repo, jobId, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String log, String e2) {
                        if (e2 != null || log == null) {
                            bot("拉日志失败：" + e2 + "\n（日志可能已过期，GitHub 只保留 90 天）");
                            return;
                        }
                        showLogTail(log);
                    }
                });
            }
        });
    }

    /** 只挑有用的：所有报错行 + 最后 25 行，再给自动诊断。 */
    private void showLogTail(String log) {
        String[] lines = log.split("\r?\n");
        java.util.List<String> errs = new java.util.ArrayList<>();
        for (String l : lines) {
            String low = l.toLowerCase();
            if (low.contains("error") || low.contains("failed") || low.contains("exception")
                    || low.contains("not found") || low.contains("could not")) {
                String t = l.trim();
                if (!t.isEmpty() && errs.size() < 12) errs.add(clip(t, 120));
            }
        }
        StringBuilder sb = new StringBuilder("📄 报错行（最多 12 条）：\n");
        if (errs.isEmpty()) sb.append("没抓到明显的 error 关键字，看下面的尾部日志。");
        else for (String e : errs) sb.append("· ").append(e).append("\n");

        int from = Math.max(0, lines.length - 25);
        sb.append("\n📄 尾部 25 行：");
        for (int i = from; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.isEmpty()) continue;
            sb.append("\n").append(clip(t, 110));
        }

        String diag = diagnose(log);
        if (diag != null) sb.append("\n\n🩺 自动诊断：").append(diag);
        bot(sb.toString());
    }

    /** 按关键词给中文原因 + 处理建议。 */
    private String diagnose(String log) {
        String l = log.toLowerCase();
        if (l.contains("sdk location not found") || l.contains("sdk.dir") || l.contains("local.properties"))
            return "缺 Android SDK 路径 → 需要在仓库里生成 local.properties，或改用本 App 的云端脚本（它会自动写）。";
        if (l.contains("failed to install the following android sdk packages") || l.contains("licence") || l.contains("licenses"))
            return "SDK 组件/许可没装 → 跑 sdkmanager --licenses 并补 platforms;android-33、build-tools。";
        if (l.contains("unsupported class file major version"))
            return "JDK 版本不匹配 → 换 JDK 11/17，或降 Gradle（8.x 需 17，7.6 用 11）。";
        if (l.contains("could not resolve") || l.contains("could not find") || l.contains("connect timed out"))
            return "依赖下载失败（多半网络） → 加阿里云镜像 init-script 或重试。";
        if (l.contains("permission denied") || l.contains("resource not accessible by integration"))
            return "Token/工作流权限不足 → 在 workflow 里加 permissions: contents: write。";
        if (l.contains("no such file or directory") && l.contains("gradlew"))
            return "源码包少了 gradle wrapper → 传完整工程（含 gradle/wrapper 与 gradlew）。";
        if (l.contains("execution failed for task"))
            return "某个 Gradle 任务失败，看上面 error 行定位到具体 task。";
        return null;
    }

    private void dispatchBuild() {
        final String repo = UpdateChecker.repo(this);
        if (TextUtils.isEmpty(repo)) {
            bot("先设更新通道仓库（长按「关于 → 系统更新」），我才能在它上面触发编译。");
            return;
        }
        if (!GithubApi.hasToken(this)) {
            bot("需要先登录 GitHub。");
            return;
        }
        bot("正在触发 " + repo + " 的 build-apk.yml …");
        GithubApi.dispatch(this, repo, "build-apk.yml", new GithubApi.Callback<String>() {
            @Override
            public void onResult(String ok, String err) {
                bot(err == null ? "✓ " + ok + "\n等我 20 秒后再问「构建状态」就能看到进度。"
                        : "触发失败：" + err + "\n（Token 需要 workflow 权限）");
            }
        });
    }

    private void listFiles(final String dir) {
        withRepo(new Runnable() {
            @Override
            public void run() {
                doListFiles(dir);
            }
        });
    }

    private void doListFiles(String dir) {
        final String repo = UpdateChecker.repo(this);
        bot("正在列 " + repo + (dir.isEmpty() ? " 根目录" : "/" + dir) + " …");
        GithubApi.listContents(this, repo, dir, new GithubApi.Callback<List<GithubApi.GhFile>>() {
            @Override
            public void onResult(List<GithubApi.GhFile> data, String err) {
                if (err != null) {
                    bot("列目录失败：" + err);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot("这个目录是空的。");
                    return;
                }
                StringBuilder sb = new StringBuilder("共 " + data.size() + " 项：");
                for (int i = 0; i < data.size() && i < 25; i++) {
                    GithubApi.GhFile f = data.get(i);
                    sb.append("\n").append(f.dir ? "📁 " : "📄 ").append(f.path.isEmpty() ? f.name : f.path);
                    if (!f.dir) sb.append(" · ").append(Fmt.size(f.size));
                }
                if (data.size() > 25) sb.append("\n（只显示前 25 项）");
                bot(sb.toString());
            }
        });
    }

    private void readFile(final String path) {
        withRepo(new Runnable() {
            @Override
            public void run() {
                doReadFile(path);
            }
        });
    }

    private void doReadFile(String path) {
        final String repo = UpdateChecker.repo(this);
        bot("正在读 " + path + " …");
        GithubApi.readFile(this, repo, path, new GithubApi.Callback<GithubApi.FileText>() {
            @Override
            public void onResult(GithubApi.FileText ft, String err) {
                if (err != null || ft == null) {
                    bot("读取失败：" + err);
                    return;
                }
                String t = ft.text == null ? "" : ft.text;
                if (t.length() > 2000) t = t.substring(0, 2000) + "\n…（共 " + ft.size + " 字节，只显示前 2000 字）";
                bot("📄 " + path + "\n" + t);
            }
        });
    }

    private void writeFile(final String path, final String content) {
        withRepo(new Runnable() {
            @Override
            public void run() {
                doWriteFile(path, content);
            }
        });
    }

    private void doWriteFile(String path, String content) {
        final String repo = UpdateChecker.repo(this);
        bot("正在写入 " + path + " …");
        GithubApi.putText(this, repo, path, content, "bot: update " + path,
                new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String ok, String err) {
                        bot(err == null ? "✓ " + ok : "写入失败：" + err);
                    }
                });
    }

    private void removeRepoFile(final String path) {
        withRepo(new Runnable() {
            @Override
            public void run() {
                doRemoveRepoFile(path);
            }
        });
    }

    private void doRemoveRepoFile(String path) {
        final String repo = UpdateChecker.repo(this);
        bot("正在取 " + path + " 的 sha 以便删除…");
        GithubApi.readFile(this, repo, path, new GithubApi.Callback<GithubApi.FileText>() {
            @Override
            public void onResult(final GithubApi.FileText ft, String err) {
                if (err != null || ft == null || TextUtils.isEmpty(ft.sha)) {
                    bot("找不到这个文件：" + (err == null ? path : err));
                    return;
                }
                GithubApi.deleteFile(BotActivity.this, repo, path, ft.sha, "bot: delete " + path,
                        new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String err2) {
                                bot(err2 == null ? "✓ " + ok : "删除失败：" + err2);
                            }
                        });
            }
        });
    }

    private void pickUpload() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_UPLOAD);
        } catch (Exception e) {
            bot("没有可用的文件选择器。");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_UPLOAD || res != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData();
        withRepo(new Runnable() {
            @Override
            public void run() {
                doUpload(uri);
            }
        });
    }

    private void doUpload(android.net.Uri uri) {
        final String repo = UpdateChecker.repo(this);
        if (TextUtils.isEmpty(repo) || !GithubApi.hasToken(this)) {
            bot("上传前得先登录并设置仓库。");
            return;
        }
        String name = uri.getLastPathSegment() == null ? "upload.bin" : uri.getLastPathSegment();
        if (name.contains("/")) name = name.substring(name.lastIndexOf('/') + 1);
        final String path = pendingDir.isEmpty() ? name
                : (pendingDir.endsWith("/") ? pendingDir + name : pendingDir + "/" + name);
        bot("正在上传 " + name + " → " + path + " …");
        final String finalName = name;
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] bytes = null;
                String err = null;
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(uri);
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                    in.close();
                    bytes = bo.toByteArray();
                } catch (Exception e) {
                    err = e.toString();
                }
                if (bytes == null || bytes.length == 0) {
                    final String e2 = err == null ? "读不到文件内容" : err;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            bot("上传失败：" + e2);
                        }
                    });
                    return;
                }
                final byte[] fb = bytes;
                GithubApi.putFile(BotActivity.this, repo, path, fb, "bot: upload " + finalName,
                        new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String e3) {
                                bot(e3 == null ? "✓ " + ok : "上传失败：" + e3);
                            }
                        });
            }
        }).start();
    }

    // ---------------------------------------------------------- 提交 / 议题 / 通知 / 搜索

    private void commits() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/commits?per_page=10", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查提交失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            StringBuilder sb = new StringBuilder("🕘 " + repo + " 最近提交：");
                            for (int i = 0; i < arr.length(); i++) {
                                org.json.JSONObject o = arr.getJSONObject(i);
                                String sha = o.optString("sha");
                                org.json.JSONObject cm = o.optJSONObject("commit");
                                String msg = cm == null ? "" : cm.optString("message", "");
                                int nl = msg.indexOf('\n');
                                if (nl > 0) msg = msg.substring(0, nl);
                                String who = cm == null ? "" : (cm.optJSONObject("author") == null
                                        ? "" : cm.optJSONObject("author").optString("name"));
                                String when = cm == null ? "" : (cm.optJSONObject("author") == null
                                        ? "" : cm.optJSONObject("author").optString("date"));
                                sb.append("\n· ").append(shortSha(sha)).append(" ").append(clip(msg, 50));
                                sb.append("\n  ").append(who);
                                if (!when.isEmpty()) sb.append(" · ").append(fmtTime(when));
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void openIssue(final String title) {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                try {
                    org.json.JSONObject b = new org.json.JSONObject();
                    b.put("title", title);
                    b.put("body", "由迅灵（XunLing）创建");
                    api("POST", "/repos/" + repo + "/issues", b, new Done() {
                        @Override
                        public void ok(String data, String err) {
                            if (err != null) {
                                bot("开议题失败：" + err);
                                return;
                            }
                            try {
                                org.json.JSONObject o = new org.json.JSONObject(data);
                                bot("✓ 已开议题 #" + o.optInt("number") + "：" + title);
                            } catch (Exception e) {
                                bot("✓ 议题已创建");
                            }
                        }
                    });
                } catch (Exception e) {
                    bot("参数有误：" + e);
                }
            }
        });
    }

    private void issues() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/issues?state=open&per_page=15", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查议题失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            if (arr.length() == 0) {
                                bot("没有打开的议题。要开就说「开议题 标题」。");
                                return;
                            }
                            StringBuilder sb = new StringBuilder("📋 打开的议题（" + arr.length() + "）：");
                            for (int i = 0; i < arr.length(); i++) {
                                org.json.JSONObject o = arr.getJSONObject(i);
                                if (o.has("pull_request")) continue;   // issue 接口会把 PR 也算进来
                                sb.append("\n#").append(o.optInt("number")).append(" ")
                                        .append(clip(o.optString("title"), 45))
                                        .append(" · ").append(o.optInt("comments")).append(" 条评论");
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void notifications() {
        bot("正在取通知…");
        api("GET", "/notifications?per_page=10", null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("取通知失败：" + err + "\n（Token 需要 notifications 权限）");
                    return;
                }
                try {
                    org.json.JSONArray arr = new org.json.JSONArray(data);
                    if (arr.length() == 0) {
                        bot("没有未读通知，清爽。");
                        return;
                    }
                    StringBuilder sb = new StringBuilder("🔔 未读通知（" + arr.length() + "）：");
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject o = arr.getJSONObject(i);
                        org.json.JSONObject sub = o.optJSONObject("subject");
                        sb.append("\n· [").append(o.optString("reason")).append("] ")
                                .append(sub == null ? "" : clip(sub.optString("title"), 50))
                                .append("\n  ").append(o.optJSONObject("repository") == null ? ""
                                : o.optJSONObject("repository").optString("full_name"));
                    }
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析失败：" + e);
                }
            }
        });
    }

    /** 和首页/搜索页的「网络搜索」同一套：GitHub 搜索接口，按星数排，取 50 条再挑前面的。 */
    private void searchRepos(String kw) {
        if (TextUtils.isEmpty(kw)) {
            bot("格式：搜索仓库 关键词（跟首页搜索框是同一个数据源，按星数排）\n"
                    + "例如：搜索仓库 安卓下载器 / 搜仓库 magisk\n"
                    + "另外还有：搜代码 关键词 / 搜用户 名字 / 搜话题 关键词");
            return;
        }
        final String clean = kw.replace("最热", "").replace("热门", "").trim();
        bot("正在 GitHub 网络搜索「" + (clean.isEmpty() ? kw : clean) + "」，按星数排列…");
        GithubClient.search(clean.isEmpty() ? kw : clean, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (error != null) {
                    String low = error == null ? "" : error.toLowerCase();
                    if (low.contains("rate limit") || low.contains("403")) {
                        bot("GitHub 搜索限流了（未登录时每分钟只有 10 次），等 1 分钟再搜，或在设置里确认 Token 有效。");
                    } else {
                        bot("搜索失败：" + error + "\n再发一次同样的指令可重试。");
                    }
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot("没搜到相关资源，换个关键词试试（英文命中率更高，比如 downloader、magisk）。");
                    return;
                }
                lastRepos.clear();
                lastRepos.addAll(data);
                int n = Math.min(10, data.size());
                StringBuilder sb = new StringBuilder("🔍 网络搜索命中 " + data.size() + " 条（按 ★ 排），前 " + n + " 条：");
                for (int i = 0; i < n; i++) {
                    Repo r = data.get(i);
                    sb.append("\n\n").append(i + 1).append(". ").append(r.fullName);
                    sb.append("\n   ★ ").append(Fmt.count(r.stars)).append(" · Fork ").append(Fmt.count(r.forks));
                    if (!r.category.isEmpty()) sb.append(" · ").append(r.category);
                    if (!r.desc.isEmpty()) sb.append("\n   ").append(clip(r.desc, 70));
                    sb.append("\n   https://github.com/").append(r.fullName);
                }
                if (data.size() > n) sb.append("\n\n（还有 ").append(data.size() - n).append(" 条，去掉关键词里的限制词能翻到更多）");
                sb.append("\n\n直接说「下载 1」就能下第 1 个的最新 APK；「下载 owner/repo」也可以。");
                bot(sb.toString());
            }
        });
    }

    // ---------------------------------------------------------- 直接下载

    /** 「下载 1」取上次搜索的第 1 条；「下载 owner/repo」直接指定仓库。 */
    private void downloadCmd(String arg) {
        if (TextUtils.isEmpty(arg)) {
            if (lastRepos.isEmpty()) {
                bot("先说「搜索仓库 关键词」或「话题 android」，我再帮你下。\n也可以直接：「下载 owner/repo」。");
                return;
            }
            bot("要下第几个？发「下载 1」这样（刚才搜到 " + lastRepos.size() + " 条）。");
            return;
        }
        Repo r = null;
        if (arg.matches("\\d+")) {
            int i = Integer.parseInt(arg);
            if (i < 1 || i > lastRepos.size()) {
                bot("序号超出范围，刚才只有 " + lastRepos.size() + " 条。");
                return;
            }
            r = lastRepos.get(i - 1);
        } else if (arg.contains("/")) {
            r = Repo.of(arg.trim(), "");
        } else {
            // 名字不全就当成关键词再搜一次，取第一条
            bot("「" + arg + "」不是 owner/repo 格式，先搜一下再下第一条…");
            GithubClient.search(arg, new GithubClient.Callback<List<Repo>>() {
                @Override
                public void onResult(List<Repo> data, String error) {
                    if (error != null || data == null || data.isEmpty()) {
                        bot("没搜到可下载的仓库：" + (error == null ? "无结果" : error)
                                + "\n换个说法，或者直接给 owner/repo。");
                        return;
                    }
                    doDownload(data.get(0));
                }
            });
            return;
        }
        doDownload(r);
    }

    private void doDownload(final Repo r) {
        bot("正在查 " + r.fullName + " 的最新版本…");
        GithubClient.releases(r, new GithubClient.Callback<List<Release>>() {
            @Override
            public void onResult(List<Release> data, String error) {
                if (error != null) {
                    bot("查版本失败：" + error);
                    return;
                }
                Asset best = null;
                Release rel = null;
                if (data != null) {
                    for (Release x : data) {
                        for (Asset a : x.assets) {
                            if (best == null || a.rank() < best.rank()) {
                                best = a;
                                rel = x;
                            }
                            if ("APK".equals(a.kind())) break;
                        }
                        if (best != null && "APK".equals(best.kind())) break;
                    }
                }
                if (best == null) {
                    bot("这个仓库没有可下载的 Release 文件。\n"
                            + "它是纯源码项目：可以说「下载源码 " + r.fullName + "」拿源码 zip，"
                            + "想变成 APK 就把源码包传到「GitHub 上传」页走云端编译。");
                    return;
                }
                Task t = DownloadEngine.get(BotActivity.this).addTask(best.url);
                if (t == null) {
                    bot("加入下载失败，链接可能不被支持：" + best.url);
                    return;
                }
                bot("✓ 已开始下载：" + best.name + "\n"
                        + "类型 " + best.kind() + " · 大小 " + Fmt.size(best.size) + "\n"
                        + "版本 " + (rel == null ? "" : rel.tag) + " · 来自 " + r.fullName + "\n"
                        + "存到：" + t.path
                        + "\n进度和安装去「下载任务」页看。");
            }
        });
    }

    /** 下源码 zip：先问默认分支，再拼 GitHub 归档直链。 */
    private void downloadSource(String arg) {
        final String full;
        if (TextUtils.isEmpty(arg)) {
            if (lastRepos.isEmpty()) {
                bot("格式：下载源码 owner/repo（或先搜一次再说「下载源码 1」）");
                return;
            }
            full = lastRepos.get(0).fullName;
        } else if (arg.matches("\\d+")) {
            int i = Integer.parseInt(arg);
            if (i < 1 || i > lastRepos.size()) {
                bot("序号超出范围。");
                return;
            }
            full = lastRepos.get(i - 1).fullName;
        } else {
            full = arg.trim();
        }
        bot("正在取 " + full + " 的默认分支…");
        GithubApi.defaultBranchName(full, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String branch, String err) {
                final String b = (err != null || branch == null || branch.isEmpty()) ? "main" : branch;
                String url = "https://github.com/" + full + "/archive/refs/heads/" + b + ".zip";
                Task t = DownloadEngine.get(BotActivity.this).addTask(url);
                if (t == null) {
                    bot("加入下载失败：" + url);
                    return;
                }
                bot("✓ 已开始下源码：" + full + "（" + b + "）\n存到：" + t.path
                        + "\n下完可以在「GitHub 上传」页选源码包直接编译成 APK。");
            }
        });
    }

    // ---------------------------------------------------------- 话题

    /** 「话题 android」= 按 GitHub topic 找一批高星项目。 */
    private void topicRepos(String topic) {
        if (TextUtils.isEmpty(topic)) {
            bot("格式：话题 android\n常用话题：android、magisk、xposed、downloader、termux、f-droid、"
                    + "apk、root、kotlin、compose");
            return;
        }
        final String t = topic.replace("#", "").trim();
        bot("正在找 GitHub 话题「" + t + "」下的项目…");
        GithubClient.search("topic:" + t + " stars:>30", new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (error != null) {
                    bot("按话题搜失败：" + error + "\n（限流时等 1 分钟；英文话题命中更好）");
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot("话题「" + t + "」下没找到项目，确认下拼写（GitHub 话题都是英文小写短横线）。");
                    return;
                }
                lastRepos.clear();
                lastRepos.addAll(data);
                int n = Math.min(10, data.size());
                StringBuilder sb = new StringBuilder("🏷 话题 " + t + " 下的项目（按 ★ 排，前 " + n + "）：");
                for (int i = 0; i < n; i++) {
                    Repo r = data.get(i);
                    sb.append("\n\n").append(i + 1).append(". ").append(r.fullName)
                            .append(" ★").append(Fmt.count(r.stars));
                    if (!r.category.isEmpty()) sb.append(" · ").append(r.category);
                    if (!r.desc.isEmpty()) sb.append("\n   ").append(clip(r.desc, 70));
                }
                sb.append("\n\n说「下载 1」直接下第 1 个的 APK。");
                bot(sb.toString());
            }
        });
    }

    // ---------------------------------------------------------- 国内网页搜索（百度 / 必应）

    private void webSearch(String kw) {
        if (TextUtils.isEmpty(kw)) {
            bot("格式：百度 关键词 / 网搜 关键词\n例如「百度 github 安卓下载器」——走国内可直连的百度，"
                    + "拿不到结果会自动换必应中国。");
            return;
        }
        bot("正在用百度搜「" + kw + "」…");
        WebSearch.search(kw, new WebSearch.Cb() {
            @Override
            public void onResult(java.util.List<WebSearch.Item> items, String source, String error) {
                if (items == null || items.isEmpty()) {
                    bot("网页搜索没拿到结果：" + (error == null ? "几个引擎都没给结果" : error)
                            + "\n已依次试过 百度移动版 → 百度 → 必应 → 搜狗 → 360。\n"
                            + "我改用 GitHub 接口再帮你搜一遍…");
                    searchRepos(kw);
                    return;
                }
                StringBuilder sb = new StringBuilder("🌐 " + source + " 结果（" + items.size() + " 条）：");
                int i = 0;
                for (WebSearch.Item it : items) {
                    i++;
                    sb.append("\n\n").append(i).append(". ").append(clip(it.title, 60));
                    if (!it.snippet.isEmpty()) sb.append("\n   ").append(clip(it.snippet, 90));
                    if (!it.url.isEmpty()) sb.append("\n   ").append(clip(it.url, 80));
                }
                bot(sb.toString());
            }
        });
    }

    /** 全站代码搜索（需要 Token 有代码搜索权限，部分账号会被限制）。 */
    private void searchCode(String kw) {
        if (TextUtils.isEmpty(kw)) {
            bot("格式：搜代码 关键词（可以写「搜代码 repo:owner/name 关键字」限定仓库）");
            return;
        }
        bot("正在搜代码：" + kw + " …");
        api("GET", "/search/code?per_page=8&q=" + android.net.Uri.encode(kw), null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("代码搜索失败：" + err + "\n常见原因：Token 没有 code search 权限，或 GitHub 对该账号限制了代码搜索。");
                    return;
                }
                try {
                    org.json.JSONObject o = new org.json.JSONObject(data);
                    org.json.JSONArray arr = o.optJSONArray("items");
                    if (arr == null || arr.length() == 0) {
                        bot("没搜到匹配的代码。");
                        return;
                    }
                    StringBuilder sb = new StringBuilder("🔍 共 " + o.optInt("total_count") + " 处匹配：");
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject it = arr.getJSONObject(i);
                        org.json.JSONObject repo = it.optJSONObject("repository");
                        sb.append("\n· ").append(repo == null ? "" : repo.optString("full_name"))
                                .append(" → ").append(it.optString("path"));
                        sb.append("\n  ").append(it.optString("html_url"));
                    }
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析失败：" + e);
                }
            }
        });
    }

    private void searchUsers(String kw) {
        if (TextUtils.isEmpty(kw)) {
            bot("格式：搜用户 名字");
            return;
        }
        bot("正在搜用户：" + kw + " …");
        api("GET", "/search/users?per_page=8&q=" + android.net.Uri.encode(kw), null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("搜用户失败：" + err);
                    return;
                }
                try {
                    org.json.JSONObject o = new org.json.JSONObject(data);
                    org.json.JSONArray arr = o.optJSONArray("items");
                    if (arr == null || arr.length() == 0) {
                        bot("没搜到用户。");
                        return;
                    }
                    StringBuilder sb = new StringBuilder("👤 共 " + o.optInt("total_count") + " 个用户：");
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject it = arr.getJSONObject(i);
                        sb.append("\n· ").append(it.optString("login"))
                                .append("\n  ").append(it.optString("html_url"));
                    }
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析失败：" + e);
                }
            }
        });
    }

    private void searchTopics(String kw) {
        if (TextUtils.isEmpty(kw)) {
            bot("格式：搜话题 android");
            return;
        }
        bot("正在搜话题：" + kw + " …");
        api("GET", "/search/topics?per_page=8&q=" + android.net.Uri.encode(kw), null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("搜话题失败：" + err);
                    return;
                }
                try {
                    org.json.JSONObject o = new org.json.JSONObject(data);
                    org.json.JSONArray arr = o.optJSONArray("items");
                    if (arr == null || arr.length() == 0) {
                        bot("没搜到话题。");
                        return;
                    }
                    StringBuilder sb = new StringBuilder("🏷 相关话题：");
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject it = arr.getJSONObject(i);
                        sb.append("\n· ").append(it.optString("name"));
                        String d = it.optString("short_description", "");
                        if (!d.isEmpty()) sb.append(" —— ").append(clip(d, 50));
                    }
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析失败：" + e);
                }
            }
        });
    }

    /** Token 权限 + 当前仓库是否 admin，一次说清“我到底能改什么”。 */
    private void myPermissions() {
        bot("正在查 Token 权限…");
        GithubApi.scopes(this, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String data, String error) {
                if (error != null) {
                    bot("读权限失败：" + error);
                    return;
                }
                int i = data == null ? -1 : data.indexOf('|');
                String login = i >= 0 ? data.substring(0, i) : data;
                String scopes = i >= 0 ? data.substring(i + 1) : "";
                final StringBuilder sb = new StringBuilder("🔑 账号 ").append(login);
                if (scopes.trim().isEmpty()) {
                    sb.append("\n这是 fine-grained Token：权限按仓库单独授予，"
                            + "要改设置请确认 Administration = Read and write。");
                } else {
                    sb.append("\nToken scope：").append(scopes);
                    sb.append("\n· repo ").append(scopes.contains("repo") ? "✅ 可读写仓库" : "❌ 缺，无法建/删/改");
                    sb.append("\n· workflow ").append(scopes.contains("workflow") ? "✅ 可改 Actions" : "⚠️ 缺，改 workflow 会 403");
                    sb.append("\n· delete_repo ").append(scopes.contains("delete_repo") ? "✅ 可删仓库" : "— 未授予（安全）");
                    sb.append("\n· read:user ").append(scopes.contains("read:user") ? "✅" : "⚠️ 缺，部分资料读不到");
                }
                bot(sb.toString());
                final String repo = UpdateChecker.repo(BotActivity.this);
                if (TextUtils.isEmpty(repo)) return;
                api("GET", "/repos/" + repo, null, new Done() {
                    @Override
                    public void ok(String d2, String e2) {
                        if (e2 != null) {
                            bot("仓库权限：" + e2);
                            return;
                        }
                        try {
                            org.json.JSONObject o = new org.json.JSONObject(d2);
                            org.json.JSONObject p = o.optJSONObject("permissions");
                            StringBuilder s2 = new StringBuilder("📦 ").append(repo).append(" 里你的身份：");
                            if (p == null) s2.append("未知");
                            else if (p.optBoolean("admin")) s2.append("admin（可改设置、删仓库、管协作者）");
                            else if (p.optBoolean("maintain")) s2.append("maintain（可管议题/PR，不能改设置）");
                            else if (p.optBoolean("push")) s2.append("write（可提交代码、发 Release）");
                            else s2.append("read（只读）");
                            bot(s2.toString());
                        } catch (Exception e3) {
                            bot("解析失败：" + e3);
                        }
                    }
                });
            }
        });
    }

    /** 本地解包/编译产物总览：APK、日志、报错、反编译源码各有几个。 */
    private void outputState() {
        StringBuilder sb = new StringBuilder("📂 迅流输出总览");
        String[][] dirs = {
                {"APK 产物", "apk"}, {"编译日志", "log"}, {"报错记录", "err"}, {"解包源码", "src"}
        };
        for (String[] d : dirs) {
            File f;
            if ("apk".equals(d[1])) f = OutDir.apkDir(this);
            else if ("log".equals(d[1])) f = OutDir.logDir(this);
            else if ("err".equals(d[1])) f = OutDir.errDir(this);
            else f = OutDir.srcDir(this);
            File[] fs = f == null ? null : f.listFiles();
            int n = fs == null ? 0 : fs.length;
            sb.append("\n· ").append(d[0]).append("：").append(n).append(" 项");
            if (n > 0) {
                File newest = null;
                for (File x : fs) if (newest == null || x.lastModified() > newest.lastModified()) newest = x;
                if (newest != null) {
                    sb.append("\n   最新 ").append(newest.getName());
                    if (newest.isFile()) sb.append(" · ").append(Fmt.size(newest.length()));
                }
            }
        }
        sb.append("\n\n根目录：").append(OutDir.root(this).getAbsolutePath());
        sb.append("\n云端状态看「构建状态」，失败原因看「日志」。");
        bot(sb.toString());
    }

    /** 官方接口限额：核心/搜索各剩多少次，排查 403 的第一步。 */
    private void rateLimit() {
        api("GET", "/rate_limit", null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("读限额失败：" + err);
                    return;
                }
                try {
                    org.json.JSONObject res = new org.json.JSONObject(data).optJSONObject("resources");
                    StringBuilder sb = new StringBuilder("⏱ GitHub 接口限额（按小时重置）");
                    String[][] order = {{"core", "核心接口"}, {"search", "搜索"}, {"graphql", "GraphQL"}};
                    for (String[] o : order) {
                        org.json.JSONObject r = res == null ? null : res.optJSONObject(o[0]);
                        if (r == null) continue;
                        long remain = r.optLong("remaining"), limit = r.optLong("limit");
                        long reset = r.optLong("reset");
                        sb.append("\n\n· ").append(o[1]).append("：剩 ").append(remain).append(" / ").append(limit);
                        if (reset > 0) {
                            long min = (reset * 1000L - System.currentTimeMillis()) / 60000L;
                            if (min > 0) sb.append("（约 ").append(min).append(" 分钟后重置）");
                        }
                    }
                    sb.append("\n\n核心接口用光会返回 403，搜索接口用光只影响「搜仓库/搜代码」。");
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析限额失败：" + e);
                }
            }
        });
    }

    /** 工作流列表：仓库里有哪些 Actions 流水线、是否停用。 */
    private void workflowList() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                bot("正在读 " + repo + " 的 Actions 工作流…");
                api("GET", "/repos/" + repo + "/actions/workflows", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("读工作流失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONObject o = new org.json.JSONObject(data);
                            org.json.JSONArray arr = o.optJSONArray("workflows");
                            int total = o.optInt("total_count", 0);
                            StringBuilder sb = new StringBuilder("⚙️ 工作流 · ").append(repo)
                                    .append("\n共 ").append(total).append(" 条");
                            if (arr == null || arr.length() == 0) {
                                sb.append("\n\n仓库里还没有 Actions 工作流。\n在「GitHub 上传」里点生成编译工作流，或直接发「触发编译」，"
                                        + "App 会帮你写 build_apk.yml。");
                                bot(sb.toString());
                                return;
                            }
                            int n = Math.min(arr.length(), 8);
                            for (int i = 0; i < n; i++) {
                                org.json.JSONObject w = arr.getJSONObject(i);
                                String state = w.optString("state", "active");
                                sb.append("\n\n").append(i + 1).append(". ").append(w.optString("name"))
                                        .append("\n   ").append("active".equals(state) ? "🟢 启用中" : "⚪ " + state)
                                        .append(" · id ").append(w.optLong("id"))
                                        .append("\n   ").append(w.optString("path"));
                            }
                            sb.append("\n\n发「日志」看最近一次运行，发「产物」看构建出来的文件。");
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析工作流失败：" + e);
                        }
                    }
                });
            }
        });
    }

    /** 产物列表：优先看最近一次运行的产物，没有运行记录就看仓库全部产物。 */
    private void artifactList() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                bot("正在找 " + repo + " 的构建产物…");
                GithubApi.runs(BotActivity.this, repo, new GithubApi.Callback<List<GithubApi.Run>>() {
                    @Override
                    public void onResult(List<GithubApi.Run> d, String e) {
                        if (e != null || d == null || d.isEmpty()) {
                            repoArtifacts(repo);
                            return;
                        }
                        final GithubApi.Run run = d.get(0);
                        GithubApi.artifacts(BotActivity.this, repo, run.id,
                                new GithubApi.Callback<List<GithubApi.Artifact>>() {
                                    @Override
                                    public void onResult(List<GithubApi.Artifact> list, String err) {
                                        if (err != null || list == null || list.isEmpty()) {
                                            repoArtifacts(repo);
                                            return;
                                        }
                                        StringBuilder sb = new StringBuilder("📦 产物 · 最近一次运行 #")
                                                .append(run.id);
                                        sb.append("\n分支 ").append(run.branch)
                                                .append(" · ").append("success".equals(run.conclusion) ? "✅ 成功" : "❌ " + run.cn())
                                                .append(" · ").append(fmtTime(run.updatedAt));
                                        for (GithubApi.Artifact a : list) {
                                            sb.append("\n\n· ").append(a.name)
                                                    .append("\n   ").append(Fmt.size(a.size))
                                                    .append(a.expired ? " · ⚠️ 已过期（默认保留 90 天）" : " · 可下载")
                                                    .append("\n   id ").append(a.id);
                                        }
                                        sb.append("\n\n发「下载产物」直接把最新的 zip 落到手机里（含 apk 和 build.log）。");
                                        bot(sb.toString());
                                    }
                                });
                    }
                });
            }
        });
    }

    private void repoArtifacts(final String repo) {
        api("GET", "/repos/" + repo + "/actions/artifacts?per_page=10", null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("读产物失败：" + err);
                    return;
                }
                try {
                    org.json.JSONObject o = new org.json.JSONObject(data);
                    org.json.JSONArray arr = o.optJSONArray("artifacts");
                    int total = o.optInt("total_count", 0);
                    if (arr == null || arr.length() == 0) {
                        bot("📦 " + repo + " 还没有任何产物。\n先发「触发编译」，编完再发「产物」。");
                        return;
                    }
                    StringBuilder sb = new StringBuilder("📦 仓库产物 · ").append(repo)
                            .append("\n共 ").append(total).append(" 个，下面是最新 ")
                            .append(Math.min(arr.length(), 6)).append(" 个");
                    int n = Math.min(arr.length(), 6);
                    for (int i = 0; i < n; i++) {
                        org.json.JSONObject a = arr.getJSONObject(i);
                        sb.append("\n\n· ").append(a.optString("name"))
                                .append("\n   ").append(Fmt.size(a.optLong("size_in_bytes")))
                                .append(a.optBoolean("expired") ? " · 已过期" : " · 可下载")
                                .append("\n   运行 #").append(a.optLong("workflow_run", 0) == 0 ? "-"
                                        : String.valueOf(a.optJSONObject("workflow_run") == null ? "-"
                                        : a.optJSONObject("workflow_run").optLong("id")))
                                .append(" · ").append(fmtTime(a.optString("created_at")));
                    }
                    sb.append("\n\n发「下载产物」拿最新的那个。");
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析产物失败：" + e);
                }
            }
        });
    }

    /** 下载最新产物 zip 到手机，并说明里面是什么。 */
    private void downloadLatestArtifact() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                bot("正在取最新产物…");
                GithubApi.runs(BotActivity.this, repo, new GithubApi.Callback<List<GithubApi.Run>>() {
                    @Override
                    public void onResult(List<GithubApi.Run> d, String e) {
                        if (e != null || d == null || d.isEmpty()) {
                            bot("取不到运行记录：" + (e == null ? "仓库还没有跑过 Actions" : e));
                            return;
                        }
                        final GithubApi.Run run = d.get(0);
                        GithubApi.artifacts(BotActivity.this, repo, run.id,
                                new GithubApi.Callback<List<GithubApi.Artifact>>() {
                                    @Override
                                    public void onResult(List<GithubApi.Artifact> list, String err) {
                                        if (err != null || list == null || list.isEmpty()) {
                                            bot("这次运行没有产物：" + (err == null ? "可能构建失败了" : err)
                                                    + "\n发「日志」看失败原因。");
                                            return;
                                        }
                                        GithubApi.Artifact pick = list.get(0);
                                        final String name = pick.name + "-" + run.id + ".zip";
                                        bot("找到 " + pick.name + "（" + Fmt.size(pick.size) + "），开始下载…");
                                        GithubApi.downloadArtifact(BotActivity.this, repo, pick.id,
                                                new GithubApi.Callback<byte[]>() {
                                                    @Override
                                                    public void onResult(byte[] bytes, String error) {
                                                        if (error != null || bytes == null) {
                                                            bot("下载产物失败：" + error);
                                                            return;
                                                        }
                                                        try {
                                                            File dir = OutDir.apkDir(BotActivity.this);
                                                            if (dir != null && !dir.exists()) dir.mkdirs();
                                                            File out = new File(dir == null
                                                                    ? getFilesDir() : dir, name);
                                                            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
                                                            fo.write(bytes);
                                                            fo.close();
                                                            bot("✅ 产物已保存\n· " + out.getName()
                                                                    + "\n· " + Fmt.size(bytes.length)
                                                                    + "\n· 位置：" + out.getParentFile().getAbsolutePath()
                                                                    + "\n\nzip 里通常有 app-release.apk 和 build.log，"
                                                                    + "在「输出目录 → APK 产物」里能看到并安装。");
                                                        } catch (Exception ex) {
                                                            bot("保存失败：" + ex);
                                                        }
                                                    }
                                                });
                                    }
                                });
                    }
                });
            }
        });
    }

    /** 粗查仓库工程是否具备可编译要素（gradle wrapper / build.gradle / manifest）。 */
    private void sourceCheck() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                bot("正在检查 " + repo + " 的工程结构…");
                api("GET", "/repos/" + repo + "/git/trees/HEAD?recursive=1", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("读文件树失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONObject o = new org.json.JSONObject(data);
                            org.json.JSONArray arr = o.optJSONArray("tree");
                            boolean gradlew = false, wrapper = false, buildGradle = false,
                                    settings = false, manifest = false, yml = false;
                            int count = 0;
                            if (arr != null) {
                                for (int i = 0; i < arr.length(); i++) {
                                    String p = arr.getJSONObject(i).optString("path");
                                    count++;
                                    if (p.endsWith("gradlew")) gradlew = true;
                                    if (p.contains("gradle/wrapper/gradle-wrapper.properties")) wrapper = true;
                                    if (p.endsWith("build.gradle") || p.endsWith("build.gradle.kts")) buildGradle = true;
                                    if (p.contains("settings.gradle")) settings = true;
                                    if (p.endsWith("AndroidManifest.xml")) manifest = true;
                                    if (p.startsWith(".github/workflows/")) yml = true;
                                }
                            }
                            StringBuilder sb = new StringBuilder("🧪 工程体检（共 ").append(count).append(" 个文件）");
                            sb.append("\n").append(gradlew ? "✅" : "❌").append(" gradlew（编译入口）");
                            sb.append("\n").append(wrapper ? "✅" : "❌").append(" gradle wrapper");
                            sb.append("\n").append(buildGradle ? "✅" : "❌").append(" build.gradle");
                            sb.append("\n").append(settings ? "✅" : "❌").append(" settings.gradle");
                            sb.append("\n").append(manifest ? "✅" : "❌").append(" AndroidManifest.xml");
                            sb.append("\n").append(yml ? "✅" : "⚠️").append(" .github/workflows（没有也能在本 App 里生成）");
                            int bad = (gradlew ? 0 : 1) + (wrapper ? 0 : 1) + (buildGradle ? 0 : 1)
                                    + (settings ? 0 : 1) + (manifest ? 0 : 1);
                            sb.append("\n\n");
                            if (bad == 0) sb.append("结构完整，可以直接「触发编译」。");
                            else if (!manifest) sb.append("缺 AndroidManifest.xml：这大概不是安卓工程，先把源码整理好再传。");
                            else sb.append("缺 ").append(bad).append(" 项关键文件，云端会失败；建议本地补全后一起上传源码包。");
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void languages() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/languages", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查语言分布失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONObject o = new org.json.JSONObject(data);
                            long total = 0;
                            java.util.Iterator<String> it = o.keys();
                            java.util.LinkedHashMap<String, Long> map = new java.util.LinkedHashMap<>();
                            while (it.hasNext()) {
                                String k = it.next();
                                long v = o.optLong(k);
                                map.put(k, v);
                                total += v;
                            }
                            if (total == 0) {
                                bot("这个仓库没有语言统计（可能是空仓库）。");
                                return;
                            }
                            java.util.List<java.util.Map.Entry<String, Long>> list =
                                    new java.util.ArrayList<>(map.entrySet());
                            java.util.Collections.sort(list, new java.util.Comparator<java.util.Map.Entry<String, Long>>() {
                                @Override
                                public int compare(java.util.Map.Entry<String, Long> a,
                                                   java.util.Map.Entry<String, Long> b) {
                                    return Long.compare(b.getValue(), a.getValue());
                                }
                            });
                            StringBuilder sb = new StringBuilder("🧩 " + repo + " 语言构成：");
                            for (int i = 0; i < list.size() && i < 6; i++) {
                                long v = list.get(i).getValue();
                                sb.append("\n· ").append(list.get(i).getKey()).append(" ")
                                        .append(Math.round(v * 100.0 / total)).append("% · ")
                                        .append(Fmt.size(v));
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void contributors() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/contributors?per_page=10", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查贡献者失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            if (arr.length() == 0) {
                                bot("还没有贡献者记录。");
                                return;
                            }
                            StringBuilder sb = new StringBuilder("👥 贡献者（前 " + Math.min(10, arr.length()) + "）：");
                            for (int i = 0; i < arr.length() && i < 10; i++) {
                                org.json.JSONObject o = arr.getJSONObject(i);
                                sb.append("\n").append(i + 1).append(". ").append(o.optString("login"))
                                        .append(" · ").append(o.optInt("contributions")).append(" 次提交");
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void starredList() {
        bot("正在取你 star 过的仓库…");
        api("GET", "/user/starred?per_page=15", null, new Done() {
            @Override
            public void ok(String data, String err) {
                if (err != null) {
                    bot("取 star 列表失败：" + err);
                    return;
                }
                try {
                    org.json.JSONArray arr = new org.json.JSONArray(data);
                    if (arr.length() == 0) {
                        bot("你还没 star 过仓库。");
                        return;
                    }
                    StringBuilder sb = new StringBuilder("⭐ 你 star 的仓库（最近 " + arr.length() + " 个）：");
                    for (int i = 0; i < arr.length(); i++) {
                        org.json.JSONObject o = arr.getJSONObject(i);
                        sb.append("\n· ").append(o.optString("full_name"))
                                .append(" ★").append(Fmt.count(o.optInt("stargazers_count")));
                    }
                    bot(sb.toString());
                } catch (Exception e) {
                    bot("解析失败：" + e);
                }
            }
        });
    }

    private void setStar(final boolean on) {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api(on ? "PUT" : "DELETE", "/user/starred/" + repo, null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        bot(err == null ? (on ? "✓ 已 star " + repo : "✓ 已取消 star") : "操作失败：" + err);
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------- 仓库设置 / 高阶操作

    private String argAfter(String q, String kw) {
        String r = q.substring(Math.min(q.length(), q.indexOf(kw) + kw.length())).trim();
        if (r.startsWith("：") || r.startsWith(":")) r = r.substring(1).trim();
        return r;
    }

    private interface Done {
        void ok(String data, String err);
    }

    private void api(final String method, final String path, final org.json.JSONObject body, final Done done) {
        GithubApi.raw(this, method, path, body, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String data, String err) {
                done.ok(data, err);
            }
        });
    }

    private void repoInfo() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                bot("正在读 " + repo + " 的设置…");
                api("GET", "/repos/" + repo, null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("读仓库信息失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONObject o = new org.json.JSONObject(data);
                            org.json.JSONObject p = o.optJSONObject("permissions");
                            org.json.JSONObject t = o.optJSONObject("_topics");
                            StringBuilder sb = new StringBuilder();
                            sb.append("📦 ").append(o.optString("full_name")).append(o.optBoolean("private") ? "（私有）" : "（公开）");
                            sb.append("\n默认分支：").append(o.optString("default_branch"));
                            sb.append("\n★ ").append(o.optInt("stargazers_count")).append(" · Forks ").append(o.optInt("forks_count"))
                                    .append(" · 议题 ").append(o.optInt("open_issues_count"));
                            String desc = o.optString("description", "");
                            sb.append("\n简介：").append(desc.isEmpty() ? "（空）" : desc);
                            String home = o.optString("homepage", "");
                            sb.append("\n官网：").append(home.isEmpty() ? "（空）" : home);
                            String topics = "";
                            org.json.JSONArray ta = o.optJSONArray("topics");
                            if (ta != null) {
                                StringBuilder tb = new StringBuilder();
                                for (int i = 0; i < ta.length(); i++) {
                                    if (i > 0) tb.append(", ");
                                    tb.append(ta.optString(i));
                                }
                                topics = tb.toString();
                            }
                            sb.append("\n话题：").append(topics.isEmpty() ? "（无）" : topics);
                            if (o.optBoolean("archived")) sb.append("\n状态：已归档");
                            if (p != null) {
                                sb.append("\n你的权限：");
                                if (p.optBoolean("admin")) sb.append("admin（可改一切设置）");
                                else if (p.optBoolean("push")) sb.append("write（可提交代码）");
                                else sb.append("read（只读）");
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void patchRepo(final String key, final String value) {
        if (TextUtils.isEmpty(value)) {
            bot("要给个值，比如「改简介 迅流下载 · GitHub 商店」；布尔项直接说「设为私有」。");
            return;
        }
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                try {
                    org.json.JSONObject body = new org.json.JSONObject();
                    if ("private".equals(key) || "archived".equals(key)) body.put(key, Boolean.parseBoolean(value));
                    else body.put(key, value);
                    final String shown = value;
                    api("PATCH", "/repos/" + repo, body, new Done() {
                        @Override
                        public void ok(String data, String err) {
                            bot(err == null ? "✓ 已修改 " + key + " = " + shown : "修改失败：" + err);
                        }
                    });
                } catch (Exception e) {
                    bot("参数有误：" + e);
                }
            }
        });
    }

    private void setTopics(String list) {
        if (TextUtils.isEmpty(list)) {
            bot("格式：设话题 安卓,下载器,github");
            return;
        }
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                try {
                    org.json.JSONArray names = new org.json.JSONArray();
                    for (String t : list.split("[,，\\s]+")) {
                        String v = t.trim();
                        if (!v.isEmpty()) names.put(v);
                    }
                    org.json.JSONObject body = new org.json.JSONObject();
                    body.put("names", names);
                    api("PUT", "/repos/" + repo + "/topics", body, new Done() {
                        @Override
                        public void ok(String data, String e2) {
                            bot(e2 == null ? "✓ 话题已更新为：" + list : "改话题失败：" + e2);
                        }
                    });
                } catch (Exception e) {
                    bot("参数有误：" + e);
                }
            }
        });
    }

    private void branches() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/branches?per_page=30", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查分支失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            StringBuilder sb = new StringBuilder("分支（" + arr.length() + "）：");
                            for (int i = 0; i < arr.length(); i++)
                                sb.append("\n· ").append(arr.getJSONObject(i).optString("name"));
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void deleteBranch(String name) {
        if (TextUtils.isEmpty(name)) {
            bot("要删哪个分支？「删分支 dev」");
            return;
        }
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                final String n = name;
                api("DELETE", "/repos/" + repo + "/git/refs/heads/" + n, null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        bot(err == null ? "✓ 分支 " + n + " 已删除" : "删分支失败：" + err);
                    }
                });
            }
        });
    }

    private void pulls() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/pulls?state=open&per_page=20", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查 PR 失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            if (arr.length() == 0) {
                                bot("现在没有打开的 PR。");
                                return;
                            }
                            StringBuilder sb = new StringBuilder("打开的 PR（" + arr.length() + "）：");
                            for (int i = 0; i < arr.length(); i++) {
                                org.json.JSONObject o = arr.getJSONObject(i);
                                sb.append("\n#").append(o.optInt("number")).append(" ")
                                        .append(o.optString("title")).append(" · ")
                                        .append(o.optJSONObject("head") == null ? "?" : o.optJSONObject("head").optString("ref"))
                                        .append(" → ")
                                        .append(o.optJSONObject("base") == null ? "?" : o.optJSONObject("base").optString("ref"));
                            }
                            sb.append("\n要合就说「合并 #12」。");
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void mergePull(int num) {
        if (num <= 0) {
            bot("要合哪个 PR？「合并 #12」");
            return;
        }
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                try {
                    org.json.JSONObject body = new org.json.JSONObject();
                    body.put("merge_method", "merge");
                    api("PUT", "/repos/" + repo + "/pulls/" + num + "/merge", body, new Done() {
                        @Override
                        public void ok(String data, String err) {
                            if (err != null) {
                                bot("合并失败：" + err);
                                return;
                            }
                            try {
                                org.json.JSONObject o = new org.json.JSONObject(data);
                                bot(o.optBoolean("merged") ? "✓ #" + num + " 已合并" : "没合上：" + o.optString("message"));
                            } catch (Exception e) {
                                bot("✓ 已提交合并请求");
                            }
                        }
                    });
                } catch (Exception e) {
                    bot("参数有误：" + e);
                }
            }
        });
    }

    private void releases() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/releases?per_page=10", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查 Release 失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            if (arr.length() == 0) {
                                bot("还没有 Release。发版可以说「发版 v1.0.0 首个版本」。");
                                return;
                            }
                            StringBuilder sb = new StringBuilder("最近 Release：");
                            for (int i = 0; i < arr.length(); i++) {
                                org.json.JSONObject o = arr.getJSONObject(i);
                                sb.append("\n· ").append(o.optString("tag_name"))
                                        .append(o.optBoolean("prerelease") ? "（预发布）" : "")
                                        .append(" · ").append(o.optString("name"));
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void createRelease(String tag, String body) {
        if (TextUtils.isEmpty(tag)) {
            bot("格式：发版 v1.0.0 更新说明…");
            return;
        }
        final String t = tag.startsWith("v") ? tag : "v" + tag;
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                try {
                    org.json.JSONObject b = new org.json.JSONObject();
                    b.put("tag_name", t);
                    b.put("name", t);
                    b.put("body", body == null ? "" : body);
                    b.put("draft", false);
                    b.put("prerelease", false);
                    api("POST", "/repos/" + repo + "/releases", b, new Done() {
                        @Override
                        public void ok(String data, String err) {
                            bot(err == null ? "✓ 已发布 " + t : "发版失败：" + err);
                        }
                    });
                } catch (Exception e) {
                    bot("参数有误：" + e);
                }
            }
        });
    }

    private void runAction(int id, final String action) {
        if (id <= 0) {
            bot("要给运行编号，比如「取消运行 #234」。编号在「构建状态」里能看到。");
            return;
        }
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("POST", "/repos/" + repo + "/actions/runs/" + id + "/" + action, null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        bot(err == null ? "✓ 已发送 " + ("cancel".equals(action) ? "取消" : "重跑") + " 请求（#" + id + "）"
                                : "操作失败：" + err);
                    }
                });
            }
        });
    }

    private void collaborators() {
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                api("GET", "/repos/" + repo + "/collaborators?per_page=30", null, new Done() {
                    @Override
                    public void ok(String data, String err) {
                        if (err != null) {
                            bot("查协作者失败：" + err);
                            return;
                        }
                        try {
                            org.json.JSONArray arr = new org.json.JSONArray(data);
                            StringBuilder sb = new StringBuilder("协作者（" + arr.length() + "）：");
                            for (int i = 0; i < arr.length(); i++) {
                                org.json.JSONObject o = arr.getJSONObject(i);
                                org.json.JSONObject p = o.optJSONObject("permissions");
                                sb.append("\n· ").append(o.optString("login"))
                                        .append(p != null && p.optBoolean("admin") ? "（admin）" : "");
                            }
                            bot(sb.toString());
                        } catch (Exception e) {
                            bot("解析失败：" + e);
                        }
                    }
                });
            }
        });
    }

    private void addCollaborator(String user) {
        if (TextUtils.isEmpty(user)) {
            bot("格式：加协作者 用户名");
            return;
        }
        withRepo(new Runnable() {
            @Override
            public void run() {
                final String repo = UpdateChecker.repo(BotActivity.this);
                final String u = user;
                try {
                    org.json.JSONObject b = new org.json.JSONObject();
                    b.put("permission", "push");
                    api("PUT", "/repos/" + repo + "/collaborators/" + u, b, new Done() {
                        @Override
                        public void ok(String data, String err) {
                            bot(err == null ? "✓ 已邀请 " + u + " 成为协作者（write 权限）" : "加协作者失败：" + err);
                        }
                    });
                } catch (Exception e) {
                    bot("参数有误：" + e);
                }
            }
        });
    }

    private void deleteRepoNow() {
        final String repo = UpdateChecker.repo(this);
        if (TextUtils.isEmpty(repo)) {
            bot("还没选仓库，没东西可删。");
            return;
        }
        bot("正在删除仓库 " + repo + " …");
        GithubApi.deleteRepo(this, repo, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String ok, String err) {
                bot(err == null ? "✓ " + ok : "删除失败：" + err);
            }
        });
    }

    private int firstNumber(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("#?(\\d+)").matcher(s == null ? "" : s);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** 没设更新通道仓库时，自动从当前账号里挑一个，省得用户手动填。 */
    private void withRepo(final Runnable action) {
        String repo = UpdateChecker.repo(this);
        if (!TextUtils.isEmpty(repo)) {
            action.run();
            return;
        }
        if (!GithubApi.hasToken(this)) {
            bot("先登录 GitHub 再操作仓库。");
            return;
        }
        bot("还没设更新通道仓库，正在从你的账号里自动挑一个…");
        GithubApi.myReposFull(this, new GithubApi.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String err) {
                if (err != null) {
                    bot("自动选仓库失败：" + err + "\n也可以在「关于 → 系统更新」长按手填 owner/repo。");
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot("你这个账号下没有仓库，先在 GitHub 建一个再来。");
                    return;
                }
                Repo pick = null;
                for (Repo r : data) {          // 优先挑名字像本项目的
                    String n = r.name == null ? "" : r.name.toLowerCase();
                    if (n.contains("xunliu") || n.contains("迅流") || n.contains("downloader")) {
                        pick = r;
                        break;
                    }
                }
                if (pick == null) pick = data.get(0);
                UpdateChecker.setRepo(BotActivity.this, pick.fullName);
                bot("✓ 已自动选用仓库 " + pick.fullName + "，之后建/删/上传文件都提交到这里。");
                action.run();
            }
        });
    }

    private String repoOrHint() {
        String repo = UpdateChecker.repo(this);
        if (TextUtils.isEmpty(repo)) {
            bot("先设一个仓库：长按「关于 → 系统更新」填 owner/repo。迅灵任务就发在这个仓库里。");
            return null;
        }
        if (!GithubApi.hasToken(this)) {
            bot("需要先登录 GitHub（指派给迅灵要用你自己的 Token）。");
            return null;
        }
        return repo;
    }

    /** 建 issue → 指派 copilot-swe-agent[bot]，剩下的交给 迅灵自己开 PR。 */
    private void copilotDo(String text) {
        final String repo = repoOrHint();
        if (repo == null) return;
        String brief = text == null ? "" : text.trim();
        if (brief.isEmpty()) {
            bot("要说清楚让它做什么，比如：让迅灵把下载页进度条改成每任务一条。");
            return;
        }
        if (brief.length() > 120) brief = brief.substring(0, 120);
        final String title = brief;
        final String body = "由迅灵（XunLing）指派。\n\n任务：\n" + text
                + "\n\n要求：改动尽量小、不要改无关文件；完成后简述改了哪些文件。";
        bot("正在 " + repo + " 建任务并指派迅灵…");
        GithubApi.createIssue(this, repo, title, body, new GithubApi.Callback<Integer>() {
            @Override
            public void onResult(Integer num, String err) {
                if (err != null || num == null) {
                    bot("建 issue 失败：" + err);
                    return;
                }
                GithubApi.assignCopilot(BotActivity.this, repo, num, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String ok, String e2) {
                        if (e2 != null) {
                            bot("issue #" + num + " 建好了，但指派迅灵失败：" + e2
                                    + "\n常见原因：\n· 仓库没开 Copilot 编码代理（Settings → Copilot）\n"
                                    + "· 账号没有 GitHub Copilot 订阅\n"
                                    + "· Token 是 Fine-grained 且缺 Issues 读写（建议用 classic PAT 的 repo 权限）");
                            return;
                        }
                        bot("✓ 已指派迅灵处理 #" + num + "：" + title
                                + "\n它会开一个 copilot/ 分支并提 PR，过几分钟问「迅灵任务」看进度。");
                    }
                });
            }
        });
    }

    private void listCopilot() {
        final String repo = repoOrHint();
        if (repo == null) return;
        bot("正在查 迅灵任务…");
        GithubApi.copilotTasks(this, repo, new GithubApi.Callback<List<GithubApi.CopilotTask>>() {
            @Override
            public void onResult(List<GithubApi.CopilotTask> data, String err) {
                if (err != null) {
                    bot("查询失败：" + err);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    bot("这个仓库还没有指派给迅灵的任务。可以说「让迅灵修一下 xxx」来派活。");
                    return;
                }
                StringBuilder sb = new StringBuilder("迅灵任务（" + data.size() + " 条）：");
                for (int i = 0; i < data.size() && i < 8; i++) {
                    sb.append("\n· ").append(data.get(i).cn());
                }
                sb.append("\n说「迅灵进度 #编号」看细节。");
                bot(sb.toString());
            }
        });
    }

    private void taskDetail(final int num) {
        final String repo = repoOrHint();
        if (repo == null) return;
        bot("正在查 #" + num + " …");
        GithubApi.copilotTasks(this, repo, new GithubApi.Callback<List<GithubApi.CopilotTask>>() {
            @Override
            public void onResult(List<GithubApi.CopilotTask> data, String err) {
                if (err != null) {
                    bot("查询失败：" + err);
                    return;
                }
                if (data != null) {
                    for (GithubApi.CopilotTask t : data) {
                        if (t.number == num) {
                            StringBuilder sb = new StringBuilder();
                            sb.append("#").append(t.number).append(" ").append(t.title).append("\n");
                            sb.append("状态：").append("open".equals(t.state) ? "进行中" : "已关闭");
                            if (t.prNumber > 0) {
                                sb.append("\nPR #").append(t.prNumber).append(" · ")
                                        .append(t.prState).append("\n").append(t.prUrl);
                            } else {
                                sb.append("\n还没检测到 PR，迅灵可能还在起环境。");
                            }
                            bot(sb.toString());
                            return;
                        }
                    }
                }
                bot("没找到 #" + num + " 这条迅灵任务。");
            }
        });
    }

    private void closeTask(final int num) {
        final String repo = repoOrHint();
        if (repo == null) return;
        GithubApi.closeIssue(this, repo, num, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String ok, String err) {
                bot(err == null ? "✓ " + ok : "关闭失败：" + err);
            }
        });
    }

    private void checkRelease() {
        bot("正在查官方 Release…");
        UpdateChecker.check(this, new UpdateChecker.Callback() {
            @Override
            public void onResult(UpdateChecker.Info info, String error) {
                if (info == null) {
                    bot("查版本失败：" + (error == null ? "无结果" : error));
                    return;
                }
                boolean newer = info.versionName != null
                        && !info.versionName.equals(AppConfig.VERSION_NAME);
                StringBuilder sb = new StringBuilder();
                sb.append("官方通道：").append(info.channel).append("\n");
                sb.append("最新版本：v").append(info.versionName)
                        .append("（本机 ").append(Ver.show(AppConfig.VERSION_NAME, "?")).append("）");
                if (info.note != null && !info.note.trim().isEmpty()) {
                    String note = info.note.trim();
                    sb.append("\n").append(note.length() > 400 ? note.substring(0, 400) + "…" : note);
                }
                if (newer) sb.append("\n去「关于」页点「在线更新」可以直接下。");
                bot(sb.toString());
            }
        });
    }

    // ------------------------------------------------------------ 气泡

    private void me(String text) {
        add(text, true);
    }

    private void bot(String text) {
        add(text, false);
    }

    /** 恢复上次的聊天记录（退出再进来不会清空）。 */
    private boolean restoreHistory() {
        String raw = getSharedPreferences(PREF, MODE_PRIVATE).getString("history", "");
        if (raw == null || raw.trim().isEmpty()) return false;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                addSilent(o.optString("t"), o.optBoolean("m"));
            }
            return arr.length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void addSilent(String text, boolean mine) {
        addView(text, mine);
    }

    /** 存到本地，最多留最近 120 条，避免无限长。 */
    private void saveHistory(String text, boolean mine) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            String raw = getSharedPreferences(PREF, MODE_PRIVATE).getString("history", "");
            if (raw != null && !raw.trim().isEmpty()) arr = new org.json.JSONArray(raw);
            org.json.JSONArray out = new org.json.JSONArray();
            int from = Math.max(0, arr.length() - 119);
            for (int i = from; i < arr.length(); i++) out.put(arr.get(i));
            out.put(new org.json.JSONObject().put("t", text).put("m", mine));
            getSharedPreferences(PREF, MODE_PRIVATE).edit()
                    .putString("history", out.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private void clearHistory() {
        getSharedPreferences(PREF, MODE_PRIVATE).edit().remove("history").apply();
    }

    private void loadAccountName() {
        if (!GithubApi.hasToken(this)) return;
        GithubApi.profile(this, new GithubApi.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String err) {
                if (err != null || o == null) return;
                TextView sub = findViewById(R.id.botSub);
                lastLogin = o.login;
                sub.setText("@" + o.login + " · " + sub.getText());
            }
        });
    }

    private String lastLogin = "";

    private void add(final String text, final boolean mine) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    add(text, mine);
                }
            });
            return;
        }
        saveHistory(text, mine);
        addView(text, mine);
    }

    private void addView(final String text, final boolean mine) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addView(text, mine);
                }
            });
            return;
        }
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setLineSpacing(Ui.dp(this, 4), 1f);
        tv.setTextColor(mine ? 0xFFFFFFFF : Ui.textPrimary(this));
        tv.setBackground(mine ? Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6)
                : Ui.cardSolid(this, Ui.R_CARD));
        int p = Ui.dp(this, 13);
        tv.setPadding(p, Ui.dp(this, 11), p, Ui.dp(this, 11));
        tv.setTextIsSelectable(true);        // 长按能复制日志、链接

        // 气泡直接进 msgList：之前包一层 wrap_content 的 LinearLayout，
        // 在 ScrollView 里被按「最窄」测量，长文本会一字一行，直接铺平最稳
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        lp.leftMargin = mine ? Ui.dp(this, 54) : Ui.dp(this, 4);
        lp.rightMargin = mine ? 0 : Ui.dp(this, 54);
        msgList.addView(tv, lp);

        TextView stamp = new TextView(this);
        stamp.setText(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                .format(new java.util.Date()));
        stamp.setTextSize(9.5f);
        stamp.setTextColor(Ui.textHint(this));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 2);
        slp.gravity = mine ? Gravity.END : Gravity.START;
        slp.leftMargin = Ui.dp(this, 6);
        slp.rightMargin = Ui.dp(this, 6);
        msgList.addView(stamp, slp);
        while (msgList.getChildCount() > 240) msgList.removeViewAt(0);

        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }
}
