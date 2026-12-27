package com.xunliu.downloader;

import java.util.ArrayList;
import java.util.List;

/** 一次 Release：版本号、发布时间、更新说明、文件列表。 */
public class Release {
    public String tag = "";
    public String name = "";
    public String body = "";
    public String date = "";
    public final List<Asset> assets = new ArrayList<>();

    /** 这个版本所有文件加起来的下载次数。 */
    public long downloads() {
        long n = 0;
        for (Asset a : assets) n += a.downloads;
        return n;
    }

    public boolean isEmpty() {
        return assets.isEmpty();
    }
}
