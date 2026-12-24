package com.vibe.tvlauncher.preview;

import android.content.*;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

/**
 * App-local clock. Internet is only a way to calibrate its reference; time
 * advances on elapsedRealtime (including standby) and never on network ticks.
 * The anchor is persisted with the boot identity, not extrapolated across boots.
 */
final class OrbClock {
    private final Context context;
    private final SharedPreferences prefs;
    private final Runnable listener;
    private final String boot;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile OrbClockState anchor;
    private volatile boolean closed;
    private boolean registered, active, busy, pending;
    private long nextAttempt, lastAttempt = -60000;
    private int failures;
    private int revision;

    OrbClock(Context context, SharedPreferences prefs, Runnable listener) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        this.listener = listener;
        this.boot = bootIdentity();
        anchor = OrbClockState.restore(prefs.getString("orbClock.boot", ""), boot,
                prefs.getLong("orbClock.utc", 0), prefs.getLong("orbClock.elapsed", -1), SystemClock.elapsedRealtime());
        if (anchor == null) acceptWall();
    }

    private String bootIdentity() {
        if (Build.VERSION.SDK_INT >= 24) try {
            int count = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT);
            if (count >= 0) return "count:" + count;
        } catch (Exception ignored) {}
        // Older Android versions may expose the boot UUID instead.
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String id = r.readLine();
            if (id != null && id.matches("[0-9a-fA-F-]{36}")) return "id:" + id;
        } catch (Exception ignored) {}
        return "";
    }

    boolean hasReference() {
        OrbClockState a = anchor;
        return a != null && a.at(SystemClock.elapsedRealtime()) != 0;
    }
    long now() {
        OrbClockState a = anchor;
        long value = a == null ? 0 : a.at(SystemClock.elapsedRealtime());
        return value != 0 ? value : System.currentTimeMillis();
    }
    private void store(OrbClockState sample) {
        if (closed || sample == null || sample.at(SystemClock.elapsedRealtime()) == 0) return;
        anchor = sample;
        if (!boot.isEmpty()) prefs.edit().putString("orbClock.boot", boot)
                .putLong("orbClock.utc", sample.utc).putLong("orbClock.elapsed", sample.elapsed).apply();
    }
    private void acceptWall() {
        long utc = System.currentTimeMillis();
        if (OrbClockState.plausible(utc)) store(new OrbClockState(utc, SystemClock.elapsedRealtime()));
    }
    long manualSeed() {
        long value = hasReference() ? now() : prefs.getLong("orbClock.utc", 0);
        return OrbClockState.plausible(value) ? value : 1767225600000L;
    }
    void setManual(long utc) {
        if (!OrbClockState.plausible(utc)) return;
        revision++;
        store(new OrbClockState(utc, SystemClock.elapsedRealtime()));
        listener.run();
    }

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String action = i.getAction();
            if (Intent.ACTION_TIME_CHANGED.equals(action)) {
                // Accept device time if there was no reference, if the wall clock
                // agrees with ours, or if automatic system time is explicitly off.
                long wall = System.currentTimeMillis();
                if (!hasReference() || (OrbClockState.plausible(wall) && Math.abs(wall - now()) < 120000L)
                        || Settings.Global.getInt(context.getContentResolver(), Settings.Global.AUTO_TIME, 1) == 0) {
                    acceptWall();
                }
            }
            if (active) listener.run();
            request(true);
        }
    };

    void start() {
        if (closed) return;
        active = true;
        if (!registered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction(Intent.ACTION_DATE_CHANGED);
            try {
                // These are protected broadcasts sent by the Android system.
                if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(changes, filter, Context.RECEIVER_EXPORTED);
                else context.registerReceiver(changes, filter);
                registered = true;
            } catch (RuntimeException ignored) {}
        }
        if (!hasReference()) acceptWall();
        request(true);
    }
    void stop() {
        active = false;
        if (registered) {
            try { context.unregisterReceiver(changes); } catch (RuntimeException ignored) {}
            registered = false;
        }
    }
    void close() {
        stop();
        closed = true;
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
    }
    void refreshIfDue() {
        if (!hasReference()) acceptWall();
        request(false);
    }
    void request(boolean urgent) {
        if (closed || !active) return;
        long elapsed = SystemClock.elapsedRealtime();
        if (busy) { if (urgent) pending = true; return; }
        if (!urgent && elapsed < nextAttempt) return;
        if (elapsed - lastAttempt < 5000L) {
            if (urgent) {
                nextAttempt = Math.min(nextAttempt, lastAttempt + 5000L);
                main.postDelayed(() -> request(false), lastAttempt + 5000L - elapsed);
            }
            return;
        }
        lastAttempt = elapsed;
        busy = true;
        final int attemptRevision = revision;
        worker.execute(() -> {
            OrbClockState result = networkReference();
            main.post(() -> {
                if (closed) return;
                busy = false;
                if (attemptRevision == revision && result != null) {
                    store(result);
                    failures = 0;
                    nextAttempt = SystemClock.elapsedRealtime() + 3600000L;
                    android.util.Log.i("OrbClock", "Reference calibrated");
                    if (active) listener.run();
                } else {
                    failures = Math.min(failures + 1, 4);
                    nextAttempt = SystemClock.elapsedRealtime() + (30000L << failures);
                    if (active && !hasReference()) listener.run();
                }
                if (pending) {
                    pending = false;
                    // Reconnect may have arrived while an offline request was running.
                    nextAttempt = Math.min(nextAttempt, SystemClock.elapsedRealtime() + 5000L);
                    main.postDelayed(() -> request(false), 5000L);
                }
            });
        });
    }

    private OrbClockState networkReference() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                long utc = NetworkApi33.utc();
                if (OrbClockState.plausible(utc))
                    return new OrbClockState(utc, SystemClock.elapsedRealtime());
            } catch (Exception ignored) {}
        }
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo network = manager == null ? null : manager.getActiveNetworkInfo();
            if (network == null || !network.isConnected()) return null;
        } catch (RuntimeException ignored) {}
        // TLS verification remains enabled. HTTPS may fail when Android's clock
        // has reset to 1970, so a validated pair of SNTP replies is the fallback.
        OrbClockState https = httpsDate("https://www.google.com/generate_204");
        if (https != null) return https;
        if (closed || Thread.currentThread().isInterrupted()) return null;
        OrbClockState first = sntp("time.google.com");
        if (closed || Thread.currentThread().isInterrupted()) return null;
        OrbClockState second = sntp("time.cloudflare.com");
        if (first == null || second == null) {
            if (closed || Thread.currentThread().isInterrupted()) return null;
            OrbClockState third = sntp("pool.ntp.org");
            if (first == null) first = third; else second = third;
        }
        if (first == null || second == null) return null;
        long elapsed = SystemClock.elapsedRealtime();
        long a = first.at(elapsed), b = second.at(elapsed);
        // Never use an unauthenticated isolated NTP response for calibration.
        if (a == 0 || b == 0 || Math.abs(a - b) > 10000L) return null;
        return new OrbClockState(a + (b - a) / 2, elapsed);
    }
    private static class NetworkApi33 {
        static long utc() { return SystemClock.currentNetworkTimeClock().millis(); }
    }
    private OrbClockState httpsDate(String url) {
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(2500); c.setReadTimeout(2500); c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("HEAD");
            c.setRequestProperty("Cache-Control", "no-cache");
            long start = SystemClock.elapsedRealtime();
            int status = c.getResponseCode();
            long end = SystemClock.elapsedRealtime();
            long utc = c.getHeaderFieldDate("Date", 0);
            if (status >= 200 && status < 300 && end - start < 5000 && OrbClockState.plausible(utc))
                return new OrbClockState(utc + 500L + (end - start) / 2, end);
        } catch (Exception ignored) {}
        finally { if (c != null) c.disconnect(); }
        return null;
    }
    private static long uint32(byte[] bytes, int offset) {
        return ((bytes[offset] & 255L) << 24) | ((bytes[offset + 1] & 255L) << 16)
                | ((bytes[offset + 2] & 255L) << 8) | (bytes[offset + 3] & 255L);
    }
    private OrbClockState sntp(String host) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName(host), 123);
            socket.setSoTimeout(2200);
            byte[] query = new byte[48]; query[0] = 0x23; // NTP v4 client.
            long now = now();
            long seconds = (OrbClockState.plausible(now) ? now : OrbClockState.MIN_UTC) / 1000L + 2208988800L;
            for (int i = 0; i < 4; i++) query[40 + i] = (byte)(seconds >>> (24 - i * 8));
            byte[] nonce = new byte[4]; new SecureRandom().nextBytes(nonce);
            System.arraycopy(nonce, 0, query, 44, 4);
            long start = SystemClock.elapsedRealtime();
            socket.send(new DatagramPacket(query, query.length));
            byte[] reply = new byte[512];
            DatagramPacket packet = new DatagramPacket(reply, reply.length);
            socket.receive(packet);
            long end = SystemClock.elapsedRealtime();
            int mode = reply[0] & 7, version = (reply[0] >>> 3) & 7, stratum = reply[1] & 255;
            if (packet.getLength() < 48 || mode != 4 || (version != 3 && version != 4)
                    || (reply[0] & 0xc0) == 0xc0 || stratum < 1 || stratum > 15 || end - start > 3000L) return null;
            for (int i = 0; i < 8; i++) if (reply[24 + i] != query[40 + i]) return null;
            if ((uint32(reply, 32) == 0 && uint32(reply, 36) == 0)
                    || (uint32(reply, 40) == 0 && uint32(reply, 44) == 0)) return null;
            long receive = OrbClockState.ntpUtc(uint32(reply, 32), uint32(reply, 36));
            long transmit = OrbClockState.ntpUtc(uint32(reply, 40), uint32(reply, 44));
            if (receive == 0 || transmit == 0 || transmit < receive || transmit - receive > 3000L) return null;
            long delay = Math.max(0L, end - start - (transmit - receive));
            return new OrbClockState(transmit + delay / 2, end);
        } catch (Exception ignored) { return null; }
    }
}
