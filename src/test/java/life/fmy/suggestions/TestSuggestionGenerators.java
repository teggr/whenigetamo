package life.fmy.suggestions;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;

/** Test-only access to the package-private provider adapter. */
public final class TestSuggestionGenerators {
  public static SuggestionGenerator openAi(ObjectProvider<ChatModel> models) {
    return new OpenAiSuggestionGenerator(models);
  }
}
