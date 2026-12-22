package life.fmy.shared;

/** Application failures translated to transport responses at the web boundary. */
public final class ApplicationError extends RuntimeException {
  public enum Kind {
    INVALID,
    CONFLICT,
    MISSING
  }

  private final Kind kind;

  private ApplicationError(Kind kind, String message) {
    super(message);
    this.kind = kind;
  }

  public Kind kind() {
    return kind;
  }

  public static ApplicationError bad(String message) {
    return new ApplicationError(Kind.INVALID, message);
  }

  public static ApplicationError conflict() {
    return new ApplicationError(Kind.CONFLICT, "Task changed. Refresh to see the latest version.");
  }

  public static ApplicationError missing() {
    return new ApplicationError(Kind.MISSING, "Not found");
  }
}
