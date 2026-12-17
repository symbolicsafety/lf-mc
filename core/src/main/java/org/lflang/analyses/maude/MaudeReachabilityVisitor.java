package org.lflang.analyses.maude;

import java.util.function.LongFunction;
import java.util.stream.Collectors;
import org.lflang.dsl.LTLParser;

/** Render a state predicate as a Boolean condition for Maude's native search command. */
final class MaudeReachabilityVisitor extends LTLVisitor {
  MaudeReachabilityVisitor(MaudeInstanceRegistry registry, LongFunction<String> formatTime) {
    super(registry, formatTime);
  }

  @Override
  public String visitEquivalence(LTLParser.EquivalenceContext ctx) {
    if (ctx.right == null) return visitImplication(ctx.left);
    return "(" + visitImplication(ctx.left) + " == " + visitImplication(ctx.right) + ")";
  }

  @Override
  public String visitImplication(LTLParser.ImplicationContext ctx) {
    if (ctx.right == null) return visitDisjunction(ctx.left);
    return "(not " + visitDisjunction(ctx.left) + " or " + visitDisjunction(ctx.right) + ")";
  }

  @Override
  public String visitDisjunction(LTLParser.DisjunctionContext ctx) {
    if (ctx.terms.size() == 1) return visitConjunction(ctx.terms.get(0));
    return "("
        + ctx.terms.stream().map(this::visitConjunction).collect(Collectors.joining(" or "))
        + ")";
  }

  @Override
  public String visitConjunction(LTLParser.ConjunctionContext ctx) {
    if (ctx.terms.size() == 1) return visitUntil((LTLParser.UntilContext) ctx.terms.get(0));
    return "("
        + ctx.terms.stream()
            .map(term -> visitUntil((LTLParser.UntilContext) term))
            .collect(Collectors.joining(" and "))
        + ")";
  }

  @Override
  public String visitUntil(LTLParser.UntilContext ctx) {
    if (ctx.right != null) throw temporalOperator();
    return _visitUnaryOp(ctx.left);
  }

  @Override
  public String _visitUnaryOp(LTLParser.UnaryOpContext ctx) {
    if (ctx instanceof LTLParser.NestedContext nested) {
      if (nested.nuop.getType() != LTLParser.NEGATION) throw temporalOperator();
      return "(not " + _visitUnaryOp(nested.nested) + ")";
    }
    return super._visitUnaryOp(ctx);
  }

  @Override
  public String visitAtomicProp(LTLParser.AtomicPropContext ctx) {
    if (ctx.primitive != null) return ctx.primitive.getText();
    return "(CS:ClockedSystem |= " + super.visitAtomicProp(ctx) + ")";
  }

  private IllegalArgumentException temporalOperator() {
    return new IllegalArgumentException(
        "Reachability goals must be state predicates, without temporal operators.");
  }
}
