package mv.dierenplaatjes;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Idle animation while waiting for a scan: small cards drift from right to left showing their
 * back (the barcode side). In the middle a scan frame with a sweeping laser "scans" each card,
 * which then flips over to its front.
 */
public class CardParade extends View {

    private static final int THUMBNAIL_COUNT = 16;
    private static final float CARD_RATIO = 39.0f / 58.8f;
    private static final float SPEED_DP_PER_SECOND = 36f;
    private static final long LASER_PERIOD_MS = 1400;
    private static final long SPIN_LASER_PERIOD_MS = 350;
    private static final long SPIN_DURATION_MS = 2800;
    /** How many cards at least pass the scanner during a spin. */
    private static final int SPIN_MIN_CARDS = 24;

    private static final ExecutorService loader = Executors.newSingleThreadExecutor();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Bitmap> fronts = new ArrayList<>();
    private final Drawable back;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private final float density;

    private boolean running;
    private boolean loading;
    private long startTime;
    private long lastFrame;
    /** How far the row has moved, in pixels. */
    private float offset;
    private @Nullable ValueAnimator spin;

    public CardParade(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        back = ContextCompat.getDrawable(context, R.drawable.card_back);
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setStrokeWidth(3 * density);
        framePaint.setStrokeCap(Paint.Cap.ROUND);
        framePaint.setColor(Color.WHITE);
        laserPaint.setColor(Color.rgb(0xFF, 0x3B, 0x30));
        laserPaint.setStrokeWidth(2.5f * density);
        glowPaint.setColor(Color.argb(70, 0xFF, 0x3B, 0x30));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Starts or stops the animation; it only runs (and costs battery) while started. */
    public void setRunning(boolean run) {
        if (running == run) {
            return;
        }
        running = run;
        if (run) {
            if (startTime == 0) {
                startTime = SystemClock.uptimeMillis();
            }
            lastFrame = SystemClock.uptimeMillis();
            loadFrontsIfNeeded();
            postInvalidateOnAnimation();
        }
    }

    public boolean isSpinning() {
        return spin != null;
    }

    /**
     * Spins the row fast with every card face down, slowing down until one card stops in the
     * scanner. {@code onStopped} runs once it has stopped (not when the spin is cancelled).
     */
    public void spin(Runnable onStopped) {
        cancelSpin();
        setRunning(true);
        float cardWidth = cardWidth();
        float pitch = cardWidth * 1.45f;
        // A card is centred in the scanner when offset == index * pitch - pitch + cardWidth / 2 - width / 2.
        float fixed = -pitch + cardWidth / 2f - getWidth() / 2f;
        long index = (long) Math.ceil((offset + SPIN_MIN_CARDS * pitch - fixed) / pitch);
        float target = index * pitch + fixed;
        ValueAnimator animator = ValueAnimator.ofFloat(offset, target);
        animator.setDuration(SPIN_DURATION_MS);
        animator.setInterpolator(new DecelerateInterpolator(2.2f));
        animator.addUpdateListener(a -> {
            offset = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                spin = null;
                lastFrame = SystemClock.uptimeMillis();
                if (!cancelled) {
                    onStopped.run();
                }
            }
        });
        spin = animator;
        animator.start();
    }

    /** Stops a spin without playing its card. */
    public void cancelSpin() {
        if (spin != null) {
            spin.cancel();
        }
    }

    private float cardWidth() {
        return (getHeight() - getPaddingTop() - getPaddingBottom()) * CARD_RATIO;
    }

