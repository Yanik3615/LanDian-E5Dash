package com.bw.cardashboard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.bw.cardashboard.ui.PedalBarView;
import com.bw.cardashboard.ui.PowerChartView;
import com.bw.cardashboard.ui.RoadKingFaceView;
import com.bw.cardashboard.ui.SpectrumCardView;
import com.bw.cardashboard.ui.SteeringWheelView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 「车辆看板」主界面（V2 实车全有效数据版，适配 1920x720 横屏）。
 */
public class MainActivity extends Activity implements BwCarClient.Listener {

    private static final int REQ_PERMISSIONS = 101;
    private static final int REQ_OVERLAY = 102;
    private static final String PREF_LAYOUT = "e5dash_layout";
    private static final String[] DEFAULT_SLOTS = {
            "steer", "speed", "spdWave", "hvWave", "energy", "env"
    };
    private static final String[] ALL_MODULES = {
            "steer", "speed", "spdWave", "spectrum", "hvWave", "energy", "env"
    };
    private static final String[] ALL_MODULE_NAMES = {
            "方向盘实时转角", "车速与挡位", "60s 车速波形", "天天动听音频频谱",
            "高压母线电压", "能源与双续航", "座舱空气与环境"
    };

    private BwCarClient carClient;
    private AudioSpectrumEngine spectrumEngine;
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.US);

    private TextView tvTopTelemetry, tvClock;
    private TextView tvGearBadge, tvSpeedBig, tvAvgConsumption, tvMaxSpeed;
    private PowerChartView powerChartView;
    private PowerChartView voltChartView;

    private TextView tvTotalRange, tvSocLabel, tvEvRange, tvFuelLabel, tvFuelRange;
    private PedalBarView barSoc, barFuel;

    private TextView tvVoltStatusBadge, tvHvVoltBig, tvHvRangeText;

    private SteeringWheelView steeringWheelView;
    private TextView tvSteerAngle, tvMaintKm;

    private TextView tvAirBadge, tvPm25In, tvPm25Out, tvOutsideTemp, tvSolar;

    private RoadKingFaceView roadKingFaceView;
    private TextView tvKingStatus, tvKingGValue;

    private SpectrumCardView spectrumCardView, fullscreenSpectrumView;
    private TextView tvSpectrumSource, tvSpectrumStyle;
    private View layoutSpectrumFullscreen;
    private TextView tvFsSpeedGear, tvFsSource, btnFsStyle;

    private LinearLayout leftCol, rightCol, layoutEditBar;
    private TextView btnEditLayout, btnToggleCenterMode;
    private final Map<String, View> moduleCards = new HashMap<>();
    private final String[] slotModules = new String[6];
    private final boolean[] slotHidden = new boolean[6];
    private boolean editMode = false;
    private boolean pureRingMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveFullscreen();
        setContentView(R.layout.activity_main);

        bindViews();
        loadLayoutPrefs();
        applySlotLayout();
        requestPermissionsIfNeeded();

        carClient = BwCarClient.getInstance(this);
        carClient.start();

        spectrumEngine = new AudioSpectrumEngine(this);
        spectrumEngine.setListener((bands, peaks, realAudio) -> {
            if (roadKingFaceView != null) {
                roadKingFaceView.setSpectrumBands(bands);
            }
            if (spectrumCardView != null) {
                spectrumCardView.updateSpectrum(bands, peaks);
            }
            if (fullscreenSpectrumView != null && layoutSpectrumFullscreen != null
                    && layoutSpectrumFullscreen.getVisibility() == View.VISIBLE) {
                fullscreenSpectrumView.updateSpectrum(bands, peaks);
            }
            String srcTxt = realAudio ? "♪ 实时音频" : "⚡ 驾驶律动";
            if (tvSpectrumSource != null) tvSpectrumSource.setText(srcTxt);
            if (tvFsSource != null) tvFsSource.setText(srcTxt);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersiveFullscreen();
        stopService(new Intent(this, FloatingService.class));
        carClient.addListener(this);
        if (spectrumEngine != null) {
            spectrumEngine.start();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        carClient.removeListener(this);
        carClient.getLogger().flush();
        if (spectrumEngine != null) {
            spectrumEngine.stop();
        }
    }

    private void applyImmersiveFullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void bindViews() {
        tvTopTelemetry = findViewById(R.id.tvTopTelemetry);
        tvClock = findViewById(R.id.tvClock);

        roadKingFaceView = findViewById(R.id.roadKingFaceView);
        tvKingStatus = findViewById(R.id.tvKingStatus);
        tvKingGValue = findViewById(R.id.tvKingGValue);

        findViewById(R.id.btnHistory).setOnClickListener(v ->
                HistoryDialog.show(this, carClient.getLogger()));
        findViewById(R.id.btnFloating).setOnClickListener(v -> switchToFloatingMode());

        tvGearBadge = findViewById(R.id.tvGearBadge);
        tvSpeedBig = findViewById(R.id.tvSpeedBig);
        tvAvgConsumption = findViewById(R.id.tvAvgConsumption);
        tvMaxSpeed = findViewById(R.id.tvMaxSpeed);
        tvMaxSpeed.setOnClickListener(v -> {
            carClient.resetSessionRecords();
            Toast.makeText(this, "本次极速与电压区间记录已清零", Toast.LENGTH_SHORT).show();
        });

        powerChartView = findViewById(R.id.powerChartView);
        powerChartView.setMode(PowerChartView.MODE_SPEED);
        voltChartView = findViewById(R.id.voltChartView);
        voltChartView.setMode(PowerChartView.MODE_VOLTAGE);

        tvTotalRange = findViewById(R.id.tvTotalRange);
        tvSocLabel = findViewById(R.id.tvSocLabel);
        tvEvRange = findViewById(R.id.tvEvRange);
        tvFuelLabel = findViewById(R.id.tvFuelLabel);
        tvFuelRange = findViewById(R.id.tvFuelRange);
        barSoc = findViewById(R.id.barSoc);
        barFuel = findViewById(R.id.barFuel);
        barSoc.setColors(Color.parseColor("#059669"), Color.parseColor("#10B981"));
        barFuel.setColors(Color.parseColor("#D97706"), Color.parseColor("#F59E0B"));

        tvVoltStatusBadge = findViewById(R.id.tvVoltStatusBadge);
        tvHvVoltBig = findViewById(R.id.tvHvVoltBig);
        tvHvRangeText = findViewById(R.id.tvHvRangeText);

        steeringWheelView = findViewById(R.id.steeringWheelView);
        tvSteerAngle = findViewById(R.id.tvSteerAngle);
        tvMaintKm = findViewById(R.id.tvMaintKm);

        tvAirBadge = findViewById(R.id.tvAirBadge);
        tvPm25In = findViewById(R.id.tvPm25In);
        tvPm25Out = findViewById(R.id.tvPm25Out);
        tvOutsideTemp = findViewById(R.id.tvOutsideTemp);
        tvSolar = findViewById(R.id.tvSolar);

        spectrumCardView = findViewById(R.id.spectrumCardView);
        fullscreenSpectrumView = findViewById(R.id.fullscreenSpectrumView);
        layoutSpectrumFullscreen = findViewById(R.id.layoutSpectrumFullscreen);
        tvFsSpeedGear = findViewById(R.id.tvFsSpeedGear);
        tvFsSource = findViewById(R.id.tvFsSource);
        btnFsStyle = findViewById(R.id.btnFsStyle);
        tvSpectrumSource = findViewById(R.id.tvSpectrumSource);
        tvSpectrumStyle = findViewById(R.id.tvSpectrumStyle);

        spectrumCardView.setOnClickListener(v -> {
            if (editMode) return;
            setSpectrumStyle(spectrumCardView.getStyleIdx() + 1);
        });
        tvSpectrumStyle.setOnClickListener(v -> {
            if (editMode) return;
            showSpectrumStylePicker();
        });
        findViewById(R.id.btnSpectrumFullscreen).setOnClickListener(v -> {
            if (editMode) return;
            layoutSpectrumFullscreen.setVisibility(View.VISIBLE);
        });
        findViewById(R.id.btnOpenFullscreenSpectrum).setOnClickListener(v -> {
            if (editMode) toggleEditMode();
            layoutSpectrumFullscreen.setVisibility(View.VISIBLE);
        });
        findViewById(R.id.btnExitFullscreen).setOnClickListener(v ->
                layoutSpectrumFullscreen.setVisibility(View.GONE));
        btnFsStyle.setOnClickListener(v -> showSpectrumStylePicker());
        fullscreenSpectrumView.setOnClickListener(v ->
                setSpectrumStyle(fullscreenSpectrumView.getStyleIdx() + 1));

        leftCol = findViewById(R.id.leftCol);
        rightCol = findViewById(R.id.rightCol);
        layoutEditBar = findViewById(R.id.layoutEditBar);
        btnEditLayout = findViewById(R.id.btnEditLayout);
        btnToggleCenterMode = findViewById(R.id.btnToggleCenterMode);

        moduleCards.put("steer", findViewById(R.id.cardSteer));
        moduleCards.put("speed", findViewById(R.id.cardSpeed));
        moduleCards.put("spdWave", findViewById(R.id.cardSpdWave));
        moduleCards.put("hvWave", findViewById(R.id.cardHvWave));
        moduleCards.put("energy", findViewById(R.id.cardEnergy));
        moduleCards.put("env", findViewById(R.id.cardEnv));
        moduleCards.put("spectrum", findViewById(R.id.cardSpectrum));

        btnEditLayout.setOnClickListener(v -> toggleEditMode());
        findViewById(R.id.btnDoneLayout).setOnClickListener(v -> toggleEditMode());
        findViewById(R.id.btnResetLayout).setOnClickListener(v -> resetLayoutToDefault());
        btnToggleCenterMode.setOnClickListener(v -> {
            pureRingMode = !pureRingMode;
            applyCenterMode();
            saveLayoutPrefs();
        });
    }

    private void toggleEditMode() {
        editMode = !editMode;
        layoutEditBar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        btnEditLayout.setText(editMode ? "完成" : "布局");
        btnEditLayout.setTextColor(editMode ? Color.parseColor("#F59E0B") : Color.parseColor("#F8FAFC"));
        applySlotLayout();
    }

    private void applyCenterMode() {
        roadKingFaceView.setPureRingMode(pureRingMode);
        btnToggleCenterMode.setText(pureRingMode ? "切回光影娃娃" : "切纯数据圆环");
    }

    private void loadLayoutPrefs() {
        SharedPreferences sp = getSharedPreferences(PREF_LAYOUT, MODE_PRIVATE);
        for (int i = 0; i < 6; i++) {
            slotModules[i] = sp.getString("slot_" + i, DEFAULT_SLOTS[i]);
            if (!moduleCards.containsKey(slotModules[i])) {
                slotModules[i] = DEFAULT_SLOTS[i];
            }
            slotHidden[i] = sp.getBoolean("hidden_" + i, false);
        }
        pureRingMode = sp.getBoolean("pureRing", false);
        setSpectrumStyle(sp.getInt("specStyle", 0));
        applyCenterMode();
    }

    private void setSpectrumStyle(int idx) {
        spectrumCardView.setStyleIdx(idx);
        fullscreenSpectrumView.setStyleIdx(idx);
        String label = spectrumCardView.getStyleLabel();
        tvSpectrumStyle.setText(label + " ▾");
        if (btnFsStyle != null) {
            btnFsStyle.setText("样式：" + label + " ▾");
        }
        getSharedPreferences(PREF_LAYOUT, MODE_PRIVATE).edit()
                .putInt("specStyle", spectrumCardView.getStyleIdx()).apply();
    }

    private void showSpectrumStylePicker() {
        new AlertDialog.Builder(this)
                .setTitle("选择音频频谱样式（7 种）")
                .setSingleChoiceItems(SpectrumCardView.STYLE_NAMES, spectrumCardView.getStyleIdx(),
                        (d, which) -> {
                            setSpectrumStyle(which);
                            d.dismiss();
                        })
                .show();
    }

    private void saveLayoutPrefs() {
        SharedPreferences.Editor ed = getSharedPreferences(PREF_LAYOUT, MODE_PRIVATE).edit();
        for (int i = 0; i < 6; i++) {
            ed.putString("slot_" + i, slotModules[i]);
            ed.putBoolean("hidden_" + i, slotHidden[i]);
        }
        ed.putBoolean("pureRing", pureRingMode);
        ed.apply();
    }

    private void resetLayoutToDefault() {
        for (int i = 0; i < 6; i++) {
            slotModules[i] = DEFAULT_SLOTS[i];
            slotHidden[i] = false;
        }
        pureRingMode = false;
        applyCenterMode();
        saveLayoutPrefs();
        applySlotLayout();
        Toast.makeText(this, "已恢复默认排版", Toast.LENGTH_SHORT).show();
    }

    private void applySlotLayout() {
        leftCol.removeAllViews();
        rightCol.removeAllViews();
        for (View card : moduleCards.values()) {
            if (card.getParent() instanceof LinearLayout) {
                ((LinearLayout) card.getParent()).removeView(card);
            }
            card.setVisibility(View.GONE);
            card.setOnLongClickListener(null);
            card.setOnDragListener(null);
        }

        int gapPx = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 8f, getResources().getDisplayMetrics());

        for (int i = 0; i < 6; i++) {
            final int slotIdx = i;
            String modKey = slotModules[i];
            View card = moduleCards.get(modKey);
            if (card == null) continue;

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            lp.bottomMargin = (i % 3 == 2) ? 0 : gapPx;
            card.setLayoutParams(lp);

            boolean hidden = slotHidden[i];
            card.setVisibility((hidden && !editMode) ? View.INVISIBLE : View.VISIBLE);
            card.setAlpha((hidden && editMode) ? 0.35f : 1.0f);

            if (editMode) {
                card.setOnLongClickListener(v -> {
                    v.startDrag(ClipData.newPlainText("slot", String.valueOf(slotIdx)),
                            new View.DragShadowBuilder(v), slotIdx, 0);
                    return true;
                });
                card.setOnDragListener((v, event) -> {
                    if (event.getAction() == DragEvent.ACTION_DROP) {
                        Object local = event.getLocalState();
                        if (local instanceof Integer) {
                            int from = (Integer) local;
                            if (from != slotIdx && from >= 0 && from < 6) {
                                String tmpM = slotModules[from];
                                boolean tmpH = slotHidden[from];
                                slotModules[from] = slotModules[slotIdx];
                                slotHidden[from] = slotHidden[slotIdx];
                                slotModules[slotIdx] = tmpM;
                                slotHidden[slotIdx] = tmpH;
                                saveLayoutPrefs();
                                applySlotLayout();
                            }
                        }
                    }
                    return true;
                });
                card.setOnClickListener(v -> showSlotEditDialog(slotIdx));
            } else {
                card.setOnClickListener(null);
            }

            (i < 3 ? leftCol : rightCol).addView(card);
        }
        // 恢复非编辑模式下特定子控件的点击事件
        if (!editMode) {
            tvMaxSpeed.setOnClickListener(v -> {
                carClient.resetSessionRecords();
                Toast.makeText(this, "本次极速与电压区间记录已清零", Toast.LENGTH_SHORT).show();
            });
            spectrumCardView.setOnClickListener(v -> setSpectrumStyle(spectrumCardView.getStyleIdx() + 1));
            tvSpectrumStyle.setOnClickListener(v -> showSpectrumStylePicker());
        }
    }

    private void showSlotEditDialog(final int slotIdx) {
        String[] items = new String[ALL_MODULE_NAMES.length + 1];
        items[0] = slotHidden[slotIdx] ? "显示此槽位卡片" : "隐藏此槽位卡片";
        for (int i = 0; i < ALL_MODULE_NAMES.length; i++) {
            items[i + 1] = "切换为: " + ALL_MODULE_NAMES[i];
        }
        new AlertDialog.Builder(this)
                .setTitle("调整槽位 #" + (slotIdx + 1))
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        slotHidden[slotIdx] = !slotHidden[slotIdx];
                    } else {
                        String targetMod = ALL_MODULES[which - 1];
                        // 若目标模块已在另一槽位，则互换
                        for (int k = 0; k < 6; k++) {
                            if (k != slotIdx && targetMod.equals(slotModules[k])) {
                                slotModules[k] = slotModules[slotIdx];
                                break;
                            }
                        }
                        slotModules[slotIdx] = targetMod;
                        slotHidden[slotIdx] = false;
                    }
                    saveLayoutPrefs();
                    applySlotLayout();
                })
                .show();
    }

    private void switchToFloatingMode() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请授予「车辆看板」悬浮窗权限", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_OVERLAY);
            return;
        }
        startForegroundService(new Intent(this, FloatingService.class));
        moveTaskToBack(true);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY && Settings.canDrawOverlays(this)) {
            startForegroundService(new Intent(this, FloatingService.class));
            moveTaskToBack(true);
        }
    }

    private void requestPermissionsIfNeeded() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            needed.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS && spectrumEngine != null) {
            spectrumEngine.rebindVisualizer();
        }
    }

    @Override
    public void onStateUpdated(VehicleState s) {
        String gearStr = VehicleState.formatGear(s.gear);
        int totalRange = Math.round(s.evRangeKm) + s.fuelRangeKm;

        tvClock.setText(clockFmt.format(new Date()));
        if (tvFsSpeedGear != null) {
            tvFsSpeedGear.setText(String.format(Locale.US, "%.1f km/h · %s 挡", s.speedKmh, gearStr));
        }
        tvTopTelemetry.setText(String.format(Locale.US,
                "车速 %.1f km/h  ·  挡位 %s  ·  SOC %.1f%%  ·  综合续航 %d km",
                s.speedKmh, gearStr, s.socPercent, totalRange));

        // 1. 车速与挡位
        tvGearBadge.setText("挡位 " + gearStr);
        tvSpeedBig.setText(String.format(Locale.US, "%.1f", s.speedKmh));
        tvMaxSpeed.setText(String.format(Locale.US, "本次最高: %.1f km/h", s.sessionMaxSpeedKmh));

        // 2. 60s 纯车速波形 + 60s 高压母线电压波形
        powerChartView.updateData(s.speedHistory, s.voltageHistory, s.historyCount);
        voltChartView.updateData(s.speedHistory, s.voltageHistory, s.historyCount);

        // 3. 能源与双续航
        tvTotalRange.setText(String.format(Locale.US, "综合续航 %d km", totalRange));
        tvSocLabel.setText(String.format(Locale.US, "电量 SOC %.1f%%", s.socPercent));
        tvEvRange.setText(String.format(Locale.US, "纯电 %.0f km", s.evRangeKm));
        barSoc.setProgress(s.socPercent);

        tvFuelLabel.setText(String.format(Locale.US, "剩余油量 %d%%", s.fuelPercent));
        tvFuelRange.setText(String.format(Locale.US, "油续航 %d km", s.fuelRangeKm));
        barFuel.setProgress(s.fuelPercent);

        // 4. 高压母线电压
        if (s.hvVoltageV > 50f) {
            tvHvVoltBig.setText(String.format(Locale.US, "%.0f", s.hvVoltageV));
            if (s.sessionMinHvV < 900f && s.sessionMaxHvV > 0f) {
                tvHvRangeText.setText(String.format(Locale.US,
                        "本次区间: %.0fV ~ %.0fV",
                        s.sessionMinHvV, s.sessionMaxHvV));
            }
            if (s.hvVoltageV < 310f) {
                tvVoltStatusBadge.setText("电压偏低");
                tvVoltStatusBadge.setTextColor(Color.parseColor("#F43F5E"));
            } else {
                tvVoltStatusBadge.setText("母线正常");
                tvVoltStatusBadge.setTextColor(Color.parseColor("#10B981"));
            }
        } else {
            tvHvVoltBig.setText("---");
        }

        // 5. 方向盘与行程/保养
        steeringWheelView.setAngleDeg(s.steeringAngleDeg);
        if (Math.abs(s.steeringAngleDeg) < 1.5f) {
            tvSteerAngle.setText("回正 0.0°");
        } else if (s.steeringAngleDeg < 0) {
            tvSteerAngle.setText(String.format(Locale.US, "左转 %.1f°", Math.abs(s.steeringAngleDeg)));
        } else {
            tvSteerAngle.setText(String.format(Locale.US, "右转 %.1f°", s.steeringAngleDeg));
        }
        tvMaintKm.setText(String.format(Locale.US, "保养余: %,d km", s.maintRemainKm));

        // 6. 座舱空气与外界环境（三格全部按数值直观变色）
        tvPm25In.setText(s.pm25Inside + " ug/m³");
        tvPm25Out.setText(s.pm25Outside + " ug/m³");
        if (s.pm25Inside <= 35) {
            tvAirBadge.setText("车内优");
            tvAirBadge.setTextColor(Color.parseColor("#10B981"));
            tvPm25In.setTextColor(Color.parseColor("#10B981"));
        } else if (s.pm25Inside <= 75) {
            tvAirBadge.setText("车内良");
            tvAirBadge.setTextColor(Color.parseColor("#22D3EE"));
            tvPm25In.setTextColor(Color.parseColor("#22D3EE"));
        } else {
            tvAirBadge.setText("建议净化");
            tvAirBadge.setTextColor(Color.parseColor("#F43F5E"));
            tvPm25In.setTextColor(Color.parseColor("#F43F5E"));
        }
        if (s.pm25Outside <= 35) {
            tvPm25Out.setTextColor(Color.parseColor("#10B981"));
        } else if (s.pm25Outside <= 75) {
            tvPm25Out.setTextColor(Color.parseColor("#22D3EE"));
        } else if (s.pm25Outside <= 150) {
            tvPm25Out.setTextColor(Color.parseColor("#F59E0B"));
        } else {
            tvPm25Out.setTextColor(Color.parseColor("#F43F5E"));
        }
        tvOutsideTemp.setText(String.format(Locale.US, "车外温度: %.1f℃", s.outsideTempC));
        tvSolar.setText(String.format(Locale.US, "%.1f W/m²", s.solarIntensity));
        if (s.solarIntensity < 150f) {
            tvSolar.setTextColor(Color.parseColor("#22D3EE"));
        } else if (s.solarIntensity < 500f) {
            tvSolar.setTextColor(Color.parseColor("#F59E0B"));
        } else {
            tvSolar.setTextColor(Color.parseColor("#F43F5E"));
        }

        // 7. 中央 C 位「公路之王」动态变脸 + 频谱引擎联动
        if (spectrumEngine != null) {
            spectrumEngine.updateVehicleDynamics(s.speedKmh, s.longitudinalG);
        }
        RoadKingFaceView.Mood mood = roadKingFaceView.updateVehicle(
                s.speedKmh, s.longitudinalG, s.steeringAngleDeg, s.gear);
        tvKingStatus.setText(mood.label);
        tvKingStatus.setTextColor(mood.color);
        tvKingGValue.setText(String.format(Locale.US, "推背 %+.2f G", s.longitudinalG));
        tvKingGValue.setTextColor(mood.color);
    }
}
