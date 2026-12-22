package life.fmy.shared;

import java.time.*;
import java.util.Map;

/** Transport-neutral scalar input validation. */
public final class Input {
  private Input() {}

  public static String value(Map<String, String> input, String key) {
    String v = input.getOrDefault(key, "");
    if (v == null || v.length() > 32000) throw ApplicationError.bad("Invalid " + key);
    return v.strip();
  }

  public static String required(Map<String, String> input, String key) {
    String v = value(input, key);
    if (v.isEmpty()) throw ApplicationError.bad("Enter " + key);
    return v;
  }

  public static String date(Map<String, String> input, String key) {
    String v = value(input, key);
    if (v.isEmpty()) return null;
    try {
      return LocalDate.parse(v).toString();
    } catch (DateTimeException e) {
      throw ApplicationError.bad("Use YYYY-MM-DD");
    }
  }
}
