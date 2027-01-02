package com.xunliu.downloader;

/** 软件的少量固定信息。在线更新地址可以在这里改，也可以在「软件介绍」里长按更新卡片临时填。 */
public final class AppConfig {

    /**
     * update.json 的地址，例如 https://你的域名/xunliu/update.json
     * 留空 = 关闭在线更新（界面上会提示未配置）。
     */
    /**
     * 软件自身更新的自托管通道（2.30.429 起）：先读这里，拿不到再回落 GitHub Releases。
     * info.json 由主机 dl_upload.php 上传 APK 时生成：versionName / versionCode / size / sha256 / url。
     */
    public static final String SELF_UPDATE_URL = "https://gitapp.dada.im/dl/info.json";
    public static final String SELF_APK_URL = "https://gitapp.dada.im/dl/xunliu-latest.apk";

    public static final String UPDATE_URL = "";

    /**
     * 本软件自己的 GitHub 仓库（owner/repo）。「系统更新」就绑这里：
     * 发版脚本 tools/publish.sh 会发 Release（APK + 源码包），
     * 软件读 /releases/latest 比版本，比本机新就弹窗。
     * 想换仓库只改这一行（也可以在「软件介绍」里长按更新卡片临时覆盖，只影响本机）。
     */
    public static final String SELF_REPO = "bgz2730/xunliu-downloader";

    public static final String BUILD_DATE = "2027-01-02";

    /** 版本信息写在这里，不依赖 AGP 生成的 BuildConfig（CodeAssist 等非 Gradle 环境也能编）。 */
    public static final String VERSION_NAME = "2.30.436";
    public static final int VERSION_CODE = 636;

    private AppConfig() {
    }
}
