package controllers.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableMap;
import com.typesafe.config.ConfigFactory;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.Test;

public final class ApiPaginationTokenSerializerTest {

  private final ApiPaginationTokenSerializer serializer =
      new ApiPaginationTokenSerializer(
          ConfigFactory.parseString("play.http.secret.key = \"test-secret\""), new ObjectMapper());

  @Test
  public void deserialize_tokenFromSerialize_roundTrips() {
    ApiPaginationTokenPayload payload =
        new ApiPaginationTokenPayload(
            new ApiPaginationTokenPayload.PageSpec("42", 10), ImmutableMap.of("toDate", "2022"));

    ApiPaginationTokenPayload result = serializer.deserialize(serializer.serialize(payload));

    assertThat(result.getPageSpec()).isEqualTo(payload.getPageSpec());
    assertThat(result.getRequestSpec()).isEqualTo(payload.getRequestSpec());
  }

  @Test
  public void deserialize_tooShortToBeBase64_throwsBadApiRequest() {
    assertThatThrownBy(() -> serializer.deserialize("x"))
        .isInstanceOf(BadApiRequestException.class)
        .hasMessage("Page token is not valid");
  }

  @Test
  public void deserialize_validBase64ButNotAToken_throwsBadApiRequestWithoutClassName() {
    String notAToken =
        Base64.getEncoder().encodeToString("not json".getBytes(StandardCharsets.UTF_8));

    assertThatThrownBy(() -> serializer.deserialize(notAToken))
        .isInstanceOf(BadApiRequestException.class)
        .hasMessage("Page token is not valid");
  }

  @Test
  public void deserialize_jsonNull_throwsBadApiRequest() {
    String token = Base64.getEncoder().encodeToString("null".getBytes(StandardCharsets.UTF_8));

    assertThatThrownBy(() -> serializer.deserialize(token))
        .isInstanceOf(BadApiRequestException.class)
        .hasMessage("Page token is not valid");
  }

  @Test
  public void deserialize_jsonWithoutPayload_throwsBadApiRequest() {
    String token = Base64.getEncoder().encodeToString("{}".getBytes(StandardCharsets.UTF_8));

    assertThatThrownBy(() -> serializer.deserialize(token))
        .isInstanceOf(BadApiRequestException.class)
        .hasMessage("Page token is not valid");
  }

  @Test
  public void deserialize_invalidBase64Characters_throwsBadApiRequest() {
    assertThatThrownBy(() -> serializer.deserialize("not*base64!"))
        .isInstanceOf(BadApiRequestException.class)
        .hasMessage("Page token is not valid");
  }
}
