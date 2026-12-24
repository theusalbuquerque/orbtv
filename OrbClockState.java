package com.vibe.tvlauncher.preview;

/** Reference UTC time and the elapsed-realtime sample at which it was measured. */
final class OrbClockState {
    static final long MIN_UTC = 1577836800000L; // 2020-01-01: reject reset-to-epoch clocks.
    static final long MAX_UTC = 4102444800000L; // 2100-01-01
    final long utc, elapsed;
    OrbClockState(long utc, long elapsed) { this.utc = utc; this.elapsed = elapsed; }
    static boolean plausible(long value) { return value >= MIN_UTC && value < MAX_UTC; }
    long at(long nowElapsed) {
        if (!plausible(utc) || elapsed < 0 || nowElapsed < elapsed) return 0;
        long value = utc + (nowElapsed - elapsed);
        return plausible(value) ? value : 0;
    }
    static OrbClockState restore(String storedBoot, String currentBoot, long utc, long elapsed, long nowElapsed) {
        if (currentBoot.isEmpty() || !currentBoot.equals(storedBoot)) return null;
        OrbClockState result = new OrbClockState(utc, elapsed);
        return result.at(nowElapsed) != 0 ? result : null;
    }
    static long nextMinute(long now) { return 60020L - ((now % 60000L + 60000L) % 60000L); }
    static long ntpUtc(long seconds, long fraction) {
        long epoch = 2208988800L;
        long unixSeconds = seconds - epoch;
        // NTP era 1 after 2036; only accept dates in our supported window.
        if (unixSeconds * 1000L < MIN_UTC) unixSeconds += 4294967296L;
        long value = unixSeconds * 1000 + ((fraction * 1000L) >>> 32);
        return plausible(value) ? value : 0;
    }
}
