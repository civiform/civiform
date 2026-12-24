package controllers.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static play.api.test.Helpers.testServerPort;
import static play.mvc.Http.Status.BAD_REQUEST;
import static play.mvc.Http.Status.OK;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.route;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.FakeAdminClient;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import controllers.WithMockedProfiles;
import java.util.Locale;
import models.CategoryModel;
import models.ProgramModel;
import org.junit.Before;
import org.junit.Test;
import play.i18n.Lang;
import play.mvc.Http;
import play.mvc.Result;
import support.ProgramBuilder;

public final class AdminExportControllerTest extends WithMockedProfiles {
  private AdminExportController controller;

  @Before
  public void setUp() {
    resetDatabase();
    createGlobalAdminWithMockedProfile();
    controller = instanceOf(AdminExportController.class);
  }

  @Test
  public void index_ok_displaysJsonForTheSelectedProgram() {
    String draftProgramA = "a-program-draft";

    ProgramModel draftProgram = ProgramBuilder.newDraftProgram(draftProgramA).build();

    Result result = controller.index(fakeRequest(), draftProgram.id);
    String stringResult = contentAsString(result);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(stringResult).contains("Export a program");
    assertThat(stringResult)
        .contains("JSON export for " + draftProgram.getProgramDefinition().adminName());
    assertThat(stringResult).contains(draftProgramA);
  }

  @Test
  public void index_rendersPageWithUrls() {
    ProgramModel activeProgram = ProgramBuilder.newActiveProgram("active-program-1").build();

    Result result = controller.index(fakeRequest(), activeProgram.id);
    String stringResult = contentAsString(result);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(stringResult).contains("JSON export for active-program-1");
    assertThat(stringResult).contains(routes.AdminProgramController.index().url());
    assertThat(stringResult)
        .contains(routes.AdminExportController.downloadJson("active-program-1").url());
  }

  @Test
  public void index_invalidProgramId_badRequest() {
    Result result = controller.index(fakeRequest(), Long.MAX_VALUE);

    assertThat(result.status()).isEqualTo(BAD_REQUEST);
    assertThat(contentAsString(result)).contains("ID " + Long.MAX_VALUE + " could not be found");
  }

  @Test
  public void index_validProgram_rendersJsonPreview() {
    ProgramModel activeProgram = ProgramBuilder.newActiveProgram("active-program-1").build();

    Result result = controller.index(fakeRequest(), activeProgram.id);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Copy JSON");
    assertThat(contentAsString(result)).contains("Download JSON");
  }

  @Test
  public void index_removesProgramCategories() {
    ImmutableMap<Locale, String> translations =
        ImmutableMap.of(
            Lang.forCode("en-US").toLocale(), "Health", Lang.forCode("es-US").toLocale(), "Salud");
    CategoryModel category = new CategoryModel(translations);
    category.save();

    ProgramModel activeProgram =
        ProgramBuilder.newActiveProgram("active-program-1")
            .withCategories(ImmutableList.of(category))
            .build();
    Result result = controller.index(fakeRequest(), activeProgram.id);

    assertThat(contentAsString(result)).contains("&quot;categories&quot; : [ ]");
    assertThat(contentAsString(result)).doesNotContain("Health");
  }

  @Test
  public void downloadJson_downloadsJson() {
    String adminName = "fake-admin-name";

    Result result =
        controller.downloadJson(
            fakeRequestBuilder()
                .method("POST")
                .bodyForm(ImmutableMap.of("programJson", String.valueOf("")))
                .build(),
            adminName);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(result.contentType().get()).isEqualTo("application/json");
    assertThat(result.header("Content-Disposition")).isPresent();
    assertThat(result.header("Content-Disposition").get())
        .startsWith(String.format("attachment; filename=\"%s-exported", adminName));
  }

  @Test
  public void downloadJson_largeProgram_downloadsJson() {
    // Larger than Play's 100KB default limit for form bodies.
    String largeJson = String.format("{\"description\":\"%s\"}", "a".repeat(200 * 1024));

    // Go through the routes so that the body parser runs. The mocked profile only applies to direct
    // controller calls, so sign in first.
    Result loginResult =
        route(
            app,
            fakeRequestBuilder()
                .call(
                    controllers.routes.CallbackController.fakeAdmin(
                        FakeAdminClient.CLIENT_NAME, FakeAdminClient.GLOBAL_ADMIN))
                .header(Http.HeaderNames.HOST, "localhost:" + testServerPort()));
    Result result =
        route(
            app,
            fakeRequestBuilder()
                .call(routes.AdminExportController.downloadJson("large-program"))
                .header(Http.HeaderNames.HOST, "localhost:" + testServerPort())
                .session(loginResult.session().data())
                .bodyForm(ImmutableMap.of("programJson", largeJson)));

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).isEqualTo(largeJson);
  }
}
