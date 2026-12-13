package com.bw.cardashboard.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.bw.cardashboard.AudioSpectrumEngine;

/**
 * 精选 7 种高质感频谱样式（其中 4 种致敬 SPlayer-Dev/SPlayer-Next）：
 * 0: 经典青绿柱状 + 下落帽
 * 1: 烈焰红橙柱状 + 下落帽
 * 2: 复古车载 LED 点阵
 * 3: SPlayer 原味极简细柱
 * 4: SPlayer 反向山谷 (reverseSpectrum)
 * 5: SPlayer 鼓点呼吸背光
 * 6: SPlayer 水面半透明倒影
 */
public class SpectrumCardView extends View {

    public static final String[] STYLE_NAMES = {
            "经典青绿柱状 + 下落帽",
            "烈焰红橙柱状 + 下落帽",
            "复古车载 LED 点阵",
            "SPlayer 原味极简细柱",
            "SPlayer 反向山谷",
            "SPlayer 鼓点呼吸背光",
            "SPlayer 水面半透明倒影"
    };

    private int styleIdx = 0;
    private final float[] bands = new float[AudioSpectrumEngine.BAND_COUNT];
    private final float[] peaks = new float[AudioSpectrumEngine.BAND_COUNT];

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flamePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ledPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint finePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SpectrumCardView(Context context) {
        this(context, null);
    }

