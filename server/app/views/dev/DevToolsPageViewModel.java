package views.dev;

import com.google.common.collect.ImmutableList;
import java.util.Optional;
import lombok.Builder;
import lombok.Data;
import views.BaseViewModel;

@Data
@Builder
public final class DevToolsPageViewModel implements BaseViewModel {
  private final String seedProgramsUrl;
  private final String seedQuestionsUrl;
  private final String clearUrl;
  private final String clearCacheUrl;
  private final String runDurableJobUrl;
  private final String iconsUrl;
  private final String homeUrl;
  private final String addressToolsUrl;
  private final String sessionProfileUrl;
  private final String sessionDisplayUrl;
  private final String logBlankLinesUrl;
  private final boolean isDev;
  // Links into the Localstack this server uses, as a browser on the host reaches it.
  private final String localstackSesUrl;
  private final String localstackPrivateBucketUrl;
  private final String localstackPublicBucketUrl;
  private final ImmutableList<String> durableJobOptions;
  @Builder.Default private final Optional<String> flashSuccess = Optional.empty();
  @Builder.Default private final Optional<String> flashError = Optional.empty();
  @Builder.Default private final Optional<String> flashWarning = Optional.empty();
}
