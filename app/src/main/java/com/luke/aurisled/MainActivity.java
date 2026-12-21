package com.luke.aurisled;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Paint;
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
    private LightEngine engine;
    private EggView egg;
    private Backdrop backdrop;
    private FrameLayout bgHost;   // the cabin under the UI: the plain backdrop, and over it the MODERN liquid glass
    private ModernGlass glassGl;  // MODERN: background picture + glass pieces + zone labels (GLES 2)
    private ModeSwitch wmode;     // MODERN: COLOUR / WHITE
    private CarView carView;
    private ZoneCards cards;
    private ColorWheel wheel;
    private BrightnessSlider slider;
    private FavoritesBar favBar;
    private TextView status;
    private GlowDot statusDot;
    private FrameLayout root;
    private LinearLayout head, right;
    private FrameLayout wheelBox; // the wheel with the settings gear in its top-right corner
    private Settings.Gear gear;
    private Intro intro;
    private AurisPanel auris;     // AURIS skin: Bobas' own dashboard over everything
    private ImperialPanel imp;    // IMPERIAL TIE skin: the cockpit panel over everything
    private View blackout;        // IMPERIAL TIE always arrives out of black
    private Skin.Glass glass;     // CARBON: glass over the round car screen
    private boolean idle;         // intro over: skins put their finishing touches on
    private static boolean introPlayed = false; // once per app start (cold start)
    private boolean firstStart = true;

    private View[] uiParts() {
        return new View[]{bgHost, head, cards, right, wheelBox, favBar, slider};
    }

    /** Top-left of a view in the app's coordinates (layout only, no animation offsets). */
    private float[] posIn(View v) {
        float x = 0, y = 0;
        for (View e = v; e != null && e != root; e = e.getParent() instanceof View ? (View) e.getParent() : null) {
            x += e.getLeft();
            y += e.getTop();
        }
        return new float[]{x, y};
    }

    /** MODERN: the wheel's centre sits on the car's centre line; the status sits halfway between the car and the zones. */
    private void placeModern() {
        if (carView == null || carView.getWidth() == 0) return;
        android.graphics.RectF cr = new android.graphics.RectF();
        carView.getCarRect(cr);
        float[] cp = posIn(carView), wb = posIn(wheelBox), cd = posIn(cards);
        float carMid = cp[1] + cr.centerY();
        float ty = Skin.modern ? carMid - (wb[1] + wheelBox.getHeight() / 2f) : 0f;
        if (Math.abs(wheel.getTranslationY() - ty) > .5f) wheel.setTranslationY(ty);
        float mid = (cp[1] + cr.bottom + cd[1]) / 2f;
        status.setX(Math.round(cd[0] + cards.getWidth() / 2f - status.getWidth() / 2f));
        status.setY(Math.round(mid - status.getHeight() / 2f));
        status.setVisibility(Skin.modern ? View.VISIBLE : View.INVISIBLE);
        if (glassGl != null) glassGl.poke();
    }

    /** The status dot: a 7 px dot with a soft glow of its own colour (0 0 8px). */
    static final class GlowDot extends android.graphics.drawable.Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), g = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private int color = 0xFFFFB020;

        GlowDot(float density) {
            d = density;
        }

        void setColor(int c) {
            color = c;
            invalidateSelf();
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(7 * d);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(7 * d);
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), r = 3.5f * d;
            g.setColor(color);
            g.setShader(new android.graphics.RadialGradient(cx, cy, r + 8 * d, new int[]{color, color & 0x00FFFFFF},
                    new float[]{r / (r + 8 * d), 1f}, android.graphics.Shader.TileMode.CLAMP));
            g.setAlpha(150);
            c.drawCircle(cx, cy, r + 8 * d, g);
            p.setColor(color);
            c.drawCircle(cx, cy, r, p);
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (glassGl != null && Skin.modern) glassGl.peek(e);   // the glass lights up under the finger
        return super.dispatchTouchEvent(e);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        // ---- Zones of the car: name, zone byte, parts of the drawing it lights.
        zones.add(new Zone("Deska", Zone.DASH, CarView.PART_DASH, CarView.PART_DOORS));
        zones.add(new Zone("Nogi", Zone.FEET, CarView.PART_FEET));

        prefs = getSharedPreferences("state", MODE_PRIVATE);
        for (Zone z : zones) {
            z.color = prefs.getInt("c_" + z.code, 0xFFFFFF);
            z.brightness = prefs.getInt("b_" + z.code, 100);
        }
        prefs.edit().putInt("bg", Backdrop.REGULAR).apply();   // the app always starts in MODERN (pick another skin in the settings)
        // IMPERIAL TIE always starts with every zone pure red at full brightness
        int bgStart = prefs.getInt("bg", 0);
        if (bgStart == Backdrop.IMPERIAL || bgStart == 1 || bgStart == 3) {
            for (Zone z : zones) {
                z.color = 0xFF0000;
                z.brightness = 100;
            }
        }
        loadFavorites();
        Anim.on = true;   // UI animation is always on (the toggle is gone)
        selected = prefs.getInt("selected", -1);
        if (selected >= zones.size()) selected = -1;

        ble = new BleLed(this, this);
        engine = new LightEngine(ble);
        for (Zone z : zones) engine.init(z);
        if (bgStart == Backdrop.IMPERIAL || bgStart == 1 || bgStart == 3) engine.resendAll();   // make sure the red actually goes out once connected
        // CARBON (and the hidden SKÓRA) are retired: IMPERIAL TIE takes their place
        int bg0 = prefs.getInt("bg", Backdrop.REGULAR);
        if (bg0 == Backdrop.CARBON || bg0 == Backdrop.LEATHER) prefs.edit().putInt("bg", Backdrop.IMPERIAL).apply();
        Skin.carbon = Backdrop.carbonLook(prefs.getInt("bg", Backdrop.REGULAR));
        Skin.modern = prefs.getInt("bg", Backdrop.REGULAR) == Backdrop.REGULAR;
        buildUi();
        blackout = new View(this);
        blackout.setBackgroundColor(0xFF000000);
        blackout.setClickable(false);
        blackout.setVisibility(View.GONE);
        root.addView(blackout, new FrameLayout.LayoutParams(MATCH, MATCH));
        // the easter egg sits on top of everything
        egg = new EggView(this, new EggView.Host() {

            @Override
            public void onEggLeds(int dash, int feet, int flash) {
                engine.setTargetRgb(Zone.byCode(zones, Zone.DASH), dash);
                engine.setTargetRgb(Zone.byCode(zones, Zone.FEET), feet);
                engine.flash(Zone.DASH, flash);   // green shots on DESKA + DRZWI, sent as is
            }

            @Override
            public void onEggEnd() {
                engine.flash(Zone.DASH, -1);
                for (Zone z : zones) engine.setTarget(z);
            }
        });
        root.addView(egg, new FrameLayout.LayoutParams(MATCH, MATCH));
        refreshAll();

        // lock the car to the same size it has in the intro video's last frame
        root.post(new Runnable() {
            @Override
            public void run() {
                carView.setCarHeightPx(Intro.carHeight(root));
            }
        });
        if (!introPlayed) {
            introPlayed = true;
            if (backdrop.mode() == Backdrop.IMPERIAL) {
                // the Auris film belongs to the Auris skin; IMPERIAL TIE comes up out of black and powers up on its own
                imp.setVisibility(View.VISIBLE);
                imp.setAlpha(1f);
                blackout.setVisibility(View.VISIBLE);
                blackout.setAlpha(1f);
                imp.launch();   // dead panel, car LEDs off (red, waiting for the switches)
                root.postDelayed(() -> {
                    blackout.animate().alpha(0f).setStartDelay(0).setDuration(700).setInterpolator(SETTLE)
                            .withEndAction(() -> blackout.setVisibility(View.GONE)).start();
                }, 250);
            } else if (backdrop.mode() == Backdrop.AURIS) {
                // AURIS has its own top-down car: no Auris film handing a car over, it just comes up out of black
                blackout.setVisibility(View.VISIBLE);
                blackout.setAlpha(1f);
                root.postDelayed(() -> blackout.animate().alpha(0f).setStartDelay(0).setDuration(700).setInterpolator(SETTLE)
                        .withEndAction(() -> blackout.setVisibility(View.GONE)).start(), 250);
            } else {
                intro = new Intro(this, root, carView, uiParts());
                intro.start();
            }
        }
        waitForIdle();
        root.postDelayed(() -> Backdrop.preloadTiles(getResources()), 3000);   // the settings tiles, ready before the menu is opened
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        backdrop = new Backdrop(this);
        backdrop.setMode(prefs.getInt("bg", Backdrop.REGULAR), false);
        bgHost = new FrameLayout(this);
        bgHost.addView(backdrop, new FrameLayout.LayoutParams(MATCH, MATCH));
        glassGl = new ModernGlass(this);
        glassGl.setVisibility(Skin.modern ? View.VISIBLE : View.GONE);
        bgHost.addView(glassGl, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(bgHost, new FrameLayout.LayoutParams(MATCH, MATCH));

        // MODERN spacing system (as the preview): 20 px outer margin on every side, 12 px between every block
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(20), dp(20), dp(20), dp(20));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        root.addView(row, new FrameLayout.LayoutParams(MATCH, MATCH));

        // ---- left: header, car, zone cards
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        row.addView(left, new LinearLayout.LayoutParams(0, MATCH, 325.2f));   // 325.2 : 475.8 of the 853 px screen

        head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, 0);
        left.addView(head, new LinearLayout.LayoutParams(MATCH, dp(32)));

        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher); // the app icon, in front of the title
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(32), dp(32));
        llp.rightMargin = dp(10);
        head.setClipChildren(false);
        head.addView(logo, llp);

        TextView brand = new TextView(this);
        brand.setText("Auris");
        brand.setTextColor(0xFFFFFFFF);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        brand.setTypeface(Fonts.inter(this, 600, 19));
        brand.setLetterSpacing(-.024f);   // Apple's tracking for 19 px
        head.addView(brand, new LinearLayout.LayoutParams(WRAP, WRAP));
        TextView brand2 = new TextView(this);
        brand2.setText("LED");
        brand2.setTextColor(0x80FFFFFF);
        brand2.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        brand2.setTypeface(Fonts.inter(this, 400, 19));
        brand2.setLetterSpacing(-.024f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, WRAP, 1f);
        b2.leftMargin = dp(5);
        head.addView(brand2, b2);
        head.setOnLongClickListener(v -> {   // long-press the title: performance read-out on / off
            togglePerf();
            return true;
        });

        View.OnClickListener about = v -> showAbout();
        logo.setOnClickListener(about);
        brand.setOnClickListener(about);
        brand2.setOnClickListener(about);

        // MODERN: the status sits between the car and the zones (car + LEDs connected), placed after layout
        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        status.setTextColor(0x9EFFFFFF);
        status.setTypeface(Fonts.inter(this, 500, 13));
        status.setLetterSpacing(-.006f);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setIncludeFontPadding(false);
        status.setPadding(dp(10), dp(10), dp(10), dp(10)); // room for the dot's glow
        statusDot = new GlowDot(getResources().getDisplayMetrics().density);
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
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(MATCH, dp(66));
        clp.topMargin = dp(12);
        left.addView(cards, clp);

        // ---- right: wheel + favorites | brightness
        right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, MATCH, 475.8f);
        rlp.leftMargin = dp(12);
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
        wheelBox = new FrameLayout(this);
        wheelBox.addView(wheel, new FrameLayout.LayoutParams(MATCH, MATCH));
        gear = new Settings.Gear(this);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSettings();
            }
        });
        wheelBox.addView(gear, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP | Gravity.END));
        // MODERN: COLOUR / WHITE switch, same size and line as the gear, left-aligned with the presets
        wmode = new ModeSwitch(this);
        wmode.setListener(w -> {
            prefs.edit().putBoolean("pick_white", w).apply();
            wheel.setWhite(w, true);
            glassGl.poke();
        });
        wheelBox.addView(wmode, new FrameLayout.LayoutParams(dp(84), dp(44), Gravity.TOP | Gravity.START));
        prefs.edit().putBoolean("pick_white", false).apply();   // MODERN always starts on the colour wheel
        boolean pw = false;
        wmode.setWhite(pw);
        wheel.initWhite(pw);
        wheelBox.setClipChildren(false);
        col.addView(wheelBox, new LinearLayout.LayoutParams(MATCH, 0, 1f));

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
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(MATCH, dp(66)); // same height as the zone bar
        flp.topMargin = dp(12);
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
        right.setClipChildren(false);
        col.setClipChildren(false);

        // the status line rides over the left column (absolute, so the car's layout never moves)
        root.addView(status, new FrameLayout.LayoutParams(WRAP, WRAP));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeModern());
        root.getViewTreeObserver().addOnPreDrawListener(() -> {   // the status fades with the header
            if (status.getAlpha() != head.getAlpha()) status.setAlpha(head.getAlpha());
            return true;
        });
        glassGl.bind(root, cards, favBar, slider, wmode, gear, wheel, cards, carView);
        glassGl.glow(zones.get(0).color, zones.get(zones.size() - 1).color);

        // CARBON: glass over the round screen in the background (274,321 r171 px in the 1280x720 file = 182.7,180 dp here)
        glass = new Skin.Glass(this);
        glass.setAlpha(0f);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(Math.round(228 * getResources().getDisplayMetrics().density),
                Math.round(228 * getResources().getDisplayMetrics().density));
        glp.leftMargin = Math.round(68.7f * getResources().getDisplayMetrics().density);
        glp.topMargin = Math.round(66f * getResources().getDisplayMetrics().density);
        root.addView(glass, glp);

        auris = new AurisPanel(this, new AurisPanel.Host() {
            @Override
            public int selected() {
                return selected;
            }

            @Override
            public int zoneColor() {
                return currentZone().color;
            }

            @Override
            public int zoneBrightness() {
                return currentZone().brightness;
            }

            @Override
            public List<Favorite> favorites() {
                return favorites;
            }

            @Override
            public void onSelect(int index) {
                select(index);
            }

            @Override
            public void onColor(int rgb, boolean done) {
                applyColor(rgb, done);
                wheel.setColor(rgb);
            }

            @Override
            public void onBrightness(int percent, boolean done) {
                applyBrightness(percent, done);
            }

            @Override
            public void onPresetTap(int slot) {
                if (slot < 0 || slot >= favorites.size()) return;
                int col = favorites.get(slot).color(); // AURIS: a preset is just a colour, for the selected zone(s)
                SharedPreferences.Editor ed = prefs.edit();
                for (Zone z : targets()) {
                    z.color = col;
                    engine.setTarget(z);
                    ed.putInt("c_" + z.code, col);
                }
                ed.apply();
                wheel.setColor(currentZone().color);
                refreshLive();
            }

            @Override
            public void onPresetHold(int slot) {
                if (slot < 0 || slot >= favorites.size()) return;
                favorites.set(slot, Favorite.generic(currentZone().color));
                saveFavorites();
                favBar.invalidate();
                auris.invalidate();
                toast("Zapisano kolor");
            }

            @Override
            public void onGear() {
                openSettings();
            }

            @Override
            public void onEgg() {
                if (egg != null) {
                    egg.bringToFront();   // over everything, whatever was added or raised since
                    egg.play();
                }
            }
        });
        auris.setAlpha(0f);
        auris.setVisibility(backdrop.mode() == Backdrop.AURIS ? View.VISIBLE : View.GONE);
        root.addView(auris, new FrameLayout.LayoutParams(MATCH, MATCH));

        imp = new ImperialPanel(this, new ImperialPanel.Host() {
            @Override
            public int selected() {
                return selected;
            }

            @Override
            public int zoneColor() {
                return currentZone().color;
            }

            @Override
            public int zoneBrightness() {
                return currentZone().brightness;
            }

            @Override
            public void onSelect(int index) {
                select(index);
            }

            @Override
            public void onColor(int rgb, boolean done) {
                applyColor(rgb, done);
                wheel.setColor(rgb);
            }

            @Override
            public void onBrightness(int percent, boolean done) {
                applyBrightness(percent, done);
            }

            @Override
            public void onGear() {
                openSettings();
            }

            @Override
            public void onDoors(boolean green) {
                // FIRE: DESKA + DRZWI (the doors run off the dash output) flash pure green, then back to their colour
                engine.flash(Zone.DASH, green ? 0x00FF00 : -1);
            }

            @Override
            public void onEgg() {
                if (egg != null) {
                    egg.bringToFront();   // over everything, whatever was added or raised since
                    egg.play();
                }
            }

            @Override
            public void onTransmission(boolean on) {
                // the Emperor calls: the dash goes white, then both doors together (like the pad Vader kneels on); the feet stay red
                root.removeCallbacks(dashWhite);
                root.removeCallbacks(doorsWhite);
                if (on) {
                    root.postDelayed(dashWhite, 150);
                    root.postDelayed(doorsWhite, 650);
                } else {
                    holoDash = holoDoors = false;   // back to the zones' own colour and level
                    root.removeCallbacks(holoFlick);
                    holoF = 1;
                    for (Zone z : zones) engine.setTarget(z);
                    ble.send("doors", Led.color(dashRgb(), Zone.DOORS));
                }
            }

            @Override
            public void onPower(int index, boolean on) {
                // flip switches: the zone really goes dark / comes back (the doors go with the dash)
                Zone z = zones.get(index);
                engine.setPower(z.code, on);
                if (z.code == Zone.DASH) {
                    if (holoDoors && on) doorsWhite.run();
                    else ble.send("doors", Led.color(on ? dashRgb() : 0, Zone.DOORS));
                }
            }
        });
        imp.setAlpha(0f);
        imp.setVisibility(backdrop.mode() == Backdrop.IMPERIAL ? View.VISIBLE : View.GONE);
        root.addView(imp, new FrameLayout.LayoutParams(MATCH, MATCH));

        setContentView(root);
        immersive();
        onStatus(BleLed.OFF, "Uruchamiam…");
    }

    private void openSettings() {
        Settings.show(this, root, gear, backdrop.mode(), prefs.getBoolean("uianim", true), new Settings.Listener() {
            @Override
            public boolean onBackground(int mode) {
                if (mode == Backdrop.IMPERIAL && backdrop.mode() != Backdrop.IMPERIAL) {
                    // IMPERIAL TIE: every zone goes Imperial red
                    SharedPreferences.Editor ed = prefs.edit();
                    for (Zone z : zones) {
                        z.color = 0xFF0000;
                        z.brightness = 100;
                        engine.setTarget(z);
                        ed.putInt("c_" + z.code, z.color).putInt("b_" + z.code, 100);
                    }
                    ed.apply();
                    wheel.setColor(0xFF0000);
                    refreshLive();
                }
                if (mode == Backdrop.IMPERIAL && backdrop.mode() != Backdrop.IMPERIAL) {
                    // into IMPERIAL TIE: the menu and the UI fade to black together, switch, then up out of black
                    blackout.animate().cancel();
                    blackout.setAlpha(0f);
                    blackout.setVisibility(View.VISIBLE);
                    blackout.bringToFront();   // over the settings menu too
                    blackout.animate().alpha(1f).setStartDelay(0).setDuration(350).setInterpolator(SETTLE).withEndAction(() -> {
                        Settings.closeNow(root);
                        backdrop.setMode(mode, false);
                        prefs.edit().putInt("bg", mode).apply();
                        applySkin(false);
                        imp.setAlpha(1f);
                        imp.launch();
                        blackout.animate().alpha(0f).setStartDelay(150).setDuration(600).setInterpolator(SETTLE)
                                .withEndAction(() -> blackout.setVisibility(View.GONE)).start();
                    }).start();
                    return true;
                }
                backdrop.setMode(mode, true);
                prefs.edit().putInt("bg", mode).apply();
                applySkin(true);
                return false;
            }

            @Override
            public void onUiAnimation(boolean on) {
                prefs.edit().putBoolean("uianim", on).apply();
                Anim.on = on;
                cards.refreshAnim();
            }

            @Override
            public void onTest(int zone, int rgb) {
                // raw command straight to the controller, full brightness, no easing
                ble.send("test", Led.color(rgb, zone));
            }

            @Override
            public void onTestRestore() {
                engine.resendAll();
                // a tested door channel (0x20) gets the dash colour back too (the doors follow the dash)
                ble.send("test", Led.color(dashRgb(), Zone.DOORS));
            }
        });
    }

    /** The transmission's LED colour: the Emperor's own hologram blue (sampled from his video: hue ~212°, soft), at 60 % of the set level. */
    private static final int HOLO_LED = 0x8CC2FF;
    private static final float HOLO_LEVEL = .6f;
    /** While the Emperor talks the LEDs are his: the dash (and then the doors) stay blue whatever the strip does; feet stay red. */
    private boolean holoDash, holoDoors;

    /** The hologram's own brightness, frame by frame (18 fps, 0..255), measured from his video: the LEDs follow it, gently. */
    private static final short[] HOLO_ENV = {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,67,67,0,0,0,94,0,70,42,42,0,14,101,178,53,0,0,0,47,187,191,238,235,255,255,245,232,214,188,168,158,159,151,149,147,157,163,178,198,221,238,243,248,244,241,224,198,187,181,155,116,87,112,153,186,204,147,97,31,59,87,142,159,150,140,122,122,120,131,143,151,158,151,152,133,150,156,129,80,85,102,119,84,125,147,167,151,148,143,141,143,129,124,109,121,127,139,107,108,132,192,154,155,140,185,172,200,211,229,223,220,219,220,202,190,167,170,166,173,181,155,98,46,15,51,103,164,183,192,181,190,192,200,190,167,76,0,0,0,17,33,27,17,76,62,67,68,110,127,129,125,136,152,149,142,132,146,159,177,181,182,153,110,74,52,23,0,24,78,127,119,117,121,138,143,147,135,126,119,139,163,192,198,173,135,127,144,156,151,140,143,133,123,112,115,123,128,126,125,128,130,131,129,103,68,82,127,159,141,103,131,165,198,183,166,163,160,151,146,140,139,143,140,130,102,109,120,100,106,116,163,164,157,161,155,165,166,171,166,152,145,144,155,148,140,106,97,62,34,0,0,0,30,97,139,128,115,150,183,110,85,72,133,111,81,130,141,143,111,109,100,82,92,97,122,111,117,108,91,72,86,140,198,157,146,124,175,191,213,230,225,220,189,155,142,149,164,157,147,142,144,153,131,82,31,39,83,126,144,158,180,182,173,162,167,173,157,62,0,0,0,0,31,0,28,89,185,239,205,172,181,152,200,201,222,221,209,217,163,158,154,196,198,199,205,194,205,194,207,186,143,95,61,104,141,194,182,190,187,213,229,232,203,170,156,185,210,234,237,238,224,210,206,178,178,69,94,89,194,195,196,202,207,220,231,255,255,255,255,255,255,255,255,238,203,148,126,72,97,133,182,161,141,153,166,181,173,178,160,146,56,53,0,0,0,63,59,110,130,214,201,211,220,221,219,202,160,125,118,138,164,190,213,225,232,232,241,241,253,249,255,255,255,255,255,255,247,238,209,192,166,171,164,167,155,164,175,188,179,182,183,170,150,123,121,108,116,127,145,150,137,127,133,135,153,168,192,173,135,126,144,142,130,122,136,132,121,111,161,206,226,144,82,115,159,204,130,141,84,17,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0};
    private float holoF = 1;   // 0.78 .. 1: the gentle flicker on top of the 60 %
    private int lastDoors = -1;

    private int holoPercent(Zone z) {
        return Math.max(1, Math.round(z.brightness * HOLO_LEVEL * holoF));
    }

    private final Runnable holoFlick = new Runnable() {
        @Override
        public void run() {
            if (!holoDash) return;
            int pos = imp != null ? imp.holoPosMs() : -1;
            float f = 1;
            if (pos >= 0) {
                int i = Math.min(HOLO_ENV.length - 1, pos * 18 / 1000);
                f = HOLO_ENV[i] == 0 ? .9f : .78f + .22f * HOLO_ENV[i] / 255f;   // never full dark, never more than the 60 %
            }
            if (Math.abs(f - holoF) > .005f) {
                holoF = f;
                target(Zone.byCode(zones, Zone.DASH));
            }
            root.postDelayed(this, 55);
        }
    };

    /** Send a zone's target, respecting the transmission. */
    private void target(Zone z) {
        if (holoDash && z.code == Zone.DASH) engine.setTargetColorLevel(z, HOLO_LED, holoPercent(z));
        else if (holoDash && z.code == Zone.FEET) engine.setTargetColor(z, 0xFF0000);
        else engine.setTarget(z);
        if (holoDoors && z.code == Zone.DASH) doorsWhite.run();
    }

    private final Runnable dashWhite = () -> {
        holoDash = true;
        holoF = .9f;
        lastDoors = -1;
        root.removeCallbacks(holoFlick);
        root.post(holoFlick);
        target(Zone.byCode(zones, Zone.DASH));
        target(Zone.byCode(zones, Zone.FEET));
    };
    private final Runnable doorsWhite = () -> {
        holoDoors = true;
        Zone dash = Zone.byCode(zones, Zone.DASH);
        int k = engine.powered(Zone.DASH) ? holoPercent(dash) : 0;
        int c = HOLO_LED, rgb = ((c >> 16 & 255) * k / 100) << 16 | ((c >> 8 & 255) * k / 100) << 8 | (c & 255) * k / 100;
        if (rgb != lastDoors) {
            lastDoors = rgb;
            ble.send("doors", Led.color(rgb, Zone.DOORS));
        }
    };

    /** Full screen: the radio's status bar and navigation buttons go away (swipe from the edge brings them back for a moment). */
    @SuppressWarnings("deprecation")
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    /** The dash colour as sent to the LEDs (scaled by its brightness): the doors follow the dash. */
    private int dashRgb() {
        Zone dash = Zone.byCode(zones, Zone.DASH);
        int c = dash.color, k = engine.powered(Zone.DASH) ? dash.brightness : 0;
        return (((c >> 16 & 255) * k / 100) << 16) | (((c >> 8 & 255) * k / 100) << 8) | ((c & 255) * k / 100);
    }

    // ------------------------------------------------------------------ skins

    /** Wait for the intro to hand over, then let the skin finish its look (car into the screen, AURIS panel…). */
    private void waitForIdle() {
        root.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (intro != null && !intro.isDone()) {
                    root.postDelayed(this, 100);
                    return;
                }
                idle = true;
                applySkin(intro != null); // after the intro: a slow 1.2 s settle; no intro: just there
            }
        }, intro != null ? 100 : 0);
    }

    private static final android.view.animation.PathInterpolator SETTLE = new android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private void applySkin(boolean animate) {
        int m = backdrop.mode();
        // only IMPERIAL TIE has power switches: other skins always have every zone on
        for (int i = 0; i < zones.size(); i++) {
            boolean on = m != Backdrop.IMPERIAL || imp == null || imp.switchUp(i);
            if (engine.powered(zones.get(i).code) != on) {
                engine.setPower(zones.get(i).code, on);
                if (zones.get(i).code == Zone.DASH) ble.send("doors", Led.color(on ? dashRgb() : 0, Zone.DOORS));
            }
        }
        boolean wasModern = Skin.modern;
        Skin.modern = m == Backdrop.REGULAR;
        if (wasModern != Skin.modern) {
            glassGl.setVisibility(Skin.modern ? View.VISIBLE : View.GONE);
            wheel.refreshSkin();
            slider.invalidate();
            cards.setSelectedNow(selected);
            favBar.invalidate();
            gear.invalidate();
        }
        wmode.setVisibility(Skin.modern ? View.VISIBLE : View.GONE);
        placeModern();
        if (Skin.modern) glassGl.run();
        boolean was = Skin.carbon;
        Skin.carbon = Backdrop.carbonLook(m);
        if (was != Skin.carbon) {
            wheel.refreshSkin();
            slider.invalidate();
            cards.invalidate();
            favBar.invalidate();
        }
        long ms = animate ? Anim.ms(1200) : 0;
        // CARBON: the car shrinks into the round screen
        boolean inScreen = Skin.carbon && idle;
        android.graphics.RectF cr = new android.graphics.RectF();
        carView.getCarRect(cr);
        float x = cr.centerX(), y = cr.centerY();
        for (View v = carView; v != null && v != root; v = (View) v.getParent()) {
            x += v.getLeft();
            y += v.getTop();
        }
        float dd = getResources().getDisplayMetrics().density;
        carView.setPivotX(cr.centerX());
        carView.setPivotY(cr.centerY());
        carView.animate().scaleX(inScreen ? .77f : 1f).scaleY(inScreen ? .77f : 1f)
                .translationX(inScreen ? 182.7f * dd - x : 0f).translationY(inScreen ? 180f * dd - y : 0f)
                .setStartDelay(0).setDuration(ms).setInterpolator(SETTLE).start();
        glass.animate().alpha(inScreen ? 1f : 0f).setStartDelay(0).setDuration(ms).setInterpolator(SETTLE).start();
        // AURIS: Bobas' dashboard fades in over everything
        if (m == Backdrop.AURIS) {
            auris.setVisibility(View.VISIBLE);
            auris.sync(false);
            if (idle) auris.animate().alpha(1f).setStartDelay(0).setDuration(ms).setInterpolator(SETTLE).start();
        } else if (auris.getVisibility() == View.VISIBLE) {
            auris.animate().alpha(0f).setStartDelay(0).setDuration(animate ? Anim.ms(500) : 0).setInterpolator(SETTLE)
                    .withEndAction(() -> auris.setVisibility(View.GONE)).start();
        }
        // IMPERIAL TIE: the cockpit panel fades in over everything
        if (m == Backdrop.IMPERIAL) {
            imp.setVisibility(View.VISIBLE);
            imp.sync();
            if (idle) imp.animate().alpha(1f).setStartDelay(0).setDuration(ms).setInterpolator(SETTLE).start();
        } else if (imp.getVisibility() == View.VISIBLE) {
            imp.animate().alpha(0f).setStartDelay(0).setDuration(animate ? Anim.ms(500) : 0).setInterpolator(SETTLE)
                    .withEndAction(() -> imp.setVisibility(View.GONE)).start();
        }
    }

    /** Tap the logo or the name: a small card with the copyright, styled like the other pop-ups. Tap anywhere to close. */
    private void showAbout() {
        final FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x99000000);
        dim.setAlpha(0f);
        dim.setClickable(true);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(40), dp(22), dp(40), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21B2027);
        bg.setCornerRadius(dp(20));
        bg.setStroke(Math.max(1, dp(1) / 2), 0x22FFFFFF);
        card.setBackground(bg);
        card.setElevation(dp(16));
        TextView name = new TextView(this);
        android.text.SpannableString ss = new android.text.SpannableString("Auris LED");
        ss.setSpan(new android.text.style.ForegroundColorSpan(0xFF8F99A6), 6, 9, 0);
        name.setText(ss);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        name.setTypeface(Fonts.semibold(this));
        card.addView(name);
        TextView copy = new TextView(this);
        copy.setText("\u00A9 2026 Bobas");
        copy.setTextColor(0xA0FFFFFF);
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        copy.setTypeface(Fonts.regular(this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(WRAP, WRAP);
        clp.topMargin = dp(6);
        card.addView(copy, clp);
        dim.addView(card, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(dim, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.animate().scaleX(1f).scaleY(1f).setDuration(Anim.ms(260)).start();
        dim.animate().alpha(1f).setDuration(Anim.ms(260)).start();
        dim.setOnClickListener(v -> dim.animate().alpha(0f).setDuration(Anim.ms(220)).withEndAction(() -> root.removeView(dim)).start());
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
                toast("Zapisano ulubione ustawienie");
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

    /** Centered message over a dimmed app, fading in and out (never covers a dot you just saved). */
    private void toast(String s) {
        final FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x80000000);
        dim.setAlpha(0f);
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        t.setTypeface(Fonts.medium(this));
        t.setPadding(dp(34), dp(18), dp(34), dp(18));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xF21B2027);
        bg.setCornerRadius(dp(22));
        bg.setStroke(Math.max(1, dp(1) / 2), 0x22FFFFFF);
        t.setBackground(bg);
        t.setElevation(dp(12));
        dim.addView(t, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(dim, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        t.setScaleX(0.96f);
        t.setScaleY(0.96f);
        t.animate().scaleX(1f).scaleY(1f).setDuration(Anim.ms(280)).start();
        dim.animate().alpha(1f).setDuration(Anim.ms(280)).withEndAction(() -> dim.animate().alpha(0f).setStartDelay(1000).setDuration(Anim.ms(380))
                .withEndAction(() -> root.removeView(dim)).start()).start();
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
        glassMirror();
        if (auris != null) auris.sync(true);
        if (imp != null) imp.sync();
    }

    /** MODERN: the glass follows the zone colours (glow) and redraws its labels. */
    private String bgSig;
    private TextView perf;
    private final Runnable perfTick = new Runnable() {
        @Override
        public void run() {
            if (perf == null || perf.getVisibility() != View.VISIBLE) return;
            perf.setText(String.format(java.util.Locale.US, "GL %.1f ms  ·  %.0f fps  ·  full %.0f%%", ModernGlass.statMs, ModernGlass.statFps, ModernGlass.statFull * 100));
            perf.postDelayed(this, 500);
        }
    };

    private void togglePerf() {
        if (perf == null) {
            perf = new TextView(this);
            perf.setTextColor(0xFFFFFFFF);
            perf.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            perf.setTypeface(android.graphics.Typeface.MONOSPACE);
            perf.setBackgroundColor(0xB0000000);
            perf.setPadding(dp(10), dp(5), dp(10), dp(5));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = dp(4);
            root.addView(perf, lp);
            perf.setVisibility(View.GONE);
        }
        boolean on = perf.getVisibility() != View.VISIBLE;
        perf.setVisibility(on ? View.VISIBLE : View.GONE);
        perf.bringToFront();
        if (on) perf.post(perfTick);
    }


    private void glassMirror() {
        if (cards != null) cards.invalidate();   // the selected icon shows the zone's current colour
        if (glassGl == null) return;
        glassGl.glow(zones.get(0).color, zones.get(zones.size() - 1).color);
        StringBuilder sb = new StringBuilder().append(selected);
        for (Zone z : zones) sb.append('|').append(z.color).append(':').append(z.brightness);
        String sig = sb.toString();
        if (bgSig != null && !sig.equals(bgSig) && Skin.modern) glassGl.wave();   // (off: ModernGlass.WAVE)
        bgSig = sig;
        glassGl.poke();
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
        carView.invalidate(); // brightness / colour changed: the lights in the drawing follow
        cards.setSelected(selected);
        backdrop.setColors(zones.get(0).color, zones.get(zones.size() - 1).color);
        glassMirror();
        if (auris != null) auris.sync(true);
        if (imp != null) imp.sync();
    }

    private void applyColor(int rgb, boolean done) {
        SharedPreferences.Editor ed = done ? prefs.edit() : null;
        for (Zone z : targets()) {
            z.color = rgb;
            target(z);
            if (ed != null) ed.putInt("c_" + z.code, rgb);
        }
        if (ed != null) ed.apply();
        refreshLive();
    }

    private void applyBrightness(int percent, boolean done) {
        SharedPreferences.Editor ed = done ? prefs.edit() : null;
        for (Zone z : targets()) {
            z.brightness = percent;
            target(z);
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
            target(z);
            ed.putInt("c_" + z.code, col);
        }
        ed.apply();
        // favourites: the knob lands at once (the LEDs do the fading)
        Zone z = currentZone();
        if (Skin.modern) wheel.animateTo(z.color);   // MODERN: the cursor glides to the new colour (like the LEDs fade)
        else wheel.setColor(z.color);
        slider.setTint(z.color);
        carView.invalidate();
        cards.invalidate();
        backdrop.setColors(zones.get(0).color, zones.get(zones.size() - 1).color);
        glassMirror();
        if (auris != null) auris.sync(true);
        if (imp != null) imp.sync();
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
                if (state == BleLed.READY && engine != null) engine.start();
                if (status == null) return;
                statusDot.setColor(dot);
                status.setText(text);
                if (auris != null) auris.setStatus(state == BleLed.READY,
                        state == BleLed.READY ? "connected" : state == BleLed.CONNECTING ? "connecting…" : "searching…");
                if (imp != null) imp.setStatus(state == BleLed.READY,
                        state == BleLed.READY ? "connected" : state == BleLed.CONNECTING ? "connecting" : "searching");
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
        // coming back to the front (no intro video): the UI arrives with the same wave
        if (!firstStart && intro == null) {
            UiWave.run(uiParts(), 0.7f, carView); // 30 % faster, car fades in too
            if (auris != null && backdrop.mode() == Backdrop.AURIS) { // AURIS: the dashboard comes back with one soft fade
                auris.setAlpha(0f);
                auris.animate().alpha(1f).setStartDelay(0).setDuration(900).setInterpolator(SETTLE).start();
            }
            if (imp != null && backdrop.mode() == Backdrop.IMPERIAL) {
                imp.setAlpha(0f);
                imp.animate().alpha(1f).setStartDelay(0).setDuration(900).setInterpolator(SETTLE).start();
            }
        }
        if (imp != null && imp.getVisibility() == View.VISIBLE) imp.audio(true);
        firstStart = false;
    }

    @Override
    protected void onStop() {
        if (intro != null) {
            intro.finish();
            intro = null;
        }
        if (imp != null) imp.audio(false);
        if (egg != null && egg.running()) egg.abort();
        // Let go of the lights so the phone app can still connect when we're not on screen.
        engine.stop();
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
