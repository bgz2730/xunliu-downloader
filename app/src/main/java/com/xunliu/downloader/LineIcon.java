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
        }
        cv.restore();
    }
}
