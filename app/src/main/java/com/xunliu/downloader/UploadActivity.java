package com.xunliu.downloader;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 站内 GitHub 上传：建仓库、传源码、在线写内容、管理并删除文件。 */
public class UploadActivity extends AppCompatActivity {

    private static final int REQ_FILES = 1001;

    private final List<Uri> picked = new ArrayList<>();
    private int done = 0;
    private int failed = 0;

    private EditText tokenInput;
    private TextView tokenState;
    private LinearLayout repoChips;
    private LinearLayout fileList;
    private TextView fileState;
    private boolean authed = false;
    private byte[] zipBytes;
    private String zipName = "";
    private int pickMode = 0;
    private byte[] apkBytes;
    private String apkName;
    private String lastUploadPath = "";
    private String tempBranch = null;   // 临时构建分支，产物落地后删除
    private final StringBuilder stepLog = new StringBuilder();           // 0 多选上传 / 1 只选源码包 / 2 单个文件 / 3 选 APK 解包
    private static final int REQ_APK = 1203;
    private long lastRunId = 0;
    private String lastBuildLog = "";   // 从产物里解出来的 build.log
    private boolean logAutoShown = false;
    private boolean lastFailed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Auth.gate(this)) return;
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_upload);
        Backdrop.install(this);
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
        findViewById(R.id.siteBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String u = GithubApi.user(UploadActivity.this);
                WebActivity.open(UploadActivity.this,
                        "https://github.com/" + (TextUtils.isEmpty(u) ? "" : u),
                        "GitHub · @" + u);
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
                        bar.setPadding(Ui.dp(UploadActivity.this, 12), bars.top + Ui.dp(UploadActivity.this, 6),
                                Ui.dp(UploadActivity.this, 16), Ui.dp(UploadActivity.this, 6));
                        content.setPadding(Ui.dp(UploadActivity.this, 18), Ui.dp(UploadActivity.this, 4),
                                Ui.dp(UploadActivity.this, 18), bars.bottom + Ui.dp(UploadActivity.this, 32));
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(findViewById(R.id.root));

        findViewById(R.id.userCard).setBackground(Ui.glass(this, 20f));
        findViewById(R.id.loginCard).setBackground(Ui.glass(this, 20f));
        findViewById(R.id.createCard).setBackground(Ui.glass(this, 20f));
        findViewById(R.id.uploadCard).setBackground(Ui.glass(this, 20f));
        findViewById(R.id.textCard).setBackground(Ui.glass(this, 20f));
        findViewById(R.id.manageCard).setBackground(Ui.glass(this, 20f));

        tokenInput = findViewById(R.id.tokenInput);
        tokenState = findViewById(R.id.tokenState);
        repoChips = findViewById(R.id.repoChips);
        fileList = findViewById(R.id.fileList);
        fileState = findViewById(R.id.fileState);

        styleBtn(findViewById(R.id.tokenBtn));
        styleBtn(findViewById(R.id.createBtn));
        styleBtn(findViewById(R.id.pickBtn));
        styleBtn(findViewById(R.id.textBtn));
        styleInput(tokenInput);
        styleInput(findViewById(R.id.repoName));
        styleInput(findViewById(R.id.repoDesc));
        styleInput(findViewById(R.id.targetRepo));
        styleInput(findViewById(R.id.pathPrefix));
        styleInput(findViewById(R.id.commitMsg));
        styleInput(findViewById(R.id.textPath));
        styleInput(findViewById(R.id.textBody));
        styleInput(findViewById(R.id.managePath));
        styleInput(findViewById(R.id.loadFiles));

        findViewById(R.id.deleteRepoBtn).setBackground(Ui.subtle(this, 14f));
        findViewById(R.id.refreshFiles).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadFiles();
            }
        });
        findViewById(R.id.loadFiles).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadFiles();
            }
        });
        findViewById(R.id.deleteRepoBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDeleteRepo();
            }
        });
        // 上传页瘦身：新建仓库默认收起，需要时再展开
        final View createCard = findViewById(R.id.createCard);
        createCard.setVisibility(View.GONE);
        final TextView createToggle = new TextView(this);
        createToggle.setText("＋ 新建仓库（可选）");
        createToggle.setTextSize(11.5f);
        createToggle.setTextColor(Ui.textSecondary(this));
        createToggle.setBackground(Ui.chip(this, 13f));
        int tp = Ui.dp(this, 11);
        createToggle.setPadding(tp, Ui.dp(this, 8), tp, Ui.dp(this, 8));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 10);
        tlp.bottomMargin = Ui.dp(this, 2);
        createToggle.setLayoutParams(tlp);
        final ViewGroup contentBox = (ViewGroup) createCard.getParent();
        int idx = contentBox.indexOfChild(createCard);
        contentBox.addView(createToggle, idx);
        createToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = createCard.getVisibility() != View.VISIBLE;
                createCard.setVisibility(show ? View.VISIBLE : View.GONE);
                createToggle.setText(show ? "收起新建仓库" : "＋ 新建仓库（可选）");
            }
        });

        // 上传页再瘦身：文件管理（列文件/删文件/删仓库）默认收起，免得一屏全是输入框
        final View manageCard = findViewById(R.id.manageCard);
        manageCard.setVisibility(View.GONE);
        final TextView manageToggle = new TextView(this);
        manageToggle.setText("🧰 文件管理 · 查看/删除仓库文件");
        manageToggle.setTextSize(11.5f);
        manageToggle.setTextColor(Ui.textSecondary(this));
        manageToggle.setBackground(Ui.chip(this, 13f));
        manageToggle.setPadding(tp, Ui.dp(this, 8), tp, Ui.dp(this, 8));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(this, 10);
        manageToggle.setLayoutParams(mlp);
        final ViewGroup manageBox = (ViewGroup) manageCard.getParent();
        manageBox.addView(manageToggle, manageBox.indexOfChild(manageCard));
        manageToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = manageCard.getVisibility() != View.VISIBLE;
                manageCard.setVisibility(show ? View.VISIBLE : View.GONE);
                manageToggle.setText(show ? "收起文件管理" : "🧰 文件管理 · 查看/删除仓库文件");
            }
        });

        // Token 权限自检：把 /user 返回的 scopes 直接显示出来，权限不够一眼看到
        final TextView scopeBtn = new TextView(this);
        scopeBtn.setText("检查 Token 权限");
        scopeBtn.setTextSize(11.5f);
        scopeBtn.setTextColor(Ui.col(this, R.color.link));
        scopeBtn.setBackground(Ui.chip(this, 13f));
        scopeBtn.setPadding(tp, Ui.dp(this, 7), tp, Ui.dp(this, 7));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 8);
        scopeBtn.setLayoutParams(slp);
        ((ViewGroup) tokenState.getParent()).addView(scopeBtn);
        scopeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tokenState.setText("正在读取权限…");
                GithubApi.scopes(UploadActivity.this, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String data, String error) {
                        if (error != null) {
                            tokenState.setText("权限读取失败：" + error);
                            return;
                        }
                        String login = "";
                        String scopes = "";
                        int i = data == null ? -1 : data.indexOf('|');
                        if (i >= 0) {
                            login = data.substring(0, i);
                            scopes = data.substring(i + 1);
                        }
                        if (scopes.trim().isEmpty()) {
                            tokenState.setText("账号 " + login + " ｜ 这是 fine-grained Token，权限按仓库单独配置 "
                                    + "（要写仓库请确保 Administration / Contents 为 Read and write）");
                        } else {
                            StringBuilder sb = new StringBuilder("账号 ").append(login).append(" ｜ 权限：").append(scopes);
                            if (!scopes.contains("repo")) sb.append("\n⚠️ 没有 repo 权限，上传/编译会被拒");
                            if (scopes.contains("delete_repo")) sb.append("\n含 delete_repo（可删仓库）");
                            tokenState.setText(sb.toString());
                        }
                    }
                });
            }
        });

        findViewById(R.id.buildCard).setBackground(Ui.glass(this, 20f));
        findViewById(R.id.buildBtn).setBackground(Ui.subtle(this, 14f));
        findViewById(R.id.buildBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (zipBytes == null) {
                    // 本地没挑过包：直接用仓库里已有的 zip 重新生成编译配置并触发
                    final String repo = repoFull();
                    if (TextUtils.isEmpty(repo)) {
                        toast("先选仓库，或先上传一个 zip 源码包");
                        return;
                    }
                    new androidx.appcompat.app.AlertDialog.Builder(UploadActivity.this)
                            .setTitle("重新生成编译配置")
                            .setMessage("用 " + repo + " 里已有的 zip 源码包，重写 Actions 编译脚本并触发一次编译？")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("开始", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface d, int w) {
                                    writeWorkflowAndBuild(repo, "source.zip");
                                }
                            })
                            .show();
                    return;
                }
                unpackAndBuild();
            }
        });
        findViewById(R.id.logBtn).setBackground(Ui.subtle(this, 12f));
        findViewById(R.id.stateBtn).setBackground(Ui.subtle(this, 12f));
        findViewById(R.id.apkBtn).setBackground(Ui.subtle(this, 12f));
        findViewById(R.id.logBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLog();
            }
        });
        findViewById(R.id.stateBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshBuild();
            }
        });
        findViewById(R.id.apkBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                grabApk(true);
            }
        });

        findViewById(R.id.actionsBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String repo = repoFull();
                if (TextUtils.isEmpty(repo)) {
                    toast("先选仓库");
                    return;
                }
                WebActivity.open(UploadActivity.this, "https://github.com/" + repo + "/actions",
                        repo + " · Actions");
            }
        });

        findViewById(R.id.userSwitch).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogin(false);
                tokenInput.setText("");
                tokenState.setText("填另一个账号的 Token 即可切换");
            }
        });

        if (GithubApi.hasToken(this)) {
            tokenInput.setText(GithubApi.token(this));
            refreshUser();
            loadMyRepos();
            loadFiles();
        } else {
            showLogin(true);
        }

        findViewById(R.id.tokenBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String t = tokenInput.getText().toString().trim();
                if (t.isEmpty()) {
                    tokenState.setText("先填 Token");
                    return;
                }
                tokenState.setText("正在校验 Token…");
                GithubApi.verify(UploadActivity.this, t, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String login, String error) {
                        if (error != null) {
                            tokenState.setText("校验失败：" + error);
                            return;
                        }
                        tokenState.setText("");
                        refreshUser();
                        loadMyRepos();
                    }
                });
            }
        });

        findViewById(R.id.createBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final EditText name = findViewById(R.id.repoName);
                String n = name.getText().toString().trim();
                if (n.isEmpty()) {
                    toast("先填仓库名");
                    return;
                }
                Switch priv = findViewById(R.id.repoPrivate);
                final EditText desc = findViewById(R.id.repoDesc);
                toast("正在创建…");
                GithubApi.createRepo(UploadActivity.this, n, priv.isChecked(),
                        desc.getText().toString(), new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String full, String error) {
                                if (error != null) {
                                    toast("创建失败：" + error);
                                    return;
                                }
                                toast("已创建 " + full);
                                ((EditText) findViewById(R.id.targetRepo)).setText(full);
                                loadMyRepos();
                                loadFiles();
                            }
                        });
            }
        });

        View botCard = findViewById(R.id.botCard);
        if (botCard != null) {
            botCard.setBackground(Ui.glass(this, 18f));
            botCard.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new android.content.Intent(UploadActivity.this, BotActivity.class));
                }
            });
        }

        View shareBtn = findViewById(R.id.shareRepoBtn);
        if (shareBtn != null) {
            shareBtn.setBackground(Ui.subtle(this, 12f));
            shareBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String repo = repoFull();
                    if (TextUtils.isEmpty(repo)) {
                        toast("先填目标仓库 owner/repo");
                        return;
                    }
                    copyText("仓库链接", "https://github.com/" + repo);
                }
            });
        }
        View shareFileBtn = findViewById(R.id.shareFileBtn);
        if (shareFileBtn != null) {
            shareFileBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String repo = repoFull();
                    if (TextUtils.isEmpty(repo)) {
                        toast("先填目标仓库 owner/repo");
                        return;
                    }
                    if (TextUtils.isEmpty(lastUploadPath)) {
                        copyText("仓库链接", "https://github.com/" + repo);
                        return;
                    }
                    String dir = lastUploadPath.contains("/")
                            ? lastUploadPath.substring(0, lastUploadPath.lastIndexOf('/')) : "";
                    String url = "https://github.com/" + repo + "/tree/HEAD"
                            + (dir.isEmpty() ? "" : "/" + dir);
                    copyText("源码包所在目录", url);
                }
            });
        }

        View progBox = findViewById(R.id.progBox);
        if (progBox != null) progBox.setBackground(Ui.subtle(this, 12f));

        findViewById(R.id.pickBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFiles();
            }
        });

        View srcBtn = findViewById(R.id.pickSrcBtn);
        srcBtn.setBackground(Ui.subtle(this, 12f));
        srcBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickMode = 3;
                pickApk();
            }
        });

        View fileBtn = findViewById(R.id.pickFileBtn);
        fileBtn.setBackground(Ui.subtle(this, 12f));
        fileBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickMode = 2;
                pickFiles();
            }
        });

        View tempBtn = findViewById(R.id.tempBuildBtn);
        if (tempBtn != null) {
            tempBtn.setBackground(Ui.subtle(this, 12f));
            tempBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    tempBranchBuild();
                }
            });
        }

        View upBtn = findViewById(R.id.apkUnpackBtn);
        upBtn.setBackground(Ui.subtle(this, 12f));
        upBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickMode = 3;
                pickApk();
            }
        });

        findViewById(R.id.openSrcBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toast(OutDir.openFolder(UploadActivity.this, OutDir.srcDir(UploadActivity.this)));
            }
        });

        findViewById(R.id.textBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                commitText();
            }
        });
    }

    // ------------------------------------------------------------ 样式

    private void styleBtn(View v) {
        v.setBackground(Ui.gradient(this, 16f, 0xFF5B93F8, 0xFF3B7BF6));
    }

    private void styleInput(View v) {
        v.setBackground(Ui.subtle(this, 12f));
    }

    // ------------------------------------------------------------ 登录态

    private void showLogin(boolean show) {
        authed = !show;
        findViewById(R.id.loginCard).setVisibility(show ? View.VISIBLE : View.GONE);
        findViewById(R.id.userCard).setVisibility(show ? View.GONE : View.VISIBLE);
    }

    /** 顶部个人信息：头像 + 昵称 + @登录名 —— 登录后一直挂在最上面。 */
    private void refreshUser() {
        GithubApi.profile(this, new GithubApi.Callback<Owner>() {
            @Override
            public void onResult(Owner me, String error) {
                if (me == null) {
                    showLogin(true);
                    tokenState.setText("登录状态失效：" + error);
                    return;
                }
                showLogin(false);
                ((TextView) findViewById(R.id.userName)).setText(me.display());
                ((TextView) findViewById(R.id.userLogin)).setText("@" + me.login
                        + " · " + Fmt.count(me.repos) + " 仓库 · " + Fmt.count(me.followers) + " 关注者");
                TextView letter = findViewById(R.id.userLetter);
                letter.setText(me.login.isEmpty() ? "G" : me.login.substring(0, 1).toUpperCase());
                letter.setBackground(Ui.gradient(UploadActivity.this, 999f, 0xFF8CEBA1, 0xFF3BC96A));
                bindAvatar(me.avatarUrl);
            }
        });
    }

    private void bindAvatar(String url) {
        final ImageView av = findViewById(R.id.userAvatar);
        final TextView letter = findViewById(R.id.userLetter);
        if (TextUtils.isEmpty(url)) return;
        Bitmap cached = ImageLoader.cached(url);
        if (cached != null) {
            av.setImageDrawable(RepoSheet.circle(this, cached));
            letter.setVisibility(View.GONE);
            return;
        }
        av.setTag(url);
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(Bitmap bmp) {
                if (bmp == null || av.getTag() == null || !av.getTag().equals(url)) return;
                av.setImageDrawable(RepoSheet.circle(UploadActivity.this, bmp));
                letter.setVisibility(View.GONE);
            }
        });
    }

    // ------------------------------------------------------------ 仓库 chips

    private void loadMyRepos() {
        if (!GithubApi.hasToken(this)) return;
        GithubApi.myRepos(this, new GithubApi.Callback<List<String>>() {
            @Override
            public void onResult(List<String> data, String error) {
                repoChips.removeAllViews();
                if (error != null) {
                    chip("仓库列表获取失败：" + error, null);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    chip("还没有仓库，先在上面创建一个", null);
                    return;
                }
                for (final String full : data) {
                    chip(full, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            ((EditText) findViewById(R.id.targetRepo)).setText(full);
                            loadFiles();
                            toast("已选择 " + full);
                        }
                    });
                }
            }
        });
    }

    private void chip(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        t.setBackground(Ui.subtle(this, 999f));
        t.setTextColor(l == null ? Ui.textHint(this) : Ui.textSecondary(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 8);
        t.setLayoutParams(lp);
        if (l != null) t.setOnClickListener(l);
        repoChips.addView(t);
    }

    private String repoFull() {
        return ((EditText) findViewById(R.id.targetRepo)).getText().toString().trim();
    }

    private String msg() {
        String m = ((EditText) findViewById(R.id.commitMsg)).getText().toString().trim();
        return m.isEmpty() ? "update via XunLiu" : m;
    }

    // ------------------------------------------------------------ 管理文件

    private void loadFiles() {
        final String repo = repoFull();
        fileList.removeAllViews();
        if (TextUtils.isEmpty(repo)) {
            fileState.setText("先选一个仓库");
            return;
        }
        if (!GithubApi.hasToken(this)) {
            fileState.setText("先登录");
            return;
        }
        String path = ((EditText) findViewById(R.id.managePath)).getText().toString().trim();
        fileState.setText("正在读取 " + repo + (path.isEmpty() ? "" : "/" + path) + " …");
        GithubApi.listContents(this, repo, path, new GithubApi.Callback<List<GithubApi.GhFile>>() {
            @Override
            public void onResult(List<GithubApi.GhFile> data, String error) {
                fileList.removeAllViews();
                if (error != null) {
                    fileState.setText("读取失败：" + error);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    fileState.setText("这个目录是空的");
                    return;
                }
                fileState.setText("共 " + data.size() + " 项 · 点右侧「删除」可移除");
                for (final GithubApi.GhFile f : data) {
                    fileList.addView(fileRow(repo, f));
                }
            }
        });
    }

    private View fileRow(final String repo, final GithubApi.GhFile f) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.subtle(this, 12f));
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 7);
        row.setLayoutParams(lp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(clp);

        TextView name = new TextView(this);
        name.setText((f.dir ? "📁 " : "📄 ") + f.name);
        name.setTextSize(12.5f);
        name.setTextColor(Ui.textPrimary(this));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        col.addView(name);

        TextView meta = new TextView(this);
        meta.setText(f.dir ? "目录" : Fmt.size(f.size));
        meta.setTextSize(10f);
        meta.setTextColor(Ui.textHint(this));
        col.addView(meta);
        row.addView(col);

        if (f.dir) {
            TextView enter = new TextView(this);
            enter.setText("进入");
            enter.setTextSize(11.5f);
            enter.setTextColor(Ui.textSoft(this));
            enter.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
            enter.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ((EditText) findViewById(R.id.managePath)).setText(f.path);
                    loadFiles();
                }
            });
            row.addView(enter);
        } else {
            TextView del = new TextView(this);
            del.setText("删除");
            del.setTextSize(11.5f);
            del.setTextColor(0xFFE0565B);
            del.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDeleteFile(repo, f);
                }
            });
            row.addView(del);
        }
        return row;
    }

    private void confirmDeleteFile(final String repo, final GithubApi.GhFile f) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("删除文件")
                .setMessage("确认从 " + repo + " 删除\n" + f.path + " ？这个操作会提交一次 commit，删了也能在历史里找回。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        fileState.setText("正在删除 " + f.path + " …");
                        GithubApi.deleteFile(UploadActivity.this, repo, f.path, f.sha,
                                "delete " + f.path, new GithubApi.Callback<String>() {
                                    @Override
                                    public void onResult(String ok, String error) {
                                        fileState.setText(error == null ? "✓ " + ok : "✗ " + error);
                                        if (error == null) loadFiles();
                                    }
                                });
                    }
                })
                .show();
    }

    private void confirmDeleteRepo() {
        final String repo = repoFull();
        if (TextUtils.isEmpty(repo)) {
            fileState.setText("先选一个仓库");
            return;
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("删除仓库")
                .setMessage("确认删除 " + repo + " ？\n整个仓库和所有代码都会消失，无法恢复。\n（Token 需要 delete_repo 权限）")
                .setNegativeButton("取消", null)
                .setPositiveButton("永久删除", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        fileState.setText("正在删除 " + repo + " …");
                        GithubApi.deleteRepo(UploadActivity.this, repo, new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String error) {
                                if (error != null) {
                                    fileState.setText("✗ " + error);
                                    return;
                                }
                                fileState.setText("✓ " + ok);
                                ((EditText) findViewById(R.id.targetRepo)).setText("");
                                fileList.removeAllViews();
                                loadMyRepos();
                            }
                        });
                    }
                })
                .show();
    }

    // ------------------------------------------------------------ 上传

    private void pickFiles() {
        if (!authed && !GithubApi.hasToken(this)) {
            toast("先登录 GitHub");
            return;
        }
        if (TextUtils.isEmpty(repoFull())) {
            toast("先填目标仓库 owner/repo");
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        if (pickMode == 0) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (pickMode == 1) i.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/zip", "application/x-zip-compressed", "application/gzip",
                        "application/x-tar", "application/octet-stream", "*/*"});
        try {
            startActivityForResult(i, REQ_FILES);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_APK) {
            Uri u = data.getData();
            if (u != null) unpackApk(u);
            return;
        }
        if (req != REQ_FILES) return;
        picked.clear();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                picked.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            picked.add(data.getData());
        }
        if (picked.isEmpty()) return;
        uploadAll();
    }

    private void uploadAll() {
        final TextView state = findViewById(R.id.uploadState);
        final String repo = repoFull();
        final String prefixRaw = ((EditText) findViewById(R.id.pathPrefix)).getText().toString().trim();
        final String prefix = prefixRaw.isEmpty() ? ""
                : (prefixRaw.endsWith("/") ? prefixRaw : prefixRaw + "/");
        done = 0;
        failed = 0;
        progReset();
        prog(4, "① 已选 " + picked.size() + " 个文件，正在识别类型");
        state.setText("准备上传 " + picked.size() + " 个文件…");
        for (final Uri uri : picked) {
            byte[] bytes;
            String name;
            try {
                name = displayName(uri);
                bytes = readAll(uri);
            } catch (Exception e) {
                failed++;
                continue;
            }
            if (bytes == null || bytes.length == 0) {
                failed++;
                continue;
            }
            showKind(name,  bytes.length > 0 ? Fmt.size(bytes.length) : null);
            String kind = detectKind(name);
            prog(10, "② 识别：" + name + " → " + kind + "（" + Fmt.size(bytes.length) + "）");
            if ("源码包（压缩包）".equals(kind)) {
                prog(18, "   判定为源码包：上传完会自动解包 + 触发云端编译");
            } else if ("APK 安装包".equals(kind)) {
                prog(18, "   判定为 APK：上传完会自动解包成源码工程");
            } else {
                prog(18, "   普通文件：只做上传，不编译也不解包");
            }
            if (name.toLowerCase().endsWith(".zip") && (zipBytes == null || bytes.length > zipBytes.length)) {
                zipBytes = bytes;
                zipName = name;
            }
            if (name.toLowerCase().endsWith(".apk")) {
                apkBytes = bytes;
                apkName = name;
            }
            final String path = prefix + name;
            lastUploadPath = path;
            GithubApi.putFile(this, repo, path, bytes, msg(), new GithubApi.Callback<String>() {
                @Override
                public void onResult(String ok, String error) {
                    done++;
                    prog(20 + (int) (30.0 * done / Math.max(1, picked.size())),
                            "③ 上传中 " + done + "/" + picked.size() + "：" + path);
                    if (error != null) {
                        failed++;
                        state.setText(state.getText() + "\n✗ " + path + "：" + error);
                    } else {
                        state.setText(state.getText() + "\n✓ " + path);
                    }
                    if (done >= picked.size()) {
                        state.setText(state.getText() + "\n完成：成功 " + (done - failed)
                                + " 个，失败 " + failed + " 个");
                        toast(failed == 0 ? "全部上传成功" : "有 " + failed + " 个失败");
                        loadFiles();
                        if (apkBytes != null) {
                            prog(55, "④ APK 已上传，开始解包成源码工程");
                            unpackApkBytes(apkName, apkBytes);
                        } else if (zipBytes != null) {
                            // 识别为源码包：一律自动解包 + 触发云端编译
                            prog(55, "④ 识别为源码包，开始解包并触发云端编译");
                            unpackAndBuild();
                        }
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------ 源码解包 → 云端编译 APK

    /** 上传完 zip 自动跑：解包识别工程 → 写编译脚本 → 触发云端编译。 */
    private void unpackAndBuild() {
        final TextView state = findViewById(R.id.buildState);
        final String repo = repoFull();
        if (TextUtils.isEmpty(repo)) {
            state.setText("先填目标仓库 owner/repo");
            return;
        }
        if (!GithubApi.hasToken(this)) {
            state.setText("先登录 GitHub");
            return;
        }
        final byte[] bytes = zipBytes;
        final String name = zipName;
        progReset();
        prog(8, "· 读取源码包 " + name + "（" + (bytes == null ? "-" : Fmt.size(bytes.length)) + "）");
        state.setText("正在解包 " + name + " …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SourceKit.Info info = SourceKit.analyze(name, bytes);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        state.setText(info.headline() + "\n" + info.detail());
                        prog(16, "· 解包识别：" + (info.android ? "Android 工程" : "非 Android 工程"));
                        if (!info.android) {
                            state.setText(state.getText()
                                    + "\n\n没识别到 Android 工程，先不上编译；确认包里有 settings.gradle 与 app/build.gradle 再试");
                            return;
                        }
                        writeWorkflowAndBuild(repo, name);
                    }
                });
            }
        }).start();
    }

    /**
     * 写脚本被 GitHub 拒了之后的「下一步」：
     * 1) 补 workflow 权限重新授权  2) 只传源码不上编译  3) 再试一次  4) 抄下官方提示自己去开
     * 直接输入数字也行，省得点来点去。
     */
    private void fixWorkflow(final String repo, final String zip, final String error) {
        final String[] steps = {
                "1 · 去补授权（用带 workflow 的新令牌覆盖）",
                "2 · 只上传源码，跳过云端编译",
                "3 · 再试一次写脚本",
                "4 · 复制这段提示，自己开网页加权限"
        };
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        box.setPadding(p, p, p, p);

        TextView tip = new TextView(this);
        tip.setText("仓库：" + repo + "\n失败原因：" + error
                + "\n\n数字对应的解决办法：\n1 补授权（推荐）\n2 只传源码\n3 再试一次\n4 复制提示");
        tip.setTextSize(12f);
        tip.setTextColor(Ui.textSecondary(this));
        box.addView(tip);

        final EditText input = new EditText(this);
        input.setHint("输入 1 / 2 / 3 / 4");
        input.setTextSize(13f);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = Ui.dp(this, 12);
        box.addView(input, ilp);

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("云端编译脚本写不进去")
                .setView(box)
                .setNegativeButton("关掉", null)
                .setPositiveButton("执行", null)
                .setNeutralButton("按数字选", null)
                .create();
        dlg.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface d) {
                ((android.app.AlertDialog) d).getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                String t = input.getText().toString().trim();
                                int n = 0;
                                try {
                                    n = Integer.parseInt(t);
                                } catch (Throwable ignored) {
                                }
                                if (n < 1 || n > 4) {
                                    Tip.show(UploadActivity.this, "请输入 1 到 4 之间的数字");
                                    return;
                                }
                                dlg.dismiss();
                                runStep(n, repo, zip, error);
                            }
                        });
                ((android.app.AlertDialog) d).getButton(android.app.AlertDialog.BUTTON_NEUTRAL)
                        .setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                dlg.dismiss();
                                new android.app.AlertDialog.Builder(UploadActivity.this)
                                        .setTitle("选一个")
                                        .setItems(steps, new android.content.DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(android.content.DialogInterface dd, int which) {
                                                runStep(which + 1, repo, zip, error);
                                            }
                                        })
                                        .show();
                            }
                        });
            }
        });
        dlg.show();
    }

    private void runStep(int n, String repo, String zip, String error) {
        TextView state = findViewById(R.id.buildState);
        switch (n) {
            case 1: {
                state.setText(state.getText() + "\n\n→ 打开令牌页，勾上 repo + workflow，生成后粘回来即自动继续");
                android.content.Intent i = new android.content.Intent(this, TokenWebActivity.class);
                i.putExtra(TokenWebActivity.EXTRA_SCOPE, "repo,workflow");
                startActivity(i);
                break;
            }
            case 2: {
                state.setText(state.getText() + "\n\n→ 源码已上传，云端编译跳过。想编时到仓库 Actions 页手动点一次 Run workflow");
                prog(100, "· 仅上传源码，跳过云端编译");
                Tip.show(this, "已跳过云端编译");
                break;
            }
            case 3: {
                state.setText(state.getText() + "\n\n→ 再写一次脚本…");
                writeWorkflowAndBuild(repo, zip);
                break;
            }
            default: {
                android.content.ClipboardManager cp = (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                cp.setPrimaryClip(android.content.ClipData.newPlainText("github",
                        "GitHub 拒绝写入 .github/workflows：" + error
                                + "\n解决：Settings → Developer settings → Personal access tokens，"
                                + "勾选 repo 与 workflow 后重新生成，粘贴回迅流下载。"));
                Tip.show(this, "提示已复制");
                break;
            }
        }
    }

    private void writeWorkflowAndBuild(final String repo, final String zip) {
        logAutoShown = false;
        lastBuildLog = "";
        final TextView state = findViewById(R.id.buildState);
        final String wf = ".github/workflows/build-apk.yml";
        prog(22, "⑤ 写入云端编译脚本 " + wf);
        prog(24, "⑤ 写入云端编译脚本 " + wf);
        state.setText(state.getText() + "\n\n正在写入云端编译脚本 " + wf + " …");
        GithubApi.putText(this, repo, wf, SourceKit.workflow(this),
                "ci: auto build apk from " + zip, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String ok, String error) {
                        if (error != null) {
                            prog(22, "✗ 写脚本失败（缺 workflow 权限）");
                            state.setText(state.getText() + "\n✗ 写脚本失败：" + error
                                    + "\n（GitHub 规定：令牌没有 workflow 权限时，写 .github/workflows 一律拒绝）"
                                    + "\n下面选一个数字就能接着走 ↓");
                            fixWorkflow(repo, zip, error);
                        }
                        prog(30, "· 脚本已写入，正在触发 Actions");
                        prog(32, "⑥ 脚本已写入，正在触发 Actions");
                        state.setText(state.getText() + "\n✓ 编译脚本已写入，正在触发…");
                        GithubApi.dispatch(UploadActivity.this, repo, "build-apk.yml",
                                new GithubApi.Callback<String>() {
                                    @Override
                                    public void onResult(String done, String err) {
                                        if (err != null) {
                                            prog(30, "✗ 触发失败：" + err);
                                            state.setText(state.getText() + "\n✗ 触发失败：" + err
                                                    + "\n点右上「Actions ›」进去点一次 Run workflow 即可");
                                        } else {
                                            prog(36, "⑥ 已触发，等待 runner（通常 1-3 分钟）");
                                            state.setText(state.getText() + "\n✓ " + done
                                                    + " · APK 编译中，稍后回来看状态");
                                            pollRun(state, repo, 0);
                                        }
                                    }
                                });
                    }
                });
    }

    /** 轮询云端编译状态，最多看 10 次；一结束就去取 APK / 日志。 */
    private void pollRun(final TextView state, final String repo, final int round) {
        if (round >= 10) {
            state.setText(state.getText() + "\n编译还在跑，点「刷新状态」再看");
            return;
        }
        state.postDelayed(new Runnable() {
            @Override
            public void run() {
                GithubApi.runs(UploadActivity.this, repo, new GithubApi.Callback<List<GithubApi.Run>>() {
                    @Override
                    public void onResult(List<GithubApi.Run> data, String error) {
                        if (error != null) {
                            state.setText(state.getText() + "\n" + error);
                            return;
                        }
                        if (data == null || data.isEmpty()) {
                            state.setText(state.getText() + "\n还没有编译记录，点「刷新状态」或到 Actions 手动 Run");
                            return;
                        }
                        GithubApi.Run r = data.get(0);
                        lastRunId = r.id;
                        prog(Math.min(72, 36 + (round + 1) * 6), "· 第 " + (round + 1) + " 次查看：" + r.cn());
                        state.setText(state.getText() + "\n· 第 " + (round + 1) + " 次查看：" + r.cn());
                        showSteps(repo, r);
                        if ("completed".equals(r.status)) {
                            onRunDone(state, repo, r);
                            return;
                        }
                        pollRun(state, repo, round + 1);
                    }
                });
            }
        }, 20000);
    }

    /** 按 GitHub Actions 官方步骤画进度：第几步、叫什么、成功还是失败。 */
    private void showSteps(final String repo, final GithubApi.Run r) {
        if (repo == null || r == null || r.id == 0) return;
        GithubApi.steps(this, repo, r.id, new GithubApi.Callback<List<GithubApi.Step>>() {
            @Override
            public void onResult(List<GithubApi.Step> data, String error) {
                if (error != null || data == null || data.isEmpty()) {
                    prog(52, "· 运行中：" + r.cn() + "（拿不到步骤明细，稍后自动再查）");
                    return;
                }
                int total = data.size();
                int doneN = 0;
                StringBuilder sb = new StringBuilder();
                sb.append("官方流程 ").append(total).append(" 步：");
                for (GithubApi.Step st : data) {
                    if (st.done()) doneN++;
                    sb.append("\n").append(st.number).append(". ").append(st.name)
                            .append(" · ").append(st.cn());
                }
                int pct = 42 + (int) (46.0 * doneN / Math.max(1, total));
                if ("completed".equals(r.status)) pct = Math.max(pct, 88);
                prog(pct, sb.toString());
            }
        });
    }

    private void onRunDone(final TextView state, final String repo, final GithubApi.Run r) {
        lastFailed = !"success".equals(r.conclusion);
        if (!lastFailed) {
            prog(78, "✓ 云端编译成功，正在取 APK 产物");
            state.setText(state.getText() + "\n✓ 云端编译成功，正在取 APK…");
            grabApk(false);
        } else {
            prog(78, "✗ 编译失败（" + r.cn() + "），正在取失败日志");
            prog(92, "⑨ 编译失败，正在自动取回日志与报错说明");
            state.setText(state.getText() + "\n✗ 编译没成功（" + r.cn()
                    + "），正在自动取回失败日志与报错说明…");
            // 先拿产物里的 build.log（比拉 job 日志可靠），拿到后自动归档并弹窗
            grabApk(true);
        }
    }

    /** 手动刷新：拉最新一次运行的状态并按结果取 APK / 日志。 */
    private void refreshBuild() {
        final TextView state = findViewById(R.id.buildState);
        final String repo = repoFull();
        if (TextUtils.isEmpty(repo)) {
            toast("先选仓库");
            return;
        }
        state.setText("正在查编译状态…");
        GithubApi.runs(this, repo, new GithubApi.Callback<List<GithubApi.Run>>() {
            @Override
            public void onResult(List<GithubApi.Run> data, String error) {
                if (error != null) {
                    state.setText("查状态失败：" + error);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    state.setText("这个仓库还没有编译记录，先点「重新解包并触发云端编译」");
                    return;
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < data.size() && i < 3; i++) {
                    GithubApi.Run r = data.get(i);
                    sb.append(i == 0 ? "" : "\n").append("· ").append(r.cn());
                    if (i == 0) sb.append("（最新）");
                }
                state.setText(sb.toString());
                GithubApi.Run r = data.get(0);
                lastRunId = r.id;
                if ("completed".equals(r.status)) onRunDone(state, repo, r);
            }
        });
    }

    /** 把产物 zip 里的 APK / build.log 取出来：apk 落盘可直接安装，日志进软件里看。 */
    private void grabApk(final boolean manual) {
        final TextView state = findViewById(R.id.buildState);
        final String repo = repoFull();
        if (TextUtils.isEmpty(repo) || lastRunId == 0) {
            if (manual) toast("先刷新状态，拿到最近一次编译");
            return;
        }
        if (!GithubApi.hasToken(this)) {
            if (manual) toast("先登录 GitHub");
            return;
        }
        prog(82, "· 正在取编译产物…");
        state.setText("正在取编译产物…");
        GithubApi.artifacts(this, repo, lastRunId, new GithubApi.Callback<List<GithubApi.Artifact>>() {
            @Override
            public void onResult(List<GithubApi.Artifact> data, String error) {
                if (error != null) {
                    state.setText("取产物失败：" + error);
                    return;
                }
                GithubApi.Artifact pick = null;
                if (data != null) {
                    for (GithubApi.Artifact a : data) {
                        if (!a.expired && (pick == null || a.name.contains("apk"))) pick = a;
                    }
                }
                if (pick == null) {
                    state.setText(state.getText() + "\n这次没有可下载的产物，改为直接拉 Actions 日志…");
                    if (!logAutoShown) {
                        logAutoShown = true;
                        openLog();
                    }
                    return;
                }
                final GithubApi.Artifact art = pick;
                state.setText("正在下载 " + art.name + "（" + Fmt.size(art.size) + "）…");
                GithubApi.downloadArtifact(UploadActivity.this, repo, art.id,
                        new GithubApi.Callback<byte[]>() {
                            @Override
                            public void onResult(byte[] zip, String err) {
                                if (err != null || zip == null || zip.length == 0) {
                                    state.setText("下载失败：" + (err == null ? "空文件" : err));
                                    return;
                                }
                                unpackArtifact(state, zip);
                            }
                        });
            }
        });
    }

    /** 解开产物 zip：APK 进「APK软件」，日志进「日志」，失败说明进「报错」，然后直接拉起安装。 */
    private void unpackArtifact(final TextView state, byte[] zip) {
        String apkName = null;
        File apkFile = null;
        String log = null;
        java.util.zip.ZipInputStream zin = null;
        try {
            zin = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip));
            java.util.zip.ZipEntry e;
            byte[] buf = new byte[16384];
            while ((e = zin.getNextEntry()) != null) {
                String n = e.getName();
                if (n == null || e.isDirectory()) continue;
                String lower = n.toLowerCase();
                if (lower.endsWith(".apk")) {
                    apkName = n.substring(n.lastIndexOf('/') + 1);
                    apkFile = new File(OutDir.apkDir(this), apkName);
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(apkFile);
                    int c;
                    while ((c = zin.read(buf)) > 0) fo.write(buf, 0, c);
                    fo.close();
                } else if (lower.endsWith(".log") || lower.endsWith(".txt")) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    int c;
                    while ((c = zin.read(buf)) > 0) bo.write(buf, 0, c);
                    log = new String(bo.toByteArray(), "UTF-8");
                }
                zin.closeEntry();
            }
        } catch (Exception ex) {
            // 结构不对就算了，下面按结果提示
        } finally {
            try {
                if (zin != null) zin.close();
            } catch (Exception ignored) {
            }
        }

        final String repo = repoFull();
        boolean ok = apkFile != null && apkFile.exists();
        prog(96, "· 归档 APK 与日志到输出目录");
        StringBuilder sb = new StringBuilder();
        sb.append(ok ? "✓ 编译成功，产物已归档" : "✗ 这次没编出 APK，失败原因已归档");
        if (ok) {
            sb.append("\n安装包：").append(apkName).append("（").append(Fmt.size(apkFile.length())).append("）");
            sb.append("\n存放：APK软件/").append(apkName);
            sb.append("\n正在拉起安装…");
        }
        if (log != null && log.length() > 0) {
            lastBuildLog = log;
            String tips = SourceKit.diagnose(log);
            String stamp = stamp();
            String cnLog = chineseLog(repo, ok, tips, log, stamp);
            File lf = OutDir.writeText(this, OutDir.logDir(this), "编译日志-" + stamp + ".log", cnLog);
            sb.append("\n日志：日志/").append(lf == null ? "写入失败" : lf.getName());
            if (!ok) {
                String cnErr = chineseError(repo, tips, stamp);
                File ef = OutDir.writeText(this, OutDir.errDir(this), "编译失败-" + stamp + ".txt", cnErr);
                sb.append("\n报错：报错/").append(ef == null ? "写入失败" : ef.getName());
                if (!tips.isEmpty()) sb.append("\n原因：").append(tips);
            }
            sb.append("\n（设置里有「输出目录」，可一键打开）");
        }
        prog(100, ok ? "✓ 完成：APK 已归档" : "✗ 失败：日志与报错说明已归档");
        state.setText(sb.toString());
        if (ok) {
            prog(100, "⑩ 完成：APK 已归档到 APK软件/");
            cleanupTempBranch(repo);
            installApk(apkFile);
        } else {
            prog(100, "⑩ 结束：未出包，原因已写进 报错/ 目录");
            cleanupTempBranch(repo);
            // 失败时自动把日志弹出来，不用再点一次
            if (log != null && log.length() > 20) {
                showLogDialog(log, true);
            } else if (!logAutoShown) {
                logAutoShown = true;
                openLog();
            }
        }
    }

    /** 构建产物已经拿到，删掉临时分支，别把仓库搞脏。 */
    private void cleanupTempBranch(String repo) {
        final String b = tempBranch;
        if (b == null || TextUtils.isEmpty(repo)) return;
        tempBranch = null;
        GithubApi.deleteRef(repo, b, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String ok, String error) {
                TextView st = findViewById(R.id.buildState);
                String line = "\n" + (error == null ? "🧹 " + ok : "⚠ 分支 " + b + " 删除失败：" + error);
                if (st != null) st.setText(st.getText() + line);
                TextView tv = findViewById(R.id.uploadState);
                if (tv != null) tv.setText(tv.getText() + line);
            }
        });
    }

    private String stamp() {
        return new java.text.SimpleDateFormat("MMdd-HHmm", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    private String nowCn() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    /** 中文日志：先给结论和原因，再贴 Gradle 原始输出。 */
    private String chineseLog(String repo, boolean ok, String tips, String raw, String stamp) {
        StringBuilder sb = new StringBuilder();
        sb.append("【迅流下载 · 云端编译日志】\n");
        sb.append("时间：").append(nowCn()).append("\n");
        sb.append("仓库：").append(repo).append("\n");
        sb.append("文件：").append(zipName.isEmpty() ? "（仓库内 zip）" : zipName).append("\n");
        sb.append("结果：").append(ok ? "编译成功，已生成 APK" : "编译失败，没有生成 APK").append("\n");
        if (!tips.isEmpty()) {
            sb.append("可能原因：").append(tips).append("\n");
        } else if (ok) {
            sb.append("说明：编译过程中有警告，但已成功产出安装包。\n");
        } else {
            sb.append("可能原因：未匹配到已知错误，请看下面原始日志里第一条 FAILURE 或 error: 。\n");
        }
        sb.append("下一步：").append(ok
                ? "APK 在「APK软件」目录，点开即可安装。"
                : "根据原因改代码或依赖后，点「重新解包并触发云端编译」再来一次。").append("\n");
        sb.append("\n============ 以下是 Gradle 原始输出（英文，仅作技术参考）============\n");
        sb.append(raw == null ? "" : raw);
        return sb.toString();
    }

    /** 报错说明：只讲中文结论 + 关键几行，方便直接截图反馈。 */
    private String chineseError(String repo, String tips, String stamp) {
        String raw = lastBuildLog == null ? "" : lastBuildLog;
        StringBuilder sb = new StringBuilder();
        sb.append("【迅流下载 · 编译失败说明】\n");
        sb.append("时间：").append(nowCn()).append("\n");
        sb.append("仓库：").append(repo).append("\n");
        sb.append("结论：这次云端编译没有产出 APK。\n");
        sb.append("原因：").append(tips.isEmpty()
                ? "未匹配到常见错误，请看关键日志里的 FAILURE / error 行。" : tips).append("\n");
        sb.append("\n下一步建议：\n");
        sb.append("1. 先在软件里点「重新解包并触发云端编译」，脚本会自动换 Gradle / JDK 版本重试；\n");
        sb.append("2. 还失败就看下面的关键日志，把第一条 error 发出来；\n");
        sb.append("3. 如果报的是依赖下载失败，多为网络或私有仓库，需要在仓库里配好凭据。\n");
        sb.append("\n============ 关键日志（最后 3000 字）============\n");
        sb.append(raw.length() > 3000 ? raw.substring(raw.length() - 3000) : raw);
        return sb.toString();
    }

    private void installApk(File f) {
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("APK 已保存，但没有安装器可拉起，去 Download 目录手动装");
        }
    }

    /** 软件内看日志：优先用产物里的 build.log，没有就拉 Actions job 日志。 */
    private void openLog() {
        final String repo = repoFull();
        if (!TextUtils.isEmpty(lastBuildLog) && lastBuildLog.length() > 20) {
            showLogDialog(lastBuildLog, true);
            return;
        }
        if (TextUtils.isEmpty(repo)) {
            toast("先选仓库");
            return;
        }
        if (lastRunId == 0) {
            toast("先「刷新状态」定位最近一次编译");
            return;
        }
        final TextView state = findViewById(R.id.buildState);
        state.setText("正在取日志…");
        GithubApi.firstJobId(this, repo, lastRunId, new GithubApi.Callback<Long>() {
            @Override
            public void onResult(Long jobId, String error) {
                if (jobId == null) {
                    state.setText("取日志失败：" + error);
                    return;
                }
                GithubApi.jobLog(UploadActivity.this, repo, jobId,
                        new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String log, String err) {
                                if (err != null || log == null || log.trim().isEmpty()) {
                                    state.setText("取日志失败：" + (err == null ? "日志是空的" : err));
                                    return;
                                }
                                lastBuildLog = log;
                                if (lastFailed) {
                                    String tips = SourceKit.diagnose(log);
                                    File ef = OutDir.writeText(UploadActivity.this, OutDir.errDir(UploadActivity.this),
                                            "编译失败-" + stamp() + ".txt", chineseError(repo, tips, stamp()));
                                    if (ef != null) {
                                        ((TextView) findViewById(R.id.buildState)).setText(state.getText()
                                                + "\n报错说明已存：报错/" + ef.getName());
                                    }
                                }
                                showLogDialog(log, false);
                            }
                        });
            }
        });
    }

    private void showLogDialog(String log, boolean fromArtifact) {
        final String tip = SourceKit.diagnose(log);
        final String text = log.length() > 120000
                ? "（日志太长，只显示最后 12 万字符）\n" + log.substring(log.length() - 120000) : log;
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(9.5f);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextColor(Ui.textSecondary(this));
        tv.setTextIsSelectable(true);
        int pad = Ui.dp(this, 14);
        tv.setPadding(pad, pad, pad, pad);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.setPadding(0, Ui.dp(this, 6), 0, 0);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(fromArtifact ? "构建日志 · build.log" : "构建日志 · Actions")
                .setMessage(tip.isEmpty() ? null : "可能原因：" + tip)
                .setView(sv)
                .setNegativeButton("关闭", null)
                .setNeutralButton("复制全部", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(
                                android.content.ClipData.newPlainText("build.log", text));
                        toast("日志已复制");
                    }
                })
                .show();
    }

    private String displayName(Uri uri) {
        String name = null;
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        if (name == null) {
            name = uri.getLastPathSegment();
            if (name == null) name = "file";
            int slash = name.lastIndexOf('/');
            if (slash >= 0) name = name.substring(slash + 1);
        }
        return name;
    }

    private byte[] readAll(Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) return null;
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    /** 复制到剪贴板并提示，用于把仓库 / 文件链接分享出去。 */
    private void copyText(String label, String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text));
            toast(label + "已复制：" + text);
            TextView st = findViewById(R.id.uploadState);
            if (st != null) st.setText(st.getText() + "\n📋 " + label + "：" + text);
        } catch (Exception e) {
            toast("复制失败：" + e);
        }
    }

    // ------------------------------------------------------------ 解包 / 打包 进度

    /** 进度条 + 步骤信息：一行一步，最多留最后 5 步，避免刷屏。 */
    private void prog(int pct, String line) {
        if (line != null && !line.isEmpty()) {
            stepLog.append(line).append("\n");
            String[] all = stepLog.toString().split("\n");
            StringBuilder show = new StringBuilder();
            int from = Math.max(0, all.length - 5);
            for (int i = from; i < all.length; i++) {
                if (i > from) show.append("\n");
                show.append(all[i]);
            }
            TextView tv = findViewById(R.id.buildStep);
            if (tv != null) tv.setText(show.toString());
        }
        ProgressBar bar = findViewById(R.id.buildBar);
        if (bar != null) bar.setProgress(Math.max(0, Math.min(100, pct)));
    }

    private void progReset() {
        stepLog.setLength(0);
        prog(0, null);
        TextView tv = findViewById(R.id.buildStep);
        if (tv != null) tv.setText("步骤：准备开始");
    }

    /** 自动识别文件类型：源码包 / APK / 普通文件。 */
    private String detectKind(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".apk")) return "APK 安装包";
        if (n.endsWith(".zip") || n.endsWith(".tar.gz") || n.endsWith(".tgz") || n.endsWith(".tar"))
            return "源码包（压缩包）";
        if (n.endsWith(".java") || n.endsWith(".kt") || n.endsWith(".gradle")) return "源码文件";
        return "普通文件";
    }

    private void showKind(String name, String extra) {
        TextView t = findViewById(R.id.typeHint);
        if (t == null) return;
        String kind = detectKind(name);
        t.setText("已选：" + name + "\n识别类型：" + kind + (extra == null ? "" : " · " + extra));
    }

    // ------------------------------------------------------------ 临时分支构建（官方接口，完成删分支）

    /**
     * 手机上没有 Android SDK、也没法把 SDK 下下来时走这条路：
     * 官方 Git Data API 建临时分支 → 写工程 zip + 编译脚本 → dispatch 触发 Actions →
     * 拉产物 → 删掉临时分支，仓库不留垃圾。
     */
    private void tempBranchBuild() {
        final TextView state = findViewById(R.id.buildState);
        final String repo = repoFull();
        if (TextUtils.isEmpty(repo)) {
            toast("先填目标仓库 owner/repo");
            return;
        }
        if (!GithubApi.hasToken(this)) {
            toast("先登录 GitHub");
            return;
        }
        if (zipBytes == null || zipBytes.length == 0) {
            toast("先选一个源码包（zip / tar.gz）");
            return;
        }
        final String name = TextUtils.isEmpty(zipName) ? "source.zip" : zipName;
        final String branch = "xunliu-build-" + (System.currentTimeMillis() / 1000);
        tempBranch = branch;
        progReset();
        prog(4, "① 本机没有 Android SDK（手机装不了），改走 GitHub Actions 官方接口");
        prog(8, "② 计划临时分支：" + branch + "（构建完立即删除）");
        state.setText("临时分支构建：" + name + "\n分支 " + branch);

        GithubApi.defaultBranchName(repo, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String base, String error) {
                if (error != null || TextUtils.isEmpty(base)) {
                    state.setText(state.getText() + "\n✗ 取默认分支失败：" + error);
                    return;
                }
                prog(14, "③ 默认分支 " + base + "，取最新提交");
                GithubApi.branchTip(repo, base, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String sha, String err2) {
                        if (err2 != null || TextUtils.isEmpty(sha)) {
                            state.setText(state.getText() + "\n✗ 取提交失败：" + err2);
                            return;
                        }
                        prog(20, "④ 创建临时分支 " + branch);
                        GithubApi.createRef(repo, branch, sha, new GithubApi.Callback<String>() {
                            @Override
                            public void onResult(String ok, String err3) {
                                if (err3 != null) {
                                    state.setText(state.getText() + "\n✗ 建分支失败：" + err3
                                            + "\n（Token 需要 repo 权限）");
                                    tempBranch = null;
                                    return;
                                }
                                prog(30, "⑤ 上传工程包 " + name + "（" + Fmt.size(zipBytes.length) + "）");
                                GithubApi.putFileToBranch(repo, branch, name, zipBytes,
                                        "ci: upload source zip", new GithubApi.Callback<String>() {
                                            @Override
                                            public void onResult(String o2, String e4) {
                                                if (e4 != null) {
                                                    failTemp(state, repo, branch, "上传工程包失败：" + e4);
                                                    return;
                                                }
                                                prog(46, "⑥ 写入编译脚本 .github/workflows/build-apk.yml");
                                                GithubApi.putFileToBranch(repo, branch,
                                                        ".github/workflows/build-apk.yml",
                                                        SourceKit.workflow(UploadActivity.this).getBytes(),
                                                        "ci: add build workflow",
                                                        new GithubApi.Callback<String>() {
                                                            @Override
                                                            public void onResult(String o3, String e5) {
                                                                if (e5 != null) {
                                                                    failTemp(state, repo, branch,
                                                                            "写脚本失败：" + e5
                                                                                    + "\n（Token 需要 workflow 权限）");
                                                                    return;
                                                                }
                                                                prog(54, "⑦ 触发 Actions（ref=" + branch + "）");
                                                                GithubApi.dispatchOn(repo, "build-apk.yml",
                                                                        branch, new GithubApi.Callback<String>() {
                                                                            @Override
                                                                            public void onResult(String o4, String e6) {
                                                                                if (e6 != null) {
                                                                                    failTemp(state, repo, branch,
                                                                                            "触发失败：" + e6);
                                                                                    return;
                                                                                }
                                                                                state.setText(state.getText()
                                                                                        + "\n✓ 已触发，等 runner 领取…");
                                                                                tempPoll(state, repo, branch, 0);
                                                                            }
                                                                        });
                                                            }
                                                        });
                                            }
                                        });
                            }
                        });
                    }
                });
            }
        });
    }

    private void failTemp(TextView state, String repo, final String branch, String why) {
        state.setText(state.getText() + "\n✗ " + why + "\n正在清理临时分支…");
        GithubApi.deleteRef(repo, branch, new GithubApi.Callback<String>() {
            @Override
            public void onResult(String ok, String error) {
                tempBranch = null;
                prog(0, "✗ 已中止，临时分支 " + (error == null ? "已删除" : "删除失败：" + error));
            }
        });
    }

    /** 轮询临时分支上的那次运行（最多 15 次 × 20 秒）。 */
    private void tempPoll(final TextView state, final String repo, final String branch, final int round) {
        if (round >= 15) {
            state.setText(state.getText() + "\n编译还在跑，点「刷新状态」看结果（临时分支保留到下次构建）");
            return;
        }
        prog(Math.min(88, 56 + round * 2), "⑧ 云端编译中（第 " + (round + 1) + " 次查看）· " + branch);
        state.postDelayed(new Runnable() {
            @Override
            public void run() {
                GithubApi.runs(UploadActivity.this, repo, new GithubApi.Callback<List<GithubApi.Run>>() {
                    @Override
                    public void onResult(List<GithubApi.Run> data, String error) {
                        if (error != null) {
                            state.setText(state.getText() + "\n" + error);
                            return;
                        }
                        GithubApi.Run pick = null;
                        if (data != null) {
                            for (GithubApi.Run r : data) {
                                if (branch.equals(r.branch)) {
                                    pick = r;
                                    break;
                                }
                            }
                        }
                        if (pick == null) {
                            tempPoll(state, repo, branch, round + 1);
                            return;
                        }
                        lastRunId = pick.id;
                        if (!"completed".equals(pick.status)) {
                            showSteps(repo, pick);
                            tempPoll(state, repo, branch, round + 1);
                            return;
                        }
                        prog(92, "⑨ 构建结束（" + pick.cn() + "），正在取产物");
                        grabApk(true);
                    }
                });
            }
        }, 20000);
    }

    // ------------------------------------------------------------ APK → 源码工程（本地解包）

    private void pickApk() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_APK);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    /** 已经拿到 APK 字节时的解包入口：上传完的 APK 直接走这里。 */
    private void unpackApkBytes(final String name, final byte[] bytes) {
        progReset();
        prog(8, "· 读取 " + name + "（" + Fmt.size(bytes.length) + "）");
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') {
            prog(0, "✗ 这不是有效 APK（文件头不是 PK）");
            showUnpackFail(name, "文件头不是 PK，可能没下载完整或扩展名被改过。");
            return;
        }
        prog(20, "· 校验通过，开始解析 APK 结构（清单 / dex / 资源 / so）");
        final Unpacker.Result r = Unpacker.unpack(UploadActivity.this, name, bytes, new Unpacker.Progress() {
            @Override
            public void onStep(final int pct, final String step, final String detail) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        prog(Math.max(20, Math.min(96, pct)),
                                "· " + step + (detail == null || detail.isEmpty() ? "" : " · " + detail));
                    }
                });
            }
        });
        if (!r.ok) {
            prog(0, "✗ 解包失败：" + r.error);
            showUnpackFail(name, r.error);
            return;
        }
        prog(100, "✓ 解包完成，源码工程已输出");
        showKind(name, "已解包为工程");
        TextView st = findViewById(R.id.buildState);
        if (st != null) {
            st.setText("✓ APK 已解包成源码工程\n" + r.lines
                    + "\n目录：" + (r.dir == null ? "-" : r.dir.getAbsolutePath())
                    + "\n点下面「打开反编译源码」直接看文件");
        }
        toast("解包完成：" + r.title);
    }

    private void unpackApk(final Uri uri) {
        final String name = displayName(uri);
        showKind(name, "APK 解包中");
        progReset();
        prog(2, "· 读取 " + name);
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] bytes = null;
                String err = null;
                try {
                    bytes = readAll(uri);
                } catch (Exception e) {
                    err = e.toString();
                }
                if (bytes == null || bytes.length < 100) {
                    final String e2 = err == null ? "文件读不出来或不是 zip 结构" : err;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog(0, "✗ 读取失败：" + e2);
                            showUnpackFail(name, e2);
                        }
                    });
                    return;
                }
                boolean zipOk = bytes.length > 4 && bytes[0] == 'P' && bytes[1] == 'K';
                if (!zipOk) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog(0, "✗ 这不是有效的 APK（zip 头不对）");
                            showUnpackFail(name, "文件头不是 PK，可能下载不完整或扩展名被改过。");
                        }
                    });
                    return;
                }
                final Unpacker.Result r = Unpacker.unpack(UploadActivity.this, name, bytes, new Unpacker.Progress() {
                    @Override
                    public void onStep(final int pct, final String step, final String detail) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                prog(pct, "· " + step + (detail == null || detail.isEmpty() ? "" : " · " + detail));
                            }
                        });
                    }
                });
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.ok) {
                            prog(0, "✗ 解包失败：" + r.error);
                            showUnpackFail(name, r.error);
                            return;
                        }
                        prog(100, "✓ 解包完成，源码工程已输出");
                        showKind(name, "已解包为工程");
                        TextView st = findViewById(R.id.buildState);
                        if (st != null) {
                            st.setText("✓ APK 已解包\n" + r.lines
                                    + "\n目录：" + (r.dir == null ? "-" : r.dir.getAbsolutePath())
                                    + "\n点下面「打开反编译源码目录」直接看文件");
                        }
                        toast("解包完成：" + r.title);
                    }
                });
            }
        }).start();
    }

    /** 解包失败：给中文原因，并把能自动做的事说清楚。 */
    private void showUnpackFail(String name, String raw) {
        String why;
        String whyLow = raw == null ? "" : raw.toLowerCase();
        if (whyLow.contains("zip") || whyLow.contains("pk")) {
            why = "文件不是完整的 zip（APK 本质是 zip），常见于下载中断或改过扩展名。";
        } else if (whyLow.contains("enospc") || whyLow.contains("space")) {
            why = "存储空间不足，解包需要约为 APK 体积 2 倍的空间。";
        } else if (whyLow.contains("permission") || whyLow.contains("denied")) {
            why = "没有写文件的权限，去系统设置里给迅流下载「所有文件」或存储权限。";
        } else {
            why = "解包过程报错，原始信息见下。";
        }
        TextView st = findViewById(R.id.buildState);
        if (st != null) {
            st.setText("✗ 解包失败：" + name + "\n原因：" + why
                    + "\n原始报错：" + raw
                    + "\n下一步：换一个完整下载的 APK 再试；如果是加固包（360/梆梆/腾讯乐固），"
                    + "dex 是壳，本地解不出真实代码，需要先脱壳。");
        }
    }

    // ------------------------------------------------------------ 在线写内容

    private void commitText() {
        final TextView state = findViewById(R.id.textState);
        String repo = repoFull();
        String path = ((EditText) findViewById(R.id.textPath)).getText().toString().trim();
        String body = ((EditText) findViewById(R.id.textBody)).getText().toString();
        if (!GithubApi.hasToken(this)) {
            state.setText("先登录 GitHub");
            return;
        }
        if (TextUtils.isEmpty(repo)) {
            state.setText("先填目标仓库 owner/repo");
            return;
        }
        if (TextUtils.isEmpty(path)) {
            state.setText("先填文件路径，例如 README.md");
            return;
        }
        state.setText("正在提交…");
        GithubApi.putText(this, repo, path, body, msg(), new GithubApi.Callback<String>() {
            @Override
            public void onResult(String ok, String error) {
                state.setText(error == null ? "✓ " + ok : "✗ " + error);
                if (error == null) {
                    toast("提交成功");
                    loadFiles();
                }
            }
        });
    }

    private void toast(String s) {
        Tip.show(this, s);
    }
}
