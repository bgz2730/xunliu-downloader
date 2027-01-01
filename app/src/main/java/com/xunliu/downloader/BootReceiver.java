package com.xunliu.downloader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 2.30.162：开机把后台更新检查重新排上。
 *
 * <p>JobScheduler 的 setPersisted(true) 在多数 ROM 上能自己恢复，但国产 ROM 清权限/清后台之后
 * 会丢，所以开机再显式排一次，成本几乎为零。
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null) return;
            String a = intent.getAction();
            if (Intent.ACTION_BOOT_COMPLETED.equals(a)
                    || "android.intent.action.MY_PACKAGE_REPLACED".equals(a)) {
                UpdateJob.schedule(context.getApplicationContext());
            }
        } catch (Throwable ignored) {
        }
    }
}
