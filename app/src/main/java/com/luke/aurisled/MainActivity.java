package com.luke.aurisled;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements BleLed.Listener {

    private static final int REQ_PERMS = 1;
    private static final int[] DEFAULT_FAVORITES = {
            0xFF0000, 0xFF5000, 0xFFFFFF, 0x00FF00, 0x00E5FF, 0x0000FF, 0x8A00FF, 0xFF0080
    };

    private final List<Zone> zones = new ArrayList<>();
    private int selected = -1; // -1 = ALL
    private int[] favorites = new int[8];

    private SharedPreferences prefs;
    private BleLed ble;
    private CarView carView;
    private ColorWheel wheel;
    private BrightnessSlider slider;
    private FavoritesBar favBar;
    private TextView status;
    private final List<TextView> chips = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        // ---- Zones of the car. Zone byte -> what it lights up.
        zones.add(new Zone("FEET", 0x10, CarView.PART_FEET));
        zones.add(new Zone("DASH + DOORS", 0x40, CarView.PART_DASH, CarView.PART_DOORS));

        prefs = getSharedPreferences("state", MODE_PRIVATE);
        for (Zone z : zones) {
            z.color = prefs.getInt("c_" + z.code, 0xFFFFFF);
            z.brightness = prefs.getInt("b_" + z.code, 100);
        }
        for (int i = 0; i < favorites.length; i++) {
            favorites[i] = prefs.getInt("fav_" + i, DEFAULT_FAVORITES[i]);
        }
        selected = prefs.getInt("selected", -1);
        if (selected >= zones.size()) selected = -1;

        ble = new BleLed(this, this);
        buildUi();
        refreshSelection();
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(0xFF0B0E12);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));

        // left: car + zone buttons + status
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        root.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.40f));

        carView = new CarView(this);
        carView.setZones(zones);
        carView.setListener(new CarView.Listener() {
            @Override
            public void onZoneTap(int zoneIndex) {
                select(zoneIndex);
            }
        });
        left.addView(carView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        left.addView(chipRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(60)));
        for (int i = 0; i < zones.size(); i++) addChip(chipRow, zones.get(i).name, i);
        addChip(chipRow, "ALL", -1);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(6), 0, 0);
        status.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hasPermissions()) ble.reconnect();
                else askPermissions();
            }
        });
        left.addView(status, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        onStatus(BleLed.OFF, "Starting…");

        // right: wheel + favorites | brightness
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.60f);
        rlp.leftMargin = dp(12);
        root.addView(right, rlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        right.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        wheel = new ColorWheel(this);
        wheel.setListener(new ColorWheel.Listener() {
            @Override
            public void onColor(int rgb, boolean done) {
                applyColor(rgb, done);
            }
        });
        col.addView(wheel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        favBar = new FavoritesBar(this);
        favBar.setColors(favorites);
        favBar.setListener(new FavoritesBar.Listener() {
            @Override
            public void onPick(int rgb) {
                wheel.setColor(rgb);
                applyColor(rgb, true);
            }

            @Override
            public void onSave(int slot) {
                favorites[slot] = currentZone().color;
                prefs.edit().putInt("fav_" + slot, favorites[slot]).apply();
                favBar.invalidate();
                Toast.makeText(MainActivity.this, "Saved to favorites", Toast.LENGTH_SHORT).show();
            }
        });
        col.addView(favBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58)));

        slider = new BrightnessSlider(this);
        slider.setListener(new BrightnessSlider.Listener() {
            @Override
            public void onBrightness(int percent, boolean done) {
                applyBrightness(percent, done);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.MATCH_PARENT);
        slp.leftMargin = dp(12);
        right.addView(slider, slp);

        setContentView(root);
    }

    private void addChip(LinearLayout row, String label, final int index) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.WHITE);
        t.setMaxLines(2);
        t.setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP);
        t.setPadding(dp(6), dp(4), dp(6), dp(4));
        t.setTag(index);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(index);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.setMargins(dp(4), dp(6), dp(4), dp(2));
        row.addView(t, lp);
        chips.add(t);
    }

    private void select(int index) {
        selected = index;
        prefs.edit().putInt("selected", selected).apply();
        refreshSelection();
    }

    /** The zone whose values the controls show (first zone when ALL is selected). */
    private Zone currentZone() {
        return zones.get(selected < 0 ? 0 : selected);
    }

    private List<Zone> targets() {
        List<Zone> list = new ArrayList<>();
        if (selected < 0) list.addAll(zones);
        else list.add(zones.get(selected));
        return list;
    }

    private void refreshSelection() {
        Zone z = currentZone();
        wheel.setColor(z.color);
        slider.setValue(z.brightness);
        slider.setTint(z.color);
        carView.setSelected(selected);
        refreshChips();
    }

    private void refreshChips() {
        for (TextView t : chips) {
            int idx = (Integer) t.getTag();
            boolean on = idx == selected;
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(12));
            if (on) {
                bg.setColor(0xFF2A3340);
                bg.setStroke(dp(3), Color.WHITE);
            } else {
                bg.setColor(0xFF161B22);
                bg.setStroke(dp(1), 0xFF39424E);
            }
            t.setBackground(bg);
            t.setTextColor(on ? Color.WHITE : 0xFF9AA4B2);
        }
    }

    // --------------------------------------------------------------- actions

    private void applyColor(int rgb, boolean done) {
        SharedPreferences.Editor ed = done ? prefs.edit() : null;
        for (Zone z : targets()) {
            z.color = rgb;
            ble.send("c" + z.code, Led.color(rgb, z.code));
            if (ed != null) ed.putInt("c_" + z.code, rgb);
        }
        if (ed != null) ed.apply();
        slider.setTint(rgb);
        carView.invalidate();
    }

    private void applyBrightness(int percent, boolean done) {
        SharedPreferences.Editor ed = done ? prefs.edit() : null;
        for (Zone z : targets()) {
            z.brightness = percent;
            ble.send("b" + z.code, Led.brightness(percent, z.code));
            if (ed != null) ed.putInt("b_" + z.code, percent);
        }
        if (ed != null) ed.apply();
        carView.invalidate();
    }

    // ------------------------------------------------------- bluetooth + perms

    @Override
    public void onStatus(final int state, final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                int dot;
                switch (state) {
                    case BleLed.READY:
                        dot = 0xFF3DDC84;
                        break;
                    case BleLed.SEARCHING:
                    case BleLed.CONNECTING:
                        dot = 0xFFFFB020;
                        break;
                    default:
                        dot = 0xFFFF5252;
                }
                status.setText("●  " + text);
                status.setTextColor(dot);
            }
        });
    }

    private String[] neededPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private boolean hasPermissions() {
        for (String p : neededPermissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void askPermissions() {
        requestPermissions(neededPermissions(), REQ_PERMS);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (hasPermissions()) ble.start();
        else askPermissions();
    }

    @Override
    protected void onStop() {
        // Let go of the lights so the phone app can still connect when we're not on screen.
        ble.stop();
        super.onStop();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMS) return;
        if (hasPermissions()) ble.start();
        else onStatus(BleLed.OFF, "Bluetooth permission needed. Tap here.");
    }
}
