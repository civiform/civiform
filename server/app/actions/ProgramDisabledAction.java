package actions;

import static com.google.common.base.Preconditions.checkNotNull;

import auth.ProgramAccessChecks;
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
import services.program.ProgramDefinition;
import services.program.ProgramService;

/**
 * Action that ensures the program the user is trying to access is not disabled.
 *
 * <p>The action will redirect the request to the program's disabled info page if the program is
 * disabled. Otherwise it hands the active program on to {@link ProgramAccessChecks} so the access
 * check doesn't load it again.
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
    // Capture the executor on the request thread so that async continuations (such as
    // getActiveShallowProgramDefinitionAsync and delegate.call) never capture or run on
    // database.dispatcher, including when a lookup fails on a database.dispatcher thread.
    Executor executor = classLoaderExecutionContext.current();
    return getActiveProgram(req, executor)
        .thenComposeAsync(
            optionalActiveProgram -> {
              if (optionalActiveProgram.isPresent()
                  && optionalActiveProgram.get().displayMode() == DisplayMode.DISABLED) {
                return CompletableFuture.completedFuture(
                    redirect(
                        controllers.applicant.routes.ApplicantProgramsController
                            .showInfoDisabledProgram(optionalActiveProgram.get().slug())));
              }

              // Program is not disabled or not found - continue with normal processing
              return delegate.call(
                  optionalActiveProgram
                      .map(
                          activeProgram ->
                              req.addAttr(
                                  ProgramAccessChecks.ACTIVE_PROGRAM_DEFINITION, activeProgram))
                      .orElse(req));
            },
            executor);
  }

  /**
   * Returns the active version of the program the request targets, or empty if there is none.
   * Hopping onto {@code executor} after {@code getProgramSlug} ensures {@code findActiveProgram}
   * runs on the request's class loader executor rather than {@code database.dispatcher}.
   */
  private CompletionStage<Optional<ProgramDefinition>> getActiveProgram(
      Request request, Executor executor) {
    return getProgramSlug(request)
        .thenComposeAsync(
            programSlugOptional -> {
              if (programSlugOptional.isEmpty()) {
                return CompletableFuture.completedStage(Optional.<ProgramDefinition>empty());
              }
              return findActiveProgram(programSlugOptional.get());
            },
            executor);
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
            .getSlugAsync(programId)
            .thenApply(Optional::of)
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
          .getSlugAsync(programId)
          .thenApply(Optional::of)
          .exceptionally(e -> Optional.empty());
    } catch (RuntimeException e) {
      return CompletableFuture.completedStage(Optional.empty());
    }
  }

  /** Returns the active version of the program with this slug. */
  private CompletionStage<Optional<ProgramDefinition>> findActiveProgram(String programSlug) {
    return programService
        .getActiveShallowProgramDefinitionAsync(programSlug)
        .thenApply(Optional::of)
        .exceptionally(
            e ->
                // No active program was found. Return empty here on error and
                // let the rest of the application take over to handle programs
                // that are missing or only have a draft version
                Optional.empty());
  }
}
