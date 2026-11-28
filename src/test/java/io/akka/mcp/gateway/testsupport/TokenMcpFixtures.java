package io.akka.mcp.gateway.testsupport;

/** A token connector as an operator would set it up in {@code token-mcps}, for tests that stand a fake upstream behind it. */
public final class TokenMcpFixtures {

    public static final String ID = "test-token-service";
    public static final String NAME = "Test Token Service";
    public static final String TOOL_PREFIX = "TestToken_";

    public static final String EXTRA_HEADER_NAME = "X-Extra-Test";
    public static final String EXTRA_HEADER_ENV = "GATEWAY_TEST_EXTRA_HEADER_VALUE";
    /** What the Maven test configuration sets {@link #EXTRA_HEADER_ENV} to. */
    public static final String EXTRA_HEADER_VALUE = "extra-header-test-value-0123456789";
    public static final String EXTRA_HEADER_SETTING =
            "\"extra-header\":{\"name\":\"" + EXTRA_HEADER_NAME + "\",\"value-env\":\"" + EXTRA_HEADER_ENV + "\"}";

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

    /** The same entry with one more setting, such as {@link #EXTRA_HEADER_SETTING}. */
    public static String withSetting(String entry, String setting) {
        return entry.substring(0, entry.length() - 1) + "," + setting + "}";
    }

    public static String oauthEntry(String mcpUrl, String oktaAppId) {
        return withSetting(entry(mcpUrl, oktaAppId), "\"auth\":\"oauth\"");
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
