package com.xunliu.downloader;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** 精简 QR 编码器：二进制模式 + 纠错 L + 版本 1~5（文本上限 106 字节）。 */
public final class QrCode {
    static final int[] CAP = {17, 32, 53, 78, 106};   // 文本容量（字节）
    static final int[] DAT = {19, 34, 55, 80, 108};   // 数据码字数
    static final int[] ECC = {7, 10, 15, 20, 26};
    static final int[] EXP = new int[512];
    static final int[] LOG = new int[256];
    static {
        int x = 1;
        for (int i = 0; i < 255; i++) { EXP[i] = x; LOG[x] = i; x <<= 1; if ((x & 0x100) != 0) x ^= 0x11D; }
        for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
    }
    static int mul(int a, int b) { return (a == 0 || b == 0) ? 0 : EXP[LOG[a] + LOG[b]]; }

    final int size; final boolean[][] m; final boolean[][] fn; final int version; final int mask;

    public QrCode(String text) { this(text.getBytes(StandardCharsets.UTF_8), -1); }
    public QrCode(byte[] data, int forceMask) {
        int ver = -1;
        for (int i = 0; i < 5; i++) if (data.length + 2 <= CAP[i]) { ver = i + 1; break; }
        if (ver < 0) throw new IllegalArgumentException("超过 106 字节");
        version = ver; size = 17 + 4 * ver;
        m = new boolean[size][size]; fn = new boolean[size][size];

        int dataCw = DAT[ver - 1], ecCw = ECC[ver - 1];
        int[] cw = encode(data, dataCw);
        int[] ec = rs(cw, ecCw);
        int[] all = new int[dataCw + ecCw];
        System.arraycopy(cw, 0, all, 0, dataCw);
        System.arraycopy(ec, 0, all, dataCw, ecCw);

        drawFunctionPatterns();
        drawData(all);
        int best = forceMask >= 0 ? forceMask : 0; int bestPen = Integer.MAX_VALUE;
        if (forceMask >= 0) { applyMask(best); }
        else {
            for (int k = 0; k < 8; k++) {
                applyMask(k); drawFormat(k);
                int p = penalty();
                if (p < bestPen) { bestPen = p; best = k; }
                applyMask(k);
            }
            applyMask(best);
        }
        mask = best;
        drawFormat(best);
    }

    static int[] encode(byte[] data, int dataCw) {
        int[] bits = new int[dataCw * 8]; int n = 0;
        for (int i = 3; i >= 0; i--) bits[n++] = (0b0100 >> i) & 1;
        for (int i = 7; i >= 0; i--) bits[n++] = (data.length >> i) & 1;
        for (byte b : data) for (int i = 7; i >= 0; i--) bits[n++] = (b >> i) & 1;
        int cap = dataCw * 8;
        for (int i = 0; i < 4 && n < cap; i++) bits[n++] = 0;
        while (n % 8 != 0) bits[n++] = 0;
        int[] cw = new int[dataCw]; int k = 0;
        for (int i = 0; i + 7 < n; i += 8) { int v = 0; for (int j = 0; j < 8; j++) v = (v << 1) | bits[i + j]; cw[k++] = v; }
        for (int pad = 0xEC; k < dataCw; pad ^= 0xEC ^ 0x11) cw[k++] = pad;
        return cw;
    }

