package com.dsh.agzh;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SweepGradient;
import android.view.View;

/** 原版的彩色四角星（模型图标），缓存 Path 与 SweepGradient 避免每帧分配。 */
public class SparkView extends View {
    private static final int[] COLORS = {
            0xFF3B82F6, 0xFF35B5A8, 0xFFF2C94C, 0xFFC56BB0, 0xFF3B82F6
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean ready = false;

    public SparkView(Context c) {
        super(c);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            ready = false;
            return;
        }
        float s = Math.min(w, h) * 0.46f;
        float cx = w / 2f;
        float cy = h / 2f;
        path.reset();
        path.moveTo(cx, cy - s);
        path.quadTo(cx + s * 0.14f, cy - s * 0.14f, cx + s, cy);
        path.quadTo(cx + s * 0.14f, cy + s * 0.14f, cx, cy + s);
        path.quadTo(cx - s * 0.14f, cy + s * 0.14f, cx - s, cy);
        path.quadTo(cx - s * 0.14f, cy - s * 0.14f, cx, cy - s);
        path.close();
        paint.setShader(new SweepGradient(cx, cy, COLORS, null));
        ready = true;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!ready) return;
        c.drawPath(path, paint);
    }
}
