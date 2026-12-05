package com.luke.aurisled;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Finds the HRS-MBLEM controller, keeps the connection alive and sends commands.
 * Everything runs on the main thread.
 */
@SuppressLint("MissingPermission")
final class BleLed {

    interface Listener {
        void onStatus(int state, String text);
    }

    static final int OFF = 0, SEARCHING = 1, CONNECTING = 2, READY = 3;

    private static final String DEVICE_NAME = "HRS-MBLEM";
    /** Address of the user's controller, read from the radio log. Used if scanning finds nothing. */
    private static final String KNOWN_ADDRESS = "BE:16:2C:00:08:25";
    private final java.util.HashSet<String> seen = new java.util.HashSet<>();
    private boolean directTried;
    private static final UUID SERVICE = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb");
    private static final UUID WRITE = UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb");
    private static final long SEND_INTERVAL_MS = 15;

    private final Context ctx;
    private final Listener listener;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final BluetoothAdapter adapter;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic ch;
    private boolean scanning;
    private boolean running;
    private int state = OFF;

    /** Pending commands. A newer command with the same key replaces an unsent older one. */
    private final LinkedHashMap<String, byte[]> queue = new LinkedHashMap<>();

    BleLed(Context c, Listener l) {
        ctx = c.getApplicationContext();
        listener = l;
        prefs = ctx.getSharedPreferences("ble", Context.MODE_PRIVATE);
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();
    }

    void start() {
        if (running) return;
        running = true;
        h.post(pump);
        connectOrScan();
    }

    void stop() {
        running = false;
        h.removeCallbacksAndMessages(null);
        stopScan();
        closeGatt();
        setState(OFF, "Rozłączono");
    }

    void reconnect() {
        if (!running) return;
        h.removeCallbacks(retry);
        stopScan();
        closeGatt();
        connectOrScan();
    }

    boolean isReady() {
        return state == READY;
    }

    void send(String key, byte[] data) {
        queue.remove(key);
        queue.put(key, data);
    }

    // ---------------------------------------------------------------- sending

    private final Runnable pump = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (state == READY && gatt != null && ch != null && !queue.isEmpty()) {
                Iterator<Map.Entry<String, byte[]>> it = queue.entrySet().iterator();
                Map.Entry<String, byte[]> next = it.next();
                // Only drop it from the queue once Android accepted it; if the Bluetooth
                // stack was still busy, it stays and is retried on the next round.
                if (write(next.getValue())) it.remove();
            }
            h.postDelayed(this, SEND_INTERVAL_MS);
        }
    };

    @SuppressWarnings("deprecation")
    private boolean write(byte[] data) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return gatt.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == 0;
            } else {
                ch.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                ch.setValue(data);
                return gatt.writeCharacteristic(ch);
            }
        } catch (Exception e) {
            return true; // broken write: don't retry it forever
        }
    }

    // ------------------------------------------------------------- connecting

    private final Runnable retry = new Runnable() {
        @Override
        public void run() {
            connectOrScan();
        }
    };

    private void scheduleRetry(long ms) {
        h.removeCallbacks(retry);
        if (running) h.postDelayed(retry, ms);
    }

    private void connectOrScan() {
        if (!running) return;
        if (adapter == null) {
            setState(OFF, "Brak Bluetooth");
            return;
        }
        if (!adapter.isEnabled()) {
            setState(OFF, "Bluetooth wyłączony");
            scheduleRetry(3000);
            return;
        }
        startScan();
    }

    private void startScan() {
        BluetoothLeScanner s = adapter.getBluetoothLeScanner();
        if (s == null) {
            scheduleRetry(2000);
            return;
        }
        seen.clear();
        setState(SEARCHING, "Szukam świateł…");
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        try {
            s.startScan(null, settings, scanCb);
            scanning = true;
            h.postDelayed(scanTimeout, 12000);
        } catch (Exception e) {
            scheduleRetry(3000);
        }
    }

    private final Runnable scanTimeout = new Runnable() {
        @Override
        public void run() {
            stopScan();
            if (!directTried) {
                // Scanning found nothing: try the known address directly.
                directTried = true;
                String addr = prefs.getString("addr", KNOWN_ADDRESS);
                try {
                    connect(adapter.getRemoteDevice(addr));
                    return;
                } catch (Exception ignored) {
                }
            }
            directTried = false;
            setState(SEARCHING, "Nie widzę świateł (" + seen.size() + " urz.) – ponawiam…");
            scheduleRetry(2000);
        }
    };

    private void stopScan() {
        h.removeCallbacks(scanTimeout);
        if (!scanning) return;
        scanning = false;
        try {
            BluetoothLeScanner s = adapter.getBluetoothLeScanner();
            if (s != null) s.stopScan(scanCb);
        } catch (Exception ignored) {
        }
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            final BluetoothDevice d = result.getDevice();
            String name = result.getScanRecord() != null ? result.getScanRecord().getDeviceName() : null;
            if (name == null) {
                try {
                    name = d.getName();
                } catch (Exception ignored) {
                }
            }
            String saved = prefs.getString("addr", null);
            String addr = d.getAddress();
            if (seen.add(addr) && scanning) setState(SEARCHING, "Szukam świateł… (widzę " + seen.size() + " urz.)");
            boolean match = (name != null && (DEVICE_NAME.equals(name) || name.contains("MBLEM")))
                    || KNOWN_ADDRESS.equalsIgnoreCase(addr)
                    || (saved != null && saved.equals(addr));
            if (!match) return;
            h.post(new Runnable() {
                @Override
                public void run() {
                    if (!scanning) return;
                    stopScan();
                    connect(d);
                }
            });
        }
    };

    private void connect(BluetoothDevice d) {
        closeGatt();
        setState(CONNECTING, "Łączę…");
        gatt = d.connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE);
        h.postDelayed(connectTimeout, 15000);
    }

    private final Runnable connectTimeout = new Runnable() {
        @Override
        public void run() {
            if (state != READY) {
                closeGatt();
                scheduleRetry(1000);
            }
        }
    };

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(final BluetoothGatt g, final int status, final int newState) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    if (g != gatt) {
                        try {
                            g.close();
                        } catch (Exception ignored) {
                        }
                        return;
                    }
                    if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                        setState(CONNECTING, "Konfiguruję…");
                        h.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (gatt == g) g.discoverServices();
                            }
                        }, 300);
                    } else {
                        closeGatt();
                        setState(SEARCHING, "Łączę ponownie…");
                        scheduleRetry(1500);
                    }
                }
            });
        }

        @Override
        public void onServicesDiscovered(final BluetoothGatt g, int status) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    if (g != gatt) return;
                    BluetoothGattService s = g.getService(SERVICE);
                    BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(WRITE);
                    if (c == null) {
                        closeGatt();
                        setState(SEARCHING, "Inne urządzenie – ponawiam…");
                        scheduleRetry(2000);
                        return;
                    }
                    ch = c;
                    h.removeCallbacks(connectTimeout);
                    prefs.edit().putString("addr", g.getDevice().getAddress()).apply();
                    directTried = false;
                    setState(READY, "Połączono");
                }
            });
        }
    };

    private void closeGatt() {
        h.removeCallbacks(connectTimeout);
        ch = null;
        queue.clear();
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (Exception ignored) {
            }
            gatt = null;
        }
    }

    private void setState(int s, String text) {
        state = s;
        listener.onStatus(s, text);
    }
}