    static int[] rs(int[] data, int n) {
        int[] g = new int[n]; g[n - 1] = 1;
        int root = 1;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) { g[j] = mul(g[j], root); if (j + 1 < n) g[j] ^= g[j + 1]; }
            root = mul(root, 2);
        }
        int[] res = new int[n];
        for (int d : data) {
            int factor = d ^ res[0];
            System.arraycopy(res, 1, res, 0, n - 1); res[n - 1] = 0;
            for (int i = 0; i < n; i++) res[i] ^= mul(g[i], factor);
        }
        return res;
    }

    void setFn(int r, int c, boolean v) { m[r][c] = v; fn[r][c] = true; }

    void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) { setFn(6, i, i % 2 == 0); setFn(i, 6, i % 2 == 0); }
        finder(3, 3); finder(3, size - 4); finder(size - 4, 3);
        int[] al = alignmentPos();
        for (int a : al) for (int b : al) {
            if (fn[a][b]) continue; align(a, b);
        }
        setFn(size - 8, 8, true);
        drawFormat(0);
    }

    int[] alignmentPos() {
        if (version == 1) return new int[0];
        return new int[]{6, size - 7};
    }

    void finder(int r, int c) {
        for (int dr = -4; dr <= 4; dr++) for (int dc = -4; dc <= 4; dc++) {
            int rr = r + dr, cc = c + dc;
            if (rr < 0 || rr >= size || cc < 0 || cc >= size) continue;
            int d = Math.max(Math.abs(dr), Math.abs(dc));
            setFn(rr, cc, d != 2 && d != 4);
        }
    }

    void align(int r, int c) {
        for (int dr = -2; dr <= 2; dr++) for (int dc = -2; dc <= 2; dc++) {
            int d = Math.max(Math.abs(dr), Math.abs(dc));
            setFn(r + dr, c + dc, d != 1);
        }
    }

    void drawFormat(int msk) {
        int data = (1 << 3) | msk;   // EC L = 01
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) setFn(i, 8, bit(bits, i));
        setFn(7, 8, bit(bits, 6)); setFn(8, 8, bit(bits, 7)); setFn(8, 7, bit(bits, 8));
        for (int i = 9; i < 15; i++) setFn(8, 14 - i, bit(bits, i));
        for (int i = 0; i < 8; i++) setFn(8, size - 1 - i, bit(bits, i));
        for (int i = 8; i < 15; i++) setFn(size - 15 + i, 8, bit(bits, i));
        setFn(size - 8, 8, true);
    }

    static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    void drawData(int[] cw) {
        int i = 0, total = cw.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int c = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int r = up ? size - 1 - vert : vert;
                    if (!fn[r][c] && i < total) {
                        m[r][c] = ((cw[i >>> 3] >>> (7 - (i & 7))) & 1) != 0;
                        i++;
                    }
                }
            }
        }
    }

    void applyMask(int msk) {
        for (int r = 0; r < size; r++) for (int c = 0; c < size; c++) {
            if (fn[r][c]) continue;
            boolean inv;
            switch (msk) {
                case 0: inv = (r + c) % 2 == 0; break;
                case 1: inv = r % 2 == 0; break;
                case 2: inv = c % 3 == 0; break;
                case 3: inv = (r + c) % 3 == 0; break;
                case 4: inv = (r / 2 + c / 3) % 2 == 0; break;
                case 5: inv = (r * c) % 2 + (r * c) % 3 == 0; break;
                case 6: inv = ((r * c) % 2 + (r * c) % 3) % 2 == 0; break;
                default: inv = ((r + c) % 2 + (r * c) % 3) % 2 == 0; break;
            }
            if (inv) m[r][c] = !m[r][c];
        }
    }

    int penalty() {
        int p = 0;
        for (int r = 0; r < size; r++) {
            int run = 1;
            for (int c = 1; c < size; c++) { if (m[r][c] == m[r][c - 1]) run++; else { if (run >= 5) p += 3 + run - 5; run = 1; } }
            if (run >= 5) p += 3 + run - 5;
        }
        for (int c = 0; c < size; c++) {
            int run = 1;
            for (int r = 1; r < size; r++) { if (m[r][c] == m[r - 1][c]) run++; else { if (run >= 5) p += 3 + run - 5; run = 1; } }
            if (run >= 5) p += 3 + run - 5;
        }
        for (int r = 0; r < size - 1; r++) for (int c = 0; c < size - 1; c++) {
            boolean v = m[r][c];
            if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) p += 3;
        }
        for (int r = 0; r < size; r++) for (int c = 0; c <= size - 11; c++) {
            if (pat(m, r, c, true)) p += 40;
            if (pat(m, r, c, false)) p += 40;
        }
        for (int c = 0; c < size; c++) for (int r = 0; r <= size - 11; r++) {
            if (patV(m, r, c, true)) p += 40;
            if (patV(m, r, c, false)) p += 40;
        }
        int dark = 0;
        for (int r = 0; r < size; r++) for (int c = 0; c < size; c++) if (m[r][c]) dark++;
        p += (Math.abs(dark * 100 / (size * size) - 50) / 5) * 10;
        return p;
    }

    static final boolean[] P1 = {true, false, true, true, true, false, true, false, false, false, false};
    static final boolean[] P2 = {false, false, false, false, true, false, true, true, true, false, true};
    static boolean pat(boolean[][] m, int r, int c, boolean first) {
        boolean[] t = first ? P1 : P2;
        for (int i = 0; i < 11; i++) if (m[r][c + i] != t[i]) return false;
        return true;
    }
    static boolean patV(boolean[][] m, int r, int c, boolean first) {
        boolean[] t = first ? P1 : P2;
        for (int i = 0; i < 11; i++) if (m[r + i][c] != t[i]) return false;
        return true;
    }
}
