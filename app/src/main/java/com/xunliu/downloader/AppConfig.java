package com.xunliu.downloader;

/** 软件的少量固定信息。在线更新地址可以在这里改，也可以在「软件介绍」里长按更新卡片临时填。 */
public final class AppConfig {

    /**
     * update.json 的地址，例如 https://你的域名/xunliu/update.json
     * 留空 = 关闭在线更新（界面上会提示未配置）。
     */
    public static final String UPDATE_URL = "";

    public static final String BUILD_DATE = "2026-12-27";

    /** 版本信息写在这里，不依赖 AGP 生成的 BuildConfig（CodeAssist 等非 Gradle 环境也能编）。 */
    public static final String VERSION_NAME = "2.16.4";
    public static final int VERSION_CODE = 149;

    private AppConfig() {
    }
}
