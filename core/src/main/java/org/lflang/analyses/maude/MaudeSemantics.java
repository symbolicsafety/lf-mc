package org.lflang.analyses.maude;

import org.lflang.AttributeUtils;
import org.lflang.lf.Attribute;

/** Execution semantics selected independently for each analysis declaration. */
public enum MaudeSemantics {
  LOGICALTIME,
  SMALLSTEP;

  public static MaudeSemantics from(Attribute attribute) {
    String value = AttributeUtils.getAttributeParameter(attribute, "semantics");
    if ("schedulability".equalsIgnoreCase(AttributeUtils.getAttributeParameter(attribute, "analysis"))) {
      if (value == null || value.equals("smallstep")) return SMALLSTEP;
      throw new IllegalArgumentException("Schedulability analysis requires smallstep semantics.");
    }
    if (value == null || value.equals("logicaltime")) return LOGICALTIME;
    if (value.equals("smallstep")) return SMALLSTEP;
    throw new IllegalArgumentException("semantics must be logicaltime or smallstep.");
  }
}
