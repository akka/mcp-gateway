package io.akka.mcp.gateway.testsupport;

/** A token connector as an operator would set it up in {@code token-mcps}, for tests that stand a fake upstream behind it. */
public final class TokenMcpFixtures {

    public static final String ID = "test-token-service";
    public static final String NAME = "Test Token Service";
    public static final String TOOL_PREFIX = "TestToken_";

    public static final String OAUTH_CLIENT_ID = "operator:registered-client";
    public static final String OAUTH_CLIENT_SECRET_ENV = "GATEWAY_TEST_OAUTH_CLIENT_SECRET";
    /** What the Maven test configuration sets {@link #OAUTH_CLIENT_SECRET_ENV} to. */
    public static final String OAUTH_CLIENT_SECRET = "oauth-client-secret-0123456789";

    private TokenMcpFixtures() {}

    /** The HOCON setting that adds the connector, pointing at {@code mcpUrl} and gated by {@code oktaAppId}. */
    public static String setting(String mcpUrl, String oktaAppId) {
        return "token-mcps = \"\"\"" + entries(entry(mcpUrl, oktaAppId)) + "\"\"\"";
    }

    public static String entry(String mcpUrl, String oktaAppId) {
        return """
                {"id":"%s","name":"%s","tool-prefix":"%s","mcp-url":"%s","okta-app-id":"%s"}
                """.formatted(ID, NAME, TOOL_PREFIX, mcpUrl, oktaAppId).strip();
    }

    /** The HOCON setting that adds the connector as an OAuth sign-in connector. */
    public static String oauthSetting(String mcpUrl, String oktaAppId) {
        var entry = """
                {"id":"%s","name":"%s","tool-prefix":"%s","mcp-url":"%s","okta-app-id":"%s","auth":"oauth"}
                """.formatted(ID, NAME, TOOL_PREFIX, mcpUrl, oktaAppId).strip();
        return "token-mcps = \"\"\"" + entries(entry) + "\"\"\"";
    }

    /** The HOCON setting that adds an OAuth connector that uses a client the operator registered with the server. */
    public static String preRegisteredOAuthSetting(String mcpUrl, String oktaAppId) {
        var entry = """
                {"id":"%s","name":"%s","tool-prefix":"%s","mcp-url":"%s","okta-app-id":"%s","auth":"oauth",
                 "oauth-client-id":"%s","oauth-client-secret-env":"%s"}
                """.formatted(ID, NAME, TOOL_PREFIX, mcpUrl, oktaAppId, OAUTH_CLIENT_ID, OAUTH_CLIENT_SECRET_ENV).strip();
        return "token-mcps = \"\"\"" + entries(entry) + "\"\"\"";
    }

    public static String entries(String... entries) {
        return "[" + String.join(",", entries) + "]";
    }

    public static String oauthPath(String route) {
        return "/token-mcp-oauth/" + route;
    }

    /** The path of one of the connector's routes, such as {@code status}. */
    public static String path(String route) {
        return "/token-mcp/" + ID + "/" + route;
    }
}
