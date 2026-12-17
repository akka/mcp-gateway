package io.akka.mcp.gateway.application;

import io.akka.mcp.gateway.testsupport.TokenMcpFixtures;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

public class ClientCredentialsTest {

    private static final String FORM = "grant_type=authorization_code&code=abc";

    @Test
    public void aClientWithASecret_sendsItsFormEncodedIdAndSecretByHttpBasic_andNotInTheForm() {
        var signed = ClientCredentials.sign(Optional.of(TokenMcpFixtures.OAUTH_CLIENT_SECRET_ENV), "my client:1", FORM).orElseThrow();

        var expected = Base64.getEncoder().encodeToString(("my+client%3A1:s3cr3t%7E%2B%2F%3D%25value").getBytes(StandardCharsets.UTF_8));
        assertThat(signed.authorization()).contains("Basic " + expected);
        assertThat(signed.form()).isEqualTo(FORM);
    }

    @Test
    public void aSecretVariableThatHoldsNothing_signsNothing() {
        assertThat(ClientCredentials.sign(Optional.of("GATEWAY_TEST_VARIABLE_THAT_IS_NOT_SET"), "client-1", FORM)).isEmpty();
    }
}
