package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 主页悬浮 AI 的对话层（2.30.27 起；2.30.29 修窗口 / 站内搜索 / 全类型附件 / 链接）。
 *
 * <p>形态：底部玻璃卡，背后压一层遮罩。2.30.28 之前 wrap 是透明的，
 * 卡片上方就是主页，"商店就绪"、关注数、版本号全透出来 —— 那圈就是这次要糊掉的东西。
 *
 * <p>历史落 {@link AiStore}，不自动删。附件不限类型：APK 解包名/版本/ABI，
 * 压缩包列目录，文本内联，其他报元信息。输入里发链接就抓正文。
 */
public final class AiSheet {

    /** 附件正文最多塞多少字符给模型。 */
    private static final int ATTACH_MAX = 12000;

    /** 系统文件选择器的请求码：由 MainActivity 转发回来。 */
    public static final int REQ_FILE = 0x91A1;

    /** 「能做什么」的清单（2.30.34）。纯本地文本，不走模型、不耗额度。 */
    private static final String CAP_HELP =
            "我能干这些事（点上面那排小钮直接试）\n\n"
                    + "【会真的去查 · 工具调用】\n"
                    + "· 联网搜索：问天气、新闻、票价、场次、最新版本，模型自己调 web_search，觉得摘要不够再 web_fetch 抓网页原文，然后才答。\n"
                    + "· 站内搜仓库：模型调 search_repo，出候选（头像 + 星数 + 描述），点一行进仓库主页，点「下载」取包。\n"
                    + "· 直接取包：调 download_release 传 owner/repo，挑最新 Release 的 APK 送进下载。\n"
                    + "· 跳页面：调 open_page 跳 store / follow / msg / gh / download / settings。\n"
                    + "· 单轮最多来回 3 次工具，够了就强制收成一段答案，不会无限转。\n\n"
                    + "【聊天 · 官方思考通道】\n"
                    + "· 什么都问：解释、写东西、翻译、出主意、看你传的附件和图。每条消息不传思考档位，让模型自己走满深度……\n"
                    + "· 会显示它查到什么：每个工具调用先出一行灰字「→ web_search 关键词」，再出正文。\n\n"
                    + "【命令 · 模型自己也能下】\n"
                    + "模型也可以在回答最后单独一行写命令，App 执行后把标记从文字里剥掉（和工具二选一，效果一样）：\n"
                    + "· [[ACT:open|settings]] 跳页\n"
                    + "· [[ACT:search|magisk]] 站内搜仓库\n"
                    + "· [[ACT:dl|topjohnwu/Magisk]] 取该仓库最新 Release\n\n"
                    + "【思考 · 不可改】\n"
                    + "不向服务商要档位参数（传了反而把深度压住），模型自己决定想多深。"
                    + "上游回了推理过程，回答下面挂一条灰色「思考 · 深度档 · 点开」，点一下看全文。";

    /** 候选卡一页 10 条（2.30.46）。 */
    private static final int PAGE = 10;

    private static final Pattern URL_RE = Pattern.compile("https?://[^\\s，。；;、]+");

    private static Pending pending;

    /** 当前面板的「滚到底」动作；Activity 从文件选择器回来时靠它把视口拉回底部。 */
    private static Runnable curScroll;

    /** 用户当前是不是贴在底部（true = 新内容来了跟着到底；false = 正在往上翻，别拽回去）。 */
    private static boolean stickBottom = true;

    private static final class Pending {
        Activity act;
        TextView chip;
        String name;
        String body;
        /** 图片附件的 base64（缩过 + JPEG 80），null = 不是图 */
        String img;
    }

    private AiSheet() {
    }

