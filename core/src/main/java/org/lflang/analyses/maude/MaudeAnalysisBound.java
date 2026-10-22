package org.lflang.analyses.maude;

import java.util.Optional;
import org.lflang.AttributeUtils;
import org.lflang.lf.Attribute;

/**
 * Analysis-bound policy shared by validation and command generation.
 *
 * <p>Require a finite time bound or a positive simulation rewrite limit. Keep this restriction here
 * rather than in the attribute schema or individual analysis commands, so future countdown
 * semantics can restore unbounded analysis by extending this policy.
 */
public final class MaudeAnalysisBound {
  private MaudeAnalysisBound() {}

  /** Return a time bound, or empty for simulation bounded only by a rewrite limit. */
  public static Optional<String> toMaude(Attribute analysis) {
    String value = AttributeUtils.getAttributeParameter(analysis, "timeBound");
    String rewrites = AttributeUtils.getAttributeParameter(analysis, "rewrites");
    if (rewrites != null) {
      try {
        if (Integer.parseInt(rewrites) <= 0) throw new NumberFormatException();
      } catch (NumberFormatException exception) {
        throw new IllegalArgumentException(
            "rewrites must be a positive integer no greater than " + Integer.MAX_VALUE + ".");
      }
    }
    if (value == null) {
      if ("simulation".equalsIgnoreCase(AttributeUtils.getAttributeParameter(analysis, "analysis"))
          && rewrites != null) {
        return Optional.empty();
      }
      throw new IllegalArgumentException(
          "This @maude analysis requires an explicit finite timeBound. "
              + "Simulation may instead specify a positive rewrites limit.");
    }
    return Optional.of(Long.toString(MaudeTiming.timeBound(value)));
  }
}
