package org.lflang.analyses.maude;

import java.util.regex.Pattern;

/** Goals supported by the backend's small-step schedule and deadline trace commands. */
final class MaudeSchedulability {
  static final String GOOD_SCHEDULE = "find good schedule";
  private static final String ANY_MISS = "any deadline missed";
  private static final Pattern REACTION_MISS =
      Pattern.compile("deadlineMissed in ([a-zA-Z_][a-zA-Z_0-9]*(?:\\.[a-zA-Z_][a-zA-Z_0-9]*)*)\\.([1-9][0-9]*)");

  static void validate(String goal) {
    if (!GOOD_SCHEDULE.equals(goal) && !ANY_MISS.equals(goal)
        && (goal == null || !REACTION_MISS.matcher(goal).matches())) {
      throw new IllegalArgumentException(
          "Schedulability goal must be 'find good schedule', 'any deadline missed',"
              + " or 'deadlineMissed in <reactor>.<reaction number>'.");
    }
  }

  static String command(String module, String goal, MaudeInstanceRegistry registry) {
    validate(goal);
    if (GOOD_SCHEDULE.equals(goal)) {
      return "red in " + module + " : modelCheck(initSystem in time 0, <> anyDeadlineMissed) .";
    }
    String predicate = "anyDeadlineMissed";
    var reaction = REACTION_MISS.matcher(goal);
    if (reaction.matches()) {
      var reactor = registry.resolveReactor(reaction.group(1));
      String number = reaction.group(2);
      if (reactor.reactions.stream()
          .noneMatch(r -> number.equals(Integer.toString(r.getLfReaction().index + 1)))) {
        throw new IllegalArgumentException("Unknown reaction in schedulability goal: " + goal);
      }
      predicate = "deadlineMissed in reaction " + number + " in " + reactor.getName();
    }
    return "red in " + module + " : search in '" + module + " : initSystem in time 0 =>* "
        + predicate + " .";
  }

  private MaudeSchedulability() {}
}
