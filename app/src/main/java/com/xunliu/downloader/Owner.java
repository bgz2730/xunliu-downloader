package com.xunliu.downloader;

/** GitHub 用户（作者主页）信息。 */
public class Owner {
    public String login = "";
    public String name = "";
    public String avatarUrl = "";
    public String bio = "";
    public String location = "";
    public String blog = "";
    public int followers = 0;
    public int following = 0;
    public int repos = 0;
    public String created = "";

    public String display() {
        return (name == null || name.trim().isEmpty()) ? login : name;
    }
}
