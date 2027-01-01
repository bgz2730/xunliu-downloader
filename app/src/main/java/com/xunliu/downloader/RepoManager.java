package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * 「我的 GitHub」里那些要动手的事：建仓库、翻文件、新建 / 上传 / 查看 / 删除文件、删仓库。
 * 全用官方 Contents API，一次点击直达，不跳浏览器。
 */
final class RepoManager {

    private RepoManager() {
    }

    private static Dialog dialog(Activity a, View content) {
        Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(a, SheetKit.R));
        int p = Ui.dp(a, 18);
        wrap.setPadding(p, Ui.dp(a, 14), p, p);
        wrap.addView(content);
        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(Ui.dp(a, 360),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 40)), -2);
        }
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dd) {
                openedFor = null;
            }
        });
        Ui.showSafe(d);
        return d;
    }

    private static TextView head(Activity a, String text, String sub) {
        TextView t = new TextView(a);
        StringBuilder sb = new StringBuilder(text);
        if (!TextUtils.isEmpty(sub)) sb.append("\n").append(sub);
        t.setText(sb.toString());
        t.setTextSize(15f);
        t.setTextColor(Ui.textPrimary(a));
        t.getPaint().setFakeBoldText(true);
        t.setLineSpacing(Ui.dp(a, 3), 1f);
        t.setPadding(0, 0, 0, Ui.dp(a, 10));
        return t;
    }

    static EditText input(Activity a, String hint, String value, boolean multiline) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setTextSize(12.5f);
        e.setTextColor(Ui.textPrimary(a));
        e.setHintTextColor(Ui.textHint(a));
        e.setBackground(Ui.subtle(a, Ui.R_BTN));
        e.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(5);
            e.setGravity(Gravity.TOP | Gravity.START);
        }
        return e;
    }

    static TextView btn(Activity a, String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(11.5f);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8));
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(Ui.gradient(a, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        } else {
            b.setTextColor(Ui.textSecondary(a));
            b.setBackground(Ui.chip(a, Ui.R_BTN));
        }
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout rowLine(Activity a) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(a, 6), 0, 0);
        return r;
    }

    // ---------------------------------------------------------------- 新建仓库

    static void createRepo(final Activity a) {
        final boolean dark = Ui.isDark(a);
        final android.app.Dialog d = new SheetDialog(a);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        // 2.30.243：外壳统一走 SheetKit（16dp 方体卡 / 左右 12dp / 底 14dp 悬浮留白），
        // 不再自己写 outer + 贴底满宽 + Ui.sheetBg 26dp 大圆弧。
        final LinearLayout sheet = SheetKit.box(a, d, "新建仓库", "名字随意，建好就能直接传文件；描述可留空。");

        // 仓库名
        sheet.addView(fieldLabel(a, "仓库名称", dark));
        final EditText name = formInput(a, "仓库名，例如 XunLiu-Test", dark, false);
        sheet.addView(name);
        // 简介
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = Ui.dp(a, 12);
        sheet.addView(fieldLabel(a, "一句话说明", dark), tlp);
        final EditText desc = formInput(a, "一句话说明这个仓库装什么", dark, false);
        sheet.addView(desc);

        // 私有仓库行 + 自绘 toggle
        final boolean[] privOn = {false};
        LinearLayout priv = new LinearLayout(a);
        priv.setOrientation(LinearLayout.HORIZONTAL);
        priv.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable pbg =
                new android.graphics.drawable.GradientDrawable();
        pbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        pbg.setCornerRadius(Ui.dp(a, 14));
        pbg.setColor(dark ? 0xFF23272F : 0xFFFAF9FF);
        pbg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF322C46 : 0xFFECE7FC);
        priv.setBackground(pbg);
        priv.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = Ui.dp(a, 12);
        sheet.addView(priv, plp);

        LinearLayout pt = new LinearLayout(a);
        pt.setOrientation(LinearLayout.VERTICAL);
        pt.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        priv.addView(pt);

        TextView pn = new TextView(a);
        pn.setText("私有仓库");
        pn.setTextSize(13.5f);
        pn.getPaint().setFakeBoldText(true);
        pn.setSingleLine(true);
        pn.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        pt.addView(pn);

        TextView pd = new TextView(a);
        pd.setText("只有你自己能看到，不公开源码与 Release");
        pd.setTextSize(11.5f);
        pd.setTextColor(dark ? 0xFF9A93AC : 0xFF7E7694);
        pd.setSingleLine(true);
        pd.setPadding(0, Ui.dp(a, 2), 0, 0);
        pt.addView(pd);

        final android.graphics.drawable.GradientDrawable track =
                new android.graphics.drawable.GradientDrawable();
        track.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        track.setColor(dark ? 0xFF4B4368 : 0xFFDCD5F0);
        final android.widget.FrameLayout tg = new android.widget.FrameLayout(a);
        tg.setBackground(track);
        final View knob = new View(a);
        android.graphics.drawable.GradientDrawable kd = new android.graphics.drawable.GradientDrawable();
        kd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        kd.setColor(0xFFFFFFFF);
        knob.setBackground(kd);
        final android.widget.FrameLayout.LayoutParams klp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 19), Ui.dp(a, 19));
        klp.gravity = Gravity.CENTER_VERTICAL;
        klp.leftMargin = Ui.dp(a, 3);
        tg.addView(knob, klp);
        tg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                privOn[0] = !privOn[0];
                android.widget.FrameLayout.LayoutParams k =
                        (android.widget.FrameLayout.LayoutParams) knob.getLayoutParams();
                k.leftMargin = Ui.dp(a, privOn[0] ? 22 : 3);
                knob.setLayoutParams(k);
                track.setColor(privOn[0]
                        ? Theme.accent(a) : (dark ? 0xFF4B4368 : 0xFFDCD5F0));
            }
        });
        priv.addView(tg, new LinearLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 25)));

        // 双钮
        LinearLayout acts = new LinearLayout(a);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = Ui.dp(a, 16);
        sheet.addView(acts, alp);

        TextView cancel = SheetKit.pill(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        acts.addView(cancel, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));

        View gap = new View(a);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 10), 1));
        acts.addView(gap);

        TextView ok = SheetKit.pill(a, "创建仓库", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) {
                    Tip.show(a, "先给仓库起个名");
                    return;
                }
                String ds = desc.getText().toString().trim();
                Tip.show(a, "正在创建…");
                GithubApi.createRepo(a, n, privOn[0], ds, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String r, String error) {
                        if (error != null) {
                            Tip.show(a, "创建失败：" + error, true);
                            return;
                        }
                        Tip.show(a, "已创建 " + n);
                        d.dismiss();
                    }
                });
            }
        });
        acts.addView(ok, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1.5f));

        SheetKit.show(a, d, sheet);
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface dg) {
                name.requestFocus();
            }
        });
    }

    /** 表单小标签：12sp 700 深灰紫。 */
    private static TextView fieldLabel(Activity a, String text, boolean dark) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(12f);
        t.getPaint().setFakeBoldText(true);
        t.setSingleLine(true);
        t.setTextColor(dark ? 0xFFB4ABBF : 0xFF5F577C);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 5);
        t.setLayoutParams(lp);
        return t;
    }

    /** 42dp 输入框：13dp 圆角、1.5px 描边、13.5sp。 */
    /**
     * 2.30.225：照稿的表单输入框 —— 42dp 高、13dp 圆角、1.5px 淡紫边；
     * 聚焦时边变紫、底变白（稿 .input-box / .focused）。
     * 单独一份，不动共用 boxInput（那个还挂在改简介、改名字几个表单上）。
     */
    private static EditText formInput(Activity a, String hint, boolean dark, boolean multi) {
        final EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(dark ? 0xFF6E6590 : 0xFF9A92B2);
        e.setTextSize(13.5f);
        e.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        e.setSingleLine(!multi);
        e.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(a, 42)));
        paintInput(e, dark, false);
        e.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean has) {
                paintInput(e, dark, has);
            }
        });
        return e;
    }

    private static void paintInput(EditText e, boolean dark, boolean focused) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(e.getContext(), 13));
        g.setColor(focused ? (dark ? 0xFF23272F : 0xFFFFFFFF)
                : (dark ? 0xFF23272F : 0xFFF7F5FC));
        g.setStroke(Ui.dp(e.getContext(), 1.5f),
                focused ? 0xFF7C5CFF : (dark ? 0xFF322C46 : 0xFFE4DDF8));
        e.setBackground(g);
    }

    private static EditText boxInput(Activity a, String hint, boolean dark, boolean multi) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(dark ? 0xFF6E6590 : 0xFF9A92B2);
        e.setTextSize(13.5f);
        e.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        e.setSingleLine(!multi);
        e.setBackground(Ui.solid(a, 13f, dark ? 0xFF23272F : 0xFFF7F5FC));
        e.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(a, 42)));
        return e;
    }

    // ---------------------------------------------------------------- 编辑资料

    static void editProfile(final Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, "编辑个人资料", "改的是 GitHub 账号上的公开信息和简介。"));
        final EditText name = input(a, "昵称", "", false);
        box.addView(name);
        final EditText bio = input(a, "简介", "", true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 8);
        box.addView(bio, lp);
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "保存", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GithubApi.updateProfile(a, name.getText().toString().trim(),
                        bio.getText().toString().trim(), new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                Tip.show(a, error == null ? "资料已更新" : "更新失败：" + error, error != null);
                                if (error == null && holder[0] != null) holder[0].dismiss();
                            }
                        });
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);
    }

    // ---------------------------------------------------------------- 删仓库（带权限自检）

    /**
     * 仓库长按菜单：看版本资源 / 文件管理 / 复制链接 / 删除仓库。
     * 「我的 GitHub」的仓库列表和文件管理面板都从这里进，删完调 onDeleted 让列表自己刷新。
     */
    static void repoMenu(final Activity a, final Repo repo, final Runnable onDeleted) {
        if (a == null || repo == null) return;
        final String[] items = {"看版本资源", "文件管理", "复制仓库链接", "删除仓库"};
        // 2.30.369：仓库长按菜单换成统一玻璃小窗（原来是系统 AlertDialog）
        MenuSheet.show(a, repo.fullName, null, items, new String[]{
                "版本列表 / 资源下载", "新建、上传、移除仓库文件", "github.com/" + repo.fullName, "会二次确认"},
                new MenuSheet.Pick() {
                    @Override
                    public void onPick(int which) {
                        if (which == 0) {
                            RepoSheet.open(a, repo, null);
                        } else if (which == 1) {
                            openRepo(a, repo);
                        } else if (which == 2) {
                            copy(a, "https://github.com/" + repo.fullName, "仓库链接已复制");
                        } else {
                            deleteWithScopeCheck(a, repo, onDeleted);
                        }
                    }
                });
    }

    /** 复制到剪贴板（菜单里用）。 */
    private static void copy(Activity a, String text, String tip) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    a.getSystemService(Activity.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("xunliu", text));
            Tip.show(a, tip);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 删仓库前先查这个令牌有没有 delete_repo：
     *  · 有（或读不到权限头，比如细粒度令牌）→ 直接走确认流程；
     *  · 明确没有 → 先把「去勾 delete_repo」摆出来，而不是等 GitHub 回一句 403 让人猜。
     */
    static void deleteWithScopeCheck(final Activity a, final Repo repo, final Runnable onDeleted) {
        GithubApi.scopes(a, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String result, final String error) {
                // scopes() 返回 "login|scopes"，回调在线程池线程，必须切回主线程再弹窗
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String scopes = result == null ? "" : result;
                        int bar = scopes.indexOf('|');
                        if (bar >= 0) scopes = scopes.substring(bar + 1);
                        boolean known = error == null && !scopes.trim().isEmpty();
                        boolean ok = !known
                                || scopes.toLowerCase(java.util.Locale.US).contains("delete_repo");
                        if (ok) {
                            confirmDelete(a, repo, onDeleted);
                        } else {
                            scopeDialog(a, repo, scopes, onDeleted);
                        }
                    }
                });
            }
        });
    }

    /** 令牌缺 delete_repo 时的说明框：给一条能走通的路（去设置 / 硬着头皮试）。 */
    private static void scopeDialog(final Activity a, final Repo repo, String scopes,
                                    final Runnable onDeleted) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, "令牌没有删除仓库的权限",
                "当前令牌的权限：" + scopes
                        + "\n\nGitHub 删除仓库要求 delete_repo 权限，不给就一定回 403。"
                        + "\n· 经典令牌：Settings → Developer settings → Personal access tokens，编辑这个令牌勾上 delete_repo；"
                        + "\n· 细粒度令牌：进该仓库 Settings → Administration 勾 Read and write；"
                        + "\n· 别人的仓库、只读协作者没有管理权，也会 403。"));
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "去 GitHub 设置", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
                try {
                    a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/settings/tokens")));
                } catch (Throwable ignored) {
                }
            }
        }));
        box.addView(acts);
        LinearLayout acts2 = rowLine(a);
        acts2.addView(btn(a, "仍然尝试删除", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
                confirmDelete(a, repo, onDeleted);
            }
        }));
        box.addView(acts2);
        holder[0] = dialog(a, box);
    }

    /** 真正删除：一次确认，成功后刷新来源列表。 */
    private static void confirmDelete(final Activity a, final Repo repo, final Runnable onDeleted) {
        confirm(a, "删除仓库 " + repo.fullName + "？",
                "会永久删除这个仓库（含全部文件与 Releases），GitHub 上找不回来。",
                new Runnable() {
                    @Override
                    public void run() {
                        GithubApi.deleteRepo(a, repo.fullName, new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                if (error != null) {
                                    // 403 一律进「体检 + 指路」弹窗：toast 装不下这么多说明，
                                    // 用户只看到「没有权限」会以为是登录没生效（本机令牌能读能传，
                                    // 唯独删仓库要 delete_repo / Administration，这是 GitHub 的硬规则）。
                                    if (error.contains("403") || error.contains("权限")) {
                                        deleteFailDialog(a, repo, error, onDeleted);
                                    } else {
                                        Tip.show(a, "删除失败：" + error, true);
                                    }
                                    return;
                                }
                                Tip.show(a, "已删除 " + repo.fullName);
                                try {
                                    Follows.remove(a, repo.fullName);
                                } catch (Throwable ignored) {
                                }
                                if (onDeleted != null) onDeleted.run();
                            }
                        });
                    }
                });
    }

    /**
     * 删仓库 403 的专门弹窗：先跑一次令牌体检，把「你是谁 / 令牌什么类型 / 有哪些 scope」
     * 摆出来，再给三条能走通的路——不然用户永远以为是「明明登录了还没权限」。
     */
    private static void deleteFailDialog(final Activity a, final Repo repo, final String error,
                                         final Runnable onDeleted) {
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView loading = new TextView(a);
        loading.setText("正在核对这个令牌的权限…");
        loading.setTextSize(12f);
        loading.setTextColor(Ui.textSecondary(a));
        body.addView(loading);
        box.addView(body);
        final Dialog[] holder = new Dialog[1];
        final LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "关闭", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "复制说明", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copy(a, "应用版本 " + AppConfig.VERSION_NAME + "\n仓库 " + repo.fullName
                        + "\n返回：" + error, "说明已复制");
            }
        }));
        acts.addView(btn(a, "去 Token 设置", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(a, "https://github.com/settings/tokens");
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);

        GithubApi.tokenCheck(a, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String result, final String err) {
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        body.removeAllViews();
                        String login = "", scopes = "", kind = "", accepted = "";
                        if (result != null) {
                            String[] p = result.split("\\|", -1);
                            login = p.length > 0 ? p[0] : "";
                            scopes = p.length > 1 ? p[1] : "";
                            kind = p.length > 2 ? p[2] : "";
                            accepted = p.length > 3 ? p[3] : "";
                        }
                        boolean hasDelete = scopes.toLowerCase(java.util.Locale.US).contains("delete_repo");
                        boolean fine = "fine".equals(kind);
                        String fix;
                        if (hasDelete) {
                            fix = "scope 已经够了，那 403 只能是「不是这个仓库的管理员」：\n"
                                    + "· 仓库在别人名下 / 你只是协作者 → 只有 owner 能删；\n"
                                    + "· 仓库已转移到组织，且令牌没有该组织的访问授权 → 组织 Settings → "
                                    + "Third-party Access 里批准这个令牌。";
                        } else if (fine) {
                            fix = "细粒度令牌要单独给权限，步骤：\n"
                                    + "· 打开 Settings → Developer settings → Fine-grained tokens，编辑这个令牌；\n"
                                    + "· Repository access 里把 " + repo.name + " 加进 Selected repositories；\n"
                                    + "· Permissions → Repository permissions → Administration 选 Read and write；\n"
                                    + "· 保存后回这里重试（令牌内容不用换）。";
                        } else {
                            fix = "经典令牌要勾 delete_repo，步骤：\n"
                                    + "· 打开 Settings → Developer settings → Personal access tokens（Tokens (classic)）；\n"
                                    + "· 编辑当前这个令牌，勾上 delete_repo（在 repo 下面那一组）；\n"
                                    + "· 保存后回这里直接重试，不用重新登录。";
                        }
                        String detail = "GitHub 返回：" + error
                                + "\n\n当前登录：" + (login.isEmpty() ? "（读不到，可能令牌无效）" : login)
                                + "\n令牌类型：" + (fine ? "细粒度令牌（fine-grained）" : "经典令牌（classic）")
                                + "\n令牌 scope：" + (scopes.isEmpty() ? "无（细粒度令牌不显示 scope）" : scopes)
                                + (accepted.isEmpty() ? "" : "\n该接口要求的 scope：" + accepted)
                                + "\n\n" + fix;
                        body.addView(head(a,
                                hasDelete ? "令牌有 delete_repo，但还是 403" : "令牌没有删除仓库的权限",
                                detail));
                        LinearLayout again = rowLine(a);
                        again.addView(btn(a, "重新检测并删除", true, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                if (holder[0] != null) holder[0].dismiss();
                                deleteWithScopeCheck(a, repo, onDeleted);
                            }
                        }));
                        body.addView(again);
                    }
                });
            }
        });
    }

    private static void openUrl(Activity a, String url) {
        try {
            a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url)));
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 仓库文件

    private static String openedFor = null;

    static void openRepo(final Activity a, final Repo repo) {
        // 连点两下会叠出两个面板、两套网络请求，看起来就是「卡住点不动」
        if (repo != null && repo.fullName != null && repo.fullName.equals(openedFor)) return;
        openedFor = repo == null ? null : repo.fullName;
        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(a, SheetKit.R));
        int p = Ui.dp(a, 18);
        wrap.setPadding(p, Ui.dp(a, 14), p, p);

        wrap.addView(head(a, repo.fullName, "文件管理 · 点文件名可以看内容，长按删掉"));

        final LinearLayout toolbar = rowLine(a);
        wrap.addView(toolbar);

        final LinearLayout listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(a);
        sc.addView(listBox);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 320));
        slp.topMargin = Ui.dp(a, 8);
        wrap.addView(sc, slp);

        toolbar.addView(btn(a, "＋ 新建文件", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newFile(a, repo, "", new Runnable() {
                    @Override
                    public void run() {
                        load(a, repo, "", listBox, wrap);
                    }
                });
            }
        }));
        View gap = new View(a);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 8), 1));
        toolbar.addView(gap);
        toolbar.addView(btn(a, "删仓库", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 先自检 delete_repo：缺权限会明确告诉他去勾哪个 scope，而不是回一句 403
                deleteWithScopeCheck(a, repo, new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                    }
                });
            }
        }));

        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(Ui.dp(a, 380),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 30)), -2);
        }
        // 关掉就解锁：不然 openedFor 一直记着这个仓库，返回后再点会被当成「重复打开」直接吞掉
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dd) {
                if (repo != null && repo.fullName != null
                        && repo.fullName.equals(openedFor)) {
                    openedFor = null;
                }
            }
        });
        Ui.showSafe(d);
        load(a, repo, "", listBox, wrap);
    }

    private static void load(final Activity a, final Repo repo, final String path,
                             final LinearLayout listBox, final LinearLayout wrap) {
        listBox.removeAllViews();
        listBox.addView(hint(a, "正在读 /" + path + " …"));
        GithubApi.listContents(a, repo.fullName, path, new GithubApi.Callback<List<GithubApi.GhFile>>() {
            @Override
            public void onResult(List<GithubApi.GhFile> files, String error) {
                listBox.removeAllViews();
                if (error != null) {
                    listBox.addView(hint(a, "读不到文件：" + error));
                    return;
                }
                if (!TextUtils.isEmpty(path)) {
                    listBox.addView(fileRow(a, "‹ 返回上级", null, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            String up = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
                            load(a, repo, up, listBox, wrap);
                        }
                    }, null));
                }
                if (files == null || files.isEmpty()) {
                    listBox.addView(hint(a, "这个目录还是空的，点「新建文件」写一个吧"));
                    return;
                }
                for (final GithubApi.GhFile f : files) {
                    View.OnClickListener click = new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (f.dir) {
                                load(a, repo, f.path, listBox, wrap);
                            } else {
                                viewFile(a, repo, f);
                            }
                        }
                    };
                    View.OnLongClickListener hold = new View.OnLongClickListener() {
                        @Override
                        public boolean onLongClick(View v) {
                            confirm(a, "删除 " + f.name + "？", "会直接从仓库里删掉这个文件。",
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            GithubApi.deleteFile(a, repo.fullName, f.path, f.sha,
                                                    "delete " + f.path, new GithubApi.Callback<String>() {
                                                        @Override
                                                        public void onResult(String ok, String error) {
                                                            Tip.show(a, error == null ? "已删除" : "删除失败：" + error,
                                                                    error != null);
                                                            load(a, repo, path, listBox, wrap);
                                                        }
                                                    });
                                        }
                                    });
                            return true;
                        }
                    };
                    listBox.addView(fileRow(a, (f.dir ? "📁 " : "📄 ") + f.name,
                            f.dir ? "目录" : Fmt.size(f.size), click, hold));
                }
            }
        });
    }

    private static View fileRow(Activity a, String name, String meta,
                                View.OnClickListener click, View.OnLongClickListener hold) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.subtle(a, Ui.R_BTN));
        r.setPadding(Ui.dp(a, 11), Ui.dp(a, 9), Ui.dp(a, 11), Ui.dp(a, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 6);
        r.setLayoutParams(lp);
        TextView n = new TextView(a);
        n.setText(name);
        n.setTextSize(12f);
        n.setTextColor(Ui.textPrimary(a));
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        n.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(n);
        if (meta != null) {
            TextView m = new TextView(a);
            m.setText(meta);
            m.setTextSize(9f);
            m.setTextColor(Ui.textHint(a));
            r.addView(m);
        }
        if (click != null) r.setOnClickListener(click);
        if (hold != null) r.setOnLongClickListener(hold);
        return r;
    }

    /** 建文件：直接写内容，等于「上传一个文本文件」。 */
    static void newFile(final Activity a, final Repo repo, final String dir, final Runnable done) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, "新建文件", TextUtils.isEmpty(dir) ? "放在仓库根目录"
                : "放在 /" + dir));
        final EditText name = input(a, "文件名，例如 README.md", "", false);
        box.addView(name);
        final EditText body = input(a, "文件内容", "", true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 8);
        box.addView(body, lp);
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "提交", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) {
                    Tip.show(a, "得有个文件名");
                    return;
                }
                String path = TextUtils.isEmpty(dir) ? n : dir + "/" + n;
                GithubApi.putFile(a, repo.fullName, path,
                        body.getText().toString().getBytes(), "add " + path,
                        new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                Tip.show(a, error == null ? "已提交" : "提交失败：" + error, error != null);
                                if (error == null) {
                                    if (holder[0] != null) holder[0].dismiss();
                                    if (done != null) done.run();
                                }
                            }
                        });
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);
    }

    /** 看文件内容，可以整段复制（等于「下载」到剪贴板）。 */
    /** 能当文本看的后缀（其余一律按二进制处理，绝不去拉内容）。 */
    private static boolean textLike(String name) {
        String n = name == null ? "" : name.toLowerCase();
        String[] ok = {"txt", "md", "markdown", "java", "kt", "kts", "xml", "json", "gradle",
                "properties", "yml", "yaml", "sh", "bat", "c", "cc", "cpp", "h", "hpp", "py",
                "html", "htm", "css", "js", "ts", "svg", "gitignore", "pro", "toml", "ini", "cfg"};
        int dot = n.lastIndexOf('.');
        if (dot < 0) return n.equals("gitignore") || n.equals("license");
        String ext = n.substring(dot + 1);
        for (String x : ok) if (x.equals(ext)) return true;
        return false;
    }

    private static final java.util.HashMap<String, String> TEXT_CACHE = new java.util.HashMap<>();

    static void viewFile(final Activity a, final Repo repo, final GithubApi.GhFile f) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, f.name, "/" + f.path + " · " + Fmt.size(f.size)));
        final TextView content = new TextView(a);
        content.setText("正在读取…");
        content.setTextSize(11f);
        content.setTextColor(Ui.textSecondary(a));
        content.setBackground(Ui.subtle(a, Ui.R_BTN));
        content.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        content.setTextIsSelectable(true);
        ScrollView sc = new ScrollView(a);
        sc.addView(content);
        box.addView(sc, new LinearLayout.LayoutParams(-1, Ui.dp(a, 260)));

        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "复制内容", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                android.content.ClipboardManager cp = (android.content.ClipboardManager)
                        a.getSystemService(Activity.CLIPBOARD_SERVICE);
                cp.setPrimaryClip(android.content.ClipData.newPlainText(f.name, content.getText()));
                Tip.show(a, "已复制到剪贴板");
            }
        }));
        acts.addView(btn(a, "关闭", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);

        // 压缩包 / 图片 / apk 这类根本不能当文本看：直接说清楚，别去拉几 MB 再卡住界面
        if (!textLike(f.name)) {
            content.setText("这是二进制文件（" + Fmt.size(f.size) + "），没法当文本预览。\n"
                    + "想用它：点「复制下载链接」，或到仓库页面直接下载。");
            ((TextView) acts.getChildAt(0)).setText("复制下载链接");
            acts.getChildAt(0).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LinkKit.copy(a, "https://raw.githubusercontent.com/" + repo.fullName
                            + "/HEAD/" + f.path);
                }
            });
            return;
        }

        String cacheKey = repo.fullName + "/" + f.path;
        String cached = TEXT_CACHE.get(cacheKey);
        if (cached != null) {
            content.setText(cached);
            return;
        }
        GithubApi.readFile(a, repo.fullName, f.path, new GithubApi.Callback<GithubApi.FileText>() {
            @Override
            public void onResult(GithubApi.FileText ft, String error) {
                if (error != null) {
                    content.setText("读不到：" + error);
                    return;
                }
                if (ft == null || TextUtils.isEmpty(ft.text)) {
                    content.setText("这个文件是空的，或者内容不可读。");
                    return;
                }
                TEXT_CACHE.put(cacheKey, ft.text);
                if (TEXT_CACHE.size() > 30) TEXT_CACHE.clear();
                content.setText(ft.text);
            }
        });
    }

    static void confirm(final Activity a, String title, String sub, final Runnable yes) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(head(a, title, sub));
        final Dialog[] holder = new Dialog[1];
        LinearLayout acts = rowLine(a);
        acts.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        }));
        acts.addView(btn(a, "确定", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
                yes.run();
            }
        }));
        box.addView(acts);
        holder[0] = dialog(a, box);
    }

    private static TextView hint(Activity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textTertiary(a));
        t.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        return t;
    }
}
