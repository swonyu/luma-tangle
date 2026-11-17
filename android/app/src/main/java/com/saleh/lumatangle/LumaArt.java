package com.saleh.lumatangle;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Resolution-independent, static artwork. No timer, bitmap enlargement or render loop. */
public final class LumaArt {
    public static final int NIGHT = Color.rgb(7, 19, 29);
    public static final int PANEL = Color.rgb(15, 37, 49);
    public static final int PANEL_LIGHT = Color.rgb(23, 48, 61);
    public static final int INK = Color.rgb(237, 247, 247);
    public static final int MUTED = Color.rgb(176, 199, 209);
    public static final int TEAL = Color.rgb(143, 239, 211);
    public static final int GOLD = Color.rgb(247, 211, 146);
    public static final int LAVENDER = Color.rgb(209, 185, 255);
    public static final int BORDER = Color.rgb(53, 82, 95);
    public static final int WARNING = Color.rgb(255, 211, 168);
    private LumaArt() { }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable panel(Context context, int fill, int stroke, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, radius));
        drawable.setStroke(dp(context, 1), stroke);
        return drawable;
    }

    public static GradientDrawable background() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {Color.rgb(13, 34, 46), NIGHT, Color.rgb(7, 23, 31)});
    }

    public static void star(Canvas canvas, Paint paint, float x, float y, float radius) {
        Path path = new Path();
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            float r = (i & 1) == 0 ? radius : radius * .43f;
            float px = x + (float) Math.cos(angle) * r;
            float py = y + (float) Math.sin(angle) * r;
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close();
        canvas.drawPath(path, paint);
    }

    /** Decorative home illustration, deliberately absent from the accessibility tree. */
    public static final class ConstellationView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path thread = new Path();
        public ConstellationView(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setFocusable(false);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float unit = Math.min(getWidth() / 6.6f, getHeight() / 3.1f);
            float left = (getWidth() - unit * 5.2f) / 2f;
            float top = (getHeight() - unit * 2.1f) / 2f;
            paint.setStyle(Paint.Style.FILL);
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 6; col++) {
                    paint.setColor(Color.rgb(22, 47, 59));
                    float x = left + col * unit;
                    float y = top + row * unit;
                    canvas.drawRoundRect(new RectF(x - unit * .27f, y - unit * .27f,
                            x + unit * .27f, y + unit * .27f), unit * .12f, unit * .12f, paint);
                }
            }
            thread.reset();
            thread.moveTo(left, top + 2 * unit);
            thread.lineTo(left + unit, top + 2 * unit);
            thread.quadTo(left + 1.2f * unit, top + 2 * unit,
                    left + 1.2f * unit, top + 1.8f * unit);
            thread.lineTo(left + 1.2f * unit, top + .2f * unit);
            thread.quadTo(left + 1.2f * unit, top, left + 1.4f * unit, top);
            thread.lineTo(left + 3.0f * unit, top);
            thread.quadTo(left + 3.2f * unit, top, left + 3.2f * unit, top + .2f * unit);
            thread.lineTo(left + 3.2f * unit, top + 1.8f * unit);
            thread.quadTo(left + 3.2f * unit, top + 2 * unit,
                    left + 3.4f * unit, top + 2 * unit);
            thread.lineTo(left + 5 * unit, top + 2 * unit);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.argb(27, 143, 239, 211));
            paint.setStrokeWidth(unit * .30f);
            canvas.drawPath(thread, paint);
            paint.setColor(TEAL);
            paint.setStrokeWidth(unit * .085f);
            canvas.drawPath(thread, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(TEAL);
            canvas.drawCircle(left, top + 2 * unit, unit * .15f, paint);
            paint.setColor(NIGHT);
            canvas.drawCircle(left + 5 * unit, top + 2 * unit, unit * .20f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(unit * .065f);
            paint.setColor(TEAL);
            canvas.drawCircle(left + 5 * unit, top + 2 * unit, unit * .20f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(GOLD);
            star(canvas, paint, left + 2.1f * unit, top, unit * .22f);
            star(canvas, paint, left + 4.2f * unit, top + 2 * unit, unit * .19f);
        }
    }
}
