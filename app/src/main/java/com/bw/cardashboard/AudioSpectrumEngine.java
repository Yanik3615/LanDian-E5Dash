package com.bw.cardashboard;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.Looper;

/**
 * 音频频谱采集引擎：
 * 优先通过 Visualizer(0) 采集系统混音实时 FFT；
 * 若当前静音或音源走硬件旁路无 FFT 能量（>1.5s 全零），平滑过渡为车速/G值律动模式。
 */
public final class AudioSpectrumEngine {

    public static final int BAND_COUNT = 28;
    private static final long AUDIO_TIMEOUT_MS = 1500L;

    public interface Listener {
        void onSpectrumUpdated(float[] bands, float[] peaks, boolean realAudio);
    }

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float[] bands = new float[BAND_COUNT];
    private final float[] peaks = new float[BAND_COUNT];
    private byte[] fftBuffer;

    private Visualizer visualizer;
    private Listener listener;
    private boolean running = false;
    private long lastRealAudioMs = 0L;
    private float speedKmh = 0f;
    private float accelG = 0f;
    private float rhythmPhase = 0f;

    private final Runnable frameRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            updateFrame();
            handler.postDelayed(this, 40L);
        }
    };

    public AudioSpectrumEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void updateVehicleDynamics(float speedKmh, float accelG) {
        this.speedKmh = speedKmh;
        this.accelG = accelG;
    }

    public void start() {
        if (running) return;
        running = true;
        initVisualizerIfPermitted();
        handler.removeCallbacks(frameRunnable);
        handler.post(frameRunnable);
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(frameRunnable);
        releaseVisualizer();
    }

    public void rebindVisualizer() {
        if (!running) return;
        releaseVisualizer();
        initVisualizerIfPermitted();
    }

    private void initVisualizerIfPermitted() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            visualizer = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.min(range[1], Math.max(range[0], 256));
            visualizer.setCaptureSize(size);
            fftBuffer = new byte[size];
            visualizer.setEnabled(true);
        } catch (Throwable ignored) {
            releaseVisualizer();
        }
    }

    private void releaseVisualizer() {
        if (visualizer != null) {
            try {
                visualizer.setEnabled(false);
            } catch (Throwable ignored) {
            }
            try {
                visualizer.release();
            } catch (Throwable ignored) {
            }
            visualizer = null;
        }
    }

    private void updateFrame() {
        long now = System.currentTimeMillis();
        boolean gotEnergy = false;
        float[] target = new float[BAND_COUNT];

        if (visualizer != null && fftBuffer != null) {
            try {
                int status = visualizer.getFft(fftBuffer);
                if (status == Visualizer.SUCCESS) {
                    int n = fftBuffer.length / 2;
                    float totalEnergy = 0f;
                    for (int b = 0; b < BAND_COUNT; b++) {
                        int kStart = Math.max(1, (int) Math.pow(n - 1, (double) b / BAND_COUNT));
                        int kEnd = Math.max(kStart + 1, (int) Math.pow(n - 1, (double) (b + 1) / BAND_COUNT));
                        kEnd = Math.min(n, kEnd);
                        float maxMag = 0f;
                        for (int k = kStart; k < kEnd; k++) {
                            float re = fftBuffer[2 * k];
                            float im = fftBuffer[2 * k + 1];
                            float mag = (float) Math.hypot(re, im);
                            if (mag > maxMag) maxMag = mag;
                        }
                        // 对数压缩映射，低频与高频视觉均衡
                        float norm = (float) (Math.log1p(maxMag * 0.45) / Math.log1p(55.0));
                        norm = Math.max(0f, Math.min(1f, norm));
                        target[b] = norm;
                        totalEnergy += norm;
                    }
                    if (totalEnergy > 0.35f) {
                        gotEnergy = true;
                        lastRealAudioMs = now;
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        boolean realAudio = gotEnergy || (now - lastRealAudioMs < AUDIO_TIMEOUT_MS);
        if (!realAudio) {
            // 驾驶律动兜底模式：根据车速与纵向 G 值生成流畅脉冲
            float energy = Math.min(1f, 0.22f + speedKmh / 140f + Math.abs(accelG) * 1.4f);
            rhythmPhase += 0.14f + Math.min(0.22f, speedKmh / 350f);
            if (rhythmPhase > 62.83f) rhythmPhase -= 62.83f;
            for (int b = 0; b < BAND_COUNT; b++) {
                double wave = Math.abs(Math.sin(rhythmPhase * 1.35 + b * 0.42)
                        * Math.cos(rhythmPhase * 0.65 - b * 0.19));
                target[b] = (float) Math.min(1.0, 0.10 + energy * 0.72 * wave);
            }
        }

        for (int b = 0; b < BAND_COUNT; b++) {
            float prev = bands[b];
            float next = target[b];
            // 参考 SPlayer-Next 的非对称响应：上行灵敏 (0.45)，下行柔顺 (0.84)
            bands[b] = (next > prev) ? (prev + (next - prev) * 0.45f) : (prev * 0.84f + next * 0.16f);
            if (bands[b] >= peaks[b]) {
                peaks[b] = bands[b];
            } else {
                peaks[b] = Math.max(bands[b], peaks[b] - 0.015f);
            }
        }

        if (listener != null) {
            listener.onSpectrumUpdated(bands, peaks, realAudio);
        }
    }
}
