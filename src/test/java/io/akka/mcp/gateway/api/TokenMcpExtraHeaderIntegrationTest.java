package io.akka.mcp.gateway.api;

import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import io.akka.mcp.gateway.application.TokenConnectionEntity;
import io.akka.mcp.gateway.domain.UserSession;
import io.akka.mcp.gateway.testsupport.FakeMcpServer;
import io.akka.mcp.gateway.testsupport.FakeMcpServer.AdvertisedTool;
import io.akka.mcp.gateway.testsupport.GatewayFixtures;
import io.akka.mcp.gateway.testsupport.LogCapture;
import io.akka.mcp.gateway.testsupport.TokenMcpFixtures;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A connector with an extra header sends it, with the value of the environment variable it names, on every request to its
 * server, and nothing else holds that value. A connector without one sends no such header.
 */
public class TokenMcpExtraHeaderIntegrationTest extends TestKitSupport {

    private static final String GATEWAY_ORIGIN = "http://localhost:9000";
    private static final String WITH_APP = "with-header-app-under-test";
    private static final String WITHOUT_APP = "without-header-app-under-test";
    private static final String FRESH_APP = "fresh-header-app-under-test";
    private static final String HEADER = TokenMcpFixtures.EXTRA_HEADER_NAME;
    private static final String VALUE = TokenMcpFixtures.EXTRA_HEADER_VALUE;
    private static final FakeMcpServer WITH = FakeMcpServer.start().advertising(new AdvertisedTool("get_item", true));
    private static final FakeMcpServer FRESH = FakeMcpServer.start().advertising(new AdvertisedTool("get_item", true));
    private static final FakeMcpServer WITHOUT = FakeMcpServer.start().advertising(new AdvertisedTool("get_item", true));

    @AfterAll
    public static void stopUpstreams() {
        WITH.close();
        WITHOUT.close();
        FRESH.close();
    }

    private static String entry(String id, String name, String prefix, FakeMcpServer upstream, String appId) {
        return """
                {"id":"%s","name":"%s","tool-prefix":"%s","mcp-url":"%s","okta-app-id":"%s"}"""
                .formatted(id, name, prefix, upstream.url(), appId);
    }

    @Override
    protected TestKit.Settings testKitSettings() {
        var entries = "[" + TokenMcpFixtures.withSetting(entry("with-header", "With Header", "With_", WITH, WITH_APP), TokenMcpFixtures.EXTRA_HEADER_SETTING)
                + "," + entry("without-header", "Without Header", "Without_", WITHOUT, WITHOUT_APP)
                + "," + TokenMcpFixtures.withSetting(entry("fresh-header", "Fresh Header", "Fresh_", FRESH, FRESH_APP), TokenMcpFixtures.EXTRA_HEADER_SETTING) + "]";
        return TestKit.Settings.DEFAULT.withAdditionalConfig("""
                token-mcps = \"\"\"%s\"\"\"
                mcp.base-url = "%s"
                okta.groups.reader = "%s"
                """.formatted(entries, GATEWAY_ORIGIN, TokenMcpIntegrationTest.READER_GROUP));
    }

    @BeforeEach
    public void freshUpstreamsAndReadOnlyPolicy() {
        for (var upstream : List.of(WITH, WITHOUT, FRESH)) {
            upstream.forgetCalls();
            upstream.respondingNormally();
            upstream.refusingEveryToken();
        }
        GatewayFixtures.enableWritesOn(componentClient, List.of());
    }

    private record SignedIn(String email, String browserSession, String mcpToken) {}

    private SignedIn signIn() {
        var apps = List.of(new UserSession.App(WITH_APP, "With Header"), new UserSession.App(WITHOUT_APP, "Without Header"),
                new UserSession.App(FRESH_APP, "Fresh Header"));
        var email = "extra-header-" + UUID.randomUUID() + "@lightbend.com";
        return new SignedIn(email, GatewayFixtures.browserSession(componentClient, email, List.of(), apps),
                GatewayFixtures.mcpToken(componentClient, email, List.of(TokenMcpIntegrationTest.READER_GROUP), apps));
    }

    private String connect(SignedIn user, String connectorId, String token) {
        var response = httpClient.POST("/token-mcp/" + connectorId + "/connect")
                .addHeader("Cookie", "SESSION=" + user.browserSession())
                .addHeader("Origin", GATEWAY_ORIGIN)
                .withRequestBody(new TokenMcpEndpoint.ConnectRequest(token))
                .invoke();
        assertThat(response.status().intValue()).as("connecting").isEqualTo(200);
        return response.body().utf8String();
    }

