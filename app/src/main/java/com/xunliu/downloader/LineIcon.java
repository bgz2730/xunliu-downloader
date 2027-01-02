package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * 2.30.439：24 单位视口描边线性图标（stroke 2、圆头圆角），路径照设计稿里的内联 SVG。
 * 目前给「切换账号」弹窗用：USERS / REFRESH / KEY / LOGOUT。
 */
final class LineIcon extends View {

    static final int USERS = 1;
    static final int REFRESH = 2;
    static final int KEY = 3;
    static final int LOGOUT = 4;
    static final int BOOK_PLUS = 5;
    static final int LOCK = 6;
    static final int TRASH = 7;
    static final int FOLDER = 8;
    static final int FILE = 9;

    private final int kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    LineIcon(Activity a, int kind, int color) {
        super(a);
        this.kind = kind;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h) / 24f;
        p.setStrokeWidth(2f * s);
        cv.save();
        cv.scale(s, s);
        path.reset();
        if (kind == USERS) {
            // M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2
            path.moveTo(16f, 21f);
            path.lineTo(16f, 19f);
            path.quadTo(16f, 15f, 12f, 15f);
            path.lineTo(6f, 15f);
            path.quadTo(2f, 15f, 2f, 19f);
            path.lineTo(2f, 21f);
            cv.drawPath(path, p);
            // circle cx=9 cy=7 r=4
            path.reset();
            path.addCircle(9f, 7f, 4f, Path.Direction.CW);
            cv.drawPath(path, p);
            // M22 21v-2a4 4 0 0 0-3-3.87
            path.reset();
            path.moveTo(22f, 21f);
            path.lineTo(22f, 19f);
            path.quadTo(22f, 16.2f, 19f, 15.13f);
            cv.drawPath(path, p);
            // M16 3.13a4 4 0 0 1 0 7.75
            path.reset();
            path.moveTo(16f, 3.13f);
            path.quadTo(19.8f, 5f, 16f, 10.88f);
            cv.drawPath(path, p);
        } else if (kind == REFRESH) {
            // M21 12a9 9 0 0 0-9-9 9.75 9.75 0 0 0-6.74 2.74L3 8
            path.moveTo(21f, 12f);
            path.cubicTo(21f, 7f, 17f, 3f, 12f, 3f);
            path.cubicTo(9.4f, 3f, 7f, 4.1f, 5.26f, 5.74f);
            path.lineTo(3f, 8f);
            cv.drawPath(path, p);
            // M3 3v5h5
            path.reset();
            path.moveTo(3f, 3f);
            path.lineTo(3f, 8f);
            path.lineTo(8f, 8f);
            cv.drawPath(path, p);
            // M3 12a9 9 0 0 0 9 9 9.75 9.75 0 0 0 6.74-2.74L21 16
            path.reset();
            path.moveTo(3f, 12f);
            path.cubicTo(3f, 17f, 7f, 21f, 12f, 21f);
            path.cubicTo(14.6f, 21f, 17f, 19.9f, 18.74f, 18.26f);
            path.lineTo(21f, 16f);
            cv.drawPath(path, p);
            // M16 16h5v5
            path.reset();
            path.moveTo(16f, 16f);
            path.lineTo(21f, 16f);
            path.lineTo(21f, 21f);
            cv.drawPath(path, p);
        } else if (kind == KEY) {
            // circle 7.5,15.5 r 5.5
            path.reset();
            path.addCircle(7.5f, 15.5f, 5.5f, Path.Direction.CW);
            cv.drawPath(path, p);
            // m21 2-9.6 9.6
            path.reset();
            path.moveTo(21f, 2f);
            path.lineTo(11.4f, 11.6f);
            cv.drawPath(path, p);
            // m15.5 7.5 3 3L22 7l-3-3
            path.reset();
            path.moveTo(15.5f, 7.5f);
            path.lineTo(18.5f, 10.5f);
            path.lineTo(22f, 7f);
            path.lineTo(19f, 4f);
            cv.drawPath(path, p);
        } else if (kind == LOGOUT) {
            // M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4
            path.moveTo(9f, 21f);
            path.lineTo(5f, 21f);
            path.quadTo(3f, 21f, 3f, 19f);
            path.lineTo(3f, 5f);
            path.quadTo(3f, 3f, 5f, 3f);
            path.lineTo(9f, 3f);
            cv.drawPath(path, p);
            // polyline 16 17 21 12 16 7
            path.reset();
            path.moveTo(16f, 17f);
            path.lineTo(21f, 12f);
            path.lineTo(16f, 7f);
            cv.drawPath(path, p);
            // line 21 12 9 12
            path.reset();
            path.moveTo(21f, 12f);
            path.lineTo(9f, 12f);
            cv.drawPath(path, p);
        } else if (kind == BOOK_PLUS) {
            // 书 + 加号（新建仓库稿：stroke 2.2）：
            // M4 19.5A2.5 2.5 0 0 1 6.5 17H20
            p.setStrokeWidth(2.2f * s);
            path.moveTo(4f, 19.5f);
            path.quadTo(4f, 17f, 6.5f, 17f);
            path.lineTo(20f, 17f);
            cv.drawPath(path, p);
            // M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z
            path.reset();
            path.moveTo(6.5f, 2f);
            path.lineTo(20f, 2f);
            path.lineTo(20f, 22f);
            path.lineTo(6.5f, 22f);
            path.quadTo(4f, 22f, 4f, 19.5f);
            path.lineTo(4f, 4.5f);
            path.quadTo(4f, 2f, 6.5f, 2f);
            path.close();
            cv.drawPath(path, p);
            // line 12 6 -> 12 12
            path.reset();
            path.moveTo(12f, 6f);
            path.lineTo(12f, 12f);
            cv.drawPath(path, p);
            // line 9 9 -> 15 9
            path.reset();
            path.moveTo(9f, 9f);
            path.lineTo(15f, 9f);
            cv.drawPath(path, p);
        } else if (kind == TRASH) {
            // M3 6h18 / M8 6V4h8v2 / M19 6l-1 14H6L5 6
            path.moveTo(3f, 6f);
            path.lineTo(21f, 6f);
            cv.drawPath(path, p);
            path.reset();
            path.moveTo(8f, 6f);
            path.lineTo(8f, 4f);
            path.lineTo(16f, 4f);
            path.lineTo(16f, 6f);
            cv.drawPath(path, p);
            path.reset();
            path.moveTo(19f, 6f);
            path.lineTo(18f, 20f);
            path.lineTo(6f, 20f);
            path.lineTo(5f, 6f);
            cv.drawPath(path, p);
        } else if (kind == FOLDER) {
            // 实心文件夹：M10 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-8l-2-2z
            p.setStyle(Paint.Style.FILL);
            path.moveTo(10f, 4f);
            path.lineTo(4f, 4f);
            path.quadTo(2f, 4f, 2f, 6f);
            path.lineTo(2f, 18f);
            path.quadTo(2f, 20f, 4f, 20f);
            path.lineTo(20f, 20f);
            path.quadTo(22f, 20f, 22f, 18f);
            path.lineTo(22f, 8f);
            path.quadTo(22f, 6f, 20f, 6f);
            path.lineTo(12f, 6f);
            path.lineTo(10f, 4f);
            path.close();
            cv.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
        } else if (kind == FILE) {
            // M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z + polyline 14 2 14 8 20 8
            path.moveTo(14f, 2f);
            path.lineTo(6f, 2f);
            path.quadTo(4f, 2f, 4f, 4f);
            path.lineTo(4f, 20f);
            path.quadTo(4f, 22f, 6f, 22f);
            path.lineTo(18f, 22f);
            path.quadTo(20f, 22f, 20f, 20f);
            path.lineTo(20f, 8f);
            path.close();
            cv.drawPath(path, p);
            path.reset();
            path.moveTo(14f, 2f);
            path.lineTo(14f, 8f);
            path.lineTo(20f, 8f);
            cv.drawPath(path, p);
        } else if (kind == LOCK) {
            // rect x4 y11 w16 h10 rx2
            path.reset();
            path.addRoundRect(4f, 11f, 20f, 21f, 2f, 2f, Path.Direction.CW);
            cv.drawPath(path, p);
            // M8 11V7a4 4 0 0 1 8 0v4
            path.reset();
            path.moveTo(8f, 11f);
            path.lineTo(8f, 7f);
            path.cubicTo(8f, 4.8f, 9.8f, 3f, 12f, 3f);
            path.cubicTo(14.2f, 3f, 16f, 4.8f, 16f, 7f);
            path.lineTo(16f, 11f);
            cv.drawPath(path, p);
        }
        cv.restore();
    }
}
