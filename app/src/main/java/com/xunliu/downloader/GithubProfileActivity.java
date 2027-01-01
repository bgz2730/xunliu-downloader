package com.xunliu.downloader;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** 「我的」= 我的 GitHub：登录 Token 后看自己的主页信息与仓库。 */
public class GithubProfileActivity extends AppCompatActivity {

    private final List<Repo> repos = new ArrayList<>();
    private final List<Repo> myRepos = new ArrayList<>();
    private final List<Repo> starredRepos = new ArrayList<>();
    private StoreAdapter adapter;
    private String tab = "我的仓库";
    private LinearLayout tabRow;
    /** 2.30.340：每次 loadAll 记一代。退出登录 / 重新登录后，在飞回来的旧回包直接作废，
     *  否则「已退出」的页面上会突然又冒出上一次登录的仓库和统计。 */
    private int loadGen = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_github_profile);
        Backdrop.install(this);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
        Ui.bars(this, Prefs.dark(this));

        GithubApi.init(this);

        final View bar = findViewById(R.id.bar);
        final View content = findViewById(R.id.content);
        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root),
                new androidx.core.view.OnApplyWindowInsetsListener() {
                    @Override
                    public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                            View v, androidx.core.view.WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets bars = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                        bar.setPadding(Ui.dp(GithubProfileActivity.this, 12), bars.top + Ui.dp(GithubProfileActivity.this, 6),
                                Ui.dp(GithubProfileActivity.this, 14), Ui.dp(GithubProfileActivity.this, 6));
                        content.setPadding(Ui.dp(GithubProfileActivity.this, 18), Ui.dp(GithubProfileActivity.this, 6),
                                Ui.dp(GithubProfileActivity.this, 18), bars.bottom + Ui.dp(GithubProfileActivity.this, 30));
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(findViewById(R.id.root));

        findViewById(R.id.loginCard).setBackground(Ui.glass(this, Ui.R_CARD));
        findViewById(R.id.profileCard).setBackground(Ui.glass(this, Ui.R_CARD));
        final EditText tokenInput = findViewById(R.id.tokenInput);
        tokenInput.setBackground(Ui.subtle(this, Ui.R_BTN));
        final TextView loginBtn = findViewById(R.id.loginBtn);
        loginBtn.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        final TextView loginState = findViewById(R.id.loginState);

        findViewById(R.id.btnHomepage).setBackground(Ui.subtle(this, Ui.R_BTN));
        findViewById(R.id.btnLogout).setBackground(Ui.subtle(this, Ui.R_BTN));

        RecyclerView list = findViewById(R.id.repoList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setItemAnimator(null);
        list.setNestedScrollingEnabled(false);
        adapter = new StoreAdapter(this, repos, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                RepoSheet.open(GithubProfileActivity.this, repo, null);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                Intent i = new Intent(GithubProfileActivity.this, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, repo.owner);
                i.putExtra(AuthorActivity.EXTRA_REPO, repo.fullName);
                startActivity(i);
            }
        });
        // 长按仓库卡片：看资源 / 文件管理 / 复制链接 / 删除仓库（删完重载列表）
        adapter.setOnLongPress(new StoreAdapter.OnLongPress() {
            @Override
            public void onLongPress(Repo repo) {
                RepoManager.repoMenu(GithubProfileActivity.this, repo, new Runnable() {
                    @Override
                    public void run() {
                        loadAll();
                    }
                });
            }
        });
        list.setAdapter(adapter);

        tabRow = findViewById(R.id.tabRow);
        buildTabs();
        buildQuickRow();

        if (GithubApi.hasToken(this)) {
            tokenInput.setText(GithubApi.token(this));
            loadAll();
        }

        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = tokenInput.getText().toString().trim();
                if (t.isEmpty()) {
                    loginState.setText("先填 Token");
                    return;
                }
                loginState.setText("正在登录…");
                GithubApi.verify(GithubProfileActivity.this, t, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String login, String error) {
                        if (error != null) {
                            loginState.setText("登录失败：" + error);
                            return;
                        }
                        loginState.setText("登录成功 @" + login);
                        loadAll();
                    }
                });
            }
        });

        findViewById(R.id.btnLogout).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GithubApi.logout(GithubProfileActivity.this);
                loadGen++;   // 作废所有在飞的回包
                repos.clear();
                adapter.notifyDataSetChanged();
                findViewById(R.id.profileCard).setVisibility(View.GONE);
                findViewById(R.id.repoLabel).setVisibility(View.GONE);
                findViewById(R.id.loginCard).setVisibility(View.VISIBLE);
                tokenInput.setText("");
                loginState.setText("已退出，重新填 Token 可再登录");
            }
        });

        // 权限密钥：常用功能塞进一个胶囊，一点就看到当前 Token 能干什么
        TextView keyBtn = new TextView(this);
        keyBtn.setText("🔑 权限与密钥");
        keyBtn.setTextSize(11.5f);
        keyBtn.setTextColor(Ui.col(this, R.color.accent));
        keyBtn.setBackground(Ui.chip(this, Ui.R_BTN));
        int kp = Ui.dp(this, 11);
        keyBtn.setPadding(kp, Ui.dp(this, 7), kp, Ui.dp(this, 7));
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        klp.topMargin = Ui.dp(this, 8);
        keyBtn.setLayoutParams(klp);
        ((android.view.ViewGroup) findViewById(R.id.btnHomepage).getParent()).addView(keyBtn);
        keyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final TextView st = findViewById(R.id.loginState);
                findViewById(R.id.loginCard).setVisibility(View.VISIBLE);
                st.setText("正在读取 Token 权限…");
                GithubApi.scopes(GithubProfileActivity.this, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String data, String error) {
                        if (error != null) {
                            st.setText("读不到权限：" + error + "\n可能 Token 失效，重新填一个再登录。");
                            return;
                        }
                        st.setText("当前 Token 权限：" + (data == null || data.trim().isEmpty() ? "（无 scope，可能是细粒度 Token）" : data)
                                + "\n\n需要上传/编译/发版时，Token 至少要勾 repo（含 contents、actions、workflows 读写）。"
                                + "\n换 Token：把新的粘到上面输入框，点「登录」即可覆盖旧密钥。");
                    }
                });
            }
        });

        findViewById(R.id.btnHomepage).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String login = GithubApi.user(GithubProfileActivity.this);
                WebActivity.open(GithubProfileActivity.this,
                        "https://github.com/" + (TextUtils.isEmpty(login) ? "" : login),
                        "@" + login + " · GitHub 主页");
            }
        });
    }

    private void loadAll() {
        final int gen = ++loadGen;
        final TextView loginState = findViewById(R.id.loginState);
        findViewById(R.id.loginCard).setVisibility(View.GONE);
        findViewById(R.id.profileCard).setVisibility(View.VISIBLE);
        findViewById(R.id.repoLabel).setVisibility(View.VISIBLE);

        GithubApi.profile(this, new GithubApi.Callback<Owner>() {
            @Override
            public void onResult(Owner me, String error) {
                if (gen != loadGen) return;
                if (me == null) {
                    loginState.setText("个人信息取不到：" + error);
                    return;
                }
                ((TextView) findViewById(R.id.meName)).setText(me.display());
                ((TextView) findViewById(R.id.meLogin)).setText("@" + me.login);
                String bio = me.bio == null ? "" : me.bio.trim();
                ((TextView) findViewById(R.id.meBio)).setText(
                        bio.isEmpty() ? "还没写简介 · 点「我的主页」去看看" : bio);
                ((TextView) findViewById(R.id.statRepos)).setText(Fmt.count(me.repos));
                ((TextView) findViewById(R.id.statFollowers)).setText(Fmt.count(me.followers));
                ((TextView) findViewById(R.id.statFollowing)).setText(Fmt.count(me.following));

                TextView letter = findViewById(R.id.avatarLetter);
                letter.setText(me.login.isEmpty() ? "G" : me.login.substring(0, 1).toUpperCase());
                letter.setBackground(Ui.gradient(GithubProfileActivity.this, Ui.R_BTN,
                        0xFF8CEBA1, 0xFF3BC96A));
                bindAvatar(me.avatarUrl);
            }
        });

        GithubApi.myReposFull(this, new GithubApi.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (gen != loadGen) return;
                myRepos.clear();
                long stars = 0;
                if (data != null) {
                    myRepos.addAll(data);
                    for (Repo r : data) stars += r.stars;
                }
                ((TextView) findViewById(R.id.statStars)).setText(Fmt.count(stars));
                applyTab();
            }
        });
        GithubApi.starred(this, new GithubApi.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (gen != loadGen) return;
                starredRepos.clear();
                if (data != null) starredRepos.addAll(data);
                applyTab();
            }
        });
    }

    /** 我的仓库 / 我 Star 的 两个切换。 */
    private void buildTabs() {
        if (tabRow == null) return;
        tabRow.removeAllViews();
        final String[] tabs = {"我的仓库", "我 Star 的"};
        for (final String t : tabs) {
            TextView chip = new TextView(this);
            chip.setText(t);
            chip.setTextSize(12f);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(lp);
            chip.setTag(t);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    tab = t;
                    styleTabs();
                    applyTab();
                }
            });
            tabRow.addView(chip);
        }
        styleTabs();
    }

    private void styleTabs() {
        if (tabRow == null) return;
        for (int i = 0; i < tabRow.getChildCount(); i++) {
            TextView chip = (TextView) tabRow.getChildAt(i);
            boolean on = String.valueOf(chip.getTag()).equals(tab);
            chip.setBackground(on ? Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6)
                    : Ui.subtle(this, Ui.R_BTN));
            chip.setTextColor(on ? android.graphics.Color.WHITE : Ui.textSecondary(this));
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private void applyTab() {
        boolean mine = "我的仓库".equals(tab);
        repos.clear();
        repos.addAll(mine ? myRepos : starredRepos);
        adapter.notifyDataSetChanged();
        TextView label = findViewById(R.id.repoLabel);
        if (label != null) {
            if (repos.isEmpty()) {
                label.setText(mine ? "还没有仓库 · 点「新建仓库」或首页「GitHub 上传」"
                        : "还没 Star 过别人的仓库");
            } else {
                label.setText((mine ? "我的仓库（" : "我 Star 的（") + repos.size() + "）");
            }
        }
    }

    /** 官网那几个常用入口：新建仓库 / 通知 / Issues / 编辑资料。 */
    private void buildQuickRow() {
        LinearLayout row = findViewById(R.id.quickRow);
        if (row == null) return;
        row.removeAllViews();
        quickChip(row, "通知", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                WebActivity.open(GithubProfileActivity.this, "https://github.com/notifications",
                        "GitHub 通知");
            }
        });
        quickChip(row, "Issues", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                WebActivity.open(GithubProfileActivity.this, "https://github.com/issues",
                        "我的 Issues");
            }
        });
        quickChip(row, "Pull requests", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                WebActivity.open(GithubProfileActivity.this, "https://github.com/pulls",
                        "我的 Pull requests");
            }
        });
        quickChip(row, "编辑资料", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editProfile();
            }
        });
    }

    private void quickChip(LinearLayout row, String text, View.OnClickListener l) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextSize(12f);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        chip.setBackground(Ui.subtle(this, Ui.R_BTN));
        chip.setTextColor(Ui.textSecondary(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 8);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(l);
        row.addView(chip);
    }

    /** 官网的 Profile 编辑：改昵称和简介。 */
    private void editProfile() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        // 2.30.340：跟其它弹层同一块卡皮（圆角 + 同色底），系统 AlertDialog 的白底方框已经不用了
        box.setBackground(Ui.sheetBg(this, SheetKit.R));
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 14));
        final EditText name = new EditText(this);
        name.setHint("昵称 name");
        name.setText(((TextView) findViewById(R.id.meName)).getText());
        final EditText bio = new EditText(this);
        bio.setHint("简介 bio");
        bio.setText(((TextView) findViewById(R.id.meBio)).getText());
        name.setBackground(Ui.subtle(this, Ui.R_BTN));
        bio.setBackground(Ui.subtle(this, Ui.R_BTN));
        name.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        bio.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 10);
        box.addView(name, lp);
        box.addView(bio, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2.30.340：这里原来是系统 AlertDialog —— 全应用其它弹层都换成了同一套浮卡（SheetDialog + 卡壳），
        // 只有这一处还弹一个白底方角的系统框，跟主题、圆角、暗色全对不上。换成同一套。
        final android.app.Dialog ed = new SheetDialog(this);
        ed.setContentView(box);
        if (ed.getWindow() != null) {
            ed.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            ed.getWindow().setLayout(Math.min(Ui.dp(this, 380),
                    getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 36)), -2);
        }
        TextView edTitle = new TextView(this);
        edTitle.setText("编辑 GitHub 资料");
        edTitle.setTextSize(15f);
        edTitle.setTextColor(Ui.textPrimary(this));
        edTitle.getPaint().setFakeBoldText(true);
        edTitle.setPadding(0, 0, 0, Ui.dp(this, 6));
        box.addView(edTitle, 0);

        TextView save = new TextView(this);
        save.setText("保存");
        save.setTextSize(12.5f);
        save.setTextColor(android.graphics.Color.WHITE);
        save.setGravity(android.view.Gravity.CENTER);
        save.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        save.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(this, 12);
        box.addView(save, slp);
        Anim.press(save, 0.97f);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save.setText("保存中…");
                save.setEnabled(false);
                GithubApi.updateProfile(GithubProfileActivity.this,
                        name.getText().toString(), bio.getText().toString(),
                        new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                save.setEnabled(true);
                                save.setText("保存");
                                Tip.show(GithubProfileActivity.this,
                                        error == null ? "资料已更新" : "更新失败：" + error);
                                if (error == null) {
                                    ed.dismiss();
                                    loadAll();
                                }
                            }
                        });
            }
        });
        Ui.showSafe(ed);
        Anim.popIn(box);
    }

    private void bindAvatar(String url) {
        final ImageView av = findViewById(R.id.avatar);
        final TextView letter = findViewById(R.id.avatarLetter);
        // 2.30.340：按归一化地址认同一张脸 —— 改资料后 loadAll 会再走一遍这里，
        // 拿原始串比的话同一个人也会被当成换了人，头像每次都重画一遍，看得见一闪。
        final String key = ImageLoader.normalize(url);
        if (TextUtils.isEmpty(key)) return;
        if (key.equals(av.getTag())) {
            letter.setVisibility(View.GONE);
            return;
        }
        av.setTag(key);
        Bitmap cached = ImageLoader.cached(key);
        if (cached != null) {
            av.setImageDrawable(RepoSheet.circle(this, cached));
            letter.setVisibility(View.GONE);
            return;
        }
        ImageLoader.load(key, new ImageLoader.Callback() {
            @Override
            public void onLoaded(Bitmap bmp) {
                if (bmp == null || !key.equals(av.getTag())) return;
                av.setImageDrawable(RepoSheet.circle(GithubProfileActivity.this, bmp));
                letter.setVisibility(View.GONE);
            }
        });
    }
}