    private String get(SignedIn user, String path) {
        return httpClient.GET(path).addHeader("Cookie", "SESSION=" + user.browserSession()).invoke().body().utf8String();
    }

    private String rpc(SignedIn user, Map<String, Object> request) {
        return httpClient.POST("/mcp")
                .addHeader("Authorization", "Bearer " + user.mcpToken())
                .withRequestBody(request)
                .responseBodyAs(String.class)
                .invoke().body();
    }

    private String callTool(SignedIn user, String toolName) {
        return rpc(user, Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/call", "params", Map.of("name", toolName, "arguments", Map.of())));
    }

    @Test
    public void connectingAndCalling_sendTheHeaderOnEveryRequestMadeWithTheToken() {
        var token = "upstreamtoken-" + UUID.randomUUID();
        WITH.acceptingOnlyBearer(token);
        var user = signIn();

        connect(user, "with-header", token);

        assertThat(WITH.receivedRequests()).isNotEmpty().allSatisfy(request -> {
            assertThat(request.header(HEADER)).isEqualTo(VALUE);
            assertThat(request.header("Authorization")).isEqualTo("Bearer " + token);
        });

        WITH.forgetCalls();
        callTool(user, "With_get_item");

        assertThat(WITH.receivedRequests()).isNotEmpty().allSatisfy(request -> {
            assertThat(request.header(HEADER)).isEqualTo(VALUE);
            assertThat(request.header("Authorization")).isEqualTo("Bearer " + token);
        });
    }

    @Test
    public void testingTheConnection_sendsTheHeader() {
        var token = "upstreamtoken-" + UUID.randomUUID();
        WITH.acceptingOnlyBearer(token);
        var user = signIn();
        connect(user, "with-header", token);
        WITH.forgetCalls();

        var response = httpClient.POST("/token-mcp/with-header/test")
                .addHeader("Cookie", "SESSION=" + user.browserSession())
                .addHeader("Origin", GATEWAY_ORIGIN)
                .invoke();

        assertThat(response.status().intValue()).isEqualTo(200);
        assertThat(WITH.receivedRequests()).isNotEmpty().allSatisfy(request -> {
            assertThat(request.header(HEADER)).isEqualTo(VALUE);
            assertThat(request.header("Authorization")).isEqualTo("Bearer " + token);
        });
    }

    @Test
    public void listingToolsWhileConnectedWithNothingCached_sendsTheHeader() {
        var token = "upstreamtoken-" + UUID.randomUUID();
        FRESH.acceptingOnlyBearer(token);
        var user = signIn();
        componentClient.forKeyValueEntity(TokenConnectionEntity.keyFor("fresh-header", user.email()))
                .method(TokenConnectionEntity::connect).invoke(token);

        var listing = rpc(user, Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list"));

        assertThat(listing).contains("Fresh_get_item");
        assertThat(FRESH.receivedRequests()).isNotEmpty().allSatisfy(request -> {
            assertThat(request.header(HEADER)).isEqualTo(VALUE);
            assertThat(request.header("Authorization")).isEqualTo("Bearer " + token);
        });
    }

    @Test
    public void aConnectorWithoutTheSetting_sendsNoSuchHeader() {
        var token = "upstreamtoken-" + UUID.randomUUID();
        WITHOUT.acceptingOnlyBearer(token);
        var user = signIn();

        connect(user, "without-header", token);
        callTool(user, "Without_get_item");

        assertThat(WITHOUT.receivedRequests()).isNotEmpty().allSatisfy(request -> assertThat(request.header(HEADER)).isNull());
    }

    @Test
    public void theValue_isInNoLogLine_andNoRouteReturnsIt() throws Throwable {
        var token = "upstreamtoken-" + UUID.randomUUID();
        WITH.acceptingOnlyBearer(token);
        var user = signIn();
        var answers = new ArrayList<String>();

        var logged = LogCapture.during(() -> {
            answers.add(connect(user, "with-header", token));
            answers.add(get(user, "/token-mcp/with-header/status"));
            answers.add(get(user, "/token-mcp/connectors"));
            answers.add(rpc(user, Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list")));
            answers.add(callTool(user, "With_get_item"));
            answers.add(callTool(user, "howto_connect_with_header"));
            WITH.respondingWithStatus(503);
            answers.add(callTool(user, "With_get_item"));
        });

        assertThat(String.join("\n", logged)).doesNotContain(VALUE);
        assertThat(String.join("\n", answers)).contains("With_get_item").doesNotContain(VALUE);
    }
}
