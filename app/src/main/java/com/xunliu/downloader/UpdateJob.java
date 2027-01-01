package com.xunliu.downloader;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * 2.30.162：后台定时查一次「关注」的更新 —— 照 GitApps v1.8 的
 * BackgroundUpdateService / BackgroundUpdateJobService / BackgroundAlarmReceiver /
 * BackgroundBootReceiver 那套，这里先用系统 JobScheduler 做主力（不引第三方）。
 *
 * <p>为什么要它：以前只在「关注」页可见时靠 FollowPage 里 15 秒 tick 调 UpdateWatch，
 * 页面一关就停 —— App 不在前台永远不知道有新版，用户回桌面重开才看到「可更新 3」。
 *
 * <p>策略：每 6 小时一次、要求联网、不要求充电（充电才跑会让笔记本用户永远等不到），
 * 退避用系统默认。真正是否要查仍由 {@link UpdateWatch#auto} 按用户设置和 20 分钟冷却决定，
 * 这里只负责「把车点着」。
 */
public class UpdateJob extends JobService {

    private static final int JOB_ID = 7301;
    private static final long PERIOD_MS = 6L * 60L * 60L * 1000L;

    /**
     * 2.30.163 自检（照 GitApps 1.8 的
     * `Check whether the scheduled task is registered and whether the system limited the last background run`）。
     *
     * <p>为什么要它：JobScheduler 在国产 ROM 上被掐是常态，而用户看到的只是「怎么又没提示更新」，
     * 分不清是「没排上」「排上了但被掐」还是「跑了但没新版」。这里把三件事分开记：
     * · 排程有没有登记（查 getAllPendingJobs，实时算）
     * · 上次跑到哪一步（start / done / stopped，写在 Prefs 里）
     * · 上次结果（updates=N / err）
     */
    public static final class Status {
        public boolean scheduled;
        public long lastAt;
        public long lastStartAt;
        public String lastResult;
        public int runs;

        public String brief() {
            if (!scheduled) return "未登记 · 点这里看";
            if (lastAt <= 0) return "已登记 · 还没跑过";
            long min = Math.max(0, (System.currentTimeMillis() - lastAt) / 60000L);
            String when = min < 60 ? (min + " 分钟前") : (min / 60 + " 小时前");
            if (lastStartAt > lastAt) return "被系统掐过 · 上次 " + when;
            return "正常 · 上次 " + when;
        }

        public String detail() {
            StringBuilder sb = new StringBuilder();
            sb.append(scheduled ? "排程：已登记（6 小时一次）" : "排程：没登记（被系统清过），重开 App 会补排");
            sb.append("\n");
            sb.append("跑了 ").append(runs).append(" 次");
            sb.append("\n");
            if (lastAt > 0) {
                sb.append("上次完成：").append(hm(lastAt));
                sb.append(" · ").append(lastResult == null ? "未知" : lastResult);
            } else {
                sb.append("上次完成：还没有");
            }
            if (lastStartAt > lastAt) {
                sb.append("\n上次被系统在时限内掐断（未完成），下个周期会自动重试");
            }
            return sb.toString();
        }
    }

    private static final String K_LAST = "job_last_at";
    private static final String K_START = "job_start_at";
    private static final String K_RESULT = "job_result";
    private static final String K_RUNS = "job_runs";

    public static Status status(Context c) {
        Status s = new Status();
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                for (JobInfo j : js.getAllPendingJobs()) {
                    if (j.getId() == JOB_ID) {
                        s.scheduled = true;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        android.content.SharedPreferences p = c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE);
        s.lastAt = p.getLong(K_LAST, 0L);
        s.lastStartAt = p.getLong(K_START, 0L);
        s.lastResult = p.getString(K_RESULT, null);
        s.runs = p.getInt(K_RUNS, 0);
        return s;
    }

    private static String hm(long ms) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd HH:mm",
                    java.util.Locale.CHINA);
            return f.format(new java.util.Date(ms));
        } catch (Throwable t) {
            return String.valueOf(ms);
        }
    }

    private void note(Context c, String key, Object v) {
        try {
            android.content.SharedPreferences.Editor e =
                    c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE).edit();
            if (v instanceof Long) e.putLong(key, (Long) v);
            else if (v instanceof String) e.putString(key, (String) v);
            else if (v instanceof Integer) e.putInt(key, (Integer) v);
            e.apply();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        note(getApplicationContext(), K_START, System.currentTimeMillis());
        try {
            UpdateWatch.auto(getApplicationContext(), new UpdateWatch.Done() {
                @Override
                public void onDone(int updates, String error) {
                    try {
                        if (updates > 0) {
                            // 只报「有 N 个可更新」，点开进关注页自己看
                            Notify.followUpdate(getApplicationContext(), updates);
                        }
                        note(getApplicationContext(), K_LAST, System.currentTimeMillis());
                        note(getApplicationContext(), K_RESULT,
                                error == null ? ("updates=" + updates) : ("err=" + error));
                        note(getApplicationContext(), K_RUNS,
                                status(getApplicationContext()).runs + 1);
                        com.xunliu.downloader.log.Logx.event(
                                com.xunliu.downloader.log.Logx.UX, "watch.job",
                                "后台检查完成 updates=" + updates + (error == null ? "" : " err=" + error),
                                null);
                    } catch (Throwable ignored) {
                    }
                    jobFinished(params, false);
                }
            });
            return true;   // 有活干，别让系统回收
        } catch (Throwable t) {
            jobFinished(params, false);
            return false;
        }
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // 2.30.163：被系统掐断要留痕 —— 这是「后台检查状态」能说出「被掐过」的唯一证据源
        note(getApplicationContext(), K_RESULT, "被系统掐断（未完成）");
        return false;   // 系统掐了就不要重排，下次周期自然来
    }

    /** 排一次周期任务（幂等：已经在排就不重复加）。开机、App 启动各调一次。 */
    public static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            for (JobInfo j : js.getAllPendingJobs()) {
                if (j.getId() == JOB_ID) return;
            }
            JobInfo info = new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)          // 重启后仍然有效（需要 RECEIVE_BOOT_COMPLETED）
                    .build();
            js.schedule(info);
        } catch (Throwable ignored) {
        }
    }

    /** 取消（调试用，或者以后设置里加开关时用）。 */
    public static void cancel(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        } catch (Throwable ignored) {
        }
    }
}
