package actions;

import static com.google.common.base.Preconditions.checkNotNull;

import controllers.FlashKey;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import javax.inject.Inject;
import models.DisplayMode;
import org.apache.commons.lang3.StringUtils;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Action;
import play.mvc.Http.Request;
import play.mvc.Result;
import play.routing.Router;
import services.program.ProgramService;

/**
 * Action that ensures the program the user is trying to access is not disabled.
 *
 * <p>The action will redirect the request to the home page if the the program is disabled.
 *
 * <p>
 */
public final class ProgramDisabledAction extends Action.Simple {
  private final ProgramService programService;
  private final ClassLoaderExecutionContext classLoaderExecutionContext;

  @Inject
  public ProgramDisabledAction(
      ProgramService programService, ClassLoaderExecutionContext classLoaderExecutionContext) {
    this.programService = checkNotNull(programService);
    this.classLoaderExecutionContext = checkNotNull(classLoaderExecutionContext);
  }

  @Override
  public CompletionStage<Result> call(Request req) {
    // Capture the executor on the request thread. The lookups below can complete on a
    // database.dispatcher thread (e.g. when no active program matches the slug, the failed future
    // skips the class loader hop), so hop back exactly once before running the delegated
    // controller action, so it never runs on the fixed-size database pool.
    Executor executor = classLoaderExecutionContext.current();
    return getDisabledProgramSlug(req)
        .thenComposeAsync(
            disabledProgramSlug -> {
              if (disabledProgramSlug.isPresent()) {
                return CompletableFuture.completedFuture(
                    redirect(
                        controllers.applicant.routes.ApplicantProgramsController
                            .showInfoDisabledProgram(disabledProgramSlug.get())));
              }

              // Program is not disabled or not found - continue with normal processing
              return delegate.call(req);
            },
            executor);
  }

  /**
   * Returns the program slug if the request targets a disabled program, or empty otherwise. Only
   * does lightweight work in its callbacks, so it is safe to run on any thread.
   */
  private CompletionStage<Optional<String>> getDisabledProgramSlug(Request request) {
    return getProgramSlug(request)
        .thenCompose(
            programSlugOptional -> {
              if (programSlugOptional.isEmpty()) {
                return CompletableFuture.completedStage(Optional.<String>empty());
              }

              String programSlug = programSlugOptional.get();
              return programIsDisabled(programSlug)
                  .thenApply(
                      isDisabled -> isDisabled ? Optional.of(programSlug) : Optional.empty());
            });
  }

  /** Extracts the program slug from the HTTP request flash key or route parameter. */
  private CompletionStage<Optional<String>> getProgramSlug(Request request) {
    Optional<String> programSlugOptional =
        request.flash().get(FlashKey.REDIRECTED_FROM_PROGRAM_SLUG);
    if (programSlugOptional.isPresent()) {
      return CompletableFuture.completedStage(programSlugOptional);
    }

    if (!request.attrs().containsKey(Router.Attrs.HANDLER_DEF)) {
      return CompletableFuture.completedStage(Optional.empty());
    }

    String routePattern = request.attrs().get(Router.Attrs.HANDLER_DEF).path();
    RouteExtractor routeExtractor = new RouteExtractor(routePattern, request.path());

    if (routeExtractor.containsKey("programParam")) {
      return extractSlugFromProgramParam(routeExtractor);
    }

    if (routeExtractor.containsKey("programId")) {
      return extractSlugFromProgramId(routeExtractor);
    }

    return CompletableFuture.completedStage(Optional.empty());
  }

  /**
   * Extracts program slug from the programParam route parameter. Handles both string slugs and
   * numeric IDs.
   */
  private CompletionStage<Optional<String>> extractSlugFromProgramParam(
      RouteExtractor routeExtractor) {
    try {
      String programParam = routeExtractor.getParamStringValue("programParam");

      if (StringUtils.isNumeric(programParam)) {
        long programId = Long.parseLong(programParam);
        return programService
            .getShallowProgramDefinitionAsync(programId)
            .thenApply(program -> Optional.of(program.slug()))
            .exceptionally(e -> Optional.empty());
      }

      return CompletableFuture.completedStage(Optional.of(programParam));

    } catch (RuntimeException e) {
      return CompletableFuture.completedStage(Optional.empty());
    }
  }

  /** Extracts program slug from the programId route parameter. */
  private CompletionStage<Optional<String>> extractSlugFromProgramId(
      RouteExtractor routeExtractor) {
    try {
      Long programId = routeExtractor.getParamLongValue("programId");
      return programService
          .getShallowProgramDefinitionAsync(programId)
          .thenApply(program -> Optional.of(program.slug()))
          .exceptionally(e -> Optional.empty());
    } catch (RuntimeException e) {
      return CompletableFuture.completedStage(Optional.empty());
    }
  }

  /** Returns whether the program is disabled. */
  private CompletionStage<Boolean> programIsDisabled(String programSlug) {
    return programService
        .getActiveShallowProgramDefinitionAsync(programSlug)
        .thenApply(programDefinition -> programDefinition.displayMode() == DisplayMode.DISABLED)
        .exceptionally(
            e ->
                // No active program was found. Return false here on error and
                // let the rest of the application take over to handle programs
                // that are missing or only have a draft version
                false);
  }
}
