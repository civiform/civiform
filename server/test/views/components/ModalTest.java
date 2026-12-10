package views.components;

import static j2html.TagCreator.div;
import static j2html.TagCreator.text;
import static org.assertj.core.api.Assertions.assertThat;
import static play.api.test.Helpers.stubLangs;
import static play.test.Helpers.stubMessagesApi;
import static scala.collection.JavaConverters.asScalaIteratorConverter;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import org.junit.Test;
import play.i18n.Lang;
import play.i18n.Langs;
import play.i18n.MessagesApi;
import services.MessageKey;

public final class ModalTest {

  private static final Modal.Builder MODAL_BUILDER =
      Modal.builder()
          .setModalId("modal-id")
          .setContent(div().with(text("content")))
          .setModalTitle("Modal Title");

  @Test
  public void buildsModal_withIdTitleAndContent() {
    Modal modal = MODAL_BUILDER.build();
    String rendered = modal.getContainerTag().render();

    assertThat(rendered).contains("<div id=\"modal-id\"");
    assertThat(rendered).contains("<div>content</div>");
    assertThat(rendered).contains("Modal Title");
  }

  @Test
  public void buildsModal_withSetWidth() {
    Modal modal = MODAL_BUILDER.setWidth(Modal.Width.THIRD).build();
    String rendered = modal.getContainerTag().render();

    assertThat(rendered).contains("w-1/3");
  }

  @Test
  public void buildsModal_noMessages_usesDefaultClose() {
    Modal modal =
        Modal.builder()
            .setModalId("modal-id")
            .setContent(div().with(text("content")))
            .setModalTitle("Modal Title")
            .build();
    String rendered = modal.getContainerTag().render();

    assertThat(rendered).contains("aria-label=\"Close\"");
  }

  @Test
  public void buildsModal_withMessages_usesCloseFromMessage() {
    Lang lang = Lang.forCode("es-US");

    // Note: There's a bit of an API mismatch in Play, where [stubMessagesApi] expects
    // classes in the play.i18n package but [stubLangs] expects classes in the
    // play.api.i18n package, which is why the same Lang is created twice.
    Langs allLangs =
        new Langs(
            stubLangs(
                asScalaIteratorConverter(
                        ImmutableList.of(play.api.i18n.Lang.get("es-US").get()).iterator())
                    .asScala()
                    .toSeq()));

    MessagesApi messagesApi =
        stubMessagesApi(
            ImmutableMap.of(
                lang.code(), ImmutableMap.of(MessageKey.BUTTON_CLOSE.getKeyName(), "es-US-Close")),
            allLangs);
    Modal modal =
        Modal.builder()
            .setModalId("modal-id")
            .setContent(div().with(text("content")))
            .setModalTitle("Modal Title")
            .setMessages(messagesApi.preferred(ImmutableList.of(lang)))
            .build();
    String rendered = modal.getContainerTag().render();

    assertThat(rendered).contains("aria-label=\"es-US-Close\"");
  }
}
