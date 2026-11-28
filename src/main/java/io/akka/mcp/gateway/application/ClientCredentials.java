package io.akka.mcp.gateway.application;

import io.akka.mcp.gateway.domain.ClientAuth;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

/** Adds a client's credentials to a token endpoint request, as its authentication method says. */
final class ClientCredentials {

    /** The form to send and, for HTTP Basic, the {@code Authorization} header to send with it. */
    record Signed(String form, Optional<String> authorization) {
        @Override
        public String toString() {
            return "Signed[hidden]";
        }
    }

    private ClientCredentials() {}

    /** Empty when the method needs a secret and the environment variable that should hold it has none. */
    static Optional<Signed> sign(ClientAuth auth, String clientId, String form) {
        return switch (auth.method()) {
            case NONE -> Optional.of(new Signed(form + "&client_id=" + OAuthGrant.encode(clientId), Optional.empty()));
            case BASIC -> secretOf(auth).map(secret -> new Signed(form, Optional.of("Basic " + Base64.getEncoder().encodeToString(
                    (OAuthGrant.encode(clientId) + ":" + OAuthGrant.encode(secret)).getBytes(StandardCharsets.UTF_8)))));
            case POST -> secretOf(auth).map(secret -> new Signed(
                    form + "&client_id=" + OAuthGrant.encode(clientId) + "&client_secret=" + OAuthGrant.encode(secret), Optional.empty()));
        };
    }

    private static Optional<String> secretOf(ClientAuth auth) {
        return auth.secretEnv().map(System::getenv).map(String::strip).filter(secret -> !secret.isEmpty());
    }
}
