package org.lflang.analyses.maude;

import java.util.Optional;
import org.lflang.AttributeUtils;
import org.lflang.lf.Attribute;

/** Shared checked parsing for validation and generation of Maude timing settings. */
public final class MaudeTiming {
  private MaudeTiming() {}

  public static long timeBound(String value) {
    return MaudeTime.parseInline(value, "timeBound");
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
            MaudeTime.parseInline(min, "minExtime"), MaudeTime.parseInline(max, "maxExtime")));
  }

  private static int processors(Attribute attribute) {
    String value = AttributeUtils.getAttributeParameter(attribute, "numberProcessors");
    if (value == null) return MaudeConfiguration.DEFAULT.numberProcessors();
    final int count;
    try {
      count = Integer.parseInt(value);
    } catch (NumberFormatException exception) {
      throw new IllegalArgumentException(
          "numberProcessors must be an integer between 1 and " + Integer.MAX_VALUE + ".");
    }
    if (count <= 0) throw new IllegalArgumentException("numberProcessors must be greater than 0.");
    return count;
  }

  /** Resolve model-wide settings from the optional @maudeEnv annotation. */
  public static MaudeConfiguration configuration(Attribute environment) {
    if (environment == null) return MaudeConfiguration.DEFAULT;
    return new MaudeConfiguration(
        executionTime(environment).orElse(MaudeConfiguration.DEFAULT.defaultExecutionTime()),
        processors(environment));
  }

  /** Validate the values of a Maude annotation. */
  public static void validate(Attribute attribute) {
    switch (attribute.getAttrName()) {
      case "maude" -> {
        if ("schedulability".equalsIgnoreCase(AttributeUtils.getAttributeParameter(attribute, "analysis"))) {
          MaudeSchedulability.validate(AttributeUtils.getAttributeParameter(attribute, "goal"));
        }
        MaudeSemantics.from(attribute);
        MaudeAnalysisBound.toMaude(attribute);
      }
      case "maudeEnv" -> configuration(attribute);
      case "maudeExecTime" -> executionTime(attribute);
    }
  }
}
