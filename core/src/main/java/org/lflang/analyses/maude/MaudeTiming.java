package org.lflang.analyses.maude;

import java.util.List;
import java.util.Optional;
import org.lflang.AttributeUtils;
import org.lflang.TimeUnit;
import org.lflang.lf.Attribute;

/** Shared checked parsing for validation and generation of Maude timing settings. */
public final class MaudeTiming {
  private MaudeTiming() {}

  public static long timeBound(String value) {
    return MaudeTime.parseInline(value, "timeBound", TimeUnit.MILLI);
  }

  public static Optional<MaudeExecutionTime> executionTime(Attribute attribute) {
    String min = AttributeUtils.getAttributeParameter(attribute, "minExtime");
    String max = AttributeUtils.getAttributeParameter(attribute, "maxExtime");
    if (min == null && max == null && !attribute.getAttrName().equals("maudeExecTime")) {
      return Optional.empty();
    }
    if (min == null || max == null) {
      throw new IllegalArgumentException("minExtime and maxExtime must be supplied together.");
    }
    return Optional.of(
        new MaudeExecutionTime(
            MaudeTime.parseInline(min, "minExtime", null),
            MaudeTime.parseInline(max, "maxExtime", null)));
  }

  private static Optional<Integer> processors(Attribute attribute) {
    String value = AttributeUtils.getAttributeParameter(attribute, "numberProcessors");
    if (value == null) return Optional.empty();
    final int count;
    try {
      count = Integer.parseInt(value);
    } catch (NumberFormatException exception) {
      throw new IllegalArgumentException(
          "numberProcessors must be an integer between 1 and " + Integer.MAX_VALUE + ".");
    }
    if (count <= 0) throw new IllegalArgumentException("numberProcessors must be greater than 0.");
    return Optional.of(count);
  }

  /** Resolve shared settings; omitted values inherit explicit settings on other analyses. */
  public static MaudeConfiguration configuration(List<Attribute> attributes) {
    Optional<MaudeExecutionTime> interval = Optional.empty();
    Optional<Integer> count = Optional.empty();
    for (Attribute attribute : attributes) {
      if (!attribute.getAttrName().equals("maude")) continue;
      var nextInterval = executionTime(attribute);
      var nextCount = processors(attribute);
      if (interval.isPresent() && nextInterval.isPresent() && !interval.equals(nextInterval)) {
        throw new IllegalArgumentException(
            "Conflicting execution bounds across @maude annotations.");
      }
      if (count.isPresent() && nextCount.isPresent() && !count.equals(nextCount)) {
        throw new IllegalArgumentException(
            "Conflicting numberProcessors across @maude annotations.");
      }
      if (nextInterval.isPresent()) interval = nextInterval;
      if (nextCount.isPresent()) count = nextCount;
    }
    return new MaudeConfiguration(
        interval.orElse(MaudeConfiguration.DEFAULT.defaultExecutionTime()),
        count.orElse(MaudeConfiguration.DEFAULT.numberProcessors()));
  }

  /** Validate this annotation, reporting conflicts on the later declaration. */
  public static void validate(Attribute attribute) {
    executionTime(attribute);
    processors(attribute);
    String bound = AttributeUtils.getAttributeParameter(attribute, "timeBound");
    if (bound != null) timeBound(bound);
    if (!attribute.getAttrName().equals("maude")) return;
    MaudeSemantics.from(attribute);
    for (Attribute earlier : AttributeUtils.getAttributes(attribute.eContainer())) {
      if (earlier == attribute) break;
      if (!earlier.getAttrName().equals("maude")) continue;
      try {
        executionTime(earlier);
        processors(earlier);
      } catch (IllegalArgumentException exception) {
        continue; // The earlier annotation receives its own diagnostic.
      }
      configuration(List.of(earlier, attribute));
    }
    MaudeAnalysisBound.toMaude(attribute);
  }
}
