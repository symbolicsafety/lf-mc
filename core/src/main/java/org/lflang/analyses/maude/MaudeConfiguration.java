package org.lflang.analyses.maude;

import java.util.Objects;

/** Model-wide timing defaults, independent of individual analysis bounds. */
public record MaudeConfiguration(MaudeExecutionTime defaultExecutionTime, int numberProcessors) {
  public static final MaudeConfiguration DEFAULT =
      new MaudeConfiguration(new MaudeExecutionTime(0, 0), 1);

  public MaudeConfiguration {
    Objects.requireNonNull(defaultExecutionTime);
    if (numberProcessors <= 0) {
      throw new IllegalArgumentException("numberProcessors must be greater than 0.");
    }
  }
}
