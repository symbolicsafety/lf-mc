package org.lflang.analyses.maude;

import java.util.regex.Pattern;

/** Renders model durations in their largest common power-of-ten nanosecond unit. */
final class MaudeTimeNormalizer {
  // NUL cannot occur in a Maude time literal. Mark only values emitted in time positions.
  private static final Pattern DURATION = Pattern.compile("\0[0-9]+\0");

  private final boolean enabled;
  private long unit;
  private boolean hasExecutionTime;

  MaudeTimeNormalizer(boolean enabled) {
    this.enabled = enabled;
  }

  String format(long nanoseconds) {
    if (!enabled || nanoseconds == 0) return Long.toString(nanoseconds);
    if (unit == 0) {
      unit = 1;
      for (long value = nanoseconds; value % 10 == 0; value /= 10) {
        unit *= 10;
      }
    } else {
      while (nanoseconds % unit != 0) {
        unit /= 10;
      }
    }
    return "\0" + nanoseconds + "\0";
  }

  String formatExecutionMaximum(long nanoseconds) {
    hasExecutionTime |= nanoseconds > 0;
    return format(nanoseconds);
  }

  boolean coarsensExecutionTime() {
    return hasExecutionTime && unit > 1;
  }

  String render(String model) {
    if (!enabled) return model;
    String scaled =
        DURATION.matcher(model)
            .replaceAll(
                match -> {
                  String literal = match.group();
                  long nanoseconds = Long.parseLong(literal, 1, literal.length() - 1, 10);
                  return Long.toString(nanoseconds / unit);
                });
    return "--- Maude time unit: " + Math.max(1, unit) + " ns\n" + scaled;
  }
}