    /** MainActivity.onActivityResult 调这个，把选中的文件读成文本喂回面板。 */
    public static void onFilePicked(Activity act, Intent data) {
        if (pending == null || pending.act != act) return;
        if (data == null || data.getData() == null) return;
        final Pending p = pending;
        final android.net.Uri uri = data.getData();
        final String name = AiFiles.name(act, uri);
        final long size = AiFiles.size(act, uri);

        if (p.chip != null) {
            p.chip.setText("正在读 " + name + " …");
            p.chip.setVisibility(View.VISIBLE);
        }

        String lower = name.toLowerCase(Locale.ROOT);
        boolean isImage = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".webp") || lower.endsWith(".bmp") || lower.endsWith(".gif");
        if (isImage || mimeIsImage(act, uri)) {
            // 2.30.30：图片以前只被当成「二进制」，模型压根看不到内容。
            // 现在缩到 1024 长边 + JPEG 80，走 vision 的 image_url（data URL，不上传图床）
            AiFiles.imageScan(act, uri, 1024, new AiFiles.Cb() {
                @Override
                public void ok(String b64) {
                    p.name = name;
                    p.img = b64;
                    p.body = "图片附件：" + name + "（" + AiFiles.kb(size) + "，已缩放为 1024 长边 JPEG）";
                    if (p.chip != null) {
                        p.chip.setText("附件：" + name + " · 图片 · " + AiFiles.kb(size)
                                + "（点一下撤掉）");
                        p.chip.setVisibility(View.VISIBLE);
                    }
                    bump();
                }

                @Override
                public void fail(String why) {
                    if (p.chip != null) p.chip.setText("图片读失败：" + why);
                    bump();
                }
            });
            return;
        }
        if (lower.endsWith(".apk") || lower.endsWith(".apks") || lower.endsWith(".xapk")) {
            AiFiles.apkInfo(act, uri, new AiFiles.Cb() {
                @Override
                public void ok(String text) {
                    p.name = name;
                    p.body = text;
                    if (p.chip != null) {
                        p.chip.setText("附件：" + name + " · " + AiFiles.kb(size) + "（点一下撤掉）");
                        p.chip.setVisibility(View.VISIBLE);
                    }
                    bump();
                }

                @Override
                public void fail(String why) {
                    if (p.chip != null) p.chip.setText("附件读取失败：" + why);
                    bump();
                }
            });
            return;
        }
        if (lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".7z")
                || lower.endsWith(".rar") || lower.endsWith(".tar") || lower.endsWith(".gz")) {
            AiFiles.zipList(act, uri, new AiFiles.Cb() {
                @Override
                public void ok(String text) {
                    p.name = name;
                    p.body = text;
                    if (p.chip != null) {
                        p.chip.setText("附件：" + name + " · " + AiFiles.kb(size) + "（点一下撤掉）");
                        p.chip.setVisibility(View.VISIBLE);
                    }
                    bump();
                }

                @Override
                public void fail(String why) {
                    if (p.chip != null) p.chip.setText("附件读取失败：" + why);
                    bump();
                }
            });
            return;
        }

        String text = AiFiles.text(act, uri, ATTACH_MAX);
        if (text == null) {
            p.name = name;
            p.body = "二进制文件：" + name + " · " + AiFiles.kb(size) + "（内容未内联）";
            if (p.chip != null) {
                p.chip.setText("附件：" + name + " · " + AiFiles.kb(size) + "（非文本，只报元信息）");
                p.chip.setVisibility(View.VISIBLE);
            }
            bump();
            return;
        }
        p.name = name;
        p.body = text;
        if (p.chip != null) {
            p.chip.setText("附件：" + name + " · " + text.length() + " 字（点一下撤掉）");
            p.chip.setVisibility(View.VISIBLE);
        }
        bump();
    }

    /** 把视口贴到底（只在「有新东西」时调；用户手动上滑翻记录时不会被拽回）。 */
    private static void bump() {
        if (curScroll == null) return;
        curScroll.run();
    }

    public static void open(final Activity act) {
        final Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setDimAmount(0f);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        // 2.30.229：留白交给 card 的 margin —— 用 wrap padding 的话，wrap 一旦按
        // wrap_content 量宽，面板就被挤成一条竖缝（真机截图就是这个塌法）
        wrap.setPadding(0, 0, 0, 0);
        wrap.setGravity(Gravity.BOTTOM);
        // 2.30.32：遮罩整层去掉。压在背后的 18% 黑就是用户说的「黑边」——
        // 玻璃卡自己有白描边分层，不靠压暗背景。window 也关掉 dim。
        wrap.setBackgroundColor(Color.TRANSPARENT);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        // 照稿：30dp 圆角、白 97%、顶内高光 + 1px 白边
        card.setBackground(chatSheetBg(act, 30f));
        card.setPadding(dp(act, 12), 0, dp(act, 12), dp(act, 10));
        // 双保险：窗口再被压，卡也不许塌成竖缝
        card.setMinimumWidth(Math.max(0, act.getResources().getDisplayMetrics().widthPixels
                - dp(act, 16)));
        // 2.30.31：黑边真凶就是这行 elevation —— dp(8) 的投影投在暗遮罩上就是一圈黑边。
        // 去掉阴影，改用极浅白描边把卡片和背景分开。
        card.setElevation(0f);
        GradientDrawable cardEdge = new GradientDrawable();
        cardEdge.setCornerRadius(dp(act, 24));
        cardEdge.setColor(0x00FFFFFF);
        cardEdge.setStroke(Math.max(1, dp(act, 1)), Ui.rimLine(act));

        // 抓手条（稿 .handle 38×4 #DCD4F5）
        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setCornerRadius(dp(act, 2));
        hbg.setColor(Theme.winHandle(act));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp2 = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 4));
        hlp2.gravity = Gravity.CENTER_HORIZONTAL;
        hlp2.topMargin = dp(act, 8);
        card.addView(handle, hlp2);

        // 顶栏：方头像 + 标题/副行 + 清空胶囊 + ✕
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(act, 2), dp(act, 6), dp(act, 0), dp(act, 9));

        head.addView(aiAvatarBox(act), new LinearLayout.LayoutParams(dp(act, 40), dp(act, 40)));
        LinearLayout.LayoutParams idlp = new LinearLayout.LayoutParams(0, -2, 1f);
        idlp.leftMargin = dp(act, 9);

        LinearLayout idCol = new LinearLayout(act);
        idCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(act);
        title.setText("AI 助手");
        title.setTextSize(16.5f);
        title.setTextColor(Ui.isDark(act) ? 0xFFF4F1FF : 0xFF1B1630);
        title.getPaint().setFakeBoldText(true);
        title.setIncludeFontPadding(false);
        idCol.addView(title);

        final TextView meta = new TextView(act);
        meta.setTextSize(11f);
        meta.setTextColor(Ui.isDark(act) ? 0xFF9A93AE : 0xFF7E7694);
        meta.setText(metaText(act));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = dp(act, 2);
        idCol.addView(meta, mlp);
        head.addView(idCol, idlp);

        final TextView clear = new TextView(act);
        clear.setText("清空");
        clear.setTextSize(12f);
        clear.setGravity(Gravity.CENTER);
        clear.getPaint().setFakeBoldText(true);
        clear.setTextColor(Ui.isDark(act) ? 0xFFBFAEFF : 0xFF6C4DFF);
        GradientDrawable cbg2 = new GradientDrawable();
        cbg2.setCornerRadius(dp(act, 999));
        cbg2.setColor(Ui.isDark(act) ? 0xFF2C2444 : 0xFFF3EFFF);
        cbg2.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF4A3E72 : 0xFFE0D7FF);
        clear.setBackground(cbg2);
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(dp(act, 46), dp(act, 30));
        clp2.rightMargin = dp(act, 6);
        head.addView(clear, clp2);

        TextView close = new TextView(act);
        close.setText("✕");
        close.setTextSize(13f);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(Ui.isDark(act) ? 0xFFC9C1DE : 0xFF7E7694);
        GradientDrawable xbg = new GradientDrawable();
        xbg.setCornerRadius(dp(act, 15));
        xbg.setColor(Ui.isDark(act) ? 0xFF262033 : 0xFFF4F1FF);
        xbg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF3E3556 : 0xFFE4DDF8);
        close.setBackground(xbg);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        head.addView(close, new LinearLayout.LayoutParams(dp(act, 30), dp(act, 30)));
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        // 顶栏下的 1px 分隔线（稿 .chat-header border-bottom）
        View headLine = new View(act);
        headLine.setBackgroundColor(Ui.isDark(act) ? 0xFF2E2740 : 0xFFEFEAF9);
        card.addView(headLine, new LinearLayout.LayoutParams(-1, Math.max(1, dp(act, 1))));

        ScrollView sv = new ScrollView(act);
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(act, 8), 0, dp(act, 6));
        sv.addView(list, new ViewGroup.LayoutParams(-1, -2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1f);
        slp.topMargin = dp(act, 6);
        card.addView(sv, slp);

        JSONArray his = AiStore.tail(act);
        long divLast = 0;
        for (int i = 0; i < his.length(); i++) {
            JSONObject o = his.optJSONObject(i);
            if (o == null) continue;
            // 稿里的「今天 01:53」时间胶囊：相隔 30 分钟以上插一枚
            long tt = o.optLong("t", 0);
            if (tt > 0 && (divLast == 0 || tt - divLast > 30L * 60L * 1000L)) {
                addTimeDivider(act, list, dayLabel(tt));
                divLast = tt;
            }
            // 候选卡记录：重建成可点的行（不然重开面板就只剩「搜到了几个」的文字）
            if ("music".equals(o.optString("card"))) {
                List<MediaClient.Item> its = itemsFromJson(o.optJSONArray("items"));
                if (!its.isEmpty()) {
                    boolean kg = o.optBoolean("kg", false);
                    String kw = o.optString("kw", "");
                    addMusicCard(act, list, null, null, kw, its, 0);
                }
                continue;
            }
            if ("repos".equals(o.optString("card"))) {
                List<Repo> reps = reposFromJson(o.optJSONArray("repos"));
                if (!reps.isEmpty()) {
                    String kw = o.optString("kw", "");
                    addCandidateCard(act, list, null, null, kw, kw, reps, 0, false);
                }
                continue;
            }
            boolean user = "user".equals(o.optString("role"));
            String f = o.optString("file", "");
            String tx = o.optString("text", "");
            if (!user && tx.startsWith("请求失败")) {
                addErrorCard(act, list, tx, o.optLong("t", 0));
                continue;
            }
            addBubble(act, list, tx, user, o.optLong("t", 0),
                    f.isEmpty() ? null : f);
        }
        if (his.length() == 0) {
            TextView hi = new TextView(act);
            hi.setText("问一句就行。找软件说「找 xx」，要实时信息它自己联网查，想聊天直接问，也能传图 / 传文件。\n上面那排小钮就是全部能干的，点「能做什么」看清单。");
            hi.setTextSize(11.5f);
            hi.setTextColor(Ui.textSoft(act));
            hi.setPadding(0, dp(act, 8), 0, 0);
            list.addView(hi);
        }

        // 2.30.31：滚到底要「等布局真的算完」再滚 —— 只 post 一次会在图片 chip
        // 加进来之后仍停在旧位置（用户看到的就是"跳回上面、还得自己往上滑"）。
        // 这里连滚两帧：第一帧内容刚挂上，第二帧高度才稳定。
        final Runnable scrollBottom = new Runnable() {
            @Override
            public void run() {
                sv.post(new Runnable() {
                    @Override
                    public void run() {
                        sv.fullScroll(View.FOCUS_DOWN);
                        sv.post(new Runnable() {
                            @Override
                            public void run() {
                                sv.fullScroll(View.FOCUS_DOWN);
                            }
                        });
                    }
                });
            }
        };
        curScroll = scrollBottom;
        scrollBottom.run();

        // 2.30.31：粘底跟随。
        // 从系统文件选择器回来时 Dialog 会重新测量，ScrollView 的滚动位置被重置到 0 ——
        // 用户看到的就是「选完图跳回最上面，还得自己往下滑」。
        // 这里用「布局一变就贴底 + 用户手动上滑就停跟随」两条规则接管滚动位置。
        stickBottom = true;
        final android.view.ViewTreeObserver.OnGlobalLayoutListener gl =
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        if (!stickBottom) return;
                        View child = sv.getChildAt(0);
                        if (child == null) return;
                        int gap = child.getMeasuredHeight() - (sv.getScrollY() + sv.getHeight());
                        if (gap > 0) sv.scrollBy(0, gap);
                    }
                };
        sv.getViewTreeObserver().addOnGlobalLayoutListener(gl);
        sv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int sx, int sy, int osx, int osy) {
                View child = sv.getChildAt(0);
                if (child == null) return;
                int gap = child.getMeasuredHeight() - (sy + sv.getHeight());
                stickBottom = gap <= dp(act, 40);
            }
        });

        final TextView chip = new TextView(act);
        chip.setTextSize(11.5f);
        chip.setTextColor(Ui.textPrimary(act));
        chip.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
        GradientDrawable cb = new GradientDrawable();
        cb.setCornerRadius(dp(act, 999));
        cb.setColor(Ui.isDark(act) ? 0xF51B2027 : 0xE6FFFFFF);
        cb.setStroke(Math.max(1, dp(act, 1)), Ui.glassLine(act));
        chip.setBackground(cb);
        chip.setVisibility(View.GONE);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-2, -2);
        chlp.topMargin = dp(act, 6);
        card.addView(chip, chlp);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pending != null) {
                    pending.name = null;
                    pending.body = null;
                }
                chip.setVisibility(View.GONE);
            }
        });

        // 2.30.34：快捷指令行 —— 横向可滑，点一下把模板塞进输入框，或者直接干活。
        // 「能做什么」把站内 / 站外的手艺清单贴进聊天，不走模型、不耗额度。
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(act);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(act);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, dp(act, 2), dp(act, 2), dp(act, 2));
        hsv.addView(chips, new android.widget.FrameLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(act, 6);
        card.addView(hsv, hlp);

        String[][] quick = {
                {"能做什么", "cap"},
                {"找软件", "fill:找 "},
                {"搜关键词", "fill:搜:"},
                {"传图", "pick"},
                {"打开页面", "fill:打开 "},
                {"下载这个", "fill:下 "}
        };
        String[] quickIcon = {"✨ ", "🔍 ", "🏷 ", "🖼 ", "🌐 ", "⬇ "};
        for (int i = 0; i < quick.length; i++) {
            TextView qc = new TextView(act);
            qc.setText(quickIcon[i] + quick[i][0]);
            qc.setTextSize(11.5f);
            qc.setGravity(Gravity.CENTER);
            qc.setIncludeFontPadding(false);
            qc.setTextColor(Ui.isDark(act) ? 0xFFE9E3FA : 0xFF564D78);
            if (i == 0) {
                // 稿：第一枚是 hot 态（紫底紫字紫边）
                qc.setTextColor(Ui.isDark(act) ? 0xFFC9B4FF : 0xFF6C4DFF);
                qc.getPaint().setFakeBoldText(true);
            }
            qc.setPadding(dp(act, 10), 0, dp(act, 10), 0);
            // 2.30.114：快捷词胶囊跟着主题强调色走 —— 原来写死白底 + 冷蓝边，
            // 换粉色主题还是白的，跟页面不是一个调子。
            GradientDrawable qbg = new GradientDrawable();
            qbg.setCornerRadius(dp(act, 999));
            if (i == 0) {
                qbg.setColor(Ui.isDark(act) ? 0xFF2C2444 : 0xFFEFEAFF);
                qbg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF5B4A94 : 0xFFC9BAFF);
            } else {
                qbg.setColor(Ui.isDark(act) ? 0xFF241F33 : 0xFFF6F3FF);
                qbg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF3A3152 : 0xFFE2DAFA);
            }
            qc.setBackground(qbg);
            qc.setTag(quick[i][1]);
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-2, dp(act, 29));
            qlp.rightMargin = dp(act, 6);
            chips.addView(qc, qlp);
        }

        LinearLayout inRow = new LinearLayout(act);
        inRow.setOrientation(LinearLayout.HORIZONTAL);
        inRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams irlp = new LinearLayout.LayoutParams(-1, -2);
        irlp.topMargin = dp(act, 8);
        irlp.bottomMargin = dp(act, 0);
        card.addView(inRow, irlp);

        TextView clip = new TextView(act);
        clip.setText("＋");
        clip.setTextSize(20f);
        clip.setGravity(Gravity.CENTER);
        clip.setIncludeFontPadding(false);
        // 稿 .plus-btn：40dp 圆 + 浅紫渐变 + 1.5px #D6CAFF 边 + 深紫加号
        GradientDrawable pbg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                Ui.isDark(act)
                        ? new int[]{0xFF2E2547, 0xFF3A2F5C}
                        : new int[]{0xFFF3EFFF, 0xFFE6DEFF});
        pbg.setShape(GradientDrawable.OVAL);
        pbg.setStroke(Math.max(1, dp(act, 1.5f)), Ui.isDark(act) ? 0xFF5B4A94 : 0xFFD6CAFF);
        clip.setBackground(pbg);
        clip.setTextColor(Ui.isDark(act) ? 0xFFC9B4FF : 0xFF6C4DFF);
        clip.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 40), dp(act, 40));
        clp.rightMargin = dp(act, 8);
        inRow.addView(clip, clp);

        final EditText input = new EditText(act);
        input.setHint("问点什么，或者「找 xx 软件」…");
        input.setHintTextColor(Ui.textSoft(act));
        input.setTextColor(Ui.textPrimary(act));
        input.setTextSize(13f);
        // 稿 .input-wrap：40dp 高、15dp 圆角、#F6F4FC 底 + 1.5px #E4DDF8
        GradientDrawable ibg = new GradientDrawable();
        ibg.setCornerRadius(dp(act, 15));
        ibg.setColor(Ui.isDark(act) ? 0xFF241F33 : 0xFFF6F4FC);
        ibg.setStroke(Math.max(1, dp(act, 1.5f)), Ui.isDark(act) ? 0xFF3A3152 : 0xFFE4DDF8);
        input.setBackground(ibg);
        input.setMinHeight(dp(act, 40));
        input.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
        input.setMaxLines(3);
        inRow.addView(input, new LinearLayout.LayoutParams(0, dp(act, 40), 1f));

        final TextView send = new TextView(act);
        send.setText("发送 →");
        send.setTextSize(13.5f);
        send.setGravity(Gravity.CENTER);
        send.setIncludeFontPadding(false);
        send.setTextColor(0xFFFFFFFF);
        send.getPaint().setFakeBoldText(true);
        // 稿 .send-btn：15dp 圆角、#7C5CFF→#9B7EFF 渐变
        GradientDrawable sbg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF7C5CFF, 0xFF9B7EFF});
        sbg.setCornerRadius(dp(act, 15));
        send.setBackground(sbg);
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(-2, dp(act, 40));
        slp2.leftMargin = dp(act, 8);
        send.setPadding(dp(act, 15), 0, dp(act, 15), 0);
        inRow.addView(send, slp2);

        // 2.30.54：以前只有正中间那条 EditText 的可点区域能进输入，点行内空白、点行上下边缘都没反应，
        // 看起来就是「要点两三次才打得进字」。整行可点 + 点完直接弹键盘。
        input.setFocusableInTouchMode(true);
        input.setClickable(true);
        final Runnable grabFocus = new Runnable() {
            @Override
            public void run() {
                try {
                    input.requestFocus();
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)
                                    act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        inRow.setClickable(true);
        inRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                grabFocus.run();
            }
        });

        clip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Pending p = new Pending();
                p.act = act;
                p.chip = chip;
                pending = p;
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    act.startActivityForResult(i, REQ_FILE);
                } catch (Throwable e) {
                    Tip.show(act, "打不开文件选择器：" + e);
                }
            }
        });

        // 快捷指令点按：cap = 贴手艺清单，pick = 调文件选择器，fill:xxx = 塞模板并聚焦
        for (int i = 0; i < chips.getChildCount(); i++) {
            final TextView qc = (TextView) chips.getChildAt(i);
            final String tag = String.valueOf(qc.getTag());
            qc.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if ("cap".equals(tag)) {
                        addBubble(act, list, CAP_HELP, false, System.currentTimeMillis(), null);
                        if (curScroll != null) curScroll.run();
                        return;
                    }
                    if ("pick".equals(tag)) {
                        clip.performClick();
                        return;
                    }
                    if (tag.startsWith("fill:")) {
                        input.setText(tag.substring(5));
                        try {
                            input.setSelection(input.getText().length());
                        } catch (Throwable ignored) {
                        }
                        input.requestFocus();
                    }
                }
            });
        }

        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.369：统一玻璃确认小窗（原来是系统 AlertDialog）
                MenuSheet.confirm(act, "清空聊天记录？",
                        "本地存的 " + AiStore.count(act) + " 条都会删掉，删了找不回来。",
                        "清空", new Runnable() {
                            @Override
                            public void run() {
                                AiStore.clear(act);
                                list.removeAllViews();
                                if (meta != null) meta.setText(metaText(act));
                                Tip.show(act, "已清空");
                            }
                        }, "留着", null);
            }
        });

        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String q = input.getText() == null ? "" : input.getText().toString().trim();
                // 2.30.32：「打开设置 / 进下载任务 / 去 GitHub」这类直接干活，不必绕一圈问模型
                // 先记一句请求，命中了就跳页并关面板
                if (!q.isEmpty() && tryLocalAction(act, q)) {
                    d.dismiss();
                    return;
                }
                String fName = pending == null ? null : pending.name;
                String fBody = pending == null ? null : pending.body;
                String fImg = pending == null ? null : pending.img;
                boolean hasFile = (fBody != null && !fBody.trim().isEmpty())
                        || (fImg != null && !fImg.isEmpty());
                if (q.isEmpty() && !hasFile) return;

                input.setText("");
                if (pending != null) {
                    pending.name = null;
                    pending.body = null;
                    pending.img = null;
                }
                chip.setVisibility(View.GONE);

                // 2.30.37：站外搜索整层移除 —— 纯文字消息不再本地分流，直接交给模型（官方思考通道）
                addBubble(act, list, q.isEmpty() ? "（看看这个附件）" : q, true,
                        System.currentTimeMillis(), fName);
                AiStore.append(act, "user", q.isEmpty() ? "（看看这个附件）" : q, fName);
                final TextView wait = addBubble(act, list, "…", false,
                        System.currentTimeMillis(), null);
                ask(act, list, send, meta, scrollBottom, q, fBody, fName, fImg, wait);
            }
        });

        // 2.30.30：固定小窗 —— 不再按 0.78 屏撑满，取「0.6 屏」和 540dp 里更小的那个，
        // 消息区自己滚，窗口高度永远不动（内容多也不会把卡片顶高）
        int screenH = Ui.usableHeight(act);
        if (screenH <= 0) screenH = act.getResources().getDisplayMetrics().heightPixels;
        // 稿：面板顶在 76dp、底留 10dp，中间全给面板
        int cardH = Math.max(dp(act, 360), screenH - dp(act, 76) - dp(act, 10));
        cardH = Math.min(cardH, act.getResources().getDisplayMetrics().heightPixels - dp(act, 48));
        LinearLayout.LayoutParams clpw = new LinearLayout.LayoutParams(-1, cardH);
        clpw.leftMargin = dp(act, 8);
        clpw.rightMargin = dp(act, 8);
        clpw.bottomMargin = dp(act, 10);
        wrap.addView(card, clpw);

        wrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        card.setClickable(true);

        d.setContentView(wrap, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // setContentView 之后再把窗口撑满一次 —— 有些 ROM 会把 Dialog 的宽高重置成 wrap，
        // 真机上就表现为「面板只剩一条竖缝、内容全挤出框外」
        Window w2 = d.getWindow();
        if (w2 != null) {
            WindowManager.LayoutParams wl = w2.getAttributes();
            wl.width = WindowManager.LayoutParams.MATCH_PARENT;
            wl.height = WindowManager.LayoutParams.MATCH_PARENT;
            wl.gravity = Gravity.BOTTOM;
            w2.setAttributes(wl);
            w2.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
        d.setCanceledOnTouchOutside(true);
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface dialog) {
                scrollBottom.run();
            }
        });
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                pending = null;
                curScroll = null;
                try {
                    sv.getViewTreeObserver().removeOnGlobalLayoutListener(gl);
                } catch (Throwable ignored) {
                }
            }
        });
        Ui.showSafe(d);
    }

    // ---- 站内搜索 ------------------------------------------------------------

    static String searchQuery(String s) {
        if (s == null) return null;
        String t = s.trim();
        Matcher m = Pattern.compile("^(?:搜|搜索|找|查|search)\\s*[:：]\\s*(.+)$",
                Pattern.CASE_INSENSITIVE).matcher(t);
        if (m.find()) return clean(m.group(1));
        // 2.30.34：「下载 xxx」也当站内找 xxx —— 带「下载」就说明要的是软件本体
        Matcher d = Pattern.compile("^下载\\s*[:：]?\\s*(.+)$").matcher(t);
        if (d.find()) return clean(d.group(1));

        boolean want = t.contains("找") || t.contains("搜") || t.contains("有没有")
                || t.contains("推荐") || t.contains("什么软件") || t.contains("哪个软件");
        if (!want) return null;
        if (t.contains("怎么") || t.contains("为什么") || t.contains("是什么")) return null;
        return clean(t);
    }

    private static String clean(String raw) {
        String s = raw;
        String[] junk = {"站内", "站里", "帮我", "给我", "麻烦", "请", "一下", "一个", "个", "款", "好用的",
                "软件", "应用", "app", "App", "APP", "安卓", "android", "Android",
                "搜索", "搜", "找", "查", "下载", "有没有", "推荐", "什么", "哪个", "的", "吧", "吗", "？", "?", "。", "，",
                "里", "中", "里面"};
        for (String j : junk) s = s.replace(j, " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() < 2) return null;
        return s;
    }

    private static void runSearch(final Activity act, final LinearLayout list,
                                  final TextView send, final TextView meta, final Runnable scroll,
                                  final String question, final String keyword) {
        runSearch(act, list, send, meta, scroll, question, keyword, true, false);
    }

    /**
     * @param echo   要不要画「用户这句」的气泡（AI 换词重搜时不重复画）
     * @param retried 已经让 AI 换过一次词了，别再换第二次
     */
    private static void runSearch(final Activity act, final LinearLayout list,
                                  final TextView send, final TextView meta, final Runnable scroll,
                                  final String question, final String keyword,
                                  final boolean echo, final boolean retried) {
        if (echo) {
            addBubble(act, list, question, true, System.currentTimeMillis(), null);
            AiStore.append(act, "user", question, null);
        }
        final TextView wait = addBubble(act, list, "站内搜「" + keyword + "」…", false,
                System.currentTimeMillis(), null);
        if (scroll != null) scroll.run();
        if (send != null) {
            send.setEnabled(false);
            send.setAlpha(0.7f);
        }

        GithubClient.search(keyword, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (send != null) {
                    send.setEnabled(true);
                    send.setAlpha(1f);
                }
                if (error != null || data == null || data.isEmpty()) {
                    if (!retried) {
                        // 2.30.30：搜不到就让 AI 换个说法（"站内帮我找 magisk" 剥完是「站内 magisk」，
                        // 直接搜是空；AI 提炼成 magisk 再搜就对了）
                        wait.setText("没搜到「" + keyword + "」，让 AI 换个说法…");
                        final String q0 = question;
                        AiClient.keywords(act, q0, new AiClient.Callback() {
                            @Override
                            public void onOk(String kw) {
                                String k = tidyKeyword(kw);
                                if (k.isEmpty() || k.equalsIgnoreCase(keyword)) {
                                    wait.setText("没搜到「" + keyword + "」");
                                    AiStore.append(act, "ai", "没搜到「" + keyword + "」", null);
                                    return;
                                }
                                runSearch(act, list, send, meta, scroll, q0, k, false, true);
                            }

                            @Override
                            public void onErr(String message) {
                                wait.setText("没搜到「" + keyword + "」（换词也没成：" + message + "）");
                            }
                        });
                        return;
                    }
                    wait.setText("没搜到「" + keyword + "」" + (error == null ? "" : "（" + error + "）"));
                    AiStore.append(act, "ai", "没搜到「" + keyword + "」", null);
                    return;
                }
                // 2.30.31：先过滤（列目录 / 教程类不是软件本体）+ 本地重排（名字命中 > 描述命中 > 星数）
                final List<Repo> all = rank(data, keyword);
                if (all.isEmpty()) {
                    wait.setText("「" + keyword + "」搜到的全是列表/教程类，没有软件本体");
                    AiStore.append(act, "ai", "「" + keyword + "」只有列表/教程类结果", null);
                    return;
                }
                final List<Repo> top = all.subList(0, Math.min(5, all.size()));
                final String qq = question;
                final String kk = keyword;
                final TextView head = wait;
                // 落盘：面板关掉 / 点进仓库主页再回来，候选卡还在（2.30.32）
                AiStore.appendCard(act, kk, reposToJson(all, 20));
                addCandidateCard(act, list, head, scroll, qq, kk, all, 0, retried);

                StringBuilder ctx = new StringBuilder("站内搜索关键词：" + keyword + "\n候选：\n");
                for (Repo r : top) {
                    ctx.append("- ").append(r.fullName);
                    if (r.stars > 0) ctx.append("（★").append(r.stars).append("）");
                    if (r.lang != null && !r.lang.isEmpty()) ctx.append(" [").append(r.lang).append("]");
                    if (r.desc != null && !r.desc.isEmpty()) ctx.append(" ").append(oneLine(r.desc));
                    ctx.append('\n');
                }
                final TextView tip = addBubble(act, list, "…", false, System.currentTimeMillis(), null);
                if (scroll != null) scroll.run();
                AiClient.chat(act, "从上面这些候选里挑一个最合适的，一句话说理由，别复述列表。",
                        ctx.toString(), "站内搜索结果", new AiClient.Callback() {
                            @Override
                            public void onOk(String reply) {
                                tip.setText(reply);
                                AiStore.append(act, "ai", reply, null);
                                if (scroll != null) scroll.run();
                            }

                            @Override
                            public void onErr(String message) {
                                tip.setText("（点评没出来：" + message + "，上面的结果照常能下）");
                                if (scroll != null) scroll.run();
                            }
                        });
                // 2.30.34：AI 换词这条路径传进来的 meta / send 是 null（只重搜，不再画一条「用户说」）。这里统一判空 ——
                // 之前直接 meta.setText 就是「搜完点 AI 换词闪退」的真凶。
                if (meta != null) meta.setText(metaText(act));
            }
        });
    }

    /**
     * 命令 {@code [[ACT:dl|owner/repo]]}：不弹候选，直接把该仓库最新 Release 送进下载（2.30.37 保留）。
     *
     * <p>挑包顺序和候选卡「下载」钮一致：arm64/universal 的 APK → 任意 APK → 非源码归档。
     */
    private static void downloadByRepo(final Activity act, final LinearLayout list,
                                       final Runnable scroll, final String full) {
        final String fullName = full == null ? "" : full.trim();
        if (fullName.isEmpty() || !fullName.contains("/")) {
            addBubble(act, list, "这个仓库名看着不像 owner/repo：" + fullName, false,
                    System.currentTimeMillis(), null);
            return;
        }
        final TextView wait = addBubble(act, list, "取 " + fullName + " 的最新发布…", false,
                System.currentTimeMillis(), null);
        if (scroll != null) scroll.run();
        Repo r = Repo.of(fullName, "");
        GithubClient.release(r, new GithubClient.Callback<Release>() {
            @Override
            public void onResult(Release rel, String error) {
                if (error != null || rel == null || rel.assets == null || rel.assets.isEmpty()) {
                    String s2 = "这个仓库没有可下文件：" + (error == null ? "无资产" : error);
                    wait.setText(s2);
                    AiStore.append(act, "ai", s2, null);
                    if (scroll != null) scroll.run();
                    return;
                }
                Asset pick = null;
                for (Asset a : rel.assets) {
                    if (a.isApk && (a.name.contains("arm64") || a.name.contains("universal"))) {
                        pick = a;
                        break;
                    }
                }
                if (pick == null) {
                    for (Asset a : rel.assets) {
                        if (a.isApk) {
                            pick = a;
                            break;
                        }
                    }
                }
                if (pick == null) {
                    for (Asset a : rel.assets) {
                        if (!a.generatedSource) {
                            pick = a;
                            break;
                        }
                    }
                }
                if (pick == null) {
                    wait.setText("这个发布里只有源码归档");
                    return;
                }
                final Asset a2 = pick;
                wait.setText("已挑 " + a2.name + "（" + AiFiles.kb(a2.size) + "），选择下载方式");
                AiStore.append(act, "ai", "命令取包：" + fullName + " → " + a2.name, null);
                if (scroll != null) scroll.run();
                DownloadChoice.ask(act, a2.name, a2.url, a2.size, new DownloadChoice.Pick() {
                    @Override
                    public void inApp() {
                        Tip.show(act, "已进下载任务：" + a2.name);
                    }
                });
            }
        });
    }

    /**
     * 候选卡（2.30.31 改版）。
     *
     * <p>一页 5 条，底下一行操作：「换一批」翻下一批（同一批搜索结果里翻，不重新打接口）、
     * 「让 AI 换词」把原句再提炼一次重搜。整行点进去是仓库主页，右边蓝钮还是直接取包。
     */
    // ---- 站内搜索候选卡 -----------------------------------------------------

    /** 音乐卡：10 首一页，行内「播放」走 MediaBar，底部「下一页」。 */
    /**
     * 2.30.47：资源卡只留一张。
     * 卡是一个可复用的壳（标题 / 行区 / 操作区），翻页和换关键词都在同一个壳里重画，
     * 不再往聊天流里叠第二张卡。
     */
    private static final class RepoCard {
        Activity act;
        LinearLayout list;
        LinearLayout box;
        LinearLayout rows;
        LinearLayout ops;
        TextView head;
        java.util.List<Repo> all = new java.util.ArrayList<>();
        String question;
        String keyword = "";
        int offset = 0;
        boolean aiSwitched = false;
        Runnable scroll;
    }

    /** 音乐卡壳，跟资源卡同一套逻辑。 */
    private static final class MusicCard {
        Activity act;
        LinearLayout list;
        LinearLayout box;
        LinearLayout rows;
        LinearLayout ops;
        TextView head;
        java.util.List<MediaClient.Item> all = new java.util.ArrayList<>();
        String keyword = "";
        int offset = 0;
        Runnable scroll;
        /** 2.30.379：true = 这一卡画的是「酷狗我的歌单」，点「打开」换成歌单里的歌。 */
        boolean kgList = false;
    }

    /**
     * 2.30.48：流程容器。
     * 一整轮的所有中间过程（思考 / 工具行 / 转圈 / 资源卡）都塞进这一个竖排容器里，
     * 容器插在正文气泡前面、只插一次，之后全在容器里 append —— 顺序天然是对的就往上堆，
     * 不再靠数字游标算下标（上一版游标算错就让内容跑到列表顶上去，看着像没反应）。
     */
    /**
     * 2.30.54：正文气泡常常不是 list 的直接子 View（它被包在「头像 + 气泡」的一行容器里），
     * indexOfChild(bubble) 于是返回 -1，insertBefore 退化成 append —— 流程容器就落到消息行后面，
     * 思考/工具/卡片全部显示在正文下面。先把这个气泡所在的那一层容器找出来，插在它前面。
     */
    private static View anchorOf(final LinearLayout list, final View ref) {
        View v = ref;
        while (v != null && v.getParent() instanceof View && v.getParent() != list) {
            v = (View) v.getParent();
        }
        return (v != null && v.getParent() == list) ? v : null;
    }

    private static LinearLayout newFlow(final Activity act, final LinearLayout list, final View bubble) {
        LinearLayout flow = new LinearLayout(act);
        flow.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        insertBefore(list, flow, lp, anchorOf(list, bubble));
        return flow;
    }

    private static void flowAdd(final LinearLayout flow, final View v, final LinearLayout.LayoutParams lp) {
        if (flow == null) return;
        try {
            flow.addView(v, lp);
        } catch (Throwable ignored) {
        }
    }

    private static LinearLayout cardShell(final Activity act, final String tagText) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        // 2.30.229 照稿：白卡 18dp 圆角、1px #E7E1FA 细边、内边距 11dp
        box.setPadding(dp(act, 11), dp(act, 11), dp(act, 11), dp(act, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 18));
        bg.setColor(Ui.isDark(act) ? 0xFF1E1A2C : 0xFFFFFFFF);
        bg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF322C46 : 0xFFE7E1FA);
        box.setBackground(bg);
        box.setContentDescription(tagText);
        return box;
    }

    /** 卡头重载：左计数 + 右小字说明（稿 .search-head 两端对齐） */
    private static void addCardHead(final Activity act, final LinearLayout box,
                                    final TextView head, String hint) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 2), 0, dp(act, 2), dp(act, 2));
        head.setTextSize(12.5f);
        head.setTextColor(Ui.isDark(act) ? 0xFFF2EFFA : 0xFF2B2445);
        head.getPaint().setFakeBoldText(true);
        head.setSingleLine(true);
        head.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(head, new LinearLayout.LayoutParams(0, -2, 1f));
        if (hint != null && !hint.isEmpty()) {
            TextView h = new TextView(act);
            h.setText(hint);
            h.setTextSize(11f);
            h.setSingleLine(true);
            h.getPaint().setFakeBoldText(true);
            h.setTextColor(Ui.isDark(act) ? 0xFF8E86A6 : 0xFF817996);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-2, -2);
            hlp.leftMargin = dp(act, 6);
            row.addView(h, hlp);
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = dp(act, 2);
        box.addView(row, rlp);
    }

    private static void addCardHead(final Activity act, final LinearLayout box, final TextView head) {
        head.setTextSize(12.5f);
        head.setTextColor(Ui.isDark(act) ? 0xFFF2EFFA : 0xFF2B2445);
        head.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = dp(act, 2);
        box.addView(head, hlp);
    }

    private static LinearLayout addCardRows(final Activity act, final LinearLayout box) {
        LinearLayout rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        return rows;
    }

    private static LinearLayout addCardOps(final Activity act, final LinearLayout box) {
        LinearLayout ops = new LinearLayout(act);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
        olp.topMargin = dp(act, 8);
        box.addView(ops, olp);
        return ops;
    }

    private static TextView cardButton(final Activity act, final String text, final boolean solid) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(solid ? 11.5f : 11f);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(solid ? 0xFFFFFFFF : Ui.textPrimary(act));
        b.getPaint().setFakeBoldText(true);
        // 2.30.114：卡片上那排小钮（下一页 / 换一批 / 展开）也跟主题强调色，
        // 原来写死的是浅蓝渐变 + 纯蓝实心，跟粉色主题打架
        int ba = Theme.accent(act);
        b.setBackground(solid
                ? Ui.gradient(act, Ui.R_BTN, ba, Ui.alphaOver(0xFF000000, ba, 0.82f) | 0xFF000000)
                : Ui.gradient(act, Ui.R_BTN,
                        Ui.alphaOver(Ui.isDark(act) ? 0xFF16181F : 0xFFFFFFFF, ba,
                                Ui.isDark(act) ? 0.24f : 0.12f),
                        Ui.alphaOver(Ui.isDark(act) ? 0xFF16181F : 0xFFFFFFFF, ba,
                                Ui.isDark(act) ? 0.12f : 0.05f)));
        return b;
    }

    private static void buildRepoCard(final Activity act, final LinearLayout container,
                                      final Runnable scroll, final RepoCard c) {
        LinearLayout box = cardShell(act, "repo-card");
        c.head = new TextView(act);
        addCardHead(act, box, c.head, "继续问可翻页");
        c.rows = addCardRows(act, box);
        c.ops = addCardOps(act, box);
        c.box = box;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(act, 6);
        if (container != null) container.addView(box, lp);
    }

    /** 重画同一张卡：先清空行区和操作区，再按页填。翻页 = 调这个。 */
    private static void fillRepoCard(final RepoCard c, final int offset) {
        final Activity act = c.act;
        final int total = c.all.size();
        int from = Math.max(0, Math.min(offset, total));
        int to = Math.min(from + PAGE, total);
        c.offset = from;

        c.rows.removeAllViews();
        c.ops.removeAllViews();
        c.head.setText("站内搜到 " + total + " 个 · 第 " + (from + 1) + "–" + to + " 个");

        for (int i = from; i < to; i++) {
            final Repo r = c.all.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(act, 8);
            // 稿：每条结果是一张浅紫小卡，不是裸行
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(dp(act, 14));
            rowBg.setColor(Ui.isDark(act) ? 0xFF241F33 : 0xFFFAF9FF);
            rowBg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF322C46 : 0xFFEEE9FC);
            row.setBackground(rowBg);
            row.setPadding(dp(act, 10), dp(act, 9), dp(act, 10), dp(act, 9));

            android.widget.ImageView av = new android.widget.ImageView(act);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 36), dp(act, 36));
            alp.rightMargin = dp(act, 10);
            av.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            row.addView(av, alp);
            bindAvatar(act, av, r);
            bindLetterFallback(act, av, r);

            LinearLayout txt = new LinearLayout(act);
            txt.setOrientation(LinearLayout.VERTICAL);
            // 名字 + 星标 chip 同一行（稿：名字 13.5sp 800、星标暖黄胶囊）
            LinearLayout nameRow = new LinearLayout(act);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = new TextView(act);
            n.setText(r.fullName);
            n.setTextSize(13.5f);
            n.setTextColor(Ui.isDark(act) ? 0xFFF2EFFA : 0xFF1B1630);
            n.getPaint().setFakeBoldText(true);
            n.setMaxLines(1);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nameRow.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
            if (r.stars > 0) {
                TextView star = new TextView(act);
                star.setText("★ " + shortNum(r.stars));
                star.setTextSize(10.5f);
                star.setIncludeFontPadding(false);
                star.setGravity(Gravity.CENTER);
                star.getPaint().setFakeBoldText(true);
                star.setTextColor(Ui.isDark(act) ? 0xFFF0A94C : 0xFFB96B06);
                GradientDrawable sg = new GradientDrawable();
                sg.setCornerRadius(dp(act, 6));
                sg.setColor(Ui.isDark(act) ? 0xFF3D2E16 : 0xFFFFF3DC);
                star.setBackground(sg);
                star.setPadding(dp(act, 5), dp(act, 1), dp(act, 5), dp(act, 1));
                LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-2, -2);
                stlp.leftMargin = dp(act, 5);
                nameRow.addView(star, stlp);
            }
            txt.addView(nameRow);

            TextView dd = new TextView(act);
            dd.setText(oneLine(r.desc));
            // 2.30.166：AI 资源卡描述接自动翻译
            if (!android.text.TextUtils.isEmpty(r.desc)) AutoTr.into(act, dd, oneLine(r.desc));
            dd.setTextSize(11f);
            dd.setTextColor(Ui.isDark(act) ? 0xFF9A93AE : 0xFF7E7694);
            dd.setMaxLines(1);
            dd.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ddlp = new LinearLayout.LayoutParams(-1, -2);
            ddlp.topMargin = dp(act, 2);
            txt.addView(dd, ddlp);
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            // 作者没发过可下载文件时，这一格直接是「主页」：点一下进作者页，
            // 不用先点「下载」吃一条「无资产」的提示再手动去找入口。
            final String full = r.fullName == null || r.fullName.isEmpty()
                    ? r.owner + "/" + r.name : r.fullName;
            final boolean noRes = RepoVer.noRes(full);
            final Runnable openAuthor = new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(act, AuthorActivity.class);
                        i.putExtra(AuthorActivity.EXTRA_LOGIN, r.owner);
                        i.putExtra(AuthorActivity.EXTRA_REPO, full);
                        i.putExtra(AuthorActivity.EXTRA_SOURCE, r.source);
                        act.startActivity(i);
                    } catch (Throwable e) {
                        Tip.show(act, "打不开主页：" + e);
                    }
                }
            };
            final TextView go = new TextView(act);
            go.setText(noRes ? "主页" : "下载");
            go.setTextSize(11.5f);
            go.setGravity(Gravity.CENTER);
            go.getPaint().setFakeBoldText(true);
            styleRepoBtn(act, go, !noRes);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    noRes ? dp(act, 56) : dp(act, 54), dp(act, 28));
            glp.leftMargin = dp(act, 8);
            row.addView(go, glp);
            c.rows.addView(row, rlp);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        RepoSheet.open(act, r, null);
                    } catch (Throwable e) {
                        Tip.show(act, "打不开主页：" + e);
                    }
                }
            });

            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if ("主页".equals(String.valueOf(go.getText()))) {
                        openAuthor.run();
                        return;
                    }
                    go.setText("取包…");
                    go.setEnabled(false);
                    GithubClient.release(r, new GithubClient.Callback<Release>() {
                        @Override
                        public void onResult(Release rel, String error) {
                            go.setText("下载");
                            styleRepoBtn(act, go, true);
                            go.setEnabled(true);
                            if (error != null || rel == null || rel.assets.isEmpty()) {
                                // 无资产：按钮就地变成「主页」，用户下一步有路可走，不会被卡在提示上
                                go.setText("主页");
                                styleRepoBtn(act, go, false);
                                Tip.show(act, "没有可下文件，已切成「主页」，点它看作者");
                                return;
                            }
                            Asset pick = null;
                            for (Asset a : rel.assets) {
                                if (a.isApk && (a.name.contains("arm64") || a.name.contains("universal"))) {
                                    pick = a;
                                    break;
                                }
                            }
                            if (pick == null) {
                                for (Asset a : rel.assets) {
                                    if (a.isApk) {
                                        pick = a;
                                        break;
                                    }
                                }
                            }
                            if (pick == null) {
                                for (Asset a : rel.assets) {
                                    if (!a.generatedSource) {
                                        pick = a;
                                        break;
                                    }
                                }
                            }
                            if (pick == null) {
                                Tip.show(act, "这个发布里只有源码归档");
                                return;
                            }
                            final Asset a2 = pick;
                            DownloadChoice.ask(act, a2.name, a2.url, a2.size,
                                    new DownloadChoice.Pick() {
                                        @Override
                                        public void inApp() {
                                            Tip.show(act, "已进下载任务：" + a2.name);
                                        }
                                    });
                        }
                    });
                }
            });
        }

        TextView pageInfo = new TextView(act);
        pageInfo.setText((from + 1) + "–" + to + " / " + total);
        pageInfo.setTextSize(10.5f);
        pageInfo.setTextColor(Ui.textSoft(act));
        c.ops.addView(pageInfo, new LinearLayout.LayoutParams(0, -2, 1f));

        if (to < total) {
            TextView more = cardButton(act, "下一页", false);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(act, 62), dp(act, 28));
            mlp.rightMargin = dp(act, 8);
            c.ops.addView(more, mlp);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fillRepoCard(c, to);
                    if (c.scroll != null) c.scroll.run();
                }
            });
        } else if (total > PAGE) {
            TextView first = cardButton(act, "第一页", false);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(act, 62), dp(act, 28));
            flp.rightMargin = dp(act, 8);
            c.ops.addView(first, flp);
            first.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fillRepoCard(c, 0);
                    if (c.scroll != null) c.scroll.run();
                }
            });
        }

        if (c.question != null && from == 0) {
            TextView rewrite = cardButton(act, c.aiSwitched ? "AI 再换词" : "AI 换词", true);
            c.ops.addView(rewrite, new LinearLayout.LayoutParams(dp(act, 74), dp(act, 28)));
            final TextView rw = rewrite;
            rw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rw.setEnabled(false);
                    rw.setText("换词中…");
                    final String q = c.question;
                    final String oldKw = c.keyword;
                    AiClient.keywords(c.act, q, new AiClient.Callback() {
                        @Override
                        public void onOk(String raw) {
                            try {
                                String k = tidyKeyword(raw);
                                if (k.isEmpty() || k.equalsIgnoreCase(oldKw)) {
                                    rw.setEnabled(true);
                                    rw.setText(c.aiSwitched ? "AI 再换词" : "AI 换词");
                                    Tip.show(c.act, "AI 也没想到别的说法，先用手动关键词：搜:xxx");
                                    return;
                                }
                                runSearch(c.act, c.list, null, null, c.scroll, q, k, false, true);
                            } catch (Throwable e) {
                                try {
                                    rw.setEnabled(true);
                                    rw.setText("AI 换词");
                                } catch (Throwable ignored) {
                                }
                            }
                        }

                        @Override
                        public void onErr(String msg) {
                            try {
                                rw.setEnabled(true);
                                rw.setText(c.aiSwitched ? "AI 再换词" : "AI 换词");
                            } catch (Throwable ignored) {
                            }
                            Tip.show(c.act, "换词失败：" + msg);
                        }
                    });
                }
            });
        }
    }

    /** 独立卡片（搜索页/命令触发的老路径）。 */
    private static void addCandidateCard(final Activity act, final LinearLayout list,
                                         final TextView head, final Runnable scroll,
                                         final String question, final String keyword,
                                         final List<Repo> all, final int offset,
                                         final boolean aiSwitched) {
        RepoCard c = new RepoCard();
        c.act = act;
        c.list = list;
        c.scroll = scroll;
        c.question = question;
        c.keyword = keyword == null ? "" : keyword;
        c.aiSwitched = aiSwitched;
        if (all != null) c.all.addAll(all);
        buildRepoCard(act, list, scroll, c);
        fillRepoCard(c, offset);
    }

    private static void buildMusicCard(final Activity act, final LinearLayout container,
                                       final Runnable scroll, final MusicCard c) {
        LinearLayout box = cardShell(act, "music-card");
        c.head = new TextView(act);
        addCardHead(act, box, c.head);
        c.rows = addCardRows(act, box);
        c.ops = addCardOps(act, box);
        c.box = box;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(act, 6);
        if (container != null) container.addView(box, lp);
    }

    /**
     * 2.30.379：酷狗我的歌单卡。每行「打开」→ 后台拉歌单歌曲（Kugou.playlistSongs）→
     * 把同一张卡切成歌曲模式（kgList=false）重画，不叠新卡。
     */
    private static void fillKugouPlaylistCard(final MusicCard c) {
        final Activity act = c.act;
        final int total = c.all.size();
        c.rows.removeAllViews();
        c.ops.removeAllViews();
        c.head.setText("酷狗我的歌单 · 共 " + total + " 个");

        for (int i = 0; i < total; i++) {
            final MediaClient.Item it = c.all.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(act, 6);

            final android.widget.ImageView cov = new android.widget.ImageView(act);
            cov.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setCornerRadius(dp(act, 8));
            cbg.setColor(0xFFDCE8FF);
            cov.setBackground(cbg);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 34), dp(act, 34));
            clp.rightMargin = dp(act, 8);
            row.addView(cov, clp);
            if (it.cover != null && !it.cover.isEmpty()) {
                ImageLoader.load(it.cover, new ImageLoader.Callback() {
                    @Override
                    public void onLoaded(final android.graphics.Bitmap b) {
                        if (b == null) return;
                        cov.post(new Runnable() {
                            @Override
                            public void run() {
                                if (b.isRecycled()) return;
                                cov.setImageBitmap(b);
                            }
                        });
                    }
                });
            }

            LinearLayout txt = new LinearLayout(act);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(act);
            n.setText(it.title == null ? "" : it.title);
            n.setTextSize(12.5f);
            n.setTextColor(Ui.textPrimary(act));
            n.setMaxLines(2);
            n.getPaint().setFakeBoldText(true);
            txt.addView(n);
            TextView dd = new TextView(act);
            // 2.30.385：sub 后面带上 extra（VIP 标 + 时长）—— 以前 VIP 标只在数据里，界面上看不见，
            // 用户以为会员曲压根没搜出来
            boolean vip = it.extra != null && it.extra.startsWith("VIP");
            String tail = it.extra == null ? "" : it.extra.trim();
            dd.setText(oneLine(it.sub) + (tail.isEmpty() ? "" : " · " + tail));
            dd.setTextSize(10.5f);
            dd.setTextColor(vip ? 0xFF3B7BF6 : Ui.textSoft(act));
            dd.setMaxLines(1);
            txt.addView(dd);
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            final TextView open = new TextView(act);
            open.setText("打开");
            open.setTextSize(11.5f);
            open.setGravity(Gravity.CENTER);
            open.setTextColor(0xFFFFFFFF);
            open.getPaint().setFakeBoldText(true);
            open.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(dp(act, 54), dp(act, 28));
            olp.leftMargin = dp(act, 8);
            row.addView(open, olp);
            c.rows.addView(row, rlp);

            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open.setText("拉取…");
                    open.setEnabled(false);
                    final String gid = it.id != null && it.id.startsWith("pl:")
                            ? it.id.substring(3) : it.id;
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final List<MediaClient.Item> songs = AiTools.kugouPlaylistSongs(gid);
                            act.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    open.setText("打开");
                                    open.setEnabled(true);
                                    if (songs == null || songs.isEmpty()) {
                                        Tip.show(act, "这个歌单没拿到歌（可能没填酷狗 Cookie 或歌单是空的）");
                                        return;
                                    }
                                    c.kgList = false;
                                    c.keyword = it.title == null ? "" : it.title;
                                    c.all.clear();
                                    c.all.addAll(songs);
                                    fillMusicCard(c, 0);
                                    if (c.scroll != null) c.scroll.run();
                                }
                            });
                        }
                    }, "kg-list").start();
                }
            });
        }

        TextView info = new TextView(act);
        info.setText("共 " + total + " 个歌单");
        info.setTextSize(10.5f);
        info.setTextColor(Ui.textSoft(act));
        c.ops.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    /** 重画同一张音乐卡：翻页也在卡内换，不叠新卡。 */
    private static void fillMusicCard(final MusicCard c, final int offset) {
        final Activity act = c.act;
        if (c.kgList) {
            fillKugouPlaylistCard(c);
            return;
        }
        final int total = c.all.size();
        int from = Math.max(0, Math.min(offset, total));
        int to = Math.min(from + PAGE, total);
        c.offset = from;

        c.rows.removeAllViews();
        c.ops.removeAllViews();
        int vipCnt = 0;
        for (MediaClient.Item x : c.all) {
            if (x.extra != null && x.extra.startsWith("VIP")) vipCnt++;
        }
        c.head.setText("网易云音乐 · " + c.keyword + "   第 " + (from + 1) + "–" + to + " 首 / 共 " + total + " 首"
                + (vipCnt > 0 ? "（会员 " + vipCnt + "）" : ""));

        for (int i = from; i < to; i++) {
            final MediaClient.Item it = c.all.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(act, 6);

            final android.widget.ImageView cov = new android.widget.ImageView(act);
            cov.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setCornerRadius(dp(act, 8));
            cbg.setColor(0xFFDCE8FF);
            cov.setBackground(cbg);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 34), dp(act, 34));
            clp.rightMargin = dp(act, 8);
            row.addView(cov, clp);
            if (it.cover != null && !it.cover.isEmpty()) {
                ImageLoader.load(it.cover, new ImageLoader.Callback() {
                    @Override
                    public void onLoaded(final android.graphics.Bitmap b) {
                        if (b == null) return;
                        cov.post(new Runnable() {
                            @Override
                            public void run() {
                                if (b.isRecycled()) return;
                                cov.setImageBitmap(b);
                            }
                        });
                    }
                });
            }

            LinearLayout txt = new LinearLayout(act);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(act);
            n.setText(it.title == null ? "" : it.title);
            n.setTextSize(12.5f);
            n.setTextColor(Ui.textPrimary(act));
            n.setMaxLines(2);
            n.getPaint().setFakeBoldText(true);
            txt.addView(n);
            final boolean vip = it.extra != null && it.extra.startsWith("VIP");
            String tail2 = it.extra == null ? "" : it.extra.trim();
            TextView dd = new TextView(act);
            dd.setText(oneLine(it.sub) + (tail2.isEmpty() ? "" : " · " + tail2));
            dd.setTextSize(10.5f);
            dd.setTextColor(vip ? 0xFF3B7BF6 : Ui.textSoft(act));
            dd.setMaxLines(1);
            txt.addView(dd);
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            final TextView play = new TextView(act);
            // 2.30.389：会员曲也能在 App 内放了（酷我补原唱），按钮回到「播放」
            play.setText("播放");
            play.setTextSize(11.5f);
            play.setGravity(Gravity.CENTER);
            play.setTextColor(0xFFFFFFFF);
            play.getPaint().setFakeBoldText(true);
            play.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(act, 54), dp(act, 28));
            plp.leftMargin = dp(act, 8);
            row.addView(play, plp);
            c.rows.addView(row, rlp);

            play.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    play.setText("取源…");
                    play.setEnabled(false);
                    // 2.30.387：点下去必须看得见在动。10 秒还没回就自己恢复，
                    // 以前按钮 disabled 卡死，用户只能说「点了没反应」
                    final Runnable[] unstick = new Runnable[1];
                    unstick[0] = new Runnable() {
                        @Override
                        public void run() {
                            play.setText("播放");
                            play.setEnabled(true);
                            Tip.show(act, "10 秒没取到，网络慢；免费曲多试一次，会员曲要先在设置里登网易云");
                        }
                    };
                    play.postDelayed(unstick[0], 10000);
                    final Runnable cancelStick = unstick[0];
                    // 2.30.383：把歌名一起给它 —— 会员曲取不到就自动换同曲免费版本
                    // 2.30.386：带上歌手，替代源必须同歌手同歌名，不许拿别人的版本冒充原曲
                    MediaClient.ensureAudioPerm(act);
                    MediaClient.songUrlEx(it.id, it.title, it.singer, new MediaClient.UrlCb2() {
                        @Override
                        public void onUrl(final String url, String error, final String note) {
                            act.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    play.removeCallbacks(cancelStick);
                                    play.setText("播放");
                                    play.setEnabled(true);
                                    if (url == null || url.isEmpty()) {
                                        Tip.show(act, error == null ? "这首取不到直链" : error);
                                        return;
                                    }
                                    try {
                                        String who = it.singer == null ? "" : it.singer.trim();
                                        String barTitle = (who.isEmpty() ? it.title : it.title + " · " + who)
                                                + (note == null ? "" : note);
                                        MediaBar.play(act, barTitle, url);
                                    } catch (Throwable e) {
                                        Tip.show(act, "播放失败：" + e);
                                    }
                                }
                            });
                        }
                    });
                }
            });
        }

        TextView info = new TextView(act);
        info.setText((from + 1) + "–" + to + " / " + total);
        info.setTextSize(10.5f);
        info.setTextColor(Ui.textSoft(act));
        c.ops.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        if (to < total) {
            TextView next = cardButton(act, "下一页", false);
            c.ops.addView(next, new LinearLayout.LayoutParams(dp(act, 62), dp(act, 28)));
            next.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fillMusicCard(c, to);
                    if (c.scroll != null) c.scroll.run();
                }
            });
        } else if (total > PAGE) {
            TextView first = cardButton(act, "第一页", false);
            c.ops.addView(first, new LinearLayout.LayoutParams(dp(act, 62), dp(act, 28)));
            first.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fillMusicCard(c, 0);
                    if (c.scroll != null) c.scroll.run();
                }
            });
        }
    }

    /** 独立音乐卡（老路径兼容）。 */
    private static void addMusicCard(final Activity act, final LinearLayout list,
                                     final View bubble, final Runnable scroll, final String kw,
                                     final List<MediaClient.Item> all, final int offset) {
        MusicCard c = new MusicCard();
        c.act = act;
        c.list = list;
        c.scroll = scroll;
        c.keyword = kw == null ? "" : kw;
        if (all != null) c.all.addAll(all);
        buildMusicCard(act, list, scroll, c);
        fillMusicCard(c, offset);
    }
    private static void ask(final Activity act, final LinearLayout list,
                            final TextView send, final TextView meta, final Runnable scroll,
                            String q, String attach, String attachName, String image,
                            final TextView bubble) {
        stickBottom = true;          // 发出去就是要看回复，先把跟随打开
        if (send != null) {
            send.setEnabled(false);
            send.setAlpha(0.7f);
        }
        if (meta != null) meta.setText(metaText(act));
        // 2.30.31：带上最近 12 条（不含刚发这条），多轮能接得上
        String hist = AiStore.recentText(act, 12, 1);
        // 2.30.35：档位由 AiClient 按问句难度自动判，界面上只显示「思考中 · 中档」这一行进度
        final int effort = AiClient.autoEffort(q);
        if (effort != AiClient.EFFORT_LOW) {
            bubble.setText("思考中 · " + AiClient.effortCn(effort) + "档…");
        }
        final boolean[] silent = {false};
        // 2.30.47：本轮流程区的插入游标，从正文气泡的位置开始，思考/工具/卡片全往下排，
        // 正文气泡被一直顶在最底下 —— 新内容是从下往上挤的。
        // 容器建不出来就整个流程区降级为 null：思考/工具/卡片都不画，但正文和错误照常出，
        // 绝不允许因为一块中间过程没插进去就把整条回复也吞了（2.30.48 的硬兜底）。
        LinearLayout tmpFlow;
        try {
            tmpFlow = newFlow(act, list, bubble);
        } catch (Throwable e) {
            tmpFlow = null;
        }
        final LinearLayout flow = tmpFlow;
        final Object[] cardHolder = {null};   // [0] = RepoCard / MusicCard，一张卡反复用
        View tmpRun = null;
        try {
            tmpRun = addRunRow(act, flow, "运行中 · 深度思考…");
        } catch (Throwable ignored) {
        }
        final View runRow = tmpRun;
        if (scroll != null) scroll.run();
        AiClient.chat(act, q, attach, attachName, image, hist, new AiClient.ToolRunner() {
            @Override
            public String run(String name, String args) {
                return toolRun(act, list, scroll, flow, silent, cardHolder, name, args);
            }
        }, new AiClient.Sink() {
            @Override
            public void onReason(String effortCn, String think) {
                // 思考挂在气泡上面、正文永远在最下面（2.30.45）
                addThinkRow(act, flow, think, effortCn);
                if (scroll != null) scroll.run();
            }

            @Override
            public void onTool(String line) {
                addToolRow(act, flow, line);
                if (scroll != null) scroll.run();
            }
        }, new AiClient.Callback() {
            @Override
            public void onOk(String reply) {
                // 2.30.34/35：回答里可能带 [[ACT:xxx|参数]] 命令，由这里接手执行
                String r = (reply == null || reply.trim().isEmpty()) ? "（空回复）"
                        : runMarkup(act, reply, new Hook() {
                    @Override
                    public void onLocal(String kw) {
                        runSearch(act, list, send, meta, scroll, null, kw, false, false);
                    }

                    @Override
                    public void onDownload(String fullName) {
                        downloadByRepo(act, list, scroll, fullName);
                    }
                });
                removeRunRow(flow, runRow);
                if (silent[0] && cardHolder[0] != null) {
                    // 2.30.46：卡片已经把这批资源列全了，模型那段复述不要了，气泡直接收起
                    bubble.setVisibility(View.GONE);
                    AiStore.append(act, "ai", "（已出资源卡片）", null);
                    if (send != null) {
                        send.setEnabled(true);
                        send.setAlpha(1f);
                    }
                    if (scroll != null) scroll.run();
                    if (meta != null) meta.setText(metaText(act));
                    return;
                }
                bubble.setText(r);
                AiStore.append(act, "ai", r, null);
                if (meta != null) meta.setText(metaText(act));
                if (send != null) {
                    send.setEnabled(true);
                    send.setAlpha(1f);
                }
                if (scroll != null) scroll.run();
            }

            @Override
            public void onErr(String message) {
                removeRunRow(flow, runRow);
                String r = "请求失败：" + message;
                // 2.30.229 照稿：报错不再塞进灰气泡，改成独立错误卡
                bubble.setVisibility(View.GONE);
                addErrorCard(act, list, r, System.currentTimeMillis());
                AiStore.append(act, "ai", r, null);
                if (send != null) {
                    send.setEnabled(true);
                    send.setAlpha(1f);
                }
                if (scroll != null) scroll.run();
            }
        });
    }

    /**
     * 思考过程行（2.30.35）：灰色小字，默认只显示前两行，点一下展开全文、再点收起。
     *
     * <p>为什么单独一条：思考动辄上千字，塞进回答那个气泡会把正文淹掉。
     */
    /** 工具调用行（2.30.42）：一行灰字「→ web_search …」，跑完不删，留着给用户看过程。 */
    private static void addToolRow(final Activity act, final LinearLayout flow, String line) {
        if (line == null || line.trim().isEmpty()) return;
        TextView tv = new TextView(act);
        tv.setText(line.trim());
        tv.setTextSize(10.5f);
        tv.setTextColor(Ui.textSoft(act));
        tv.setPadding(dp(act, 10), dp(act, 3), dp(act, 10), dp(act, 3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(act, 4);
        lp.leftMargin = dp(act, 2);
        flowAdd(flow, tv, lp);
    }

    /**
     * 工具分发（2.30.42）：跑在 ai-agent 后台线程；要碰界面的（跳页、取包）切回主线程再执行。
     * 返回值就是回灌给模型的 tool 消息内容。
     */
    private static String toolRun(final Activity act, final LinearLayout list, final Runnable scroll,
                                  final LinearLayout flow, final boolean[] silent,
                                  final Object[] cardHolder, final String name, String args) {
        if (name == null) return "工具名为空";
        if ("search_repo".equals(name)) {
            final String kw = quickArg(args, "query");
            if (kw.isEmpty()) return "关键词为空";
            final List<Repo> raw = AiTools.repoList(kw);
            if (raw.isEmpty()) return "站内 0 条结果（关键词：" + kw + "）";
            final List<Repo> all = rank(raw, kw);
            final List<Repo> use = all.isEmpty() ? raw : all;
            final java.util.ArrayList<Repo> list2 = new java.util.ArrayList<>(use);
            final RepoCard live = (cardHolder != null && cardHolder[0] instanceof RepoCard)
                    ? (RepoCard) cardHolder[0] : null;
            if (act != null) {
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            RepoCard c = live;
                            if (c == null || !(c.box.getParent() instanceof LinearLayout)) {
                                c = new RepoCard();
                                c.act = act;
                                c.list = list;
                                c.scroll = scroll;
                                buildRepoCard(act, flow, scroll, c);
                                if (cardHolder != null) cardHolder[0] = c;
                            }
                            c.question = null;
                            c.keyword = kw;
                            c.aiSwitched = false;
                            c.all.clear();
                            c.all.addAll(list2);
                            fillRepoCard(c, 0);
                            AiStore.appendCard(act, kw, reposToJson(list2, 20));
                            silent[0] = true;
                            if (scroll != null) scroll.run();
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
            StringBuilder sb = new StringBuilder("已在界面出候选卡（可下一页 / AI 换词 / 点主页 / 点下载），前 10 个：\n");
            int n = 0;
            for (Repo r : list2) {
                if (n++ >= PAGE) break;
                sb.append(n).append(". ").append(r.fullName)
                        .append(r.stars > 0 ? " ★" + r.stars : "")
                        .append(r.desc == null || r.desc.isEmpty() ? "" : " " + oneLine(r.desc))
                        .append("\n");
            }
            return sb.toString();
        }
        if ("search_music".equals(name)) {
            final String kw = quickArg(args, "query");
            if (kw.isEmpty()) return "关键词为空";
            final List<MediaClient.Item> items = AiTools.musicList(kw);
            if (items.isEmpty()) return "没搜到音乐（关键词：" + kw + "）";
            final MusicCard liveM = (cardHolder != null && cardHolder[0] instanceof MusicCard)
                    ? (MusicCard) cardHolder[0] : null;
            if (act != null) {
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            MusicCard c = liveM;
                            if (c == null || !(c.box.getParent() instanceof LinearLayout)) {
                                c = new MusicCard();
                                c.act = act;
                                c.list = list;
                                c.scroll = scroll;
                                buildMusicCard(act, flow, scroll, c);
                                if (cardHolder != null) cardHolder[0] = c;
                            }
                            c.keyword = kw;
                            c.all.clear();
                            c.all.addAll(items);
                            fillMusicCard(c, 0);
                            // 2.30.384：卡片落盘，面板关了再进来还能点
                            AiStore.appendMusicCard(act, kw, false, items);
                            silent[0] = true;
                            if (scroll != null) scroll.run();
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
            return AiTools.describeMusic(items, kw);
        }
        if ("kugou_playlists".equals(name)) {
            final List<MediaClient.Item> lists = AiTools.kugouPlaylists();
            if (lists.isEmpty()) return AiTools.describePlaylists(lists);
            final MusicCard liveP = (cardHolder != null && cardHolder[0] instanceof MusicCard)
                    ? (MusicCard) cardHolder[0] : null;
            if (act != null) {
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            MusicCard c = liveP;
                            if (c == null || !(c.box.getParent() instanceof LinearLayout)) {
                                c = new MusicCard();
                                c.act = act;
                                c.list = list;
                                c.scroll = scroll;
                                buildMusicCard(act, flow, scroll, c);
                                if (cardHolder != null) cardHolder[0] = c;
                            }
                            c.kgList = true;
                            AiStore.appendMusicCard(act, c.keyword, true, lists);
                            c.keyword = "我的歌单";
                            c.all.clear();
                            c.all.addAll(lists);
                            fillMusicCard(c, 0);
                            silent[0] = true;
                            if (scroll != null) scroll.run();
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
            return AiTools.describePlaylists(lists);
        }
        if ("kugou_playlist_songs".equals(name)) {
            final String want = quickArg(args, "query");
            final List<MediaClient.Item> lists = AiTools.kugouPlaylists();
            if (lists.isEmpty()) return "没拿到酷狗歌单（设置里没填 Cookie 或歌单为空）";
            MediaClient.Item pick = lists.get(0);
            if (!want.isEmpty()) {
                for (MediaClient.Item l : lists) {
                    if (l.title != null && l.title.contains(want)) {
                        pick = l;
                        break;
                    }
                }
            }
            final MediaClient.Item picked = pick;
            final String gid = picked.id != null && picked.id.startsWith("pl:") ? picked.id.substring(3) : picked.id;
            final List<MediaClient.Item> songs = AiTools.kugouPlaylistSongs(gid);
            if (songs.isEmpty()) return "歌单「" + picked.title + "」里没拿到歌";
            final MusicCard liveS = (cardHolder != null && cardHolder[0] instanceof MusicCard)
                    ? (MusicCard) cardHolder[0] : null;
            if (act != null) {
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            MusicCard c = liveS;
                            if (c == null || !(c.box.getParent() instanceof LinearLayout)) {
                                c = new MusicCard();
                                c.act = act;
                                c.list = list;
                                c.scroll = scroll;
                                buildMusicCard(act, flow, scroll, c);
                                if (cardHolder != null) cardHolder[0] = c;
                            }
                            c.kgList = false;
                            c.keyword = picked.title == null ? "" : picked.title;
                            c.all.clear();
                            c.all.addAll(songs);
                            fillMusicCard(c, 0);
                            AiStore.appendMusicCard(act, c.keyword, false, songs);
                            silent[0] = true;
                            if (scroll != null) scroll.run();
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
            return AiTools.describeMusic(songs, picked.title == null ? "" : picked.title);
        }

        if ("web_search".equals(name) || "web_fetch".equals(name)
                || "installed_app".equals(name) || "device_info".equals(name)
                || "remember".equals(name) || "recall".equals(name)) {
            return AiTools.run(act, name, args);
        }
        if ("open_page".equals(name)) {
            final String page = quickArg(args, "page");
            if (act == null) return "没有界面可跳";
            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (act instanceof MainActivity) ((MainActivity) act).aiGo(page);
                    } catch (Throwable ignored) {
                    }
                }
            });
            return "已跳转到「" + page + "」页面";
        }
        if ("download_release".equals(name)) {
            final String repo = quickArg(args, "repo");
            if (repo.isEmpty()) return "repo 为空，要 owner/repo";
            if (act == null) return "没有界面可操作";
            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    downloadByRepo(act, list, scroll, repo);
                }
            });
            return "已把 " + repo + " 的最新 Release 交给下载流程（弹选择框请用户确认）";
        }
        return "没有这个工具：" + name;
    }

    /** 从工具参数 JSON 里抠一个字符串字段（不依赖 org.json 的异常路径）。 */
    private static String quickArg(String args, String key) {
        if (args == null) return "";
        try {
            org.json.JSONObject o = new org.json.JSONObject(args);
            String v = o.optString(key, "");
            return v == null ? "" : v.trim();
        } catch (Throwable e) {
            return "";
        }
    }

    private static void addThinkRow(final Activity act, final LinearLayout flow,
                                    final String think, final String effortCn) {
        if (think == null || think.trim().isEmpty()) return;
        String full = think.trim();
        final String brief = brief(full, 120);
        final TextView tv = new TextView(act);
        tv.setText("思考 · " + effortCn + "档 · 点开\n" + brief);
        tv.setTextSize(10.5f);
        tv.setTextColor(Ui.textSoft(act));
        tv.setLineSpacing(dp(act, 1), 1f);
        tv.setPadding(dp(act, 10), dp(act, 7), dp(act, 10), dp(act, 7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 12));
        bg.setColor(0x33FFFFFF);
        bg.setStroke(Math.max(1, dp(act, 1)), Ui.rimSoft(act));
        tv.setBackground(bg);
        final boolean[] open = {false};
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open[0] = !open[0];
                tv.setText(open[0] ? ("思考 · " + effortCn + "档 · 收起\n" + full)
                        : ("思考 · " + effortCn + "档 · 点开\n" + brief));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(act, 6);
        lp.rightMargin = dp(act, 6);
        flowAdd(flow, tv, lp);
    }

    /** 把新视图插到参考视图（正文气泡）前面，保证「思考 → 工具 → 正文」这个顺序。 */
    private static void insertBefore(LinearLayout list, View v, LinearLayout.LayoutParams lp, View ref) {
        try {
            int idx = ref == null ? -1 : list.indexOfChild(ref);
            if (idx >= 0) list.addView(v, idx, lp);
            else list.addView(v, lp);
        } catch (Throwable e) {
            try {
                list.addView(v, lp);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 运行指示：一个小转圈 + 一行字，请求时挂上、回来就摘掉（2.30.45）。 */
    private static View addRunRow(Activity act, final LinearLayout flow, String text) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 8), dp(act, 4), dp(act, 10), dp(act, 4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 12));
        bg.setColor(0x26FFFFFF);
        row.setBackground(bg);
        android.widget.ProgressBar pb = new android.widget.ProgressBar(act, null,
                android.R.attr.progressBarStyleSmall);
        pb.setIndeterminate(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(act, 16), dp(act, 16));
        plp.rightMargin = dp(act, 6);
        row.addView(pb, plp);
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTextColor(Ui.textSoft(act));
        row.addView(tv, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.topMargin = dp(act, 5);
        flowAdd(flow, row, rlp);
        return row;
    }

    private static void removeRunRow(final LinearLayout list, View row) {
        try {
            if (row != null && row.getParent() == list) list.removeView(row);
        } catch (Throwable ignored) {
        }
    }

    /** 取前 n 个字符，换行压成一个空格，末尾加省略号。 */
    private static String brief(String s, int n) {
        String t = s.replace('\n', ' ').replaceAll("\\s+", " ").trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }

    /** 副标题只留历史条数（2.30.45：模型 ID 一个都不显示）。 */
    private static String metaText(Activity act) {
        return "历史 " + AiStore.count(act) + " 条";
    }

    /**
     * 搜到的原始列表 → 可用列表（2.30.31）。
     *
     * <p>只做三件事，**不动 GitHub 自己给的相关度顺序**：
     * <ol>
     *   <li>扔掉「awesome 合集 / 教程 / curated list」这类不是软件本体的仓库；</li>
     *   <li>名字**正好等于**关键词的仓库提到第一（搜 magisk 第一个就该是 topjohnwu/Magisk）；</li>
     *   <li>fork 整组挪到最后（fork 基本不是本体，但保留着可看）。</li>
     * </ol>
     *
     * <p>之前试过自己按「名字命中 + 星数」打分排序，结果搜 magisk 把 65210 星的本体排到
     * 第 7、把 200 星的 exploit 项目排到第 4 —— 本地打分比不过 GitHub 的相关度模型，撤了。
     */
    private static List<Repo> rank(List<Repo> data, String keyword) {
        List<Repo> exact = new ArrayList<>();
        List<Repo> normal = new ArrayList<>();
        List<Repo> forks = new ArrayList<>();
        if (data == null) return exact;
        String k = keyword == null ? "" : keyword.toLowerCase(Locale.ROOT)
                .replace(" ", "").replace("-", "").replace("_", "");
        for (Repo r : data) {
            if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
            String d = (r.desc == null ? "" : r.desc).toLowerCase(Locale.ROOT);
            if (d.contains("awesome") || d.contains("curated list") || d.contains("collection of")
                    || d.contains("tutorial") || d.contains("教程") || d.contains("list of")
                    || d.contains("a guide to") || d.contains("resources for")) continue;
            String n = (r.name == null ? "" : r.name.toLowerCase(Locale.ROOT))
                    .replace(" ", "").replace("-", "").replace("_", "");
            if (!k.isEmpty() && n.equals(k)) exact.add(r);
            else if (r.fork) forks.add(r);
            else normal.add(r);
        }
        List<Repo> out = new ArrayList<>(exact);
        out.addAll(normal);
        out.addAll(forks);
        return out;
    }

    /** 容器给的类型是 image/*，但扩展名看不出来（比如从相册选的没后缀）。 */
    private static boolean mimeIsImage(Activity act, android.net.Uri u) {
        try {
            String m = act.getContentResolver().getType(u);
            return m != null && m.startsWith("image/");
        } catch (Throwable e) {
            return false;
        }
    }

    /** 模型回的关键词常带引号/句号/前缀，剥干净；一行都留不下就返回空。 */
    private static String tidyKeyword(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        int nl = s.indexOf('\n');
        if (nl > 0) s = s.substring(0, nl);
        s = s.replace("`", "").replace("\"", "").replace("'", "")
                .replace("关键词：", "").replace("关键词:", "").trim();
        s = s.replaceAll("^[\\s:：\\-•·0-9.]+", "").trim();
        s = s.replaceAll("[。.，,；;！!？?]+$", "").trim();
        if (s.length() > 40) s = s.substring(0, 40);
        return s;
    }

    /**
     * 本地动作（2.30.32）：这几件事不需要模型，识别到直接做。
     *
     * <p>命中后返回 true，调用方负责关面板。只做「跳页」这一类无副作用的，
     * 删数据/改设置不代劳 —— 那种自作主张出事没法回滚。
     */
    private static boolean tryLocalAction(Activity act, String q) {
        if (!(act instanceof MainActivity)) return false;
        String t = q.trim();
        String low = t.toLowerCase(Locale.ROOT);
        boolean verb = t.startsWith("打开") || t.startsWith("进入") || t.startsWith("去")
                || t.startsWith("跳到") || t.startsWith("切换")
                || t.contains("帮我打开") || t.contains("带我") || low.startsWith("open ");
        if (!verb) return false;

        String page = null;
        if (t.contains("设置") || low.contains("setting")) page = "settings";
        else if (t.contains("下载任务") || t.contains("下载页") || t.contains("下载列表")) page = "download";
        else if (t.contains("商店") || t.contains("首页")) page = "store";
        else if (t.contains("关注")) page = "follow";
        else if (t.contains("消息")) page = "msg";
        else if (low.contains("github")) page = "gh";
        if (page == null) return false;

        boolean ok = ((MainActivity) act).aiGo(page);
        AiStore.append(act, "user", q, null);
        AiStore.append(act, "ai", ok ? "已打开「" + pageCn(page) + "」" : "这个页面现在打不开", null);
        return ok;
    }

    private static String pageCn(String page) {
        if ("settings".equals(page)) return "设置";
        if ("download".equals(page)) return "下载任务";
        if ("store".equals(page)) return "商店";
        if ("follow".equals(page)) return "关注更新";
        if ("msg".equals(page)) return "消息";
        if ("gh".equals(page)) return "GitHub";
        return page;
    }

    /**
     * 模型的「动作标记」回调（2.30.37 只留站内两件事）。
     *
     * <p>站外搜索整层移除：模型不再有 web / music / video / url 这些出网命令，
     * 只剩 {@code [[ACT:search|词]]} 站内搜仓库 和 {@code [[ACT:dl|owner/repo]]} 站内取包。
     */
    private interface Hook {
        void onLocal(String kw);

        void onDownload(String fullName);
    }

    private static String runMarkup(Activity act, String reply) {
        return runMarkup(act, reply, null);
    }

    /**
     * 处理模型回答里的动作标记：{@code [[ACT:open|settings]]} / {@code [[ACT:web|词]]} / {@code [[ACT:search|词]]}。
     *
     * <p>标记在执行后从文本里剥掉，用户看到的还是一句人话，不会冒出方括号。
     */
    /**
     * 处理模型回答里的动作标记：{@code [[ACT:open|settings]]} / {@code [[ACT:search|词]]} / {@code [[ACT:dl|owner/repo]]}。
     *
     * <p>标记在执行后从文本里剥掉，用户看到的还是一句人话，不会冒出方括号。
     */
    private static String runMarkup(Activity act, String reply, final Hook hook) {
        if (reply == null) return "";
        String out = reply;
        try {
            Matcher m = Pattern.compile("\\[\\[ACT:(open|search|dl)\\|([^\\]]+)\\]\\]").matcher(reply);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String kind = m.group(1);
                String arg = m.group(2).trim();
                if ("open".equals(kind)) {
                    if (act instanceof MainActivity) ((MainActivity) act).aiGo(arg);
                } else if (hook == null || arg.isEmpty()) {
                    // 没接命令执行就只把标记剥掉
                } else if ("search".equals(kind)) {
                    hook.onLocal(arg);
                } else if ("dl".equals(kind)) {
                    hook.onDownload(arg);
                }
                m.appendReplacement(sb, "");
            }
            m.appendTail(sb);
            out = sb.toString();
        } catch (Throwable ignored) {
        }
        return out.trim();
    }

    /** 候选行头像：26dp 圆形。取不到图就留淡色圆底，不闪白方块。 */
    /** 稿 .error-card：独立报错卡 —— 图标 + 标题 + 等宽时间 + 正文 + 两枚可用动作 */
    private static void addErrorCard(final Activity act, final LinearLayout list,
                                     String raw, long t) {
        String body = raw == null ? "" : raw.replaceFirst("^请求失败[:：]\\s*", "");
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(HTTP\\s*\\d{3})").matcher(body);
        String code = m.find() ? m.group(1).replace("HTTP", "HTTP ") : "";
        String titleTxt = code.isEmpty() ? "请求失败" : "请求失败 · " + code.trim();

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setCornerRadius(dp(act, 16));
        cbg.setColor(Ui.isDark(act) ? 0xFF2A1B18 : 0xFFFFF8F6);
        cbg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF6B3227 : 0xFFFFD9D0);
        card.setBackground(cbg);
        card.setPadding(dp(act, 12), dp(act, 11), dp(act, 12), dp(act, 11));

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView ico = new TextView(act);
        ico.setText("!");
        ico.setTextSize(12f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.getPaint().setFakeBoldText(true);
        ico.setTextColor(Ui.isDark(act) ? 0xFFFFB6A4 : 0xFFD84A2A);
        GradientDrawable ig = new GradientDrawable();
        ig.setCornerRadius(dp(act, 7));
        ig.setColor(Ui.isDark(act) ? 0xFF3B211C : 0xFFFFE6DF);
        ico.setBackground(ig);
        row.addView(ico, new LinearLayout.LayoutParams(dp(act, 22), dp(act, 22)));

        TextView title = new TextView(act);
        title.setText(titleTxt);
        title.setTextSize(13f);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(Ui.isDark(act) ? 0xFFFF9A80 : 0xFFB8361A);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = dp(act, 7);
        row.addView(title, tlp);

        TextView tm = new TextView(act);
        tm.setText(new SimpleDateFormat("HH:mm", Locale.CHINA)
                .format(new Date(t > 0 ? t : System.currentTimeMillis())));
        tm.setTextSize(10f);
        tm.setTypeface(android.graphics.Typeface.MONOSPACE);
        tm.setTextColor(Ui.isDark(act) ? 0xFF8A6E66 : 0xFFB89892);
        row.addView(tm);
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));

        TextView bodyTv = new TextView(act);
        bodyTv.setText(body);
        bodyTv.setTextSize(12f);
        bodyTv.setLineSpacing(dp(act, 3), 1f);
        bodyTv.setTextColor(Ui.isDark(act) ? 0xFFC9A79D : 0xFF6E443C);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(act, 6);
        card.addView(bodyTv, blp);

        LinearLayout ops = new LinearLayout(act);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
        olp.topMargin = dp(act, 8);
        final TextView copy = errChip(act, "复制错误", true);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            act.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(
                            android.content.ClipData.newPlainText("ai-error", raw));
                    Tip.show(act, "已复制");
                } catch (Throwable ignored) {
                }
            }
        });
        ops.addView(copy);
        TextView logs = errChip(act, "看日志", false);
        logs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    act.startActivity(new Intent(act, LogActivity.class));
                } catch (Throwable e) {
                    Tip.show(act, "打不开日志：" + e);
                }
            }
        });
        LinearLayout.LayoutParams glp2 = new LinearLayout.LayoutParams(-2, -2);
        glp2.leftMargin = dp(act, 6);
        ops.addView(logs, glp2);
        card.addView(ops, olp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(act, 9);
        list.addView(card, clp);
    }

    private static TextView errChip(Activity act, String text, boolean primary) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(11f);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.getPaint().setFakeBoldText(true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(act, 999));
        if (primary) {
            g.setColor(0xFFD84A2A);
            b.setTextColor(0xFFFFFFFF);
        } else {
            g.setColor(Ui.isDark(act) ? 0xFF31201C : 0xFFFFFFFF);
            g.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF6B3227 : 0xFFF5C2B5);
            b.setTextColor(Ui.isDark(act) ? 0xFFFF9A80 : 0xFFC23E20);
        }
        b.setBackground(g);
        b.setPadding(dp(act, 9), dp(act, 5), dp(act, 9), dp(act, 5));
        return b;
    }

    /** 稿 .time-divider：居中胶囊 + 灰紫小字 */
    private static void addTimeDivider(Activity act, LinearLayout list, String label) {
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextSize(10.5f);
        tv.setIncludeFontPadding(false);
        tv.getPaint().setFakeBoldText(true);
        tv.setTextColor(Ui.isDark(act) ? 0xFF8B84A0 : 0xFF9A92B2);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(act, 999));
        g.setColor(Ui.isDark(act) ? 0xFF241F33 : 0xFFF2EFFA);
        tv.setBackground(g);
        tv.setPadding(dp(act, 9), dp(act, 2), dp(act, 9), dp(act, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(act, 10);
        lp.bottomMargin = dp(act, 2);
        list.addView(tv, lp);
    }

    private static String dayLabel(long t) {
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        String hm = new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(t));
        boolean sameDay = now.get(java.util.Calendar.YEAR) == c.get(java.util.Calendar.YEAR)
                && now.get(java.util.Calendar.DAY_OF_YEAR) == c.get(java.util.Calendar.DAY_OF_YEAR);
        if (sameDay) return "今天 " + hm;
        now.add(java.util.Calendar.DAY_OF_YEAR, -1);
        boolean yesterday = now.get(java.util.Calendar.YEAR) == c.get(java.util.Calendar.YEAR)
                && now.get(java.util.Calendar.DAY_OF_YEAR) == c.get(java.util.Calendar.DAY_OF_YEAR);
        if (yesterday) return "昨天 " + hm;
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(t));
    }

    /** 聊天面板底板：30dp 圆角 + 白 97% + 1px 白边（稿 .chat-sheet） */
    private static GradientDrawable chatSheetBg(Activity act, float radiusDp) {
        // 2.30.469：AI 聊天大圆角底板跟当前主题配色走
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.winTop(act), Theme.winBottom(act)});
        g.setCornerRadius(dp(act, radiusDp));
        g.setStroke(Math.max(1, dp(act, 1)), Theme.winStroke(act));
        return g;
    }

    /** AI 头像块：40dp 圆角方块紫渐变 + 白星 + 右下在线绿点 */
    private static android.widget.FrameLayout aiAvatarBox(final Activity act) {
        android.widget.FrameLayout box = new android.widget.FrameLayout(act);
        View core = new View(act) {
            private final android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path star = new android.graphics.Path();
            // 2.30.368：渐变与矩形按尺寸缓存 —— 原来每次重绘都 new 一个 LinearGradient + RectF
            private final android.graphics.RectF boxRect = new android.graphics.RectF();
            private android.graphics.Shader bgShader;
            private int bgW = -1, bgH = -1;

            @Override
            protected void onDraw(android.graphics.Canvas cv) {
                float w = getWidth(), h = getHeight(), r = Math.min(w, h) * 0.35f;
                if (bgShader == null || bgW != (int) w || bgH != (int) h) {
                    bgShader = new android.graphics.LinearGradient(0, 0, w, h,
                            new int[]{0xFFB79EFF, 0xFF7C5CFF, 0xFF5E3CE8},
                            new float[]{0f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                    bgW = (int) w;
                    bgH = (int) h;
                }
                pt.setShader(bgShader);
                boxRect.set(0, 0, w, h);
                cv.drawRoundRect(boxRect, r, r, pt);
                pt.setShader(null);
                // 五角星（极坐标，外 0.34 内 0.145）
                star.reset();
                float cx = w * 0.46f, cy = h * 0.44f, R = Math.min(w, h) * 0.34f, r2 = R * 0.43f;
                for (int i = 0; i < 10; i++) {
                    double ang = -Math.PI / 2 + i * Math.PI / 5;
                    float rad = (i % 2 == 0) ? R : r2;
                    float x = cx + (float) (Math.cos(ang) * rad);
                    float y = cy + (float) (Math.sin(ang) * rad);
                    if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
                }
                star.close();
                pt.setColor(0xFFFFFFFF);
                cv.drawPath(star, pt);
                pt.setAlpha(226);
                cv.drawCircle(w * 0.72f, h * 0.74f, Math.min(w, h) * 0.09f, pt);
                pt.setAlpha(255);
            }
        };
        box.addView(core, new android.widget.FrameLayout.LayoutParams(-1, -1));

        View dot = new View(act);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(0xFF20C15A);
        dg.setStroke(Math.max(1, dp(act, 2)), Ui.isDark(act) ? 0xFF1A1526 : 0xFFFFFFFF);
        dot.setBackground(dg);
        android.widget.FrameLayout.LayoutParams dlp = new android.widget.FrameLayout.LayoutParams(
                dp(act, 10), dp(act, 10));
        dlp.gravity = Gravity.END | Gravity.BOTTOM;
        dlp.rightMargin = dp(act, 1);
        dlp.bottomMargin = dp(act, 1);
        box.addView(dot, dlp);
        return box;
    }

    /** 头像没图时垫一枚字母块（稿：36dp 圆角 11dp、渐变底、大写首字母） */
    private static void bindLetterFallback(final Activity act, final android.widget.ImageView iv, Repo r) {
        String src = r == null ? "" : (r.name == null ? "" : r.name.trim());
        String letter = src.isEmpty() ? "R" : src.substring(0, 1).toUpperCase(Locale.CHINA);
        int[][] sets = {{0xFF8E7BFF, 0xFF5E42E8}, {0xFFFF88A8, 0xFFE04476}, {0xFF6EA0FF, 0xFF3D6EFF}};
        int k = Math.abs((r == null || r.fullName == null ? letter : r.fullName).hashCode()) % 3;
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, sets[k]);
        g.setCornerRadius(dp(act, 11));
        iv.setBackground(g);
        // 图没加载出来时，ImageView 里放一枚字母 —— 先塞进 tag，加载成功会被 setImageBitmap 覆盖
        try {
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    dp(act, 36), dp(act, 36), android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            pt.setColor(0xFFFFFFFF);
            pt.setTextSize(dp(act, 16));
            pt.setFakeBoldText(true);
            pt.setTextAlign(android.graphics.Paint.Align.CENTER);
            pt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            float cy = bmp.getHeight() / 2f - (pt.descent() + pt.ascent()) / 2f;
            cv.drawText(letter, bmp.getWidth() / 2f, cy, pt);
            iv.setImageBitmap(bmp);
        } catch (Throwable ignored) {
        }
    }

    /** 资源行的主次按钮：下载=紫渐变白字、主页=浅紫底紫字（稿的 repo-btn 两态） */
    private static void styleRepoBtn(Activity act, TextView b, boolean primary) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(act, 999));
        if (primary) {
            g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF7C5CFF, 0xFF9B7EFF});
            g.setCornerRadius(dp(act, 999));
            b.setTextColor(0xFFFFFFFF);
        } else {
            g.setColor(Ui.isDark(act) ? 0xFF2C2444 : 0xFFEFEAFF);
            g.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF4A3E72 : 0xFFDDD3FF);
            b.setTextColor(Ui.isDark(act) ? 0xFFBFAEFF : 0xFF6C4DFF);
        }
        b.setBackground(g);
    }

    private static void bindAvatar(final Activity act, final android.widget.ImageView iv, Repo r) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(act, 11));
        g.setColor(0x1A7C5CFF);
        iv.setBackground(g);
        String url = r == null ? "" : r.avatarUrl;
        if (url == null || url.isEmpty()) return;
        try {
            ImageLoader.load(url, new ImageLoader.Callback() {
                @Override
                public void onLoaded(android.graphics.Bitmap bmp) {
                    if (bmp == null) return;
                    try {
                        iv.setImageBitmap(circleOf(bmp));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 位图裁成圆形（centerCrop 后画圆），头像用。 */
    private static android.graphics.Bitmap circleOf(android.graphics.Bitmap src) {
        int d = Math.min(src.getWidth(), src.getHeight());
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                d, d, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        android.graphics.BitmapShader sh = new android.graphics.BitmapShader(
                src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
        android.graphics.Matrix m = new android.graphics.Matrix();
        float scale = d / (float) Math.min(src.getWidth(), src.getHeight());
        m.setScale(scale, scale);
        m.postTranslate((d - src.getWidth() * scale) / 2f, (d - src.getHeight() * scale) / 2f);
        sh.setLocalMatrix(m);
        p.setShader(sh);
        // 2.30.229 照稿：头像改成圆角方块（11/36 ≈ 0.30 半径），不再是纯圆
        cv.drawRoundRect(new android.graphics.RectF(0, 0, d, d), d * 0.30f, d * 0.30f, p);
        return out;
    }

    /** 候选卡落盘用：只存重建需要的字段（头像 URL 也存，重开面板还能看到图）。 */
    private static JSONArray reposToJson(List<Repo> list, int max) {
        JSONArray arr = new JSONArray();
        if (list == null) return arr;
        for (int i = 0; i < list.size() && i < max; i++) {
            Repo r = list.get(i);
            if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("full", r.fullName);
                o.put("desc", oneLine(r.desc));
                o.put("stars", r.stars);
                o.put("lang", r.lang == null ? "" : r.lang);
                o.put("avatar", r.avatarUrl == null ? "" : r.avatarUrl);
                o.put("fork", r.fork);
                o.put("src", r.source == null ? "gh" : r.source);
                arr.put(o);
            } catch (Throwable ignored) {
            }
        }
        return arr;
    }

    /** 落盘数据 → Repo 列表（重开面板时重建候选卡）。 */
    private static List<Repo> reposFromJson(JSONArray a) {
        List<Repo> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String full = o.optString("full", "");
            if (full.isEmpty()) continue;
            Repo r = Repo.of(full, o.optString("desc", ""));
            r.stars = o.optInt("stars", 0);
            r.lang = o.optString("lang", "");
            r.avatarUrl = o.optString("avatar", "");
            r.fork = o.optBoolean("fork", false);
            String src = o.optString("src", "gh");
            if ("ge".equals(src)) r.source = Repo.GE;
            out.add(r);
        }
        return out;
    }

    /** 音乐卡 items 反序列化（2.30.384）。字段缺了也不炸，缺 id 的行跳过。 */
    private static List<MediaClient.Item> itemsFromJson(JSONArray arr) {
        List<MediaClient.Item> out = new ArrayList<MediaClient.Item>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            if (id.isEmpty()) continue;
            MediaClient.Item it = new MediaClient.Item();
            it.kind = MediaClient.MUSIC;
            it.id = id;
            it.title = o.optString("title", "");
            it.sub = o.optString("sub", "");
            it.extra = o.optString("extra", "");
            it.cover = o.optString("cover", "");
            it.singer = o.optString("singer", "");
            out.add(it);
        }
        return out;
    }

    /**
     * 拉酷狗 App 搜这首（会员身份在酷狗那边是真的，能放整首）。
     *
     * <p>2.30.387：三层依次试，每一层都尽量给出可见反馈 —— 以前只试 {@code kugou://search}，
     * 有些酷狗版本不认这个 scheme 会静默吞掉，用户点了就是「没反应」。
     */
    private static void openKugou(Activity act, String title, String singer) {
        String kw = ((singer == null ? "" : singer) + " " + (title == null ? "" : title)).trim();
        if (kw.isEmpty()) kw = title == null ? "" : title;
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("kugou://search?keyword=" + android.net.Uri.encode(kw)));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
            Tip.show(act, "已调酷狗，搜：" + kw);
            return;
        } catch (Throwable ignored) {
        }
        try {
            android.content.Intent li = act.getPackageManager()
                    .getLaunchIntentForPackage("com.kugou.android");
            if (li != null) {
                li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(li);
                Tip.show(act, "酷狗不认直接搜索，已打开 App，搜：" + kw);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://www.kugou.com/yy/html/search.html#searchType=song&searchKeyWord="
                            + android.net.Uri.encode(kw)));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
            Tip.show(act, "没装酷狗，已开网页搜：" + kw);
        } catch (Throwable t) {
            Tip.show(act, "酷狗拉不起来，手动搜：" + kw);
        }
    }

    private static String oneLine(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').trim();
        return t.length() > 90 ? t.substring(0, 90) + "…" : t;
    }

    private static String shortNum(int n) {
        if (n >= 10000) return (n / 1000) + "k";
        return String.valueOf(n);
    }

    private static String shortUrl(String url) {
        try {
            return new java.net.URL(url).getHost();
        } catch (Throwable e) {
            return url;
        }
    }

    private static TextView addBubble(Activity act, LinearLayout list, String text, boolean user,
                                      long t, String fileName) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.topMargin = dp(act, 8);
        clp.gravity = user ? Gravity.END : Gravity.START;
        clp.leftMargin = user ? dp(act, 44) : 0;
        clp.rightMargin = user ? 0 : dp(act, 44);
        col.setGravity(user ? Gravity.END : Gravity.START);

        if (fileName != null && !fileName.isEmpty()) {
            TextView f = new TextView(act);
            f.setText("附件 " + fileName);
            f.setTextSize(10.5f);
            f.setTextColor(Ui.textSoft(act));
            f.setPadding(dp(act, 2), 0, dp(act, 2), dp(act, 3));
            col.addView(f);
        }

        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(user ? 13.5f : 12.5f);
        tv.setTextColor(user ? 0xFFFFFFFF : Ui.textPrimary(act));
        tv.setLineSpacing(dp(act, 2), 1f);
        if (user) {
            tv.setPadding(dp(act, 15), dp(act, 8), dp(act, 15), dp(act, 8));
            // 稿：135° 三段渐变 + 四角不等圆（右下 6dp 收口）+ 白 0.28 描边
            GradientDrawable ub = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF7C5CFF, 0xFF6B6BFF, 0xFF4E8CFF});
            ub.setCornerRadii(new float[]{
                    dp(act, 18), dp(act, 18),
                    dp(act, 18), dp(act, 18),
                    dp(act, 18), dp(act, 18),
                    dp(act, 6), dp(act, 6)});
            ub.setStroke(Math.max(1, dp(act, 1)), 0x47FFFFFF);
            tv.setBackground(ub);
            tv.getPaint().setFakeBoldText(true);
        } else {
            tv.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(act, 18));
            bg.setColor(Ui.isDark(act) ? 0xFF221C30 : 0xFFFFFFFF);
            bg.setStroke(Math.max(1, dp(act, 1)), Ui.isDark(act) ? 0xFF322C46 : 0xFFE7E1FA);
            tv.setBackground(bg);
        }
        tv.setTextIsSelectable(true);
        col.addView(tv);

        TextView time = new TextView(act);
        long now = t > 0 ? t : System.currentTimeMillis();
        time.setText(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(now)));
        time.setTextSize(10f);
        time.setTypeface(android.graphics.Typeface.MONOSPACE);
        time.setTextColor(Ui.isDark(act) ? 0xFF7E7694 : 0xFFA39BB8);
        time.setPadding(dp(act, 4), dp(act, 2), dp(act, 4), 0);
        col.addView(time);

        list.addView(col, clp);
        return tv;
    }

    private static int dp(Activity a, float v) {
        return Ui.dp(a, v);
    }
}
