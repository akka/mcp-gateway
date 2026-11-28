package io.akka.mcp.gateway.application;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

/** Adds a client's credentials to a token endpoint request: HTTP Basic for a client with a secret, its id in the form for a public one. */
final class ClientCredentials {

    /** The form to send and, for a client with a secret, the {@code Authorization} header to send with it. */
    record Signed(String form, Optional<String> authorization) {
        @Override
        public String toString() {
            return "Signed[hidden]";
        }
    }

    private ClientCredentials() {}

    /** Empty when the client has a secret and the environment variable that should hold it holds nothing. */
    static Optional<Signed> sign(Optional<String> secretEnv, String clientId, String form) {
        if (secretEnv.isEmpty()) return Optional.of(new Signed(form + "&client_id=" + OAuthGrant.encode(clientId), Optional.empty()));
        return secretIn(secretEnv.get()).map(secret -> new Signed(form, Optional.of("Basic " + Base64.getEncoder().encodeToString(
                (OAuthGrant.encode(clientId) + ":" + OAuthGrant.encode(secret)).getBytes(StandardCharsets.UTF_8)))));
    }

    private static Optional<String> secretIn(String variable) {
        return Optional.ofNullable(System.getenv(variable)).map(String::strip).filter(secret -> !secret.isEmpty());
    }
}
