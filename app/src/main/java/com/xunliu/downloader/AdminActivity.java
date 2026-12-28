package com.xunliu.downloader;

import android.app.Dialog;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

/**
 * 「后端」管理台：本机所有注册账号 + 各账号的功能使用统计，能停用 / 重置密码 / 删除 / 切当前账号。
 * <p>
 * 没有服务器，所以它读的就是 {@link Auth} 写在 xl_auth 里的那份库；进入前要先过管理密码，
 * 管理密码第一次进来时设置（跟普通账号密码一样只存加盐摘要）。
 */
public class AdminActivity extends AppCompatActivity {

    private LinearLayout userBox;
    private TextView statUsers, statActive, statActs, adminSub;
    private boolean authed;
    private final SimpleDateFormat FMT = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);

    /** 弹窗里的输入回调：返回错误文案就留在弹窗里提示，返回 null 视为成功、弹窗自动关。 */
    private interface OnInput {
        String on(String v1, String v2);
    }

    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        if (!Auth.gate(this)) return;
        Prefs.apply(this);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_admin);
        Ui.bars(this, Prefs.dark(this));

        View page = findViewById(R.id.page);
        if (page != null) page.setPadding(0, statusBar(), 0, 0);
        findViewById(R.id.statsCard).setBackground(Ui.auroraCard(this, 22f));
        findViewById(R.id.usersCard).setBackground(Ui.auroraCard(this, 22f));
        adminSub = findViewById(R.id.adminSub);
        statUsers = findViewById(R.id.statUsers);
        statActive = findViewById(R.id.statActive);
        statActs = findViewById(R.id.statActs);
        userBox = findViewById(R.id.userBox);

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.refresh).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderAll();
                Toast.makeText(AdminActivity.this, "已刷新", Toast.LENGTH_SHORT).show();
            }
        });

        askAdmin();
    }

    // ------------------------------------------------------------------ 管理密码

    private void askAdmin() {
        if (!Auth.adminSet(this)) {
            final Dialog d = input("设置管理密码",
                    "第一次进管理台。先给「后端」设一个 6 位以上的密码，以后每次进来都要输；忘了只能清应用数据。",
                    "管理密码", true, true, "保存并进入", new OnInput() {
                        @Override
                        public String on(String a, String b) {
                            String e = Auth.adminInit(AdminActivity.this, a, b);
                            if (e == null) {
                                authed = true;
                            }
                            return e;
                        }
                    });
            d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(android.content.DialogInterface di) {
                    if (!authed) {
                        finish();
                    } else {
                        renderAll();
                    }
                }
            });
            return;
        }
        final Dialog d = input("管理密码", "输入管理密码进入账号管理", "管理密码", true, false, "进入", new OnInput() {
            @Override
            public String on(String a, String b) {
                if (!Auth.adminOk(AdminActivity.this, a)) return "管理密码不对";
                authed = true;
                return null;
            }
        });
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface di) {
                if (!authed) {
                    finish();
                } else {
                    renderAll();
                }
            }
        });
    }

    // ------------------------------------------------------------------ 渲染

    private void renderAll() {
        if (!authed || userBox == null) return;
        List<Auth.U> list = Auth.list(this);
        long todayStart = todayStart();
        int active = 0;
        long acts = 0;
        for (Auth.U u : list) {
            if (u.active >= todayStart) active++;
            acts += (long) u.dl + u.search + u.browse + u.follow + u.launch;
        }
        statUsers.setText(String.valueOf(list.size()));
        statActive.setText(active + "/" + list.size());
        statActs.setText(acts >= 10000 ? (acts / 1000) + "k" : String.valueOf(acts));
        String cur = Auth.current(this);
        adminSub.setText(cur == null ? "本机后端 · 当前未登录"
                : "本机后端 · 当前 " + cur + " · 共 " + list.size() + " 个账号");

        userBox.removeAllViews();
        if (list.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("本机还没有注册账号");
            t.setTextSize(12);
            t.setTextColor(Ui.textSecondary(this));
            t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
            userBox.addView(t);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) userBox.addView(Ui.hairline(this));
            userBox.addView(userRow(list.get(i)));
        }
    }

    private View userRow(final Auth.U u) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
        row.setBackgroundColor(0x00000000);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(this);
        String title = (u.nick == null || u.nick.length() == 0 || u.nick.equals(u.user))
                ? u.user : u.user + " · " + u.nick;
        name.setText(title);
        name.setTextSize(15);
        name.setTextColor(Ui.textPrimary(this));
        name.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (u.user.equalsIgnoreCase(Auth.current(this))) {
            top.addView(badge("当前", 0xFF3B7BF6));
        }
        top.addView(badge(u.banned ? "已停用" : "正常", u.banned ? 0xFFE5484D : 0xFF2FA98C));
        row.addView(top);

        TextView meta = new TextView(this);
        meta.setText("注册 " + FMT.format(new java.util.Date(u.created))
                + " · 最后登录 " + (u.last > 0 ? FMT.format(new java.util.Date(u.last)) : "未登录")
                + " · 启动 " + u.launch + " 次 · " + u.level());
        meta.setTextSize(10);
        meta.setTextColor(Ui.textSecondary(this));
        meta.setPadding(0, Ui.dp(this, 4), 0, 0);
        row.addView(meta);

        TextView stats = new TextView(this);
        stats.setText("下载 " + u.dl + " · 搜索 " + u.search + " · 浏览资源 " + u.browse
                + " · 关注 " + u.follow);
        stats.setTextSize(10);
        stats.setTextColor(Ui.textSoft(this));
        stats.setPadding(0, Ui.dp(this, 3), 0, 0);
        row.addView(stats);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUserMenu(u);
            }
        });
        Anim.press(row, 0.99f);
        return row;
    }

    private TextView badge(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(9);
        t.setTextColor(color);
        t.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
        t.setBackground(Ui.solid(this, 999f, (color & 0x00FFFFFF) | 0x22000000));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 6);
        t.setLayoutParams(lp);
        return t;
    }

    // ------------------------------------------------------------------ 单个账号的管理

    private void showUserMenu(final Auth.U u) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_account);
        Sheet.style(d, this, R.id.card);
        Ui.clipRound(d.findViewById(R.id.card), 28f);

        TextView nm = d.findViewById(R.id.accName);
        TextView sub = d.findViewById(R.id.accSub);
        LinearLayout box = d.findViewById(R.id.actionBox);
        nm.setText(u.user);
        sub.setText("昵称 " + u.nick + "\n注册 " + FMT.format(new java.util.Date(u.created))
                + " · 最后登录 " + (u.last > 0 ? FMT.format(new java.util.Date(u.last)) : "未登录")
                + "\n下载 " + u.dl + " · 搜索 " + u.search + " · 浏览 " + u.browse
                + " · 关注 " + u.follow + " · 启动 " + u.launch
                + (u.banned ? "\n状态：已停用（登录会被拒绝）" : ""));

        box.addView(action("修改昵称", Ui.textPrimary(this), new Runnable() {
            @Override
            public void run() {
                input("修改昵称", "留空则恢复成账号名", "新昵称", false, false, "保存", new OnInput() {
                    @Override
                    public String on(String a, String b) {
                        Auth.setNick(AdminActivity.this, u.user, a);
                        renderAll();
                        return null;
                    }
                });
            }
        }));
        box.addView(action("重置密码", Ui.textPrimary(this), new Runnable() {
            @Override
            public void run() {
                input("重置 " + u.user + " 的密码", "直接设新密码，不需要旧密码；该账号下次登录用新密码", "新密码（6 位起）", true, true, "重置", new OnInput() {
                    @Override
                    public String on(String a, String b) {
                        String e = Auth.resetPass(AdminActivity.this, u.user, a);
                        if (e == null) Toast.makeText(AdminActivity.this, "已重置", Toast.LENGTH_SHORT).show();
                        return e;
                    }
                });
            }
        }));
        box.addView(action(u.banned ? "启用账号" : "停用账号", Ui.textPrimary(this), new Runnable() {
            @Override
            public void run() {
                Auth.setBanned(AdminActivity.this, u.user, !u.banned);
                renderAll();
                d.dismiss();
                Toast.makeText(AdminActivity.this, u.banned ? "已启用" : "已停用", Toast.LENGTH_SHORT).show();
            }
        }));
        if (!u.banned && !u.user.equalsIgnoreCase(Auth.current(this))) {
            box.addView(action("设为当前登录", Ui.textPrimary(this), new Runnable() {
                @Override
                public void run() {
                    Auth.switchTo(AdminActivity.this, u.user);
                    renderAll();
                    d.dismiss();
                    Toast.makeText(AdminActivity.this, "已切换为 " + u.user + "，回首页生效", Toast.LENGTH_LONG).show();
                }
            }));
        }
        box.addView(action("删除账号", 0xFFE5484D, new Runnable() {
            int clicks = 0;

            @Override
            public void run() {
                clicks++;
                if (clicks < 2) {
                    Toast.makeText(AdminActivity.this, "再点一次确认删除（不可恢复）", Toast.LENGTH_SHORT).show();
                    return;
                }
                Auth.remove(AdminActivity.this, u.user);
                renderAll();
                d.dismiss();
                Toast.makeText(AdminActivity.this, "已删除 " + u.user, Toast.LENGTH_SHORT).show();
            }
        }));

        d.findViewById(R.id.accClose).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        d.show();
    }

    private TextView action(String text, int color, final Runnable r) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(color);
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.run();
            }
        });
        Anim.press(t, 0.98f);
        return t;
    }

    // ------------------------------------------------------------------ 通用输入弹窗

    private Dialog input(String title, String sub, String hint, boolean password,
                         boolean second, String go, final OnInput cb) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_input);
        Sheet.style(d, this, R.id.card);
        Ui.clipRound(d.findViewById(R.id.card), 28f);

        ((TextView) d.findViewById(R.id.inputTitle)).setText(title);
        ((TextView) d.findViewById(R.id.inputSub)).setText(sub);
        final EditText i1 = d.findViewById(R.id.input1);
        final EditText i2 = d.findViewById(R.id.input2);
        final TextView tip = d.findViewById(R.id.inputTip);
        i1.setHint(hint);
        i1.setBackground(Ui.subtle(this, 14f));
        i2.setBackground(Ui.subtle(this, 14f));
        if (password) {
            i1.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            i2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        i2.setVisibility(second ? View.VISIBLE : View.GONE);

        TextView goBtn = d.findViewById(R.id.inputGo);
        goBtn.setText(go);
        goBtn.setBackground(Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        goBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String err = cb.on(i1.getText().toString(), i2.getText().toString());
                if (err == null) {
                    d.dismiss();
                } else {
                    tip.setVisibility(View.VISIBLE);
                    tip.setText(err);
                }
            }
        });
        d.findViewById(R.id.inputCancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        d.show();
        return d;
    }

    // ------------------------------------------------------------------ 小工具

    private long todayStart() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private int statusBar() {
        int h = 0;
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) h = getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {
        }
        return h;
    }
}
