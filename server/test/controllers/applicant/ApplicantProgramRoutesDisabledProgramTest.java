package controllers.applicant;

import static org.assertj.core.api.Assertions.assertThat;

import actions.ProgramAccessAction;
import actions.ProgramDisabledAction;
import com.google.common.collect.ImmutableMap;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import play.mvc.With;
import play.routing.Router;
import play.routing.Router.RouteDocumentation;
import repository.ResetPostgres;

/**
 * Checks that every applicant route for a program turns away disabled programs. A controller only
 * runs {@link ProgramDisabledAction} or {@link ProgramAccessAction} when the annotation is on it or
 * on the method, so a new route without one would open disabled programs by direct URL.
 */
public final class ApplicantProgramRoutesDisabledProgramTest extends ResetPostgres {

  /** Applicant routes whose path starts with a program ID or slug. */
  private static final Pattern PROGRAM_ROUTE =
      Pattern.compile("^(/applicants/\\$applicantId<[^>]+>)?/programs/\\$program(Id|Param)<");

  private static final Pattern CONTROLLER_METHOD = Pattern.compile("^([\\w.]+)\\.(\\w+)\\(");

  /** Routes allowed to skip both actions, and why. */
  private static final ImmutableMap<String, String> ALLOWED_WITHOUT_ACTION =
      ImmutableMap.of(
          "ApplicantProgramsController.show",
          "ProgramSlugHandler sends a disabled program to the review page, which has the action.");

  @Test
  public void programRoutes_turnAwayDisabledPrograms() throws Exception {
    List<RouteDocumentation> programRoutes =
        instanceOf(Router.class).documentation().stream()
            .filter(route -> PROGRAM_ROUTE.matcher(route.getPathPattern()).find())
            .toList();
    assertThat(programRoutes).isNotEmpty();

    for (RouteDocumentation route : programRoutes) {
      Matcher matcher = CONTROLLER_METHOD.matcher(route.getControllerMethodInvocation());
      assertThat(matcher.find()).isTrue();
      Class<?> controller = Class.forName(matcher.group(1));
      String routeName = controller.getSimpleName() + "." + matcher.group(2);
      if (ALLOWED_WITHOUT_ACTION.containsKey(routeName)) {
        continue;
      }

      assertThat(handlesDisabledPrograms(controller, matcher.group(2)))
          .as(
              "%s %s (%s) needs @With(ProgramDisabledAction.class) or"
                  + " @With(ProgramAccessAction.class), or an entry in ALLOWED_WITHOUT_ACTION",
              route.getHttpMethod(), route.getPathPattern(), routeName)
          .isTrue();
    }
  }

  @Test
  public void disabledProgramInfoPage_doesNotRedirectToItself() throws Exception {
    Method infoPage =
        ApplicantProgramsController.class.getMethod(
            "showInfoDisabledProgram", play.mvc.Http.Request.class, String.class);

    assertThat(actionsOn(infoPage)).doesNotContain(ProgramDisabledAction.class);
    assertThat(actionsOn(ApplicantProgramsController.class))
        .doesNotContain(ProgramDisabledAction.class);
  }

  private static boolean handlesDisabledPrograms(Class<?> controller, String methodName) {
    if (hasAction(controller)) {
      return true;
    }
    List<Method> methods =
        Arrays.stream(controller.getMethods())
            .filter(method -> method.getName().equals(methodName))
            .toList();
    return !methods.isEmpty()
        && methods.stream().allMatch(ApplicantProgramRoutesDisabledProgramTest::hasAction);
  }

  private static boolean hasAction(AnnotatedElement element) {
    List<Class<?>> actions = Arrays.asList(actionsOn(element));
    return actions.contains(ProgramDisabledAction.class)
        || actions.contains(ProgramAccessAction.class);
  }

  private static Class<?>[] actionsOn(AnnotatedElement element) {
    With with = element.getAnnotation(With.class);
    return with == null ? new Class<?>[0] : with.value();
  }
}
