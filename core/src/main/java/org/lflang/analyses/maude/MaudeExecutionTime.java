package org.lflang.analyses.maude;

/** A closed execution interval in nanoseconds, including an explicit instantaneous interval. */
public record MaudeExecutionTime(long minNanoseconds, long maxNanoseconds) {
  public MaudeExecutionTime {
    if (minNanoseconds < 0 || maxNanoseconds < 0) {
      throw new IllegalArgumentException("Execution bounds must be nonnegative.");
    }
    if (minNanoseconds > maxNanoseconds) {
      throw new IllegalArgumentException("minExtime must not exceed maxExtime.");
    }
  }
}
