package com.xunliu.downloader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

/**
 * GitHub 的本地 TCP 隧道（只给授权页那一下用）。
 *
 * 为什么要有它：手机端 github.com 的 DNS 被污染（解析出 57.155.2 这种假地址），
 * 但 140.82.x.x:443 实测可达、证书也对。所以本地开个 CONNECT 代理：
 *   WebView --CONNECT github.com:443--> 本隧道 --TCP 到 140.82.112.3:443--> GitHub
 * 隧道理的是裸 TCP，TLS 由浏览器自己做 —— SNI 天然是 github.com，证书是 GitHub 的真证书，
 * 登录凭据端到端到 GitHub，不过任何镜像、不过任何第三方。
 *
 * 只映射 GitHub 家族的那几个域，其它域照常解析直连（国内站点本来就没问题）。
 * 生命周期跟 WebActivity 绑：进授权页开，退出关。
 */
final class GhTunnel extends Thread {

    /** 域名 → 真 IP 候选（2026-12 实测可达的是第一枚，后面是备用）。 */
    /** 包内可见：GhProxy 用它挑真 IP，改一处两边都生效。 */
    static final Map<String, String[]> HOST_IP = new HashMap<String, String[]>();

    static {
        HOST_IP.put("github.com", new String[]{"140.82.112.3", "140.82.113.3", "140.82.114.3", "140.82.116.3", "140.82.121.3", "20.205.243.166", "20.27.177.113"});
        HOST_IP.put("www.github.com", new String[]{"140.82.112.3", "140.82.113.3"});
        HOST_IP.put("api.github.com", new String[]{"140.82.112.6", "140.82.113.6", "20.205.243.168"});
        HOST_IP.put("codeload.github.com", new String[]{"140.82.112.9", "140.82.113.9"});
        HOST_IP.put("uploads.github.com", new String[]{"140.82.112.8", "140.82.113.8"});
        HOST_IP.put("education.github.com", new String[]{"140.82.112.4", "140.82.113.4"});
        HOST_IP.put("raw.githubusercontent.com", new String[]{
                "185.199.108.133", "185.199.109.133", "185.199.110.133", "185.199.111.133"});
        HOST_IP.put("objects.githubusercontent.com", new String[]{"185.199.110.133", "185.199.109.133"});
        HOST_IP.put("user-images.githubusercontent.com", new String[]{"185.199.110.133", "185.199.109.133"});
        HOST_IP.put("avatars.githubusercontent.com", new String[]{"185.199.110.133", "185.199.109.133"});
        HOST_IP.put("github.githubassets.com", new String[]{
                "185.199.108.215", "185.199.109.215", "185.199.110.215", "185.199.111.215",
                "151.101.0.133", "151.101.64.133", "151.101.192.133"});
        HOST_IP.put("collector.github.com", new String[]{"140.82.112.21", "140.82.113.21"});
        HOST_IP.put("alive.github.com", new String[]{"140.82.112.25", "140.82.113.25"});
        HOST_IP.put("github-cloud.s3.amazonaws.com", new String[]{"52.216.0.0"});
        HOST_IP.put("github.io", new String[]{"185.199.108.153", "185.199.109.153"});
    }

    private final ServerSocket ss;
    private volatile boolean alive = true;

    private GhTunnel(ServerSocket ss) {
        this.ss = ss;
        setName("gh-tunnel");
        setDaemon(true);
    }

    static GhTunnel begin() throws IOException {
        ServerSocket ss = new ServerSocket(0, 40, InetAddress.getByName("127.0.0.1"));
        GhTunnel t = new GhTunnel(ss);
        t.start();
        return t;
    }

    int port() {
        return ss.getLocalPort();
    }

    void shutdown() {
        alive = false;
        try {
            ss.close();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void run() {
        while (alive) {
            Socket c;
            try {
                c = ss.accept();
            } catch (Throwable e) {
                return;
            }
            final Socket client = c;
            Thread w = new Thread(new Runnable() {
                @Override
                public void run() {
                    serve(client);
                }
            }, "gh-tunnel-conn");
            w.setDaemon(true);
            w.start();
        }
    }

    private void serve(Socket client) {
        Socket remote = null;
        try {
            client.setSoTimeout(30000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();

            String first = readLine(in);
            if (first == null || !first.toUpperCase().startsWith("CONNECT ")) {
                // 只处理 CONNECT；别的形态直接关，WebView 不会用
                client.close();
                return;
            }
            String target = first.substring(8).trim();
            int sp = target.lastIndexOf(' ');
            if (sp > 0) target = target.substring(0, sp);      // 去掉 " HTTP/1.1"
            String host = target;
            int port = 443;
            int ci = target.lastIndexOf(':');
            if (ci > 0) {
                host = target.substring(0, ci);
                try {
                    port = Integer.parseInt(target.substring(ci + 1));
                } catch (Throwable ignored) {
                    port = 443;
                }
            }
            // 吃掉剩余的头
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                // 不再往下看，隧道不关心 Host/UA
            }

            remote = connect(host, port);
            if (remote == null) {
                out.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".getBytes("UTF-8"));
                out.flush();
                client.close();
                return;
            }
            out.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes("UTF-8"));
            out.flush();

            client.setSoTimeout(0);
            pumpBoth(client, remote);
        } catch (Throwable ignored) {
        } finally {
            closeQuiet(client);
            closeQuiet(remote);
        }
    }

    /** 走映射表的真 IP，连上就返回；连不上换下一个 IP。不是 GitHub 家族的域就正常解析。 */
    private Socket connect(String host, int port) {
        String[] ips = HOST_IP.get(host.toLowerCase());
        if (ips == null) {
            try {
                Socket s = new Socket();
                s.connect(new InetSocketAddress(host, port), 10000);
                return s;
            } catch (Throwable e) {
                return null;
            }
        }
        for (String ip : ips) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(ip, port), 4000);
                return s;
            } catch (Throwable e) {
                closeQuiet(s);
            }
        }
        return null;
    }

    private void pumpBoth(final Socket a, final Socket b) {
        Thread t1 = pump(a, b);
        Thread t2 = pump(b, a);
        try {
            t1.join();
            t2.join();
        } catch (InterruptedException ignored) {
        }
    }

    private Thread pump(final Socket from, final Socket to) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[16384];
                try {
                    InputStream in = from.getInputStream();
                    OutputStream out = to.getOutputStream();
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        out.flush();
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        to.shutdownOutput();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "gh-tunnel-pump");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
            if (b.length() > 4096) break;
        }
        if (c < 0 && b.length() == 0) return null;
        return b.toString();
    }

    private static void closeQuiet(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {
        }
    }
}
