package life.fmy;

import static org.assertj.core.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Check compiled dependencies, including fully qualified references, without another framework. */
class ArchitectureTest {
  private static final Map<String, Set<String>> DEPENDENCIES =
      Map.of(
          "tasks", Set.of("attention", "shared", "platform"),
          "attention", Set.of("platform"),
          "documents", Set.of("tasks", "shared", "platform"),
          "suggestions", Set.of("tasks"),
          "feedback", Set.of("tasks", "shared", "platform"),
          "platform", Set.of("shared"),
          "shared", Set.of());

  static Path classes() throws Exception {
    return Path.of(Pilot.class.getProtectionDomain().getCodeSource().getLocation().toURI());
  }

  @Test
  void featureDependenciesAreDirectionalAndExplicit() throws Exception {
    var ownType = Pattern.compile("life/fmy/([a-z]+)/[\\w/$]+");
    try (var paths = Files.walk(classes().resolve("life/fmy"))) {
      for (var file : paths.filter(p -> p.toString().endsWith(".class")).toList()) {
        String relative = classes().resolve("life/fmy").relativize(file).toString();
        if (!relative.contains("/")) continue; // bootstrap is the composition root
        String owner = relative.substring(0, relative.indexOf('/'));
        assertThat(DEPENDENCIES).containsKey(owner);
        for (String constant : constants(file)) {
          var matcher = ownType.matcher(constant);
          while (matcher.find()) {
            String dependency = matcher.group(1);
            if (!dependency.equals(owner))
              assertThat(DEPENDENCIES.get(owner))
                  .as("%s -> %s", relative, dependency)
                  .contains(dependency);
          }
        }
      }
    }
  }

  @Test
  void persistenceAndProtocolsStayAtTheEdges() throws Exception {
    Set<String> core =
        Set.of(
            "AttentionQuery",
            "Tasks",
            "TaskQueries",
            "TaskEdits",
            "ResearchJobs",
            "StepResearch",
            "SuggestionQueue",
            "DecisionChoices",
            "Suggestions",
            "AttentionPolicy",
            "AttentionSource",
            "TaskSnapshot",
            "Documents",
            "Feedback");
    try (var paths = Files.walk(classes().resolve("life/fmy"))) {
      for (var file : paths.filter(p -> p.toString().endsWith(".class")).toList()) {
        String simple = file.getFileName().toString().replaceFirst("\\$.*|\\.class$", "");
        var dependencies = constants(file);
        if (core.contains(simple)) {
          for (String forbidden :
              List.of(
                  "org/springframework/web/",
                  "org/springframework/http/",
                  "org/springframework/jdbc/",
                  "org/springframework/ai/",
                  "j2html/",
                  "life/fmy/platform/web/",
                  "io/github/wimdeblauwe/",
                  "java/net/http/"))
            assertThat(dependencies).as(file.toString()).noneMatch(c -> c.contains(forbidden));
        }
        if (!simple.endsWith("Store") && !simple.equals("Backups"))
          assertThat(dependencies)
              .as(file.toString())
              .noneMatch(c -> c.contains("org/springframework/jdbc/"));
        if (simple.endsWith("Store")) {
          String className =
              classes().relativize(file).toString().replace('/', '.').replaceFirst("\\.class$", "");
          assertThat(java.lang.reflect.Modifier.isPublic(Class.forName(className).getModifiers()))
              .isFalse();
        }
        if (simple.startsWith("OpenAi"))
          assertThat(dependencies)
              .noneMatch(
                  c -> c.matches(".*life/fmy/.*(?:Store|TaskEdits|TaskQueries|Tasks)[;$]?.*"));
      }
    }
  }

  @Test
  void sharedKernelHasNoFeatureOrFrameworkDependencies() throws Exception {
    try (var paths = Files.walk(classes().resolve("life/fmy/shared"))) {
      for (var file : paths.filter(p -> p.toString().endsWith(".class")).toList())
        assertThat(constants(file))
            .noneMatch(c -> c.contains("org/springframework/") || c.contains("com/fasterxml/"));
    }
  }

  @Test
  void viewsStayInsideFeaturesAndUseReadModels() throws Exception {
    try (var paths = Files.walk(classes().resolve("life/fmy"))) {
      var views = paths.filter(p -> p.toString().endsWith("View.class")).toList();
      assertThat(views).isNotEmpty();
      for (var view : views) {
        assertThat(constants(view))
            .as(view.toString())
            .noneMatch(
                c ->
                    c.matches(
                            ".*life/fmy/.+(Store|Controller|Provider|OpenAi[^/]+|TaskEdits)[;$]?.*")
                        || c.contains("java/net/http/"));
      }
    }
  }

  private static List<String> constants(Path file) throws IOException {
    var values = new ArrayList<String>();
    try (var in = new DataInputStream(Files.newInputStream(file))) {
      assertThat(in.readInt()).isEqualTo(0xcafebabe);
      in.skipNBytes(4);
      int count = in.readUnsignedShort();
      for (int i = 1; i < count; i++) {
        switch (in.readUnsignedByte()) {
          case 1 -> values.add(in.readUTF());
          case 3, 4 -> in.skipNBytes(4);
          case 5, 6 -> {
            in.skipNBytes(8);
            i++;
          }
          case 7, 8, 16, 19, 20 -> in.skipNBytes(2);
          case 9, 10, 11, 12, 17, 18 -> in.skipNBytes(4);
          case 15 -> in.skipNBytes(3);
          default -> throw new IOException("Unknown class constant in " + file);
        }
      }
    }
    return values;
  }
}
