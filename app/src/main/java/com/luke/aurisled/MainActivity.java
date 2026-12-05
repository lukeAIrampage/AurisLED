package com.luke.aurisled;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements BleLed.Listener {

    private static final int REQ_PERMS = 1;
    private static final int[] DEFAULT_FAVORITES = {
            0xFF0000, 0xFF6A00, 0xFFFFFF, 0x00FF6A, 0x00C2FF, 0x2F4BFF, 0x9B30FF, 0xFF2A6D
    };

    private final List<Zone> zones = new ArrayList<>();
    private final List<Favorite> favorites = new ArrayList<>();
    private int selected = -1; // -1 = all

    private SharedPreferences prefs;
    private BleLed ble;
    private Backdrop backdrop;
    private CarView carView;
    private ZoneCards cards;
    private ColorWheel wheel;
    private BrightnessSlider slider;
    private FavoritesBar favBar;
    private TextView status;
    private GradientDrawable statusDot;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        // ---- Zones of the car: name, zone byte, parts of the drawing it lights.
        zones.add(new Zone("Deska + drzwi", Zone.DASH, CarView.PART_DASH, CarView.PART_DOORS));
        zones.add(new Zone("Nogi", Zone.FEET, CarView.PART_FEET));

        prefs = getSharedPreferences("state", MODE_PRIVATE);
        for (Zone z : zones) {
            z.color = prefs.getInt("c_" + z.code, 0xFFFFFF);
            z.brightness = prefs.getInt("b_" + z.code, 100);
        }
        loadFavorites();
        selected = prefs.getInt("selected", -1);
        if (selected >= zones.size()) selected = -1;

        ble = new BleLed(this, this);
        buildUi();
        refreshAll();
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        backdrop = new Backdrop(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(4));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        root.addView(row, new FrameLayout.LayoutParams(MATCH, MATCH));

        // ---- left: header, car, zone cards
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        row.addView(left, new LinearLayout.LayoutParams(0, MATCH, 0.40f));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), 0, dp(4), 0);
        left.addView(head, new LinearLayout.LayoutParams(MATCH, dp(30)));

        TextView brand = new TextView(this);
        brand.setText("Auris");
        brand.setTextColor(0xFFFFFFFF);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        brand.setTypeface(Fonts.semibold(this));
        head.addView(brand, new LinearLayout.LayoutParams(WRAP, WRAP));
        TextView brand2 = new TextView(this);
        brand2.setText("LED");
        brand2.setTextColor(0xFF8F99A6);
        brand2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        brand2.setTypeface(Fonts.regular(this));
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, WRAP, 1f);
        b2.leftMargin = dp(5);
        head.addView(brand2, b2);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        status.setTextColor(0xFFFFFFFF);
        status.setTypeface(Fonts.medium(this));
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(dp(8), dp(4), dp(10), dp(4));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(20));
        pill.setColor(0x0DFFFFFF);
        pill.setStroke(dp(1), 0x14FFFFFF);
        status.setBackground(pill);
        statusDot = new GradientDrawable();
        statusDot.setShape(GradientDrawable.OVAL);
        statusDot.setSize(dp(7), dp(7));
        statusDot.setColor(0xFFFFB020);
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(statusDot, null, null, null);
        status.setCompoundDrawablePadding(dp(6));
        status.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hasPermissions()) ble.reconnect();
                else askPermissions();
            }
        });
        head.addView(status, new LinearLayout.LayoutParams(WRAP, WRAP));

        carView = new CarView(this);
        carView.setZones(zones);
        carView.setListener(new CarView.Listener() {
            @Override
            public void onZoneTap(int zoneIndex) {
                select(zoneIndex);
            }
        });
        left.addView(carView, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        cards = new ZoneCards(this);
        cards.setZones(zones);
        cards.setListener(new ZoneCards.Listener() {
            @Override
            public void onSelect(int index) {
                select(index);
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(MATCH, dp(96));
        clp.leftMargin = -dp(20);  // the cards view has its own side padding for the glow
        clp.rightMargin = -dp(20);
        left.addView(cards, clp);

        // ---- right: wheel + favorites | brightness
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, MATCH, 0.60f);
        rlp.leftMargin = dp(14);
        row.addView(right, rlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        right.addView(col, new LinearLayout.LayoutParams(0, MATCH, 1f));

        wheel = new ColorWheel(this);
        wheel.setListener(new ColorWheel.Listener() {
            @Override
            public void onColor(int rgb, boolean done) {
                applyColor(rgb, done);
            }
        });
        col.addView(wheel, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        favBar = new FavoritesBar(this);
        favBar.setZones(zones);
        favBar.setColors(favorites);
        favBar.setListener(new FavoritesBar.Listener() {
            @Override
            public void onPick(Favorite f) {
                applyFavorite(f);
            }

            @Override
            public void onAdd() {
                if (favorites.size() >= FavoritesBar.MAX) return;
                favorites.add(captureFavorite());
                saveFavorites();
                favBar.invalidate();
                toast("Zapisano w ulubionych");
            }

            @Override
            public void onHold(int slot, float centerX) {
                showFavMenu(slot, centerX);
            }
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(MATCH, dp(96)); // same height as the zone cards row
        col.addView(favBar, flp);

        slider = new BrightnessSlider(this);
        slider.setListener(new BrightnessSlider.Listener() {
            @Override
            public void onBrightness(int percent, boolean done) {
                applyBrightness(percent, done);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(78), MATCH);
        slp.leftMargin = dp(12);
        right.addView(slider, slp);

        setContentView(root);
        onStatus(BleLed.OFF, "Uruchamiam…");
    }

    private void showFavMenu(final int slot, float centerX) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0xFF1D232B);
        bg.setStroke(dp(1), 0x1AFFFFFF);
        box.setBackground(bg);

        final PopupWindow pw = new PopupWindow(box, WRAP, WRAP, true);
        pw.setBackgroundDrawable(new ColorDrawable(0));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(12));

        TextView replace = menuButton("Zamień na obecny", 0xFFFFFFFF);
        replace.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                favorites.set(slot, captureFavorite());
                saveFavorites();
                favBar.invalidate();
                pw.dismiss();
                toast("Zamieniono");
            }
        });
        box.addView(replace);

        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int[] loc = new int[2];
        favBar.getLocationInWindow(loc);
        int x = loc[0] + Math.round(centerX) - box.getMeasuredWidth() / 2;
        int y = loc[1] - box.getMeasuredHeight() - dp(6);
        pw.showAtLocation(favBar, Gravity.NO_GRAVITY, Math.max(dp(4), x), y);
    }

    private TextView menuButton(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Fonts.medium(this));
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(0x12FFFFFF);
        t.setBackground(bg);
        return t;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // --------------------------------------------------------------- state

    private void select(int index) {
        if (index == selected) return;
        selected = index;
        prefs.edit().putInt("selected", selected).apply();
        Zone z = currentZone();
        // glide instead of snapping
        wheel.animateTo(z.color);
        slider.animateTo(z.brightness, z.color);
        carView.setSelected(selected);
        cards.setSelected(selected);
        backdrop.setColors(zones.get(0).color, zones.get(zones.size() - 1).color);
    }

    private Zone currentZone() {
        return zones.get(selected < 0 ? 0 : selected);
    }

    private List<Zone> targets() {
        List<Zone> list = new ArrayList<>();
        if (selected < 0) list.addAll(zones);
        else list.add(zones.get(selected));
        return list;
    }

    private void refreshAll() {
        Zone z = currentZone();
        wheel.setColor(z.color);
        refreshLive();
    }

    /** Everything that follows the colors and brightness, but not the wheel knob (it moves itself while dragging). */
    private void refreshLive() {
        Zone z = currentZone();
        slider.setValue(z.brightness);
        slider.setTint(z.color);
        carView.setSelected(selected);
        cards.setSelected(selected);
        backdrop.setColors(zones.get(0).color, zones.get(zones.size() - 1).color);
    }

    /**
     * The controller jumps back to 100 % brightness on every color command,
     * so the zone's own brightness is always sent right after the color.
     */
    private void sendColor(Zone z) {
        ble.send("c" + z.code, Led.color(z.color, z.code));
        ble.send("b" + z.code, Led.brightness(z.brightness, z.code));
    }

    private void applyColor(int rgb, boolean done) {
        SharedPreferences.Editor ed = done ? prefs.edit() : null;
        for (Zone z : targets()) {
            z.color = rgb;
            sendColor(z);
            if (ed != null) ed.putInt("c_" + z.code, rgb);
        }
        if (ed != null) ed.apply();
        refreshLive();
    }

    private void applyBrightness(int percent, boolean done) {
        SharedPreferences.Editor ed = done ? prefs.edit() : null;
        for (Zone z : targets()) {
            z.brightness = percent;
            ble.send("b" + z.code, Led.brightness(percent, z.code));
            if (ed != null) ed.putInt("b_" + z.code, percent);
        }
        if (ed != null) ed.apply();
        refreshLive();
    }

    /** What "+" / "replace" saves: one zone → that zone's color (N / D); all zones → one color or a scene. */
    private Favorite captureFavorite() {
        if (selected >= 0) {
            Zone z = zones.get(selected);
            return Favorite.zone(z.code, z.color);
        }
        boolean same = true;
        for (Zone z : zones) if (z.color != zones.get(0).color) same = false;
        if (same) return Favorite.generic(zones.get(0).color);
        int[] codes = new int[zones.size()], cols = new int[zones.size()];
        for (int i = 0; i < zones.size(); i++) {
            codes[i] = zones.get(i).code;
            cols[i] = zones.get(i).color;
        }
        return Favorite.scene(codes, cols);
    }

    private void applyFavorite(Favorite f) {
        // full dot = every zone; split dot = only the halves it has
        SharedPreferences.Editor ed = prefs.edit();
        for (Zone z : zones) {
            int col = f.type == Favorite.GENERIC ? f.color() : f.colorFor(z.code);
            if (col < 0) continue;
            z.color = col;
            sendColor(z);
            ed.putInt("c_" + z.code, col);
        }
        ed.apply();
        Zone z = currentZone();
        wheel.animateTo(z.color);
        slider.animateTo(z.brightness, z.color);
        carView.invalidate();
        cards.invalidate();
        backdrop.setColors(zones.get(0).color, zones.get(zones.size() - 1).color);
    }

    private void loadFavorites() {
        favorites.clear();
        String s = prefs.getString("favs2", null);
        if (s == null) {
            String old = prefs.getString("favs", null);
            if (old != null) {
                for (String part : old.split(",")) {
                    Favorite f = part.isEmpty() ? null : Favorite.decode(part);
                    if (f != null) favorites.add(f);
                }
            } else {
                for (int c : DEFAULT_FAVORITES) favorites.add(Favorite.generic(c));
            }
            fitFavorites();
            return;
        }
        for (String part : s.split("\\|")) {
            Favorite f = part.isEmpty() ? null : Favorite.decode(part);
            if (f != null) favorites.add(f);
        }
        fitFavorites();
    }

    /** Always exactly 8 favorite slots: trim extras, fill gaps with the built-in colors. */
    private void fitFavorites() {
        while (favorites.size() > FavoritesBar.MAX) favorites.remove(favorites.size() - 1);
        for (int i = favorites.size(); i < FavoritesBar.MAX; i++) favorites.add(Favorite.generic(DEFAULT_FAVORITES[i]));
    }

    private void saveFavorites() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < favorites.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(favorites.get(i).encode());
        }
        prefs.edit().putString("favs2", sb.toString()).apply();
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
                if (status == null) return;
                statusDot.setColor(dot);
                status.setText(text);
            }
        });
    }

    private String[] neededPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION};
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
        else onStatus(BleLed.OFF, "Dotknij, by włączyć Bluetooth");
    }
}
