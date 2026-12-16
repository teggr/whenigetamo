package life.fmy.attention;

import java.util.List;

/** Input port implemented by task queries; attention owns no SQL. */
public interface AttentionSource {
  List<TaskSnapshot> attention();
}
