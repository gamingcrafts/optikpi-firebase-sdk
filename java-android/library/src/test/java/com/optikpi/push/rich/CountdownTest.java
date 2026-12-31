package com.optikpi.push.rich;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CountdownTest {
  private static final long MINUTE = 60_000;
  private static final long HOUR = 60 * MINUTE;

  @Test
  public void textFollowsTheFormatAsOptikpisPreview() {
    assertEquals("120:00", Countdown.text(2 * HOUR, "mm:ss"));
    assertEquals("5:00", Countdown.text(5 * MINUTE, null));
    assertEquals("02:00:00", Countdown.text(2 * HOUR, "HH:mm:ss"));
    assertEquals("01:02:03:04", Countdown.text(26 * HOUR + 3 * MINUTE + 4_000, "dd:HH:mm:ss"));
    assertEquals("7200", Countdown.text(2 * HOUR, "ss"));
    assertEquals("0:00", Countdown.text(-1, "mm:ss"));
  }

  @Test
  public void onlyHoursNeedZerosWhileItRuns() {
    assertNull(Countdown.chronometerFormat(10 * HOUR, "HH:mm:ss"));
    assertEquals("0%s", Countdown.chronometerFormat(10 * HOUR - 1, "HH:mm:ss"));
    assertEquals("0%s", Countdown.chronometerFormat(HOUR, "HH:mm:ss"));
    assertEquals("00:%s", Countdown.chronometerFormat(HOUR - 1, "HH:mm:ss"));
    assertNull(Countdown.chronometerFormat(HOUR, "mm:ss"));
  }

  @Test
  public void alarmsReachTheRedrawInTimeHoweverLateAndroidDeliversThem() {
    for (double lateness : new double[] {0, 0.3, 0.75}) {
      long now = 1_000_000_000_000L;
      long redrawAt = now + 24 * HOUR;
      int alarms = 0;
      while (now < redrawAt) {
        long at = Countdown.nextAlarm(now, redrawAt);
        long wait = at - now;
        now = at + (wait < 10_000 ? 0 : (long) (wait * lateness));
        alarms++;
      }
      assertEquals(redrawAt, now);
      assertTrue("alarms: " + alarms, alarms <= 14);
    }
  }

  @Test
  public void redrawsAtTheStartThenWhereTheZerosChange() {
    long now = 1_000_000_000_000L;
    long end = now + 12 * HOUR;
    assertEquals(now + MINUTE, Countdown.nextRedraw(now, now + MINUTE, end, "mm:ss"));
    // Started (or without a start): mm:ss runs to its end by itself.
    assertEquals(0, Countdown.nextRedraw(now, now, end, "mm:ss"));
    assertEquals(0, Countdown.nextRedraw(now, 0, end, null));

    long tenLeft = Countdown.nextRedraw(now, 0, end, "HH:mm:ss");
    assertEquals("0%s", Countdown.chronometerFormat(end - tenLeft, "HH:mm:ss"));
    long hourLeft = Countdown.nextRedraw(tenLeft, 0, end, "HH:mm:ss");
    assertEquals("00:%s", Countdown.chronometerFormat(end - hourLeft, "HH:mm:ss"));
    assertEquals(0, Countdown.nextRedraw(hourLeft, 0, end, "HH:mm:ss"));
  }
}
