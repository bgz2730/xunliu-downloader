package com.xunliu.downloader;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 应用库：把本机装着的应用按「能不能找到它的 GitHub 仓库」分类。
 *
 * <p>三态来自识别结果（{@link Recognition}）：
 * <ul>
 *   <li><b>已识别</b>：本地库 tier=auto 唯一命中，直接认这个仓库；</li>
 *   <li><b>待确认</b>：同包名多仓（tier=pending）或包名是 io.github.x.y 解析出来的，
 *       要用户点一下确认，不自动当已识别；</li>
 *   <li><b>可更新</b>：已识别 + 查到的最新 tag 比本机版本高（点「检查更新」才查，限量省配额）。</li>
 * </ul>
 *
 * <p>识别逻辑移植自 GitApps v1.6.3（lhjyxy99，GPL-3.0），Java 重写；数据来源见
 * assets/recognition_db.txt 头部。全程本机判定，不上传包名。
 */
public class AppLibraryActivity extends AppCompatActivity {

    /** 一次「检查更新」最多问几个仓库：未登录 GitHub 每小时只有 60 次，别一次烧光。 */
    private static final int CHECK_LIMIT = 12;

    private LinearLayout list;
    private TextView sum;
    private TextView checkUpd;

    /** 包名 → 仓库完整名（空 = 未识别）。 */
    private final Map<String, String> latest = new HashMap<>();
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private boolean checking = false;
    private int updCount = 0;
    private String lastTip = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setup();
        } catch (Throwable t) {
            // 兜底：新页面出意外也只提示一句、退回上一页，并把原因落到文件里好排查
            try {
                java.io.File dir = getExternalFilesDir(null);
                if (dir != null) {
                    java.io.File f = new java.io.File(dir, "applib-page-error.txt");
                    java.io.FileWriter w = new java.io.FileWriter(f, true);
                    w.write("\n--- " + new java.util.Date() + "\n");
                    java.io.StringWriter sw = new java.io.StringWriter();
                    t.printStackTrace(new java.io.PrintWriter(sw));
                    w.write(sw.toString());
                    w.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                Tip.show(this, "应用库打不开，已记录原因", true);
                finish();
            } catch (Throwable ignored) {
            }
        }
    }

    private void setup() {
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_applib);
        Backdrop.install(this);
        Ui.bars(this, Prefs.dark(this));

        final View bar = findViewById(R.id.bar);
        final View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root,
                new androidx.core.view.OnApplyWindowInsetsListener() {
                    @Override
                    public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                            View v, androidx.core.view.WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets b = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                        bar.setPadding(Ui.dp(AppLibraryActivity.this, 12), b.top + Ui.dp(AppLibraryActivity.this, 6),
                                Ui.dp(AppLibraryActivity.this, 14), Ui.dp(AppLibraryActivity.this, 6));
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(root);

        list = findViewById(R.id.list);
        sum = findViewById(R.id.sum);
        checkUpd = findViewById(R.id.checkUpd);

        View back = findViewById(R.id.back);
        if (back != null) {
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }
        if (checkUpd != null) {
            checkUpd.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    checkUpdates();
                }
            });
        }

        if (sum != null) sum.setText("正在读本机应用…");
        // 先渲染骨架行（识别库还没加载完：识别结果为空，显示成「未识别」，加载完会重建）
        rebuild();
        Recognition.warm(this, new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                rebuild();
            }
        });
    }

    /** 一行数据。 */
    private static final class Row {
        String pkg = "";
        String label = "";
        String ver = "";
        String full = "";
        String tier = "";
        boolean guessed = false;
        List<Recognition.Hit> hits = new ArrayList<>();
    }

    private void rebuild() {
        if (list == null) return;
        list.removeAllViews();

        List<Detect.App> apps = Detect.apps(this);
        List<Row> rec = new ArrayList<>();
        List<Row> pend = new ArrayList<>();
        List<Row> none = new ArrayList<>();
        for (Detect.App a : apps) {
            if (a == null || a.system) continue;   // 系统应用没有「更新」这回事
            Row r = new Row();
            r.pkg = a.pkg;
            r.label = a.label;
            r.ver = a.ver;
            r.hits = Recognition.lookup(this, a.pkg);
            Recognition.refineBySignature(this, a.pkg, r.hits);   // 2.30.162：同包名多仓时用签名指纹裁决
            if (!r.hits.isEmpty()) {
                Recognition.Hit h = r.hits.get(0);
                r.full = h.full;
                r.tier = h.tier;
                r.guessed = h.guessed;
            }
            boolean auto = r.hits.size() == 1 && r.hits.get(0).auto();
            if (auto) {
                rec.add(r);
            } else if (!r.hits.isEmpty()) {
                pend.add(r);
            } else {
                none.add(r);
            }
        }

        int upd = 0;
        for (Row r : rec) {
            String tag = latest.get(r.full);
            if (tag != null && !tag.isEmpty() && Ver.cmp(tag, r.ver) > 0) upd++;
        }
        updCount = upd;

        if (sum != null) {
            String head = "已装 " + (rec.size() + pend.size() + none.size())
                    + " · 已识别 " + rec.size() + " · 待确认 " + pend.size()
                    + " · 未识别 " + none.size();
            if (upd > 0) head = head + " · 可更新 " + upd;
            sum.setText(head + (Recognition.ready() ? "" : "（识别库加载中…）"));
        }

        // 可更新放最前（同一组内按名字排）
        java.util.Collections.sort(rec, new java.util.Comparator<Row>() {
            @Override
            public int compare(Row x, Row y) {
                boolean ux = isUpdatable(x), uy = isUpdatable(y);
                if (ux != uy) return ux ? -1 : 1;
                return x.label.compareToIgnoreCase(y.label);
            }
        });

        // 2.30.64：识别库还没加载完时，列表最上面给一个转圈，别让用户以为「未识别」是最终结果
        if (!Recognition.ready()) {
            LoadingView lv = new LoadingView(this);
            lv.setText("正在匹配识别库…");
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
            llp.bottomMargin = Ui.dp(this, 6);
            list.addView(lv, llp);
        }

        if (rec.isEmpty() && pend.isEmpty() && none.isEmpty()) {
            addEmpty("没有可显示的应用");
        } else {
            if (!rec.isEmpty()) {
                addGroup("已识别" + (upd > 0 ? " · " + upd + " 个可更新" : ""));
                // 可更新的排前面，剩下的最多显示 40 条（再多的用下面的「未识别」一样处理）
                int shown = 0;
                for (Row r : rec) {
                    if (shown++ >= 40) break;
                    addRow(r);
                }
                if (rec.size() > 40) addMore("还有 " + (rec.size() - 40) + " 个已识别应用未显示");
            }
            if (!pend.isEmpty()) {
                addGroup("待确认（点一下就绑定）");
                for (Row r : pend) addRow(r);
            }
            if (!none.isEmpty()) {
                addGroup("未识别");
                int shown = 0;
                for (Row r : none) {
                    if (shown++ >= 20) break;
                    addRow(r);
                }
                if (none.size() > 20) addMore("还有 " + (none.size() - 20) + " 个未识别应用未显示");
            }
        }
    }

    private boolean isUpdatable(Row r) {
        String tag = latest.get(r.full);
        return tag != null && !tag.isEmpty() && Ver.cmp(tag, r.ver) > 0;
    }

    // ------------------------------------------------------------------ 视图

    private void addEmpty(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12f);
        t.setTextColor(Ui.textHint(this));
        t.setPadding(0, Ui.dp(this, 30), 0, 0);
        t.setGravity(Gravity.CENTER);
        list.addView(t);
    }

    private void addGroup(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(10f);
        t.setTextColor(Ui.textHint(this));
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), 0, Ui.dp(this, 6));
        list.addView(t);
    }

    private void addMore(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11f);
        t.setTextColor(Ui.textTertiary(this));
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        list.addView(t);
    }

    private void addRow(final Row r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 12);
        row.setPadding(p, p, p, p);
        row.setBackground(Ui.subtle(this, Ui.R_BTN));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = Ui.dp(this, 8);
        row.setLayoutParams(rp);

        // 左侧首字母圆（不加载图标：这里只做识别，不抢 IO）
        FrameLayout box = new FrameLayout(this);
        int boxSize = Ui.dp(this, 36);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(boxSize, boxSize);
        bp.rightMargin = Ui.dp(this, 11);
        box.setLayoutParams(bp);
        View circle = new View(this);
        circle.setLayoutParams(new FrameLayout.LayoutParams(boxSize, boxSize));
        circle.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF7FB4F8, 0xFF4A7DF0));
        box.addView(circle);
        TextView letter = new TextView(this);
        letter.setText(letterOf(r.label, r.pkg));
        letter.setTextSize(14f);
        letter.setTextColor(Color.WHITE);
        letter.getPaint().setFakeBoldText(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(boxSize, boxSize);
        letter.setGravity(Gravity.CENTER);
        box.addView(letter, lp);
        row.addView(box);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(this);
        name.setText(r.label == null || r.label.isEmpty() ? r.pkg : r.label);
        name.setTextSize(13f);
        name.setTextColor(Ui.textPrimary(this));
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        mid.addView(name);

        TextView pkg = new TextView(this);
        pkg.setText(r.pkg + (r.ver == null || r.ver.isEmpty() ? "" : " · 本机 " + r.ver));
        pkg.setTextSize(10f);
        pkg.setTextColor(Ui.textHint(this));
        pkg.setSingleLine(true);
        mid.addView(pkg);

        TextView repo = new TextView(this);
        String line;
        int color;
        if (r.full.isEmpty()) {
            line = "未在识别库里找到这个包名";
            color = Ui.textHint(this);
        } else {
            line = r.full;
            if (r.hits.size() > 1) {
                line = line + " 等 " + r.hits.size() + " 个仓库";
            } else if (r.guessed) {
                line = line + " · 从包名猜的";
            } else if (!"auto".equals(r.tier)) {
                line = line + " · 待确认";
            }
            color = r.guessed || "auto".equals(r.tier) ? Ui.col(this, R.color.accent) : Ui.textTertiary(this);
        }
        repo.setText(line);
        repo.setTextSize(10f);
        repo.setTextColor(color);
        repo.setSingleLine(true);
        mid.addView(repo);
        row.addView(mid);

        TextView state = new TextView(this);
        if (isUpdatable(r)) {
            String tag = latest.get(r.full);
            state.setText("可更新\n" + Ver.of(tag));
            state.setTextColor(Ui.col(this, R.color.accent));
            state.getPaint().setFakeBoldText(true);
        } else if (!r.full.isEmpty() && latest.containsKey(r.full)) {
            state.setText("已最新");
            state.setTextColor(Ui.textHint(this));
        } else {
            state.setText("");
        }
        state.setTextSize(10f);
        state.setGravity(Gravity.END);
        state.setMaxLines(2);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = Ui.dp(this, 8);
        row.addView(state, sp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                com.xunliu.downloader.log.Track.click("AppLibrary", "打开 " + r.pkg);
                openRepo(r);
            }
        });
        // 2.30.162：长按出菜单 —— 短按仍然是「打开仓库」，这条不改老习惯。
        // 加「卸载」是为了让应用库真的能「管」应用，而不只是「查版本」。
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                com.xunliu.downloader.log.Track.click("AppLibrary", "长按 " + r.pkg);
                MenuSheet.show(AppLibraryActivity.this,
                        (r.label == null || r.label.isEmpty()) ? r.pkg : r.label,
                        new String[]{"打开仓库", "卸载这个应用", "复制包名"},
                        new String[]{
                                "在站内看这个仓库的版本和资源",
                                "交给系统卸载器（会弹一次确认）",
                                r.pkg},
                        new MenuSheet.Pick() {
                            @Override
                            public void onPick(int index) {
                                if (index == 0) {
                                    openRepo(r);
                                } else if (index == 1) {
                                    uninstall(r.pkg);
                                } else if (index == 2) {
                                    try {
                                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                                getSystemService(Context.CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("pkg", r.pkg));
                                        Tip.show(AppLibraryActivity.this, "包名已复制", false);
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        });
                return true;
            }
        });
        list.addView(row);
    }

    private void openRepo(final Row r) {
        if (r.hits.isEmpty()) {
            MenuSheet.show(this, r.label, new String[]{"未识别", "复制包名"},
                    new String[]{"识别库里没有这个包名，可以复制去 GitHub 搜", r.pkg},
                    new MenuSheet.Pick() {
                        @Override
                        public void onPick(int index) {
                            if (index == 1) {
                                try {
                                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                            getSystemService(Context.CLIPBOARD_SERVICE);
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("pkg", r.pkg));
                                    Tip.show(AppLibraryActivity.this, "包名已复制", false);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    });
            return;
        }
        if (r.hits.size() > 1 || r.guessed || !"auto".equals(r.tier)) {
            // 待确认：把候选列出来让用户挑（挑中就当绑定，写进本地库）
            String[] items = new String[r.hits.size()];
            String[] descs = new String[r.hits.size()];
            for (int i = 0; i < r.hits.size(); i++) {
                Recognition.Hit h = r.hits.get(i);
                items[i] = h.full;
                descs[i] = h.guessed ? "从包名 io.github / com.github 段解析，未核实"
                        : ("pending".equals(h.tier) ? "同包名存在多个仓库，需要你确认" : "识别库直接命中");
            }
            MenuSheet.show(this, "确认「" + (r.label.isEmpty() ? r.pkg : r.label) + "」是哪个仓库", items, descs,
                    new MenuSheet.Pick() {
                        @Override
                        public void onPick(int index) {
                            if (index < 0 || index >= r.hits.size()) return;
                            RepoSheet.open(AppLibraryActivity.this,
                                    Repo.of(r.hits.get(index).full, ""), null);
                        }
                    });
            return;
        }
        RepoSheet.open(this, Repo.of(r.full, ""), null);
    }

    /**
     * 2.30.162：卸载。走系统 ACTION_DELETE（会弹一次系统确认框），
     * 需要清单里的 REQUEST_DELETE_PACKAGES —— 没有它部分 ROM 会把请求直接拒掉。
     */
    private void uninstall(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        try {
            Intent i = new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + pkg));
            i.putExtra(Intent.EXTRA_RETURN_RESULT, false);
            startActivity(i);
        } catch (Throwable t) {
            Tip.show(this, "这个应用卸不了：" + (t.getMessage() == null ? "系统拒绝" : t.getMessage()), false);
        }
    }

    private static String letterOf(String label, String pkg) {
        String s = label == null ? "" : label.trim();
        if (s.isEmpty()) s = pkg == null ? "?" : pkg;
        if (s.isEmpty()) return "?";
        char c = s.charAt(0);
        return Character.isLetterOrDigit(c) ? String.valueOf(Character.toUpperCase(c))
                : String.valueOf(Character.toUpperCase(c));
    }

    // ------------------------------------------------------------------ 检查更新

    private void checkUpdates() {
        if (checking) {
            Tip.show(this, "正在检查，稍等…", false);
            return;
        }
        List<Detect.App> apps = Detect.apps(this);
        java.util.LinkedHashSet<String> targets = new java.util.LinkedHashSet<>();
        for (Detect.App a : apps) {
            if (a == null || a.system) continue;
            List<Recognition.Hit> hits = Recognition.lookup(this, a.pkg);
            Recognition.refineBySignature(this, a.pkg, hits);   // 2.30.162：签名指纹裁决
            if (hits.size() != 1) continue;
            Recognition.Hit h = hits.get(0);
            if (!h.auto()) continue;
            targets.add(h.full);
            if (targets.size() >= CHECK_LIMIT) break;
        }
        if (targets.isEmpty()) {
            Tip.show(this, "还没有可检查的应用（先等识别库加载完）", false);
            return;
        }
        checking = true;
        queue.clear();
        queue.addAll(targets);
        if (checkUpd != null) checkUpd.setText("检查中 0/" + targets.size());
        stepCheck(targets.size());
    }

    private void stepCheck(final int total) {
        if (queue.isEmpty()) {
            checking = false;
            if (checkUpd != null) checkUpd.setText("检查更新");
            rebuild();
            lastTip = updCount > 0 ? ("检查完，" + updCount + " 个可更新") : "检查完，都是最新";
            Tip.show(this, lastTip, false);
            return;
        }
        final String full = queue.poll();
        if (checkUpd != null) {
            checkUpd.setText("检查中 " + (total - queue.size()) + "/" + total);
        }
        GithubClient.release(Repo.of(full, ""), new GithubClient.Callback<Release>() {
            @Override
            public void onResult(Release data, String error) {
                if (data != null && data.tag != null && !data.tag.isEmpty()) {
                    latest.put(full, data.tag);
                }
                rebuild();
                // 串行 + 300ms 间隔：未登录 GitHub 每小时 60 次，别把配额一次打光
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        stepCheck(total);
                    }
                }, 300);
            }
        });
    }
}
