package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 首页搜索框的「边打边猜」：交给 GitHub 自己去匹配，返回的是真资源、真作者，
 * 不再拿本机的历史输入凑数。
 */
public final class SuggestPopup {

    private static PopupWindow win;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Runnable pending;
    private static String lastQuery = "";

    private SuggestPopup() {
    }

    public static void attach(final Activity act, final EditText input, final Runnable onPick) {
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                final String q = s == null ? "" : s.toString().trim();
                if (q.isEmpty()) {
                    dismiss();
                    return;
                }
                if (pending != null) H.removeCallbacks(pending);
                pending = new Runnable() {
                    @Override
                    public void run() {
                        ask(act, input, q, onPick);
                    }
                };
                H.postDelayed(pending, 420);
            }
        });
    }

    /** 双路搜索：作者（/search/users）+ 资源（仓库搜索），谁更像就给谁打标。 */
    private static void ask(final Activity act, final EditText input, final String q,
                            final Runnable onPick) {
        if (input == null || !input.isAttachedToWindow()) return;
        if (q.equals(lastQuery)) return;
        lastQuery = q;
        final List<String> authors = new ArrayList<>();
        final List<Repo> repos = new ArrayList<>();
        final java.util.concurrent.atomic.AtomicBoolean authorDone =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicBoolean repoDone =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable[] paint = new Runnable[1];
        paint[0] = new Runnable() {
            @Override
            public void run() {
                if (!authorDone.get() || !repoDone.get()) return;
                if (!q.equals(input.getText().toString().trim())) return;
                show(act, input, q, authors, repos, onPick);
            }
        };

        Gh.get(act, "https://api.github.com/search/users?per_page=4&q="
                + android.net.Uri.encode(q + " in:login"), new Gh.Cb() {
            @Override
            public void on(String body, String error) {
                try {
                    if (body != null) {
                        JSONObject o = new JSONObject(body);
                        JSONArray arr = o.optJSONArray("items");
                        for (int i = 0; arr != null && i < arr.length() && i < 3; i++) {
                            String login = arr.optJSONObject(i).optString("login");
                            if (!TextUtils.isEmpty(login)) authors.add(login);
                        }
                    }
                } catch (Exception ignored) {
                }
                authorDone.set(true);
                act.runOnUiThread(paint[0]);
            }
        });

        GithubClient.search(q, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (data != null) {
                    for (Repo r : data) {
                        repos.add(r);
                        if (repos.size() >= 4) break;
                    }
                }
                repoDone.set(true);
                act.runOnUiThread(paint[0]);
            }
        });
    }

    private static void show(final Activity act, final EditText anchor, final String q,
                             final List<String> authors, final List<Repo> repos,
                             final Runnable onPick) {
        if (authors.isEmpty() && repos.isEmpty()) {
            dismiss();
            return;
        }
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 10), Ui.dp(act, 8));
        box.setBackground(Ui.softGlass(act, 18f));

        TextView head = new TextView(act);
        head.setText("AI 推荐 · 可能想找的资源");
        head.setTextSize(9.5f);
        head.setTextColor(Ui.textHint(act));
        head.setPadding(Ui.dp(act, 4), 0, 0, Ui.dp(act, 5));
        box.addView(head);

        // 整块只列「资源」，样式跟首页列表一致：色块图标 + 名字 + 作者/星标 + 描述
        for (final Repo r : repos) {
            box.addView(storeRow(act, r));
        }

        TextView all = new TextView(act);
        all.setText("搜索全部结果 ›");
        all.setTextSize(11f);
        all.setTextColor(Ui.col(act, R.color.accent));
        all.setGravity(Gravity.CENTER_VERTICAL);
        all.setPadding(Ui.dp(act, 12), Ui.dp(act, 9), Ui.dp(act, 12), Ui.dp(act, 6));
        all.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (onPick != null) {
                    anchor.setText(q);
                    anchor.setSelection(q.length());
                    onPick.run();
                }
            }
        });
        box.addView(all);

        if (win != null) win.dismiss();
        win = new PopupWindow(box, anchor.getWidth(), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        win.setOutsideTouchable(true);
        win.setElevation(Ui.dp(act, 12));
        try {
            win.showAsDropDown(anchor, 0, Ui.dp(act, 6));
        } catch (Throwable ignored) {
            win = null;
        }
    }

    private static View storeRow(final Activity act, final Repo r) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.softGlass(act, 16f));
        int p = Ui.dp(act, 10);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(act, 6);
        card.setLayoutParams(lp);
        Anim.press(card, 0.99f);

        android.widget.FrameLayout icon = new android.widget.FrameLayout(act);
        int side = Ui.dp(act, 36);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(act, 10);
        icon.setLayoutParams(ilp);
        int[] cs = r.colors();
        icon.setBackground(Ui.gradient(act, Ui.R_BTN, cs[0], cs[1]));
        TextView letter = new TextView(act);
        letter.setText(r.letter());
        letter.setTextSize(14f);
        letter.setTextColor(Color.WHITE);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        icon.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        card.addView(icon);

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout headLine = new LinearLayout(act);
        headLine.setOrientation(LinearLayout.HORIZONTAL);
        headLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = new TextView(act);
        n.setText(r.name);
        n.setTextSize(12.5f);
        n.setTextColor(Ui.textPrimary(act));
        n.getPaint().setFakeBoldText(true);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        headLine.addView(n);
        TextView tg = tag(act, "可能想找", 0xFF8FD7FF, 0xFF3AA6EE);
        LinearLayout.LayoutParams tgl = new LinearLayout.LayoutParams(-2, -2);
        tgl.leftMargin = Ui.dp(act, 6);
        headLine.addView(tg, tgl);
        texts.addView(headLine);

        TextView m = new TextView(act);
        String meta = "@" + (r.owner == null ? "" : r.owner);
        String stars = r.starsText();
        if (!stars.isEmpty()) meta += " · " + stars;
        m.setText(meta);
        m.setTextSize(9.5f);
        m.setTextColor(Ui.textHint(act));
        m.setPadding(0, Ui.dp(act, 2), 0, 0);
        texts.addView(m);

        if (r.desc != null && !r.desc.trim().isEmpty()) {
            TextView d = new TextView(act);
            // 和搜索结果行一样截断：StaticLayout 的排版成本跟字符数成正比，
            // 之前这里是全量 desc，几个建议同时铺开就是几百毫秒的 LineBreaker
            d.setText(StoreAdapter.clip(r.desc, 110));
            // 2.30.166：搜索建议行描述接自动翻译
            AutoTr.into(act, d, StoreAdapter.clip(r.desc, 110));
            d.setTextSize(9.5f);
            d.setTextColor(Ui.textTertiary(act));
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setPadding(0, Ui.dp(act, 3), 0, 0);
            texts.addView(d);
        }
        card.addView(texts);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                RepoSheet.open(act, r, null);
            }
        });
        return card;
    }

    private static LinearLayout row(Activity act) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.subtle(act, Ui.R_BTN));
        row.setPadding(Ui.dp(act, 11), Ui.dp(act, 9), Ui.dp(act, 11), Ui.dp(act, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(act, 6);
        row.setLayoutParams(lp);
        Anim.press(row, 0.99f);
        return row;
    }

    private static TextView tag(Activity act, String text, int from, int to) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(8.5f);
        t.setTextColor(Color.WHITE);
        t.setPadding(Ui.dp(act, 6), Ui.dp(act, 2), Ui.dp(act, 6), Ui.dp(act, 2));
        t.setBackground(Ui.gradient(act, Ui.R_BTN, from, to));
        return t;
    }

    public static void dismiss() {
        if (win != null) {
            try {
                win.dismiss();
            } catch (Throwable ignored) {
            }
            win = null;
        }
    }
}
