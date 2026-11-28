package io.akka.mcp.gateway.domain;

import java.util.Optional;

/**
 * How the gateway proves who it is to a token endpoint: not at all, as a public client, or with the secret held in the
 * environment variable it names. Only the variable's name is kept, never the secret.
 */
public record ClientAuth(Method method, Optional<String> secretEnv) {

    public enum Method { NONE, BASIC, POST }

    public static final ClientAuth NONE = new ClientAuth(Method.NONE, Optional.empty());

    public static ClientAuth basic(String secretEnv) {
        return new ClientAuth(Method.BASIC, Optional.of(secretEnv));
    }

    public static ClientAuth post(String secretEnv) {
        return new ClientAuth(Method.POST, Optional.of(secretEnv));
    }

    /** A state kept before the setting existed has none, which means a public client. */
    public static ClientAuth orNone(ClientAuth kept) {
        return kept == null ? NONE : kept;
    }
}