    private void loadFrontsIfNeeded() {
        if (!fronts.isEmpty() || loading) {
            return;
        }
        loading = true;
        Context context = getContext().getApplicationContext();
        loader.execute(() -> {
            List<Integer> numbers = new ArrayList<>();
            for (int i = 1; i <= CardImages.CARD_COUNT; i++) {
                numbers.add(i);
            }
            Collections.shuffle(numbers);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 4; // 480 px wide pictures become 120 px thumbnails
            List<Bitmap> loaded = new ArrayList<>();
            for (int number : numbers) {
                File file = CardImages.imageFor(context, number);
                Bitmap bitmap = file == null ? null : BitmapFactory.decodeFile(file.getPath(), options);
                if (bitmap != null) {
                    loaded.add(bitmap);
                    if (loaded.size() == THUMBNAIL_COUNT) {
                        break;
                    }
                }
            }
            mainHandler.post(() -> {
                fronts.addAll(loaded);
                loading = false;
                invalidate();
            });
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSpin();
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cardHeight = getHeight() - getPaddingTop() - getPaddingBottom();
        float cardWidth = cardWidth();
        float gap = cardWidth * 0.45f;
        float pitch = cardWidth + gap;
        float top = getPaddingTop();
        float centerX = getWidth() / 2f;
        long now = SystemClock.uptimeMillis();
        long elapsed = now - startTime;
        if (running && spin == null) {
            offset += (now - lastFrame) / 1000f * SPEED_DP_PER_SECOND * density;
        }
        lastFrame = now;
        float shift = offset;
        boolean spinning = spin != null;

        // Cards are numbered by how many pitches they have travelled; the flip happens in
        // a zone one card wide around the centre.
        int visible = (int) Math.ceil(getWidth() / pitch) + 2;
        long first = (long) Math.floor(shift / pitch);
        for (int k = 0; k < visible; k++) {
            long index = first + k;
            float left = index * pitch - shift - pitch; // start just off the left edge
            float cardCenter = left + cardWidth / 2f;
            // t: 0 while still right of the zone (back), 1 once past it (front)
            float t = clamp((centerX + cardWidth / 2f - cardCenter) / cardWidth, 0f, 1f);
            // While spinning every card stays face down: which one it will be is a surprise.
            boolean flips = !fronts.isEmpty() && !spinning;
            boolean showFront = flips && t >= 0.5f;
            float scaleX = flips ? Math.abs((float) Math.cos(Math.PI * t)) : 1f;
            scaleX = Math.max(scaleX, 0.02f);

            canvas.save();
            canvas.scale(scaleX, 1f, cardCenter, top + cardHeight / 2f);
            rect.set(left, top, left + cardWidth, top + cardHeight);
            if (showFront) {
                Bitmap bitmap = fronts.get((int) Math.floorMod(index, (long) fronts.size()));
                clip.reset();
                clip.addRoundRect(rect, cardWidth * 0.1f, cardWidth * 0.1f, Path.Direction.CW);
                canvas.clipPath(clip);
                canvas.drawBitmap(bitmap, null, rect, bitmapPaint);
            } else if (back != null) {
                back.setBounds(Math.round(rect.left), Math.round(rect.top),
                        Math.round(rect.right), Math.round(rect.bottom));
                back.draw(canvas);
            }
            canvas.restore();
        }

        drawScanner(canvas, centerX, top, cardWidth, cardHeight, elapsed,
                spinning ? SPIN_LASER_PERIOD_MS : LASER_PERIOD_MS);

        if (running) {
            postInvalidateOnAnimation();
        }
    }

    /** Corner brackets around the middle card slot, with a laser line sweeping up and down. */
    private void drawScanner(Canvas canvas, float centerX, float top, float cardWidth,
                             float cardHeight, long elapsed, long laserPeriod) {
        float pad = 6 * density;
        float l = centerX - cardWidth / 2f - pad;
        float r = centerX + cardWidth / 2f + pad;
        float t = top - pad / 2f;
        float b = top + cardHeight + pad / 2f;
        float arm = cardWidth * 0.28f;
        canvas.drawLine(l, t, l + arm, t, framePaint);
        canvas.drawLine(l, t, l, t + arm, framePaint);
        canvas.drawLine(r, t, r - arm, t, framePaint);
        canvas.drawLine(r, t, r, t + arm, framePaint);
        canvas.drawLine(l, b, l + arm, b, framePaint);
        canvas.drawLine(l, b, l, b - arm, framePaint);
        canvas.drawLine(r, b, r - arm, b, framePaint);
        canvas.drawLine(r, b, r, b - arm, framePaint);

        float phase = (elapsed % laserPeriod) / (float) laserPeriod;
        float sweep = (1f - (float) Math.cos(2 * Math.PI * phase)) / 2f; // smooth up and down
        float y = t + pad + sweep * (b - t - 2 * pad);
        canvas.drawRect(l + pad / 2f, y - 4 * density, r - pad / 2f, y + 4 * density, glowPaint);
        canvas.drawLine(l + pad / 2f, y, r - pad / 2f, y, laserPaint);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
