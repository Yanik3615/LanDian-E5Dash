package com.bw.cardashboard.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.bw.cardashboard.R;

/**
 * 「公路之王」实时变脸主视觉：
 * 使用提取的 3 张真实表情贴图（平静 / 狂飙怒视 / 咬牙制动），
 * 叠加实时呼吸微动、转向倾角、狂飙脉冲与制动抖动效果。
 */
public class RoadKingFaceView extends View {

    public enum Mood {
        PARK("P挡摸鱼中", 0xFF64748B),
        CRUISE("稳健巡航", 0xFF22D3EE),
        BOOST("狂飙", 0xFFF59E0B),
        DRIFT("弯道进攻", 0xFF38BDF8),
        REGEN("滑行回充", 0xFF10B981),
        BRAKE("全力制动!", 0xFFF43F5E);

        public final String label;
        public final int color;

        Mood(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private Mood mood = Mood.PARK;
    private long lastMoodChangeMs = 0L;
    private float accelG = 0f;
    private float steerDeg = 0f;
    private int gear = 4;
    private float animPhase = 0f;
    private boolean attached = false;
    private boolean pureRingMode = false;
    private final float[] ringBands = new float[28];

    private Bitmap bmpCalm;
    private Bitmap bmpFierce;
    private Bitmap bmpStrain;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dstRect = new RectF();

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!attached) return;
            animPhase += 0.16f;
            if (animPhase > 62.83f) animPhase -= 62.83f;
            invalidate();
            postDelayed(this, 50);
        }
    };

    public RoadKingFaceView(Context context) {
        this(context, null);
    }

    public RoadKingFaceView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public RoadKingFaceView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        bmpCalm = BitmapFactory.decodeResource(context.getResources(), R.drawable.king_calm);
        bmpFierce = BitmapFactory.decodeResource(context.getResources(), R.drawable.king_fierce);
        bmpStrain = BitmapFactory.decodeResource(context.getResources(), R.drawable.king_strain);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        removeCallbacks(tickRunnable);
        post(tickRunnable);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(tickRunnable);
        super.onDetachedFromWindow();
    }

    public void setPureRingMode(boolean pureRingMode) {
        this.pureRingMode = pureRingMode;
        invalidate();
    }

    public boolean isPureRingMode() {
        return pureRingMode;
    }

    public void setSpectrumBands(float[] bands) {
        if (bands != null) {
            System.arraycopy(bands, 0, ringBands, 0, Math.min(bands.length, ringBands.length));
        }
    }

    public Mood updateVehicle(float speedKmh, float accelG, float steerDeg, int gear) {
        this.accelG = accelG;
        this.steerDeg = steerDeg;
        this.gear = gear;

        Mood next;
        if ((gear == 4 || gear == 1) && speedKmh < 1.5f) {
            next = Mood.PARK;
        } else if (accelG <= -0.15f) {
            next = Mood.BRAKE;
        } else if (accelG >= 0.10f || speedKmh >= 105f) {
            next = Mood.BOOST;
        } else if (Math.abs(steerDeg) >= 30f && speedKmh >= 15f) {
            next = Mood.DRIFT;
        } else if (accelG <= -0.04f && speedKmh >= 15f) {
            next = Mood.REGEN;
        } else {
            next = Mood.CRUISE;
        }

        long now = System.currentTimeMillis();
        if (next != mood) {
            // 刹车与驻车立即响应；其余状态至少保持 600ms 防抖
            if (next == Mood.BRAKE || next == Mood.PARK || (now - lastMoodChangeMs >= 600L)) {
                mood = next;
                lastMoodChangeMs = now;
            }
        }
        return mood;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.52f;
        float size = Math.min(w, h) * 0.72f;
        float r = size * 0.52f;

        // 1. 环境背光（Ambient Glow）随驾驶状态联动
        int glowCenter = (mood.color & 0x00FFFFFF) | 0x44000000;
        int glowMid = (mood.color & 0x00FFFFFF) | 0x12000000;
        glowPaint.setShader(new RadialGradient(
                cx, cy, r * 1.48f,
                new int[]{glowCenter, glowMid, 0x00000000},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r * 1.48f, glowPaint);

        // 2. 娃娃置于底层 / 纯数据圆环核心
        if (pureRingMode) {
            float avg = 0f;
            for (float b : ringBands) avg += b;
            avg /= Math.max(1, ringBands.length);

            float coreR = r * (0.26f + avg * 0.14f);
            glowPaint.setShader(new RadialGradient(
                    cx, cy, r * 0.78f,
                    new int[]{(mood.color & 0x00FFFFFF) | 0x88000000, (mood.color & 0x00FFFFFF) | 0x18000000, 0x00000000},
                    new float[]{0f, 0.50f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r * 0.78f, glowPaint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor((mood.color & 0x00FFFFFF) | 0xBB000000);
            canvas.drawCircle(cx, cy, coreR * 0.48f, paint);
        } else {
            Bitmap bmp;
            if (mood == Mood.BRAKE) {
                bmp = bmpStrain;
            } else if (mood == Mood.BOOST || mood == Mood.DRIFT) {
                bmp = bmpFierce;
            } else {
                bmp = bmpCalm;
            }
            if (bmp != null) {
                float bob = (float) Math.sin(animPhase) * (mood == Mood.BOOST ? 4.5f : 2.5f);
                float shakeX = (mood == Mood.BRAKE)
                        ? (float) Math.sin(animPhase * 4.5f) * 4.5f
                        : (mood == Mood.BOOST ? (float) Math.sin(animPhase * 3.5f) * 1.5f : 0f);
                float scale = (mood == Mood.BOOST) ? (1.03f + 0.02f * (float) Math.sin(animPhase * 2f)) : 1.0f;
                float tilt = Math.max(-12f, Math.min(12f, steerDeg * 0.25f));

                float drawW = size * scale;
                float drawH = drawW * ((float) bmp.getHeight() / Math.max(1f, (float) bmp.getWidth()));
                if (drawH > h * 0.82f) {
                    drawH = h * 0.82f;
                    drawW = drawH * ((float) bmp.getWidth() / Math.max(1f, (float) bmp.getHeight()));
                }

                canvas.save();
                canvas.translate(cx + shakeX, cy + bob);
                canvas.rotate(tilt);
                dstRect.set(-drawW * 0.5f, -drawH * 0.5f, drawW * 0.5f, drawH * 0.5f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                canvas.drawBitmap(bmp, null, dstRect, paint);
                canvas.restore();
            }
        }

        // 3. 外圈彩色渐变环形频谱置于上层（48 条，覆盖在娃娃边缘之上）
        float baseR = pureRingMode ? r * 0.96f : r * 1.06f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, r * 0.025f));
        paint.setColor((mood.color & 0x00FFFFFF) | 0x45000000);
        canvas.drawCircle(cx, cy, baseR, paint);

        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(2.6f, r * 0.036f));
        int ringBars = 48;
        int[] palette = (mood == Mood.BRAKE)
                ? new int[]{0xFFF43F5E, 0xFFFB7185, 0xFFF59E0B, 0xFFF43F5E}
                : new int[]{0xFF22D3EE, 0xFF34D399, 0xFFF59E0B, 0xFFA78BFA};
        for (int i = 0; i < ringBars; i++) {
            float v = ringBands[i % ringBands.length];
            double ang = (Math.PI * 2.0 * i / ringBars) - Math.PI * 0.5;
            float len = 4f + v * (r * 0.34f);
            int baseColor = palette[(i * palette.length) / ringBars];
            int alpha = Math.min(255, (int) (115 + v * 140));
            paint.setColor((baseColor & 0x00FFFFFF) | (alpha << 24));
            canvas.drawLine(
                    cx + (float) Math.cos(ang) * (baseR + 2f),
                    cy + (float) Math.sin(ang) * (baseR + 2f),
                    cx + (float) Math.cos(ang) * (baseR + 2f + len),
                    cy + (float) Math.sin(ang) * (baseR + 2f + len),
                    paint);
        }
    }
}
