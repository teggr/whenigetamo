package life.fmy.attention;

import java.util.*;

/** Immutable input to attention policy; contains no persistence or web types. */
public record TaskSnapshot(
    long id,
    int revision,
    String original,
    String goal,
    String state,
    String deadline,
    Long nextItem,
    List<Step> steps,
    String suggestionStatus,
    String suggestionAction,
    String researchStatus) {
  public record Step(long id, String text, String owner, String day, boolean done) {}
}
