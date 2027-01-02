package com.xunliu.downloader;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 授权登录弹层 —— 2.30.174 起。
 *
 * 协议是 GitHub 官方的 Device Flow：点一下先给一串码 + 一张码图，
 * 不用先去网页里手工抠令牌。本类只负责画和轮询，协议在 {@link GhLogin}。
 *
 * 交互骨架参考了同类工具的做法（点一下出码），**文案全部是本项目自己的**，
 * 没有一句照搬别人的界面文字。2.30.178 又把这一层过了一遍，按钮名也换掉了。
 *
 * 界面结构：
 *   标题「授权登录」+ 右上换个码
 *   大字授权码（点了复制）
 *   二维码（扫开是带码的授权页，页面自己预填）
 *   「自动填码登录」—— WebView 打开，注入脚本把码填进去
 *   「用浏览器打开（手动填）」—— 丢给系统浏览器
 */
final class GhLoginSheet {

    private GhLoginSheet() {
    }

    /** 打开登录弹层。登录成功会存好令牌并回调 onDone（调用方自己去 refresh）。 */
    static void show(final AppCompatActivity act, final Runnable onDone) {
        show(act, GhLogin.SCOPE, onDone);
    }

    static void show(final AppCompatActivity act, final String scope, final Runnable onDone) {
        final android.app.Dialog d = new SheetDialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        final boolean dark = Ui.isDark(act);
        final int ink = dark ? 0xFFF1F5F9 : 0xFF0F172A;
        final int subInk = dark ? 0xFF9BA7B8 : 0xFF64748B;
        final int line = dark ? 0x26FFFFFF : 0xFFDBE4F0;
        final int softBg = dark ? 0xFF20252E : 0xFFF8FAFC;
        final int softLine = dark ? 0xFF2E3846 : 0xFFE7EEF8;

        // 2.30.450：照稿重画 GitHub 登录 —— 居中 324dp 大圆角白卡（24dp 圆角、白→#F9FBFF、
        // 1dp 白边、elev 10、顶把手 + GitHub 图标标题 + 剩余时间胶囊 + 换码 + ✕；
        // 码区 96dp 二维码 + 设备码卡；三枚小标签；两步说明；渐变主钮 + 次钮 + 同步链接）。
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(act, 15), Ui.dp(act, 12), Ui.dp(act, 15), Ui.dp(act, 13));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{0xFF1D2229, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
        bg.setCornerRadius(Ui.dp(act, 24));
        bg.setStroke(Math.max(1, Ui.dp(act, 1)), dark ? 0x26FFFFFF : 0xEBFFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        Ui.elev(card, 10);

        View handle = new View(act);
        android.graphics.drawable.GradientDrawable hb = new android.graphics.drawable.GradientDrawable();
        hb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(act, 99));
        hb.setColor(dark ? 0xFF2E3846 : 0xFFDBE3EF);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(act, 34), Ui.dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(act, 9);
        card.addView(handle, hlp);

        // ===== 标题栏：GitHub 图标 + 标题 + 剩余时间 + 换码 + 关 =====
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
        headLp.bottomMargin = Ui.dp(act, 11);
        card.addView(head, headLp);

        android.widget.ImageView ghIcon = new android.widget.ImageView(act);
        ghIcon.setImageResource(R.drawable.ic_git);
        ghIcon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int gpad = Ui.dp(act, 6);
        ghIcon.setPadding(gpad, gpad, gpad, gpad);
        ghIcon.setBackground(round(Ui.dp(act, 9), dark ? 0xFF0B1220 : 0xFF0F172A, 1, dark ? 0x33FFFFFF : 0xFF0F172A));
        LinearLayout.LayoutParams gilp = new LinearLayout.LayoutParams(Ui.dp(act, 28), Ui.dp(act, 28));
        gilp.rightMargin = Ui.dp(act, 7);
        head.addView(ghIcon, gilp);

        TextView title = new TextView(act);
        title.setText("GitHub 登录");
        title.setTextSize(15.5f);
        title.setTextColor(ink);
        title.getPaint().setFakeBoldText(true);
        title.setSingleLine(true);
        title.setIncludeFontPadding(false);
        head.addView(title);

        final TextView timer = new TextView(act);
        timer.setText("剩余 15:00");
        timer.setTextSize(10.5f);
        timer.setSingleLine(true);
        timer.setIncludeFontPadding(false);
        timer.getPaint().setFakeBoldText(true);
        timer.setGravity(Gravity.CENTER);
        timer.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        timer.setBackground(round(Ui.dp(act, 99), dark ? 0xFF1E3252 : 0xFFEEF5FF, 1, dark ? 0xFF2B4A7A : 0xFFD4E4FF));
        timer.setPadding(Ui.dp(act, 7), Ui.dp(act, 2), Ui.dp(act, 7), Ui.dp(act, 2));
        LinearLayout.LayoutParams tmlp = new LinearLayout.LayoutParams(-2, -2);
        tmlp.leftMargin = Ui.dp(act, 7);
        head.addView(timer, tmlp);

        View spacerH = new View(act);
        spacerH.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(spacerH);

        TextView again = new TextView(act);
        again.setText("换码");
        again.setTextSize(11f);
        again.setSingleLine(true);
        again.setIncludeFontPadding(false);
        again.getPaint().setFakeBoldText(true);
        again.setGravity(Gravity.CENTER);
        again.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        again.setBackground(round(Ui.dp(act, 99), softBg, 1, line));
        again.setPadding(Ui.dp(act, 8), Ui.dp(act, 4), Ui.dp(act, 8), Ui.dp(act, 4));
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                show(act, scope, onDone);
            }
        });
        LinearLayout.LayoutParams aglp = new LinearLayout.LayoutParams(-2, -2);
        aglp.leftMargin = Ui.dp(act, 5);
        head.addView(again, aglp);

        TextView closeX = new TextView(act);
        closeX.setText("✕");
        closeX.setTextSize(12f);
        closeX.getPaint().setFakeBoldText(true);
        closeX.setGravity(Gravity.CENTER);
        closeX.setIncludeFontPadding(false);
        closeX.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cbg.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        closeX.setBackground(cbg);
        LinearLayout.LayoutParams cxlp = new LinearLayout.LayoutParams(Ui.dp(act, 26), Ui.dp(act, 26));
        cxlp.leftMargin = Ui.dp(act, 5);
        head.addView(closeX, cxlp);
        closeX.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // ===== 二维码 + 设备码区 =====
        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackground(round(Ui.dp(act, 17), softBg, 1, softLine));
        int pp = Ui.dp(act, 12);
        panel.setPadding(pp, pp, pp, pp);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.bottomMargin = Ui.dp(act, 9);
        card.addView(panel, plp);

        final ImageView qr = new ImageView(act);
        qr.setScaleType(ImageView.ScaleType.FIT_XY);
        qr.setBackground(round(Ui.dp(act, 12), dark ? 0xFF15181E : 0xFFFFFFFF, 1, dark ? 0x24FFFFFF : 0xFFDBE4F0));
        int qpad = Ui.dp(act, 7);
        qr.setPadding(qpad, qpad, qpad, qpad);
        panel.addView(qr, new LinearLayout.LayoutParams(Ui.dp(act, 96), Ui.dp(act, 96)));

        LinearLayout right = new LinearLayout(act);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(0, -2, 1f);
        rlp2.leftMargin = Ui.dp(act, 12);
        panel.addView(right, rlp2);

        final LinearLayout codeBox = new LinearLayout(act);
        codeBox.setOrientation(LinearLayout.VERTICAL);
        codeBox.setBackground(round(Ui.dp(act, 11), dark ? 0xFF181C23 : 0xFFFFFFFF, 1, line));
        codeBox.setPadding(Ui.dp(act, 10), Ui.dp(act, 7), Ui.dp(act, 10), Ui.dp(act, 7));
        codeBox.setClickable(true);
        right.addView(codeBox, new LinearLayout.LayoutParams(-1, -2));

        final TextView code = new TextView(act);
        code.setText("正在取码…");
        code.setTextSize(19f);
        code.setTextColor(ink);
        code.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        code.setLetterSpacing(0.05f);
        code.setSingleLine(true);
        code.setIncludeFontPadding(false);
        codeBox.addView(code);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                code, 12, 19, 1, android.util.TypedValue.COMPLEX_UNIT_SP);

        LinearLayout copyRow = new LinearLayout(act);
        copyRow.setOrientation(LinearLayout.HORIZONTAL);
        copyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(-1, -2);
        crlp.topMargin = Ui.dp(act, 3);
        codeBox.addView(copyRow, crlp);

        final TextView copyTag = new TextView(act);
        copyTag.setText("点按复制");
        copyTag.setTextSize(10f);
        copyTag.setSingleLine(true);
        copyTag.setIncludeFontPadding(false);
        copyTag.getPaint().setFakeBoldText(true);
        copyTag.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        copyRow.addView(copyTag, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView codeLabel = new TextView(act);
        codeLabel.setText("设备码");
        codeLabel.setTextSize(10f);
        codeLabel.setSingleLine(true);
        codeLabel.setIncludeFontPadding(false);
        codeLabel.getPaint().setFakeBoldText(true);
        codeLabel.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        copyRow.addView(codeLabel);

        TextView hintTxt = new TextView(act);
        hintTxt.setText("点下方按钮直达授权页，代码已自动带入；也可直接扫左侧二维码。");
        hintTxt.setTextSize(10.5f);
        hintTxt.setTextColor(subInk);
        hintTxt.setLineSpacing(Ui.dp(act, 2), 1.1f);
        hintTxt.setPadding(0, Ui.dp(act, 7), 0, 0);
        right.addView(hintTxt);

        final TextView state = new TextView(act);
        state.setText("等网页那边点同意…");
        state.setTextSize(9.5f);
        state.setTextColor(dark ? 0xFF7E8A9A : 0xFF94A3B8);
        state.setLineSpacing(Ui.dp(act, 1), 1.05f);
        state.setPadding(0, Ui.dp(act, 4), 0, 0);
        right.addView(state);

        // ===== 安全 / 通道小标签 =====
        LinearLayout tags = new LinearLayout(act);
        tags.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-1, -2);
        tagLp.bottomMargin = Ui.dp(act, 9);
        card.addView(tags, tagLp);
        String[] tagTexts = {"🛡 令牌只存本机", "⏱ 15 分钟内有效", "→ 直连 github.com"};
        for (int i = 0; i < tagTexts.length; i++) {
            TextView tg = new TextView(act);
            tg.setText(tagTexts[i]);
            tg.setTextSize(9.5f);
            tg.setSingleLine(true);
            tg.setIncludeFontPadding(false);
            tg.getPaint().setFakeBoldText(true);
            tg.setGravity(Gravity.CENTER);
            tg.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
            tg.setBackground(round(Ui.dp(act, 99), dark ? 0xFF242935 : 0xFFF1F5F9, 0, 0));
            tg.setPadding(Ui.dp(act, 7), Ui.dp(act, 4), Ui.dp(act, 7), Ui.dp(act, 4));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) tl.leftMargin = Ui.dp(act, 5);
            tags.addView(tg, tl);
        }

        // ===== 两步说明 =====
        card.addView(stepPlain(act, "1", "点下面「自动填码登录」，页面已把码填好，直接按绿色同意即可。", ink, subInk, dark));
        card.addView(stepPlain(act, "2", "页面出现打勾才算完成；换设备扫左侧二维码走同一流程。", ink, subInk, dark));

        // ===== 主钮：42dp 渐变 =====
        final TextView inApp = new TextView(act);
        inApp.setText("✨ 自动填码登录");
        inApp.setTextSize(14f);
        inApp.setGravity(Gravity.CENTER);
        inApp.setSingleLine(true);
        inApp.setIncludeFontPadding(false);
        inApp.setTextColor(Color.WHITE);
        inApp.getPaint().setFakeBoldText(true);
        inApp.setBackground(Ui.gradient(act, 13f, Theme.accent(act), Theme.accentDeep(act)));
        Ui.elev(inApp, 2);
        Anim.press(inApp, 0.98f);
        LinearLayout.LayoutParams ialp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 42));
        ialp.topMargin = Ui.dp(act, 11);
        card.addView(inApp, ialp);

        // ===== 副钮：38dp 浅底 =====
        final TextView outApp = new TextView(act);
        outApp.setText("🌐 用浏览器打开（手动）");
        outApp.setTextSize(12.5f);
        outApp.setGravity(Gravity.CENTER);
        outApp.setSingleLine(true);
        outApp.setIncludeFontPadding(false);
        outApp.setTextColor(dark ? 0xFFA8B3C4 : 0xFF334155);
        outApp.getPaint().setFakeBoldText(true);
        outApp.setBackground(round(Ui.dp(act, 12), softBg, 1, line));
        Anim.press(outApp, 0.98f);
        LinearLayout.LayoutParams oalp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 38));
        oalp.topMargin = Ui.dp(act, 7);
        card.addView(outApp, oalp);

        // ===== 底部同步链接 =====
        final TextView checkNow = new TextView(act);
        checkNow.setText("已点过同意？点此立即同步状态 ›");
        checkNow.setTextSize(11.5f);
        checkNow.setGravity(Gravity.CENTER);
        checkNow.setSingleLine(true);
        checkNow.setIncludeFontPadding(false);
        checkNow.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        checkNow.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams cnlp = new LinearLayout.LayoutParams(-1, -2);
        cnlp.topMargin = Ui.dp(act, 8);
        card.addView(checkNow, cnlp);
        checkNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                state.setText("正在同步…");
                poke();
            }
        });

        codeBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String c = code.getText() == null ? "" : code.getText().toString().trim();
                if (c.isEmpty() || c.equals("正在取码…") || c.equals("取码失败") || c.equals("没要到码")) return;
                copy(act, c);
                copyTag.setText("已复制 ✓");
                Tip.show(act, "码已复制");
                codeBox.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        copyTag.setText("点按复制");
                    }
                }, 1400L);
            }
        });

        d.setContentView(card);
        CenterSheet.prepare(act, d, card, 0);

        final boolean[] alive = {true};
        final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());


        forcePoll = false;
        if (!autoNext) {
            autoRounds = 0;
        }
        autoNext = false;
        actNow = act;
        tokenTaken = false;
        deviceCodeNow = "";
        finishHook = new Runnable() {
            @Override
            public void run() {
                try {
                    d.dismiss();
                } catch (Throwable ignored) {
                }
                if (onDone != null) onDone.run();
            }
        };
        poker = new Runnable() {
            @Override
            public void run() {
            }
        };
        final GhLogin.Poll[] holder = new GhLogin.Poll[1];

        code.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String c = code.getText() == null ? "" : code.getText().toString().trim();
                if (c.isEmpty() || c.equals("正在取码…") || c.equals("取码失败")) return;
                copy(act, c);
                Tip.show(act, "码已复制");
            }
        });

        inApp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String url = lastUrl[0];
                if (TextUtils.isEmpty(url)) {
                    Tip.show(act, "码还没回来，稍等一下");
                    return;
                }
                String local = toLocal(url);
                WebActivity.open(act, local == null ? url : local, "授权", false, lastCode[0]);
            }
        });
        outApp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String url = lastUrl[0];
                if (TextUtils.isEmpty(url)) {
                    Tip.show(act, "码还没回来，稍等一下");
                    return;
                }
                String local = toLocal(url);
                try {
                    act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(local == null ? url : local)));
                } catch (Throwable e) {
                    Tip.show(act, "没有可用的浏览器");
                }
            }
        });

        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface di) {
                alive[0] = false;
                GhPin.hide(act);
                GhAuth.stop(act);
            }
        });

        Ui.showSafe(d);

        // 取码 + 轮询，全在子线程
        new Thread(new Runnable() {
            @Override
            public void run() {
                final GhLogin.Dev[] devBox = new GhLogin.Dev[1];
                try {
                    devBox[0] = GhLogin.start(scope);
                } catch (final Exception e) {
                    post(act, new Runnable() {
                        @Override
                        public void run() {
                            if (!alive[0]) return;
                            code.setText("没要到码");
                            state.setText("三条路都没通。开加速器，再点右上角「换一个码」（" + brief(e) + "）");
                        }
                    });
                    return;
                }
                final GhLogin.Dev dev = devBox[0];
                deviceCodeNow = dev.deviceCode;
                post(act, new Runnable() {
                    @Override
                    public void run() {
                        if (!alive[0]) return;
                        code.setText(dev.userCode);
                        lastUrl[0] = dev.verifyUriComplete;
                        lastCode[0] = dev.userCode;
                        qr.setImageBitmap(render(act, dev.verifyUriComplete));
                        qr.setVisibility(View.VISIBLE);
                        GhAuth.start(act, dev.userCode, Math.max(1, dev.expiresIn / 60));
                        // 2.30.190：趁人还在看码，先把本机加速端点和第一条连接铺好，
                        // 点「自动填码登录」时少等几百毫秒
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try { GhProxy.ensure(); } catch (Throwable ignored) {}
                            }
                        }, "gh-warm").start();
                        // 2.30.188：有悬浮窗权限就挂成系统级窗口，回桌面也看得见；没有就先提示一次
                        GhPin.nudgeOverlay(act);
                        GhPin.show(act, dev.userCode, Math.max(1, dev.expiresIn / 60));

                        // 稿里的「剩余 mm:ss」：按 GitHub 给的 expiresIn 自己走，不靠轮询回填
                        final long endAt = System.currentTimeMillis() + Math.max(60, dev.expiresIn) * 1000L;
                        Runnable tick = new Runnable() {
                            @Override
                            public void run() {
                                if (!alive[0]) return;
                                long left = Math.max(0L, endAt - System.currentTimeMillis());
                                timer.setText(String.format(java.util.Locale.US, "剩余 %d:%02d",
                                        left / 60000L, (left / 1000L) % 60L));
                                if (left > 0) ticker.postDelayed(this, 1000L);
                            }
                        };
                        ticker.post(tick);
                        String ch = GhLogin.lastChannel;

                        if (autoOpen) {
                            autoOpen = false;
                            inApp.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (alive[0]) inApp.performClick();
                                }
                            }, 900);
                        }
                        state.setText("等网页那边点同意…这串码还有 " + Math.max(1, dev.expiresIn / 60) + " 分钟"
                                + (ch.isEmpty() ? "" : "\n通道：" + ch)
                                + "\n授权页直连 GitHub，登一次就记住，下次不用再登");
                    }
                });

                int interval = Math.max(5, dev.interval);
                long deadline = System.currentTimeMillis() + dev.expiresIn * 1000L;
                final long beganAt = System.currentTimeMillis();
                final boolean[] nudged = {false};
                while (alive[0] && System.currentTimeMillis() < deadline) {
                    // 分片睡：每 200ms 看一眼有没有人来催
                    long waitUntil = System.currentTimeMillis() + interval * 1000L;
                    while (alive[0] && !forcePoll && System.currentTimeMillis() < waitUntil) {
                        try {
                            Thread.sleep(200);
                        } catch (InterruptedException ie) {
                            return;
                        }
                    }
                    if (!alive[0]) return;
                    forcePoll = false;
                    GhLogin.Poll pr;
                    try {
                        pr = GhLogin.poll(dev);
                    } catch (Exception e) {
                        // 网络抖一下不算失败：下一轮继续，只在最后阶段报
                        continue;
                    }
                    holder[0] = pr;
                    if (pr.done()) {
                        deliverToken(pr.token);
                        return;
                    }
                    if (!nudged[0] && System.currentTimeMillis() - beganAt > 60000) {
                        nudged[0] = true;
                        post(act, new Runnable() {
                            @Override
                            public void run() {
                                if (!alive[0]) return;
                                state.setText("等满一分钟了。网页已经点过同意，就点上面那行「已点过同意？点这行立刻同步」。");
                            }
                        });
                    }
                    if (pr.slowDown) {
                        interval = Math.min(12, interval + 5);   // 2.30.374：封顶 12 秒，别越涨越低效
                    } else if (pr.expired || pr.denied) {
                        final boolean denied = pr.denied;
                        Tip.show(act, denied ? "网页那边取消了授权" : "码过期了，点右上角换一个");
                        GhAuth.no(act, denied ? "网页那边点了取消，重新要一个" : "码过期了，重新要一个");
                        // 2.30.377：被拒 / 过期不再甩一句「点换一个码」让人自己动手 ——
                        // 自动换新码并重新打开授权页，最多自动来回 2 轮，还不成就交给人工。
                        final boolean auto = denied && autoRounds < 2;
                        if (auto) autoRounds++;
                        post(act, new Runnable() {
                            @Override
                            public void run() {
                                if (!alive[0]) return;
                                if (auto) {
                                    Tip.show(act, "授权被拒，自动换码重来（第 " + autoRounds + "/2 轮）");
                                    autoNext = true;
                                    autoOpen = true;
                                    try {
                                        d.dismiss();
                                    } catch (Throwable ignored) {
                                    }
                                    show((AppCompatActivity) act, scope, onDone);
                                } else {
                                    state.setText(denied ? "网页那边点了取消。点右上角「换一个码」重新要"
                                            : "码过期了。点右上角「换一个码」");
                                }
                            }
                        });
                        return;
                    }
                }
                post(act, new Runnable() {
                    @Override
                    public void run() {
                        if (!alive[0]) return;
                        Tip.show(act, "码超时了，点右上角换一个");
                        GhAuth.no(act, "等了十五分钟没收到同意");
                        state.setText("没收到同意。点右上角「换一个码」再来一次");
                    }
                });
            }
        }, "gh-login").start();
    }

    /**
     * 2.30.374：令牌到手（App 自己轮询到，或授权页里用网页的网 fetch 到）都走这一条：
     * 验账号 → 落盘 → 写 okAt → 关弹层。授权页那边盯着 okAt 收页回软件。
     */
    public static void deliverToken(final String token) {
        if (token == null || token.trim().isEmpty()) return;
        if (tokenTaken) return;
        tokenTaken = true;
        verifyThenFinish(token.trim(), 0);
    }

    private static void verifyThenFinish(final String token, final int n) {
        final Activity act = actNow;
        if (act == null || act.isFinishing()) {
            tokenTaken = false;
            return;
        }
        GithubApi.verify(act, token, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String login, final String error) {
                if (login == null || login.trim().isEmpty()) {
                    // 2.30.374：网络抖一下别把整条登录废掉 —— 以前 verify 失败就直接 return，
                    // 轮询线程已经退出，弹层和授权页两头一起卡死。重试 3 次。
                    if (n < 3) {
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                verifyThenFinish(token, n + 1);
                            }
                        }, 1500);
                        return;
                    }
                    tokenTaken = false;
                    Tip.show(act, "验证失败：" + (error == null ? "令牌无效" : error), true);
                    return;
                }
                GithubApi.saveToken(act, token, login.trim());
                okAt = System.currentTimeMillis();

                GhAuth.ok(act, login.trim());
                UpdateWatch.forceNext();
                Runnable h = finishHook;
                if (h != null) h.run();
                Tip.show(act, "已登录 @" + login.trim());
            }
        });
    }

    /** 授权页地址与授权码，两个按钮和复制都读这里（子线程写、主线程读，只在本类里用）。 */
    private static final String[] lastUrl = {""};
    private static final String[] lastCode = {""};

    /** 2.30.177：催一次立刻查。用户在网页那边点了同意，不必等满 5 秒那一拍。 */
    private static volatile Runnable poker;

    /** 2.30.183：最近一次登录成功的时间。授权页在跑的时候靠它判断该不该收工回 App。 */
    static volatile long okAt = 0;

    /** 2.30.374：当前这次 device_code；授权页里 fetch 到令牌后往这送。 */
    static volatile String deviceCodeNow = "";

    /** 2.30.377：自动换码重来的轮数（每次主动打开弹层清零），以及「新码到了就自动开授权页」。 */
    private static int autoRounds = 0;
    private static volatile boolean autoNext = false;
    private static volatile boolean autoOpen = false;
    private static volatile Activity actNow;
    private static volatile Runnable finishHook;
    private static volatile boolean tokenTaken = false;
    private static volatile boolean forcePoll = false;

    static void poke() {
        forcePoll = true;
        Runnable p = poker;
        if (p != null) p.run();
    }

    private static void post(Activity act, Runnable r) {
        if (act.isFinishing()) return;
        act.runOnUiThread(r);
    }

    private static String brief(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) return e.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }

    private static void copy(Context c, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("GitHub 授权码", text));
        } catch (Throwable ignored) {
        }
    }

    /** 把字符串画成位图：白底深块，格数取整像素，放大后不糊边。 */
    private static Bitmap render(Context c, String text) {
        final int target = Ui.dp(c, 172);
        final int quiet = 2;
        QrCode q;
        try {
            q = new QrCode(text);
        } catch (Throwable e) {
            // 超过 106 字节就不画了，码和按钮照样能用
            Bitmap b = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            return b;
        }
        int n = q.size;
        int cell = Math.max(2, target / (n + quiet * 2));
        int px = (n + quiet * 2) * cell;
        Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        int[] row = new int[px];
        for (int r = 0; r < px; r++) {
            int mr = r / cell - quiet;
            boolean inRow = mr >= 0 && mr < n;
            for (int col = 0; col < px; col++) {
                boolean dark = false;
                if (inRow) {
                    int mc = col / cell - quiet;
                    dark = mc >= 0 && mc < n && q.m[mr][mc];
                }
                row[col] = dark ? 0xFF11161C : 0xFFFFFFFF;
            }
            bmp.setPixels(row, 0, px, 0, r, px, 1);
        }
        return bmp;
    }

    /** 步骤行：序号 + 一句人话。 */
    private static TextView stepLine(Context c, String no, String text) {
        TextView t = new TextView(c);
        t.setText(no + "  " + text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textSecondary(c));
        t.setLineSpacing(Ui.dp(c, 3), 1f);
        t.setPadding(0, Ui.dp(c, 6), 0, 0);
        return t;
    }

    /** 状态栏高度：优先问系统 insets，问不到退回系统 dimen。 */
    static int statusTop(View v) {
        try {
            androidx.core.view.WindowInsetsCompat in =
                    androidx.core.view.ViewCompat.getRootWindowInsets(v);
            if (in != null) {
                return in.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).top;
            }
        } catch (Throwable ignored) {
        }
        return statusTop(v.getContext());
    }

    /** 没 View 可问 insets 时（比如在服务里）用这个：只查系统 dimen。 */
    static int statusTop(Context c) {
        try {
            int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return c.getResources().getDimensionPixelSize(id);
            return Ui.dp(c, 28);
        } catch (Throwable e) {
            return 28;
        }
    }


    /** 圆角底：radius、填充、1px 边（稿里所有小胶囊/小卡都这套）。 */
    private static android.graphics.drawable.Drawable round(float radius, int fill, float strokeDp, int stroke) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        g.setColor(fill);
        if (stroke != 0) g.setStroke(Math.max(1, (int) strokeDp), stroke);
        return g;
    }

    /** 2.30.450：稿里的紧凑步骤行 —— 17dp 浅蓝圆序号 + 11sp 说明，无整条底色。 */
    private static View stepPlain(Context c, String num, String text, int ink, int subInk, boolean dark) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(c, 6);
        row.setLayoutParams(lp);

        TextView n = new TextView(c);
        n.setText(num);
        n.setTextSize(10f);
        n.setGravity(Gravity.CENTER);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        android.graphics.drawable.GradientDrawable ng = new android.graphics.drawable.GradientDrawable();
        ng.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ng.setColor(dark ? 0xFF1E3252 : 0xFFEAF2FF);
        n.setBackground(ng);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(Ui.dp(c, 17), Ui.dp(c, 17));
        nlp.rightMargin = Ui.dp(c, 8);
        row.addView(n, nlp);

        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(11f);
        t.setTextColor(subInk);
        t.setLineSpacing(Ui.dp(c, 2), 1.15f);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(t);
        return row;
    }

    /** 步骤条：左 18dp 圆序号（浅紫底白字），右 11sp 说明，整条浅底 10dp 圆角。 */
    private static View stepItem(Context c, String num, String text) {
        boolean dark = Ui.isDark(c);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setBackground(round(Ui.dp(c, 10), dark ? 0xFF20242E : 0xFFF8F5FD, 1,
                dark ? 0x1FFFFFFF : 0xFFEFE8F8));
        row.setPadding(Ui.dp(c, 9), Ui.dp(c, 8), Ui.dp(c, 9), Ui.dp(c, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(c, 7);
        row.setLayoutParams(lp);

        TextView n = new TextView(c);
        n.setText(num);
        n.setTextSize(9.5f);
        n.setGravity(Gravity.CENTER);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable ng = new android.graphics.drawable.GradientDrawable();
        ng.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ng.setColor(Theme.accent(c));
        n.setBackground(ng);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18));
        nlp.rightMargin = Ui.dp(c, 8);
        row.addView(n, nlp);

        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(11f);
        t.setTextColor(Ui.textSecondary(c));
        t.setLineSpacing(Ui.dp(c, 2), 1f);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(t);
        return row;
    }

    /** 小胶囊：10sp 浅紫底 + 1px 边。 */
    private static TextView secChip(Context c, String text) {
        boolean dark = Ui.isDark(c);
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(10f);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Ui.textSecondary(c));
        t.setBackground(round(Ui.dp(c, 99), dark ? 0xFF242935 : 0xFFF4EFFB, 1,
                dark ? 0x1FFFFFFF : 0xFFE6DDF5));
        t.setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3));
        return t;
    }

    private static TextView button(final Context c, String label, boolean primary, int heightDp) {
        TextView b = new TextView(c);
        b.setText(label);
        b.setTextSize(14.5f);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? 0xFFFFFFFF : Ui.textPrimary(c));
        b.setBackground(primary ? Ui.pillPrimary(c) : Ui.subtle(c, Ui.R_BTN));
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(c, heightDp)));
        b.setClickable(true);
        return b;
    }

    /** 让弹层里滚动的卡片贴底：外层 ScrollView 高度 wrap，内容多时压缩留边。 */
    static void padBottom(View v) {
        ViewParent par = v.getParent();
        if (par instanceof View) ((View) par).setPadding(0, 0, 0, Ui.dp(v.getContext(), 8));
    }

    /**
     * 2.30.182：把 github.com 的地址换成本机加速地址。
     * 127.0.0.1 是明文 HTTP，WebView 和系统浏览器都不用任何代理就能访问，
     * 于是不再看 ProxyController 的脸色，也不怕 DNS 把 github.com 指到假 IP。
     */
    /**
     * 2.30.238：授权页默认<b>直连</b> github.com，不再改写成 127.0.0.1:端口。
     *
     * <p>原来一律换成本机隧道地址，页面的登录 cookie 就落在 127.0.0.1:随机端口 上：
     * 进程一重启端口就变，cookie 全丢 —— 真机表现就是「每次点授权都要重新登录 GitHub，
     * 登完回来再点又得登一次」。直连用的是 WebView 自己的 github.com 域 cookie，登一次就一直在。
     *
     * <p>直连打不开时（DNS 被污染等），由 WebActivity.onReceivedError 自动切一次隧道兜底。
     */
    private static String toLocal(String url) {
        return null;
    }
}
