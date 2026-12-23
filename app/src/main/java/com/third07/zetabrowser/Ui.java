package com.third07.zetabrowser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colors, small view builders and icons drawn in code (no font or image files needed). */
final class Ui {
    static final int BG = Color.rgb(18, 20, 25);
    static final int SURFACE = Color.rgb(34, 38, 46);
    static final int FIELD = Color.rgb(44, 49, 59);
    static final int TEXT = Color.rgb(236, 238, 242);
    static final int MUTED = Color.rgb(148, 155, 168);
    static final int ACCENT = Color.rgb(86, 156, 255);
    static final int PRIVATE = Color.rgb(74, 48, 104);

    static final int BACK = 0, FORWARD = 1, HOME = 2, TABS = 3, MENU = 4,
            RELOAD = 5, STOP = 6, LOCK = 7, UP = 8, DOWN = 9;

    static int dp(Context c, float value) {
        return (int) (value * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    static GradientDrawable rounded(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static TextView text(Context c, String value, float size, int color) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    /** A tappable row with a title and an optional second line. */
    static LinearLayout row(Context c, String title, String subtitle) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        row.setMinimumHeight(dp(c, 50));
        TextView top = text(c, title, 16, TEXT);
        top.setSingleLine(true);
        row.addView(top);
        if (subtitle != null) {
            TextView bottom = text(c, subtitle, 12, MUTED);
            bottom.setSingleLine(true);
            row.addView(bottom);
        }
        pressable(c, row);
        return row;
    }

    static void pressable(Context c, android.view.View v) {
        TypedValue value = new TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        v.setBackgroundResource(value.resourceId);
        v.setClickable(true);
    }

    static ImageView iconButton(Context c, int icon, String description) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Icon(c, icon, TEXT));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(description);
        pressable(c, v);
        v.setFocusable(true);
        return v;
    }

    static final class Icon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int type;
        private final int size;
        private String label = "";

        Icon(Context c, int type, int color) {
            this.type = type;
            this.size = dp(c, type == LOCK ? 16 : 24);
            paint.setColor(color);
        }

        /** Text shown inside the tab counter. */
        void setLabel(String value) {
            label = value;
            invalidateSelf();
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }

        @Override public void draw(Canvas canvas) {
            canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path p = new Path();
            switch (type) {
                case BACK: p.moveTo(15, 5); p.lineTo(8, 12); p.lineTo(15, 19); break;
                case FORWARD: p.moveTo(9, 5); p.lineTo(16, 12); p.lineTo(9, 19); break;
                case UP: p.moveTo(5, 15); p.lineTo(12, 8); p.lineTo(19, 15); break;
                case DOWN: p.moveTo(5, 9); p.lineTo(12, 16); p.lineTo(19, 9); break;
                case HOME:
                    p.moveTo(3, 11); p.lineTo(12, 3.5f); p.lineTo(21, 11);
                    p.moveTo(5.5f, 10); p.lineTo(5.5f, 20); p.lineTo(18.5f, 20); p.lineTo(18.5f, 10);
                    break;
                case TABS:
                    canvas.drawRoundRect(new RectF(3, 3, 21, 21), 4, 4, paint);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setFakeBoldText(true);
                    paint.setTextSize(label.length() > 1 ? 9 : 11);
                    canvas.drawText(label, 12, label.length() > 1 ? 15.3f : 16, paint);
                    break;
                case MENU:
                    paint.setStyle(Paint.Style.FILL);
                    for (int y = 5; y <= 19; y += 7) canvas.drawCircle(12, y, 2, paint);
                    break;
                case RELOAD:
                    canvas.drawArc(new RectF(5, 5, 19, 19), 20, 300, false, paint);
                    p.moveTo(19.5f, 4); p.lineTo(19, 9.5f); p.lineTo(13.5f, 9);
                    break;
                case STOP: p.moveTo(6, 6); p.lineTo(18, 18); p.moveTo(18, 6); p.lineTo(6, 18); break;
                case LOCK:
                    canvas.drawArc(new RectF(7.5f, 3, 16.5f, 15), 180, 180, false, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRoundRect(new RectF(5, 10, 19, 21), 2, 2, paint);
                    break;
                default: break;
            }
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(p, paint);
            canvas.restore();
        }
    }
}
