package io.akka.mcp.gateway.application;

import io.akka.mcp.gateway.domain.ClientAuth;
import io.akka.mcp.gateway.testsupport.TokenMcpFixtures;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

public class ClientCredentialsTest {

    private static final String SECRET_ENV = TokenMcpFixtures.OAUTH_CLIENT_SECRET_ENV;
    private static final String SECRET = TokenMcpFixtures.OAUTH_CLIENT_SECRET;
    private static final String FORM = "grant_type=authorization_code&code=abc";

    @Test
    public void aPublicClient_sendsItsIdInTheForm_andNoSecret() {
        var signed = ClientCredentials.sign(ClientAuth.NONE, "client-1", FORM).orElseThrow();

        assertThat(signed.form()).isEqualTo(FORM + "&client_id=client-1");
        assertThat(signed.authorization()).isEmpty();
    }

    @Test
    public void basic_putsTheEncodedIdAndSecretInTheAuthorizationHeader_andNotInTheForm() {
        var signed = ClientCredentials.sign(ClientAuth.basic(SECRET_ENV), "operator:client one", FORM).orElseThrow();

        var expected = Base64.getEncoder().encodeToString(("operator%3Aclient+one:" + SECRET).getBytes(StandardCharsets.UTF_8));
        assertThat(signed.authorization()).contains("Basic " + expected);
        assertThat(signed.form()).isEqualTo(FORM).doesNotContain(SECRET);
    }

    @Test
    public void post_putsTheIdAndSecretInTheForm_andSendsNoAuthorizationHeader() {
        var signed = ClientCredentials.sign(ClientAuth.post(SECRET_ENV), "client-1", FORM).orElseThrow();

        assertThat(signed.form()).isEqualTo(FORM + "&client_id=client-1&client_secret=" + SECRET);
        assertThat(signed.authorization()).isEmpty();
    }

    @Test
    public void aMethodThatNeedsASecretWhoseVariableIsNotSet_signsNothing() {
        assertThat(ClientCredentials.sign(ClientAuth.basic("GATEWAY_TEST_VARIABLE_THAT_IS_NOT_SET"), "client-1", FORM)).isEmpty();
        assertThat(ClientCredentials.sign(ClientAuth.post("GATEWAY_TEST_VARIABLE_THAT_IS_NOT_SET"), "client-1", FORM)).isEmpty();
    }

    @Test
    public void theSignedRequest_printsNothing() {
        var signed = ClientCredentials.sign(ClientAuth.post(SECRET_ENV), "client-1", FORM).orElseThrow();

        assertThat(signed.toString()).doesNotContain(SECRET);
    }
}
