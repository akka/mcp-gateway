package io.akka.mcp.gateway.application;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

public class OAuthTokenSourceTest {

    private static final String USER = "user@example.com";

    private static Optional<TokenMcpConfig.OAuthClient> client(String clientId) {
        return Optional.of(new TokenMcpConfig.OAuthClient(clientId, "CLIENT_SECRET"));
    }

    @Test
    public void withoutARegisteredClient_theKeyIsTheConnectorAndTheUser() {
        assertThat(OAuthTokenSource.keyFor("reports", Optional.empty(), USER)).isEqualTo(TokenConnectionEntity.keyFor("reports", USER));
    }

    @Test
    public void aRegisteredClient_getsItsOwnKey_soAnotherClientsTokensAreNeverFound() {
        var first = OAuthTokenSource.keyFor("reports", client("client-a"), USER);

        assertThat(first).isNotEqualTo(OAuthTokenSource.keyFor("reports", Optional.empty(), USER));
        assertThat(first).isNotEqualTo(OAuthTokenSource.keyFor("reports", client("client-b"), USER));
        assertThat(first).isEqualTo(OAuthTokenSource.keyFor("reports", client("client-a"), USER));
    }

    @Test
    public void theKeyOfARegisteredClient_isTheSameWhateverItsSecretVariable_andHoldsNoIdOrSecret() {
        var key = OAuthTokenSource.keyFor("reports", Optional.of(new TokenMcpConfig.OAuthClient("client:a", "ONE")), USER);

        assertThat(key).isEqualTo(OAuthTokenSource.keyFor("reports", Optional.of(new TokenMcpConfig.OAuthClient("client:a", "TWO")), USER));
        assertThat(key).doesNotContain("client:a").endsWith(":" + USER);
    }
}
