package com.vibe.tvlauncher.preview;
import java.util.Calendar;
import java.util.TimeZone;

public class OrbClockStateTest {
    static void check(boolean b, String message) { if (!b) throw new AssertionError(message); }
    public static void main(String[] args) {
        Calendar c=Calendar.getInstance(TimeZone.getTimeZone("America/Recife"));
        c.clear(); c.set(2026, Calendar.DECEMBER, 31, 23, 59, 0);
        long utc=c.getTimeInMillis();
        OrbClockState a=new OrbClockState(utc, 10000L);
        check(a.at(70000L)==utc+60000L,"one minute elapsed locally");
        c.setTimeInMillis(a.at(70000L));
        check(c.get(Calendar.YEAR)==2027 && c.get(Calendar.DAY_OF_YEAR)==1 && c.get(Calendar.HOUR_OF_DAY)==0,"midnight/year rollover");
        check(OrbClockState.restore("count:4","count:4",utc,10000,130000).at(130000)==utc+120000,"restore after launcher restart");
        check(OrbClockState.restore("count:4","count:5",utc,10000,130000)==null,"reject old boot");
        check(OrbClockState.restore("count:4","count:4",utc,10000,9999)==null,"reject negative elapsed delta");
        check(OrbClockState.restore("","",utc,10000,130000)==null,"reject unknown boot");
        check(!OrbClockState.plausible(60000),"reject epoch reset");
        check(OrbClockState.nextMinute(59000)==1020,"corrected minute boundary");
        check(OrbClockState.ntpUtc(utc/1000+2208988800L,0)==utc,"NTP before rollover");
        c.clear();c.set(2040,Calendar.JANUARY,1,0,0,0);
        long future=c.getTimeInMillis();
        check(OrbClockState.ntpUtc((future/1000+2208988800L)&0xffffffffL,0)==future,"NTP era after 2036");
        System.out.println("PASS: offline elapsed time, midnight/year rollover, launcher restart, reboot validation, epoch reset, minute scheduling, NTP eras");
    }
}
