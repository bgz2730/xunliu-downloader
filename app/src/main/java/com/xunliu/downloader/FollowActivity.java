package com.xunliu.downloader;

import android.content.Intent;
import android.os.Bundle;

import com.xunliu.downloader.log.Track;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * 我的关注。
 * · 顶部按类型筛（全部 / APK / IPA），同类型优先展示；
 * · 每条用系统权限去查本机到底装没装、装的是哪个版本（不限于在本软件里下的）；
 * · 查不准的给一个「可下载」提示，点一下能从本机应用列表里挑一个绑定，之后走精确查询。
 */
public class FollowActivity extends AppCompatActivity {

    /**
     * 兼容入口（2.25.1 起）：这个独立关注页的实现已经整页搬进首页「关注」tab（FollowPage）。
     * 这里只做转发，不再有任何界面 —— 否则就会出现「另一套我的关注」。
     * 2.28.0：把搬走后遗留的 1,300 行死代码删掉，只留这 10 行转发。
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent go = new Intent(this, MainActivity.class);
        go.putExtra("tab_follow", true);
        go.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(go);
        finish();
    }
}
