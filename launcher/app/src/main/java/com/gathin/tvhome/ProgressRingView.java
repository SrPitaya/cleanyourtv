package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * Lightweight circular progress ring drawn around the album art thumbnail
 * inside the compact Now Playing pill.
 */
final class ProgressRingView extends View {
    private static final int COLOR_TRACK = 0x2EFFFFFF;
    private static final int COLOR_PLAYING = 0xFFFFFFFF;
    private static final int COLOR_PAUSED = 0x59FFFFFF;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private float progress = 0f;
    private boolean playing = false;
    private float strokePx;

    public ProgressRingView(Context context) {
        this(context, null);
    }

    public ProgressRingView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ProgressRingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        strokePx = 2.2f * context.getResources().getDisplayMetrics().density;

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokePx);
        trackPaint.setColor(COLOR_TRACK);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(strokePx);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(COLOR_PAUSED);
    }

    public void setProgress(float fraction, boolean isPlaying) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        if (clamped == progress && isPlaying == playing) return;
        progress = clamped;
        playing = isPlaying;
        arcPaint.setColor(playing ? COLOR_PLAYING : COLOR_PAUSED);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float half = strokePx / 2f;
        oval.set(half, half, getWidth() - half, getHeight() - half);
        canvas.drawOval(oval, trackPaint);
        if (progress > 0f) {
            canvas.drawArc(oval, -90f, 360f * progress, false, arcPaint);
        }
    }
}
