package controllers.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static play.inject.Bindings.bind;
import static play.mvc.Http.Status.OK;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import controllers.WithMockedProfiles;
import models.QuestionModel;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import play.mvc.Http.Request;
import play.mvc.Result;
import repository.VersionRepository;
import services.LocalizedStrings;
import services.cloud.PublicStorageClient;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.StaticContentQuestionDefinition;
import support.cloud.FakePublicStorageClient;

/**
 * Checks the question image size limit on the question edit page. Uses {@link
 * FakePublicStorageClient}, whose limit differs from the 1 MB default in cloud.conf.
 */
public final class AdminQuestionControllerImageLimitTest extends WithMockedProfiles {

  private AdminQuestionController controller;

  @BeforeClass
  public static void setupInjectorWithFakePublicStorage() {
    setupInjectorWithExtraBinding(
        bind(PublicStorageClient.class).to(FakePublicStorageClient.class));
  }

  @Before
  public void setUp() {
    resetDatabase();
    createGlobalAdminWithMockedProfile();
    controller = instanceOf(AdminQuestionController.class);
  }

  @Test
  public void edit_staticQuestionWithImagesEnabled_showsConfiguredImageSizeLimit() {
    QuestionModel question =
        new QuestionModel(
            new StaticContentQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName("static-question")
                    .setDescription("static content description")
                    .setQuestionText(LocalizedStrings.withDefaultValue("Static content text"))
                    .build()));
    question.addVersion(instanceOf(VersionRepository.class).getDraftVersionOrCreate());
    question.save();
    Request request =
        fakeRequestBuilder()
            .addCSRFToken()
            .addCiviFormSetting("IMAGES_IN_QUESTION_FEATURE_ENABLED", "true")
            .build();

    Result result =
        controller.edit(request, question.id, /* redirectUrl= */ "").toCompletableFuture().join();

    assertThat(result.status()).isEqualTo(OK);
    int limitMb = instanceOf(PublicStorageClient.class).getFileLimitMb();
    // The fake's limit must differ from the 1 MB default, or this test can't tell them apart.
    assertThat(limitMb).isNotEqualTo(1);
    assertThat(contentAsString(result))
        .contains(String.format("The maximum size for image upload is %dMB.", limitMb));
    assertThat(contentAsString(result))
        .contains(String.format("data-file-limit-mb=\"%d\"", limitMb));
    assertThat(contentAsString(result))
        .contains(
            String.format(
                "Your file is too large. Please choose a file less than %d MB.", limitMb));
  }
}
