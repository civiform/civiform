package actions;

import static com.google.common.base.Preconditions.checkNotNull;

import auth.ProgramAccessChecks;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import javax.inject.Inject;
import play.mvc.Action;
import play.mvc.Http.Request;
import play.mvc.Result;

/**
 * Returns a 401 unless the signed in user may use the program in the route's {@code programId}. It
 * exists for routes that defer body parsing, where the controller's own check would run after the
 * body has already been handled. See {@link ProgramAccessChecks} and {@link ApplicantAccessAction}.
 *
 * <p>The applicant is the route's {@code applicantId} when it has one, which is the client when a
 * trusted intermediary acts for them, and the signed in applicant otherwise.
 */
public final class ProgramAccessAction extends Action.Simple {
  private final ProgramAccessChecks programAccessChecks;

  @Inject
  public ProgramAccessAction(ProgramAccessChecks programAccessChecks) {
    this.programAccessChecks = checkNotNull(programAccessChecks);
  }

  @Override
  public CompletionStage<Result> call(Request req) {
    RouteExtractor routeExtractor = new RouteExtractor(req);
    long programId = routeExtractor.getParamLongValue("programId");
    Optional<Long> optionalApplicantId =
        routeExtractor.containsKey("applicantId")
            ? Optional.of(routeExtractor.getParamLongValue("applicantId"))
            : Optional.empty();

    return programAccessChecks
        .checkProgramAuthorization(req, optionalApplicantId, programId)
        .handle((_, throwable) -> throwable)
        .thenCompose(
            throwable -> {
              if (throwable == null) {
                return delegate.call(req);
              }
              Throwable cause =
                  throwable instanceof CompletionException && throwable.getCause() != null
                      ? throwable.getCause()
                      : throwable;
              if (cause instanceof SecurityException) {
                return CompletableFuture.completedFuture(unauthorized());
              }
              return CompletableFuture.failedFuture(throwable);
            });
  }
}
