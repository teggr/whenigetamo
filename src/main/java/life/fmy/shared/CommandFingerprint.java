package life.fmy.shared;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;

/** Length-prefixed hashing shared by command adapters, independent of HTTP. */
public final class CommandFingerprint {
  private CommandFingerprint() {}

  public static String digest(String... strings) {
    try {
      var md = MessageDigest.getInstance("SHA-256");
      for (String s : strings) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        md.update(java.nio.ByteBuffer.allocate(4).putInt(b.length).array());
        md.update(b);
      }
      return HexFormat.of().formatHex(md.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
