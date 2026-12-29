package com.xunliu.downloader;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.io.File;
import java.util.List;

/**
 * 下载任务页。
 * 这里刻意不用 RecyclerView：之前点通知栏进来偶发
 * 「Cannot call this method while RecyclerView is computing a layout」闪退，
 * 任务数量本来就不多，直接 ScrollView + 手动铺行，彻底避开那类崩溃。
 */
public class DownloadsActivity extends AppCompatActivity implements DownloadEngine.Listener {

    private DownloadEngine engine;
    private LinearLayout list;
    private View empty;
    private boolean building = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setup();
        } catch (Throwable t) {
            // 兜底：真出意外也只提示一句、退回上一页，绝不让整个应用被系统杀掉
            try {
                java.io.File dir = getExternalFilesDir(null);
                if (dir != null) {
                    java.io.File f = new java.io.File(dir, "downloads-page-error.txt");
                    java.io.FileWriter w = new java.io.FileWriter(f, true);
                    w.write("\n--- " + new java.util.Date() + "\n");
                    java.io.StringWriter sw = new java.io.StringWriter();
                    t.printStackTrace(new java.io.PrintWriter(sw));
                    w.write(sw.toString());
                    w.close();
                }
            } catch (Throwable ignored) {
            }
            Tip.show(this, "下载页打不开，已记录日志，请回上一页重试", true);
            finish();
        }
    }

    private void setup() {
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_downloads);
        Backdrop.install(this);
        Ui.bars(this, Prefs.dark(this));
        engine = DownloadEngine.get(this);

        final View bar = findViewById(R.id.bar);
        final View content = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(content,
                new androidx.core.view.OnApplyWindowInsetsListener() {
                    @Override
                    public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                            View v, androidx.core.view.WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets b = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                        bar.setPadding(Ui.dp(DownloadsActivity.this, 12), b.top + Ui.dp(DownloadsActivity.this, 6),
                                Ui.dp(DownloadsActivity.this, 14), Ui.dp(DownloadsActivity.this, 6));
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(content);

        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        View go = findViewById(R.id.emptyGo);
        if (go != null) {
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();   // 回商店首页
                }
            });
        }
        TextView sumDir = findViewById(R.id.sumDir);
        if (sumDir != null) {
            sumDir.setText("文件保存到 Download/迅流下载/ · 下完保留在列表，右上角可清空完成项");
        }

        View back = findViewById(R.id.back);
        if (back != null) {
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }
        View clear = findViewById(R.id.clearDone);
        if (clear != null) {
            clear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    engine.clearFinished();
                    Notify.clear(DownloadsActivity.this);
                    rebuild();
                }
            });
        }
        rebuild();
        Anim.pageIn(this);
    }

    private final TaskAdapter.Callback cb = new TaskAdapter.Callback() {
        @Override
        public void onAction(Task t) {
            switch (t.status) {
                case Task.RUNNING:
                    engine.pause(t);
                    break;
                case Task.DONE:
                    open(t);
                    break;
                default:
                    engine.resume(t);
                    break;
            }
            rebuild();
        }

        @Override
        public void onDelete(Task t) {
            engine.remove(t);
            rebuild();
        }

        @Override
        public void onLongPress(Task t) {
            if (t == null) return;
            try {
                new android.app.AlertDialog.Builder(DownloadsActivity.this)
                        .setTitle(t.name)
                        .setItems(new CharSequence[]{"暂停（进度保留，可续传）", "取消下载并删除文件"}, new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int which) {
                                if (which == 0) {
                                    // 暂停：保住已下字节，点继续能续传
                                    engine.pause(t);
                                } else {
                                    // 取消：掐连接 + 摘任务 + 删半截文件（所以文案写清「并删除文件」）
                                    engine.cancel(t, "user_longpress");
                                }
                                rebuild();
                            }
                        })
                        .setNegativeButton("返回", null)
                        .show();
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void onOpen(Task t) {
            if (t.status == Task.DONE) open(t);
            else if (t.status == Task.RUNNING) engine.pause(t);
            else engine.resume(t);
            rebuild();
        }
    };

    /** 任务 id → 行 View。有了它，进度刷新只改文字和进度条，不再整页重建。 */
    private final java.util.LinkedHashMap<String, View> rows = new java.util.LinkedHashMap<>();

    /**
     * 重新铺行：先清空再逐个 inflate，任何时刻都不存在“排版中改数据”。
     * 只在「任务增删」时走这里，进度刷新走 sync()。
     */
    private void rebuild() {
        if (isFinishing() || list == null) return;
        building = true;
        list.removeAllViews();
        rows.clear();
        List<Task> tasks = new java.util.ArrayList<>(engine.getTasks());
        LayoutInflater inf = LayoutInflater.from(this);
        int i = 0;
        for (Task t : tasks) {
            View row = inf.inflate(R.layout.item_task, list, false);
            TaskAdapter.bindRow(this, row, t, cb);
            // 新出现的行浮上来一点
            if (i < 8) Anim.riseIn(row, 35L * i);
            list.addView(row);
            rows.put(t.id, row);
            i++;
        }
        if (empty != null) empty.setVisibility(tasks.isEmpty() ? View.VISIBLE : View.GONE);
        if (list.getParent() instanceof View) {
            ((View) list.getParent()).setVisibility(tasks.isEmpty() ? View.GONE : View.VISIBLE);
        }
        building = false;
    }

    /**
     * 每秒一次的进度刷新：任务集合没变就地更新（只改文字/进度条/速度），
     * 集合变了（新增、删除、完成被清掉）才重建。以前这里每次都整页 removeAllViews + inflate，
     * 主线程被占满，状态栏那条进度就会一顿一顿的。
     */
    private void sync() {
        if (isFinishing() || list == null) return;
        if (building) return;
        List<Task> tasks = new java.util.ArrayList<>(engine.getTasks());
        boolean same = tasks.size() == rows.size();
        if (same) {
            int i = 0;
            for (String id : rows.keySet()) {
                if (!id.equals(tasks.get(i++).id)) {
                    same = false;
                    break;
                }
            }
        }
        if (!same) {
            rebuild();
            return;
        }
        for (Task t : tasks) {
            TaskAdapter.update(this, rows.get(t.id), t);
        }
    }

    private void open(Task t) {
        File f = new File(t.path);
        if (!f.exists()) {
            Tip.show(this, "文件不在了，重新下载一次");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mimeOf(t.name));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Tip.show(this, "没有能打开这个文件的应用");
        }
    }

    private String mimeOf(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".gz") || n.endsWith(".tar")) return "application/gzip";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        return "*/*";
    }

    /** 2.30.18：线程明细要「动起来」，靠引擎通知（2 秒一条）不够，页面自己 500ms 刷一次。 */
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            sync();
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(tick);
        ui.postDelayed(tick, 500);
        if (engine != null) {
            engine.setListener(this);
            rebuild();
            // dl.state（INFO/WARN）：进下载页必打一条/每任务一条，把「现在什么状态、线程还在不在」记下来。
            // 卡住的下载以前进页面什么都不会记，只能靠猜；现在打开一次就有现场。
            engine.logTaskStates("downloads");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
        if (engine != null) engine.setListener(null);
    }

    @Override
    public void onChanged() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                sync();
            }
        });
    }
}
