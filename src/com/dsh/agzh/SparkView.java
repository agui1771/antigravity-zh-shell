package com.dsh.agzh;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SweepGradient;
import android.view.View;

/** 原版的彩色四角星（模型图标）。 */
public class SparkView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public SparkView(Context c) { super(c); }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h) * 0.46f;
        float cx = w / 2f, cy = h / 2f;
        path.reset();
        path.moveTo(cx, cy - s);
        path.quadTo(cx + s * 0.14f, cy - s * 0.14f, cx + s, cy);
        path.quadTo(cx + s * 0.14f, cy + s * 0.14f, cx, cy + s);
        path.quadTo(cx - s * 0.14f, cy + s * 0.14f, cx - s, cy);
        path.quadTo(cx - s * 0.14f, cy - s * 0.14f, cx, cy - s);
        path.close();
        int[] colors = {0xFF3B82F6, 0xFF35B5A8, 0xFFF2C94C, 0xFFC56BB0, 0xFF3B82F6};
        paint.setShader(new SweepGradient(cx, cy, colors, null));
        c.drawPath(path, paint);
    }
}
