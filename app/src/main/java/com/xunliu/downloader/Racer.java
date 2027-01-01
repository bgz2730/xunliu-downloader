package com.xunliu.downloader;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.30.190：几条线路同时抢，谁先回谁说话。
 *
 * 原来的取码是串行试：IP1 超时 4 秒、IP2 再 4 秒……最坏二十多秒，用户体感就是「卡」。
 * 改成并发之后总耗时约等于最快的那个，慢的那些线程直接被中断，不做无用功。
 */
final class Racer {

    interface TryIt {
        /** 能回内容就算通；抛异常就是不通。 */
        String go(String cand) throws Exception;
    }

    static final class Winner {
        String name;
        String body;
        long ms;
        int tried;
    }

    private Racer() {
    }

    /**
     * 并发跑所有候选，第一个拿到结果的赢。
     * @param overallMs 整体超时，超了返回 null
     */
    static Winner race(List<String> cands, final TryIt it, long overallMs) {
        if (cands == null || cands.isEmpty()) return null;
        final Object lock = new Object();
        final Winner[] win = {null};
        final int[] done = {0};
        final int n = cands.size();
        Thread[] ts = new Thread[n];

        for (int i = 0; i < n; i++) {
            final String cand = cands.get(i);
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    long t0 = System.currentTimeMillis();
                    String r = null;
                    try {
                        r = it.go(cand);
                    } catch (Throwable ignored) {
                    }
                    synchronized (lock) {
                        if (r != null && win[0] == null) {
                            Winner w = new Winner();
                            w.name = cand;
                            w.body = r;
                            w.ms = System.currentTimeMillis() - t0;
                            win[0] = w;
                        }
                        done[0]++;
                        lock.notifyAll();
                    }
                }
            });
            t.setDaemon(true);
            t.setName("race-" + i);
            t.start();
            ts[i] = t;
        }

        long end = System.currentTimeMillis() + overallMs;
        synchronized (lock) {
            while (win[0] == null && done[0] < n) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) break;
                try {
                    lock.wait(Math.min(left, 150));
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        for (Thread t : ts) {
            if (t != null && t.isAlive()) t.interrupt();
        }
        Winner w = win[0];
        if (w != null) w.tried = done[0];
        return w;
    }

    /** 便利：把可变参数折成 List。 */
    static List<String> list(String... xs) {
        List<String> l = new ArrayList<String>(xs.length);
        for (String x : xs) if (x != null && !x.isEmpty()) l.add(x);
        return l;
    }
}