    public SpectrumCardView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SpectrumCardView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        peakPaint.setColor(0xFFF8FAFC);
        peakPaint.setStyle(Paint.Style.FILL);
        ledPaint.setStyle(Paint.Style.FILL);
        finePaint.setStyle(Paint.Style.FILL);
    }

    public void setStyleIdx(int idx) {
        this.styleIdx = ((idx % STYLE_NAMES.length) + STYLE_NAMES.length) % STYLE_NAMES.length;
        invalidate();
    }

    public int getStyleIdx() {
        return styleIdx;
    }

    public String getStyleLabel() {
        return STYLE_NAMES[styleIdx];
    }

    public void updateSpectrum(float[] bands, float[] peaks) {
        if (bands != null && peaks != null) {
            System.arraycopy(bands, 0, this.bands, 0, Math.min(bands.length, this.bands.length));
            System.arraycopy(peaks, 0, this.peaks, 0, Math.min(peaks.length, this.peaks.length));
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0 && w > 0) {
            barPaint.setShader(new LinearGradient(
                    0, h, 0, 0,
                    new int[]{0xFF0EA5E9, 0xFF22D3EE, 0xFF34D399},
                    new float[]{0f, 0.6f, 1f},
                    Shader.TileMode.CLAMP));
            flamePaint.setShader(new LinearGradient(
                    0, h, 0, 0,
                    new int[]{0xFFEF4444, 0xFFF59E0B, 0xFFFDE047},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        int n = bands.length;
        if (styleIdx == 0 || styleIdx == 1) {
            Paint p = (styleIdx == 0) ? barPaint : flamePaint;
            float gap = Math.max(2f, w * 0.008f);
            float bw = (w - gap * (n - 1)) / n;
            float usableH = h - 8f;
            for (int i = 0; i < n; i++) {
                float bh = Math.max(3f, bands[i] * usableH);
                float x = i * (bw + gap);
                canvas.drawRoundRect(x, h - bh, x + bw, h, 2f, 2f, p);
                float peakY = h - Math.max(bh + 3f, peaks[i] * usableH);
                canvas.drawRect(x, Math.max(0f, peakY - 2.5f), x + bw, Math.max(2.5f, peakY), peakPaint);
            }
            return;
        }

        if (styleIdx == 2) {
            int rows = Math.max(8, Math.min(18, h / 10));
            float gapX = Math.max(2f, w * 0.008f);
            float gapY = Math.max(2f, h * 0.015f);
            float bw = (w - gapX * (n - 1)) / n;
            float bh = (h - gapY * (rows - 1)) / rows;
            for (int i = 0; i < n; i++) {
                int lit = Math.max(1, Math.round(bands[i] * rows));
                int peakRow = Math.min(rows - 1, Math.round(peaks[i] * rows));
                float x = i * (bw + gapX);
                for (int r = 0; r < rows; r++) {
                    if (r < lit || r == peakRow) {
                        float ratio = (float) r / rows;
                        if (r == peakRow) ledPaint.setColor(0xFFF8FAFC);
                        else if (ratio > 0.78f) ledPaint.setColor(0xFFF43F5E);
                        else if (ratio > 0.50f) ledPaint.setColor(0xFFF59E0B);
                        else ledPaint.setColor(0xFF22D3EE);
                        float y = h - (r + 1) * bh - r * gapY;
                        canvas.drawRoundRect(x, y, x + bw, y + bh, 2f, 2f, ledPaint);
                    }
                }
            }
            return;
        }

        // 3~6: SPlayer-Next 风格高密度细柱（3px 间隙 + 邻域平滑 + 左右 14% 边缘渐隐）
        if (styleIdx == 5) {
            // 5: 鼓点低频呼吸背光 (BackgroundRender.vue 风格)
            float lowEnergy = (bands[0] + bands[1] + bands[2] + bands[3]) * 0.25f;
            int glowAlpha = Math.min(150, (int) (35 + lowEnergy * 115));
            glowPaint.setShader(new RadialGradient(
                    w * 0.5f, h * 0.65f, Math.max(w, h) * 0.55f,
                    new int[]{(glowAlpha << 24) | 0x22D3EE, 0x000F182B},
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, glowPaint);
        }

        float gap = 3f;
        float targetSlot = Math.max(5f, w / 96f);
        int numBars = Math.max(48, Math.min(120, (int) (w / targetSlot)));
        float bw = Math.max(2f, (w - gap * (numBars - 1)) / numBars);
        boolean isReverse = (styleIdx == 4);
        boolean isMirror = (styleIdx == 6);
        float baseY = isMirror ? h * 0.72f : h;
        float maxH = isMirror ? h * 0.66f : (h - 6f);

        int baseRgb = (styleIdx == 3) ? 0xEBF5FF
                : (styleIdx == 4) ? 0x38BDF8
                : (styleIdx == 5) ? 0xA5F3FC
                : 0x34D399;

        for (int i = 0; i < numBars; i++) {
            float norm = Math.abs((i - (numBars - 1) * 0.5f) / (numBars * 0.5f)); // 0=中心, 1=边缘
            float mapped = isReverse ? (1.0f - norm) : norm;
            int bin = Math.min(n - 1, (int) (mapped * (n - 1)));
            int lo = Math.max(0, bin - 1);
            int hi = Math.min(n - 1, bin + 1);
            float sum = 0f;
            for (int j = lo; j <= hi; j++) sum += bands[j];
            float v = sum / (hi - lo + 1);

            float edge = Math.min(1f, Math.min((float) i / (numBars * 0.14f),
                    (float) (numBars - 1 - i) / (numBars * 0.14f)));
            float bh = Math.max(2.5f, v * maxH * (0.16f + 0.84f * edge));
            float x = i * (bw + gap);
            int alpha = Math.min(255, (int) (45 + 205 * edge));

            finePaint.setColor((alpha << 24) | baseRgb);
            canvas.drawRoundRect(x, baseY - bh, x + bw, baseY, bw * 0.5f, bw * 0.5f, finePaint);

            if (isMirror) {
                int refAlpha = (int) (alpha * 0.28f);
                finePaint.setColor((refAlpha << 24) | baseRgb);
                canvas.drawRoundRect(x, baseY + 2f, x + bw, baseY + 2f + bh * 0.36f,
                        bw * 0.5f, bw * 0.5f, finePaint);
            }
        }
    }
}
