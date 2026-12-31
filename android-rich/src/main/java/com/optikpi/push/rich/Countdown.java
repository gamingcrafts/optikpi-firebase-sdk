package com.optikpi.push.rich;

import java.util.Locale;

/** A timer push's countdown text: what stands still before its start, and how Android's runs. */
final class Countdown {
  private static final long HOUR_MS = 3_600_000;
  private static final long INEXACT_FROM_MS = 10_000;

  private Countdown() {}

  /** {@code millis} written in {@code timer_format}, as OptiKPI's push preview does. */
  static String text(long millis, String format) {
    long total = Math.max(0, millis) / 1000;
    long seconds = total % 60;
    long minutes = total / 60 % 60;
    if ("ss".equals(format)) return String.valueOf(total);
    if ("HH:mm:ss".equals(format)) {
      return String.format(Locale.ROOT, "%02d:%02d:%02d", total / 3600, minutes, seconds);
    }
    if ("dd:HH:mm:ss".equals(format)) {
      return String.format(
          Locale.ROOT, "%02d:%02d:%02d:%02d", total / 86400, total / 3600 % 24, minutes, seconds);
    }
    return String.format(Locale.ROOT, "%d:%02d", total / 60, seconds);
  }

  /**
   * The Chronometer format for {@code left} ms. Android writes {@code 05:00} under an hour and
   * {@code 1:59:45} from one, so {@code HH:mm:ss} only needs its zeros; null leaves it as it is.
   */
  // ponytail: ss, dd:HH:mm:ss and mm:ss from an hour stay Android's own text. Following them needs
  // the push posted again every minute or second, which alarms can't do on time.
  static String chronometerFormat(long left, String format) {
    if (!"HH:mm:ss".equals(format) || left >= 10 * HOUR_MS) return null;
    return left >= HOUR_MS ? "0%s" : "00:%s";
  }

  /**
   * When to set the alarm for a redraw at {@code redrawAt}, without the exact-alarm permission.
   * Android may deliver such an alarm late by 75% of the wait (12 minutes ahead: 9 late), but not
   * one under 10 s ahead. So the wait is split: even the latest delivery is in time for the next.
   */
  static long nextAlarm(long now, long redrawAt) {
    long left = redrawAt - now;
    return left < INEXACT_FROM_MS ? redrawAt : now + left * 4 / 7;
  }

  /** When the view must be drawn again: at the start, then where the zeros change. 0: never. */
  static long nextRedraw(long now, long startsAt, long endsAt, String format) {
    if (startsAt > now) return startsAt;
    if (!"HH:mm:ss".equals(format)) return 0;
    long left = endsAt - now;
    // One ms past the boundary: at exactly an hour left Android still writes 1:00:00.
    if (left >= 10 * HOUR_MS) return endsAt - 10 * HOUR_MS + 1;
    return left >= HOUR_MS ? endsAt - HOUR_MS + 1 : 0;
  }
}
