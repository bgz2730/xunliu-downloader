package com.xunliu.downloader;

/**
 * 品牌与机器人身份，集中一处。
 *
 * 上一版界面上到处叫「GitHub 机器人」，问答里又混着「Copilot」，
 * 同一个东西三种叫法，用户根本分不清是软件自己在答、还是 GitHub 官方在答。
 * 现在统一成一个名字：迅灵（XunLing）。
 *
 * 保留原名的只有「确实是 GitHub 官方产品」的场合（Copilot 订阅 / 仓库 Copilot 开关 /
 * copilot-swe-agent[bot] 这个机器人账号），那些名字写错会让功能真的用不了。
 */
public final class Brand {

    /** 软件里的机器人的名字（AI 自选：迅灵，取「迅流」的迅 + 灵犀的灵）。 */
    public static final String BOT = "迅灵";
    public static final String BOT_EN = "XunLing";
    /** 一句话身份，用在欢迎语、署名、任务描述里。 */
    public static final String BOT_FULL = BOT + "（" + BOT_EN + "）";
    /** 代码代理（原 Copilot 编码代理）在软件里的叫法。 */
    public static final String AGENT = BOT + "编码代理";
    /** issue / 留言里的署名。 */
    public static final String SIGN = "由" + BOT_FULL + "创建";

    private Brand() {
    }
}
