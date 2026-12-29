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
        wrap.setPadding(0, 0, 0, 0);
        wrap.setGravity(Gravity.BOTTOM);
        // 2.30.32：遮罩整层去掉。压在背后的 18% 黑就是用户说的「黑边」——
        // 玻璃卡自己有白描边分层，不靠压暗背景。window 也关掉 dim。
        wrap.setBackgroundColor(Color.TRANSPARENT);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.auroraCard(act, 24f));
        card.setPadding(dp(act, 16), dp(act, 14), dp(act, 16), dp(act, 12));
        // 2.30.31：黑边真凶就是这行 elevation —— dp(8) 的投影投在暗遮罩上就是一圈黑边。
        // 去掉阴影，改用极浅白描边把卡片和背景分开。
        card.setElevation(0f);
        GradientDrawable cardEdge = new GradientDrawable();
        cardEdge.setCornerRadius(dp(act, 24));
        cardEdge.setColor(0x00FFFFFF);
        cardEdge.setStroke(Math.max(1, dp(act, 1)), 0xE6FFFFFF);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("AI 助手");
        title.setTextSize(16f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView clear = new TextView(act);
        clear.setText("清空");
        clear.setTextSize(12.5f);
        clear.setTextColor(Ui.textSecondary(act));
        clear.getPaint().setFakeBoldText(true);
        clear.setPadding(dp(act, 8), dp(act, 6), dp(act, 8), dp(act, 6));
        head.addView(clear);

        TextView close = new TextView(act);
        close.setText("关闭");
        close.setTextSize(12.5f);
        close.setTextColor(Ui.textSecondary(act));
        close.getPaint().setFakeBoldText(true);
        close.setPadding(dp(act, 8), dp(act, 6), dp(act, 2), dp(act, 6));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        head.addView(close);
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        final TextView meta = new TextView(act);
        meta.setTextSize(11f);
        meta.setTextColor(Ui.textSoft(act));
        meta.setPadding(0, dp(act, 3), 0, 0);
        meta.setText(metaText(act));
        card.addView(meta, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(act);
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(act, 8), 0, dp(act, 6));
        sv.addView(list, new ViewGroup.LayoutParams(-1, -2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1f);
        slp.topMargin = dp(act, 6);
        card.addView(sv, slp);

        JSONArray his = AiStore.tail(act);
        for (int i = 0; i < his.length(); i++) {
            JSONObject o = his.optJSONObject(i);
            if (o == null) continue;
            // 候选卡记录：重建成可点的行（不然重开面板就只剩「搜到了几个」的文字）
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
            addBubble(act, list, o.optString("text", ""), user, o.optLong("t", 0),
                    f.isEmpty() ? null : f);
        }
        if (his.length() == 0) {
            TextView hi = new TextView(act);
            hi.setText("问一句就行。也能：传任意文件（APK / 压缩包 / 文本）、粘个链接、或者直接说「找 xx 软件」。");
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
        cb.setColor(0xE6FFFFFF);
        cb.setStroke(Math.max(1, dp(act, 1)), 0x33B4C6D7);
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

        LinearLayout inRow = new LinearLayout(act);
        inRow.setOrientation(LinearLayout.HORIZONTAL);
        inRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams irlp = new LinearLayout.LayoutParams(-1, -2);
        irlp.topMargin = dp(act, 6);
        card.addView(inRow, irlp);

        TextView clip = new TextView(act);
        clip.setText("＋");
        clip.setTextSize(18f);
        clip.setGravity(Gravity.CENTER);
        clip.setTextColor(Ui.textPrimary(act));
        clip.setBackground(Ui.gradient(act, 999f, 0xFFEAF1FF, 0xFFDCE8FF));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38));
        clp.rightMargin = dp(act, 8);
        inRow.addView(clip, clp);

        final EditText input = new EditText(act);
        input.setHint("问点什么，或者「找 xx 软件」…");
        input.setHintTextColor(Ui.textSoft(act));
        input.setTextColor(Ui.textPrimary(act));
        input.setTextSize(13.5f);
        input.setBackground(null);
        input.setMinHeight(dp(act, 40));
        input.setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6));
        input.setMaxLines(4);
        inRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView send = new TextView(act);
        send.setText("发送");
        send.setTextSize(13f);
        send.setGravity(Gravity.CENTER);
        send.setTextColor(0xFFFFFFFF);
        send.getPaint().setFakeBoldText(true);
        send.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(dp(act, 62), dp(act, 38));
        slp2.leftMargin = dp(act, 8);
        inRow.addView(send, slp2);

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

        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new androidx.appcompat.app.AlertDialog.Builder(act)
                        .setTitle("清空聊天记录？")
                        .setMessage("本地存的 " + AiStore.count(act) + " 条都会删掉，删了找不回来。")
                        .setNegativeButton("留着", null)
                        .setPositiveButton("清空", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dlg, int which) {
                                AiStore.clear(act);
                                list.removeAllViews();
                                if (meta != null) meta.setText(metaText(act));
                                Tip.show(act, "已清空");
                            }
                        })
                        .show();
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

                Matcher um = URL_RE.matcher(q);
                if (!hasFile && um.find()) {
                    final String url = um.group();
                    final String qq = q;
                    addBubble(act, list, qq, true, System.currentTimeMillis(), null);
                    AiStore.append(act, "user", qq, null);
                    final TextView wait = addBubble(act, list, "正在读这个链接…", false,
                            System.currentTimeMillis(), null);
                    scrollBottom.run();
                    final TextView w2 = wait;
                    AiFiles.fetchLink(url, ATTACH_MAX, new AiFiles.Cb() {
                        @Override
                        public void ok(String text) {
                            w2.setText("读到了 " + text.length() + " 字，正在回答…");
                            ask(act, list, send, meta, scrollBottom, qq, text, shortUrl(url), null, w2);
                        }

                        @Override
                        public void fail(String why) {
                            w2.setText("链接没读成：" + why);
                        }
                    });
                    return;
                }

                // 2.30.33：站外搜歌 / 搜视频 —— 带「歌 / 听 / 音乐 / 视频 / 电影 / B站」这类字样才走这里
                if (!hasFile && tryMedia(act, list, scrollBottom, q, d)) {
                    return;
                }

                String kw = searchQuery(q);
                if (!hasFile && kw != null) {
                    runSearch(act, list, send, meta, scrollBottom, q, kw);
                    return;
                }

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
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int cardH = Math.min((int) (screenH * 0.6f), dp(act, 540));
        LinearLayout.LayoutParams clpw = new LinearLayout.LayoutParams(-1, cardH);
        clpw.bottomMargin = 0;
        wrap.addView(card, clpw);

        wrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        card.setClickable(true);

        d.setContentView(wrap);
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
        d.show();
    }

    // ---- 站内搜索 ------------------------------------------------------------

    static String searchQuery(String s) {
        if (s == null) return null;
        String t = s.trim();
        Matcher m = Pattern.compile("^(?:搜|搜索|找|查|search)\\s*[:：]\\s*(.+)$",
                Pattern.CASE_INSENSITIVE).matcher(t);
        if (m.find()) return clean(m.group(1));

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
                "搜索", "搜", "找", "查", "有没有", "推荐", "什么", "哪个", "的", "吧", "吗", "？", "?", "。", "，",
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
                scroll.run();
                AiClient.chat(act, "从上面这些候选里挑一个最合适的，一句话说理由，别复述列表。",
                        ctx.toString(), "站内搜索结果", new AiClient.Callback() {
                            @Override
                            public void onOk(String reply) {
                                tip.setText(reply);
                                AiStore.append(act, "ai", reply, null);
                                scroll.run();
                            }

                            @Override
                            public void onErr(String message) {
                                tip.setText("（点评没出来：" + message + "，上面的结果照常能下）");
                                scroll.run();
                            }
                        });
                meta.setText(metaText(act));
            }
        });
    }

    /**
     * 候选卡（2.30.31 改版）。
     *
     * <p>一页 5 条，底下一行操作：「换一批」翻下一批（同一批搜索结果里翻，不重新打接口）、
     * 「让 AI 换词」把原句再提炼一次重搜。整行点进去是仓库主页，右边蓝钮还是直接取包。
     */
    // ------------------------------------------------------------------ 站外媒体（2.30.33）

    /** 媒体词表：长的在前，剥的时候不会把「视频电影」拆成两半。 */
    private static final String[] MEDIA_NOISE = {
            "帮我找一下", "帮我搜一下", "帮我找", "帮我搜", "给我找", "给我搜",
            "播放一下", "来一首", "来首", "放一首", "放首", "听一下", "看一下", "听首歌",
            "站外的", "站外", "站内", "bilibili", "哔哩哔哩", "b站",
            "电视剧", "番剧", "短片", "视频", "电影", "音乐", "歌单", "专辑",
            "播放", "搜一下", "找一下", "搜索", "听听", "听歌", "搜", "找",
            "听", "看", "放", "歌", "mv", "music", "song", "video"
    };

    /** 这句话是想听歌还是想看视频；都不是返回 0。 */
    private static int mediaKind(String q) {
        String low = q.toLowerCase(Locale.ROOT);
        if (low.contains("视频") || low.contains("电影") || low.contains("电视剧")
                || low.contains("番剧") || low.contains("短片") || low.contains("看片")
                || low.contains("b站") || low.contains("bilibili") || low.contains("  mv")
                || low.endsWith("mv") || low.contains("video")) {
            return MediaClient.VIDEO;
        }
        if (low.contains("音乐") || low.contains("歌") || low.contains("听")
                || low.contains("专辑") || low.contains("music") || low.contains("song")) {
            return MediaClient.MUSIC;
        }
        return 0;
    }

    /** 从「帮我搜一下周杰伦的歌」里剥出「周杰伦」。剥空了就退到兜底词。 */
    private static String mediaKeyword(String q, int kind) {
        String t = q.toLowerCase(Locale.ROOT);
        for (String w : MEDIA_NOISE) {
            if (t.length() <= w.length()) continue;
            t = t.replace(w, "");
        }
        t = t.replaceAll("[\\s，,。.!！?？:：\"'“”]", "").trim();
        if (t.isEmpty()) {
            return kind == MediaClient.MUSIC ? "热歌榜" : "热门";
        }
        return t;
    }

    /**
     * 站外媒体入口。命中返回 true，这条就由这里处理完（不走站内仓库搜索、也不问模型）。
     */
    private static boolean tryMedia(final Activity act, final LinearLayout list,
                                    final Runnable scroll, final String q, final Dialog panel) {
        final int kind = mediaKind(q);
        if (kind == 0) return false;
        final String kw = mediaKeyword(q, kind);

        addBubble(act, list, q, true, System.currentTimeMillis(), null);
        AiStore.append(act, "user", q, null);
        final TextView wait = addBubble(act, list,
                kind == MediaClient.MUSIC ? "正在站外搜歌…" : "正在站外搜视频…",
                false, System.currentTimeMillis(), null);
        scroll.run();

        MediaClient.Cb cb = new MediaClient.Cb() {
            @Override
            public void onResult(List<MediaClient.Item> data, String err) {
                if (data == null || data.isEmpty()) {
                    String why = err == null ? "没搜到" : err;
                    wait.setText(why);
                    AiStore.append(act, "ai", why, null);
                    scroll.run();
                    return;
                }
                wait.setText((kind == MediaClient.MUSIC ? "搜到 " : "搜到 ") + data.size()
                        + " 条「" + kw + "」，点一行就播：");
                addMediaCard(act, list, data, panel);
                AiStore.append(act, "ai", "站外搜到 " + data.size() + " 条「" + kw + "」", null);
                scroll.run();
            }
        };
        if (kind == MediaClient.MUSIC) {
            MediaClient.searchMusic(kw, cb);
        } else {
            MediaClient.searchVideo(kw, cb);
        }
        return true;
    }

    /** 媒体结果卡：封面 + 标题 + 副标题 + 播放钮。点行 = 播。 */
    private static void addMediaCard(final Activity act, final LinearLayout list,
                                     final List<MediaClient.Item> items, final Dialog panel) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 14));
        bg.setColor(0xF2FFFFFF);
        bg.setStroke(Math.max(1, dp(act, 1)), 0x33B4C6D7);
        box.setBackground(bg);

        int show = Math.min(items.size(), 6);
        for (int i = 0; i < show; i++) {
            final MediaClient.Item it = items.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(act, 8);

            android.widget.ImageView cover = new android.widget.ImageView(act);
            cover.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setCornerRadius(dp(act, 8));
            cbg.setColor(it.kind == MediaClient.MUSIC ? 0x223B7BF6 : 0x22FF6A88);
            cover.setBackground(cbg);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 40), dp(act, 28));
            clp.rightMargin = dp(act, 9);
            row.addView(cover, clp);
            if (it.cover != null && !it.cover.isEmpty()) {
                bindCover(cover, it.cover);
            }

            LinearLayout txt = new LinearLayout(act);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(act);
            n.setText(it.title);
            n.setTextSize(12.5f);
            n.setTextColor(Ui.textPrimary(act));
            n.setMaxLines(2);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            n.getPaint().setFakeBoldText(true);
            txt.addView(n);
            TextView sub = new TextView(act);
            String line = it.sub == null ? "" : it.sub;
            if (it.extra != null && !it.extra.isEmpty()) {
                line = line.isEmpty() ? it.extra : line + "   " + it.extra;
            }
            sub.setText(line);
            sub.setTextSize(10.5f);
            sub.setTextColor(Ui.textSoft(act));
            sub.setMaxLines(1);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            txt.addView(sub);
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            final TextView act2 = new TextView(act);
            act2.setText(it.kind == MediaClient.MUSIC ? "播放" : "看");
            act2.setTextSize(11f);
            act2.setTextColor(0xFFFFFFFF);
            act2.setGravity(Gravity.CENTER);
            act2.setPadding(dp(act, 14), dp(act, 6), dp(act, 14), dp(act, 6));
            GradientDrawable pbg = new GradientDrawable();
            pbg.setCornerRadius(dp(act, 14));
            pbg.setColor(0xFF3B7BF6);
            act2.setBackground(pbg);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
            plp.leftMargin = dp(act, 8);
            row.addView(act2, plp);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playItem(act, it, act2, panel);
                }
            });
            act2.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playItem(act, it, act2, panel);
                }
            });
            box.addView(row, rlp);
        }

        if (items.size() > show) {
            TextView more = new TextView(act);
            more.setText("还有 " + (items.size() - show) + " 条没列，换个更具体的关键词更准");
            more.setTextSize(10.5f);
            more.setTextColor(Ui.textSoft(act));
            more.setPadding(0, dp(act, 8), 0, 0);
            box.addView(more);
        }
        list.addView(box, new LinearLayout.LayoutParams(-1, -2));
    }

    /** 点一行：音乐取直链播，视频跳官方播放页。 */
    private static void playItem(final Activity act, final MediaClient.Item it,
                                 final TextView btn, final Dialog panel) {
        if (it.kind == MediaClient.VIDEO) {
            String url = MediaClient.videoPage(it.id);
            try {
                if (panel != null) panel.dismiss();
            } catch (Throwable ignored) {
            }
            if (act instanceof androidx.appcompat.app.AppCompatActivity) {
                WebActivity.open((androidx.appcompat.app.AppCompatActivity) act, url, it.title);
            } else {
                try {
                    act.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(url)));
                } catch (Throwable t) {
                    Toast.makeText(act, "打不开播放页", Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }
        btn.setText("取链…");
        MediaClient.songUrl(it.id, new MediaClient.UrlCb() {
            @Override
            public void onUrl(String url, String error) {
                if (url == null) {
                    btn.setText("没版权");
                    Toast.makeText(act, error == null ? "这首播不了" : error, Toast.LENGTH_SHORT).show();
                    return;
                }
                btn.setText("播放");
                MediaBar.play(act, it.title, url);
                AiStore.append(act, "ai", "在放：「" + it.title + "」", null);
            }
        });
    }

    /** 封面：圆角矩形裁切，失败留底色。 */
    private static void bindCover(final android.widget.ImageView iv, final String url) {
        try {
            ImageLoader.load(url, new ImageLoader.Callback() {
                @Override
                public void onLoaded(android.graphics.Bitmap bmp) {
                    if (bmp == null) return;
                    try {
                        iv.setImageBitmap(roundRect(bmp, 8));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static android.graphics.Bitmap roundRect(android.graphics.Bitmap src, float rDp) {
        int w = src.getWidth();
        int h = src.getHeight();
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                w, h, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        android.graphics.RectF rf = new android.graphics.RectF(0, 0, w, h);
        p.setShader(new android.graphics.BitmapShader(src,
                android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
        android.graphics.Path path = new android.graphics.Path();
        path.addRoundRect(rf, rDp * 3f, rDp * 3f, android.graphics.Path.Direction.CW);
        cv.drawPath(path, p);
        return out;
    }

    private static void addCandidateCard(final Activity act, final LinearLayout list,
                                         final TextView head, final Runnable scroll,
                                         final String question, final String keyword,
                                         final List<Repo> all, final int offset,
                                         final boolean aiSwitched) {
        int from = Math.min(offset, all.size());
        int to = Math.min(from + 5, all.size());

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 14));
        bg.setColor(0xF2FFFFFF);
        bg.setStroke(Math.max(1, dp(act, 1)), 0x33B4C6D7);
        box.setBackground(bg);

        for (int i = from; i < to; i++) {
            final Repo r = all.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(act, 6);

            // 头像：26dp 圆形，ImageLoader 内存/磁盘缓存，加载不出就留一个淡色圆底
            android.widget.ImageView av = new android.widget.ImageView(act);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 26), dp(act, 26));
            alp.rightMargin = dp(act, 8);
            av.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            row.addView(av, alp);
            bindAvatar(act, av, r);

            LinearLayout txt = new LinearLayout(act);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(act);
            n.setText(r.fullName + (r.stars > 0 ? "   ★" + shortNum(r.stars) : ""));
            n.setTextSize(12.5f);
            n.setTextColor(Ui.textPrimary(act));
            n.getPaint().setFakeBoldText(true);
            txt.addView(n);
            TextView dd = new TextView(act);
            dd.setText(oneLine(r.desc));
            dd.setTextSize(10.5f);
            dd.setTextColor(Ui.textSoft(act));
            dd.setMaxLines(2);
            txt.addView(dd);
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            final TextView go = new TextView(act);
            go.setText("下载");
            go.setTextSize(11.5f);
            go.setGravity(Gravity.CENTER);
            go.setTextColor(0xFFFFFFFF);
            go.getPaint().setFakeBoldText(true);
            go.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(act, 54), dp(act, 28));
            glp.leftMargin = dp(act, 8);
            row.addView(go, glp);
            box.addView(row, rlp);

            // 点整行进仓库主页（版本 / 截图 / 说明都在那儿）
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
                    go.setText("取包…");
                    go.setEnabled(false);
                    GithubClient.release(r, new GithubClient.Callback<Release>() {
                        @Override
                        public void onResult(Release rel, String error) {
                            go.setText("下载");
                            go.setEnabled(true);
                            if (error != null || rel == null || rel.assets.isEmpty()) {
                                Tip.show(act, "这个仓库没有可下文件：" + (error == null ? "无资产" : error));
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

        // 底部操作行：换一批 / 让 AI 换词
        LinearLayout ops = new LinearLayout(act);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
        olp.topMargin = dp(act, 8);

        TextView pageInfo = new TextView(act);
        pageInfo.setText((from + 1) + "–" + to + " / " + all.size());
        pageInfo.setTextSize(10.5f);
        pageInfo.setTextColor(Ui.textSoft(act));
        ops.addView(pageInfo, new LinearLayout.LayoutParams(0, -2, 1f));

        if (to < all.size()) {
            TextView more = new TextView(act);
            more.setText("换一批");
            more.setTextSize(11f);
            more.setGravity(Gravity.CENTER);
            more.setTextColor(Ui.textPrimary(act));
            more.getPaint().setFakeBoldText(true);
            more.setBackground(Ui.gradient(act, 999f, 0xFFEAF1FF, 0xFFDCE8FF));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(act, 62), dp(act, 28));
            mlp.rightMargin = dp(act, 8);
            ops.addView(more, mlp);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addCandidateCard(act, list, head, scroll, question, keyword, all, to, aiSwitched);
                }
            });
        }

        TextView rewrite = new TextView(act);
        rewrite.setText(aiSwitched ? "AI 再换词" : "AI 换词");
        rewrite.setTextSize(11f);
        rewrite.setGravity(Gravity.CENTER);
        rewrite.setTextColor(0xFFFFFFFF);
        rewrite.getPaint().setFakeBoldText(true);
        rewrite.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(dp(act, 74), dp(act, 28));
        ops.addView(rewrite, wlp);
        rewrite.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rewrite.setEnabled(false);
                rewrite.setText("换词中…");
                AiClient.keywords(act, question, new AiClient.Callback() {
                    @Override
                    public void onOk(String raw) {
                        String k = tidyKeyword(raw);
                        if (k.isEmpty() || k.equalsIgnoreCase(keyword)) {
                            rewrite.setEnabled(true);
                            rewrite.setText("AI 再换词");
                            Tip.show(act, "AI 也没想到别的说法，先用手动关键词：搜:xxx");
                            return;
                        }
                        runSearch(act, list, null, null, scroll, question, k, false, true);
                    }

                    @Override
                    public void onErr(String message) {
                        rewrite.setEnabled(true);
                        rewrite.setText("AI 再换词");
                        Tip.show(act, "换词失败：" + message);
                    }
                });
            }
        });

        box.addView(ops, olp);
        if (head != null) {
            head.setText("站内搜到 " + all.size() + " 个，第 " + (from + 1) + "–" + to + " 个：");
        }
        list.addView(box, new LinearLayout.LayoutParams(-1, -2));
        if (scroll != null) scroll.run();
    }

    // ---- AI 请求 ------------------------------------------------------------

    // ---- AI 请求 ------------------------------------------------------------

    private static void ask(final Activity act, final LinearLayout list,
                            final TextView send, final TextView meta, final Runnable scroll,
                            String q, String attach, String attachName, String image,
                            final TextView bubble) {
        stickBottom = true;          // 发出去就是要看回复，先把跟随打开
        send.setEnabled(false);
        send.setAlpha(0.7f);
        meta.setText(metaText(act));
        // 2.30.31：带上最近 12 条（不含刚发这条），多轮能接得上
        String hist = AiStore.recentText(act, 12, 1);
        AiClient.chat(act, q, attach, attachName, image, hist, new AiClient.Callback() {
            @Override
            public void onOk(String reply) {
                String r = (reply == null || reply.trim().isEmpty()) ? "（空回复）" : runMarkup(act, reply);
                bubble.setText(r);
                AiStore.append(act, "ai", r, null);
                send.setEnabled(true);
                send.setAlpha(1f);
                scroll.run();
            }

            @Override
            public void onErr(String message) {
                String r = "请求失败：" + message;
                bubble.setText(r);
                AiStore.append(act, "ai", r, null);
                send.setEnabled(true);
                send.setAlpha(1f);
                scroll.run();
            }
        });
    }

    private static String metaText(Activity act) {
        return AiClient.model(act) + " · 历史 " + AiStore.count(act) + " 条";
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
     * 处理模型回答里的动作标记：{@code [[ACT:open|settings]]}。
     *
     * <p>标记在执行后从文本里剥掉，用户看到的还是一句人话，不会冒出方括号。
     */
    private static String runMarkup(Activity act, String reply) {
        if (reply == null) return "";
        String out = reply;
        try {
            Matcher m = Pattern.compile("\\[\\[ACT:(open|search)\\|([^\\]]+)\\]\\]").matcher(reply);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String kind = m.group(1);
                String arg = m.group(2).trim();
                if ("open".equals(kind) && act instanceof MainActivity) {
                    ((MainActivity) act).aiGo(arg);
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
    private static void bindAvatar(final Activity act, final android.widget.ImageView iv, Repo r) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0x1A3B7BF6);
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
        cv.drawCircle(d / 2f, d / 2f, d / 2f, p);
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
        tv.setTextSize(12.5f);
        tv.setTextColor(user ? 0xFFFFFFFF : Ui.textPrimary(act));
        tv.setLineSpacing(dp(act, 2), 1f);
        tv.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 14));
        if (user) bg.setColor(0xFF3B7BF6);
        else {
            bg.setColor(0xF2FFFFFF);
            bg.setStroke(Math.max(1, dp(act, 1)), 0x33B4C6D7);
        }
        tv.setBackground(bg);
        tv.setTextIsSelectable(true);
        col.addView(tv);

        TextView time = new TextView(act);
        long now = t > 0 ? t : System.currentTimeMillis();
        time.setText(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(now)));
        time.setTextSize(9.5f);
        time.setTextColor(Ui.textSoft(act));
        time.setPadding(dp(act, 4), dp(act, 2), dp(act, 4), 0);
        col.addView(time);

        list.addView(col, clp);
        return tv;
    }

    private static int dp(Activity a, float v) {
        return Ui.dp(a, v);
    }
}
