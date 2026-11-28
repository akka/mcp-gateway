package io.akka.mcp.gateway.api;

import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import io.akka.mcp.gateway.domain.UserSession;
import io.akka.mcp.gateway.testsupport.FakeMcpServer;
import io.akka.mcp.gateway.testsupport.FakeMcpServer.AdvertisedTool;
import io.akka.mcp.gateway.testsupport.FakeMcpServer.ReceivedRequest;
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
    private static final String HEADER = TokenMcpFixtures.EXTRA_HEADER_NAME;
    private static final String VALUE = TokenMcpFixtures.EXTRA_HEADER_VALUE;
    private static final FakeMcpServer WITH = FakeMcpServer.start().advertising(new AdvertisedTool("get_item", true));
    private static final FakeMcpServer WITHOUT = FakeMcpServer.start().advertising(new AdvertisedTool("get_item", true));

    @AfterAll
    public static void stopUpstreams() {
        WITH.close();
        WITHOUT.close();
    }

    private static String entry(String id, String name, String prefix, FakeMcpServer upstream, String appId) {
        return """
                {"id":"%s","name":"%s","tool-prefix":"%s","mcp-url":"%s","okta-app-id":"%s"}"""
                .formatted(id, name, prefix, upstream.url(), appId);
    }

    @Override
    protected TestKit.Settings testKitSettings() {
        var entries = "[" + TokenMcpFixtures.withSetting(entry("with-header", "With Header", "With_", WITH, WITH_APP), TokenMcpFixtures.EXTRA_HEADER_SETTING)
                + "," + entry("without-header", "Without Header", "Without_", WITHOUT, WITHOUT_APP) + "]";
        return TestKit.Settings.DEFAULT.withAdditionalConfig("""
                token-mcps = \"\"\"%s\"\"\"
                mcp.base-url = "%s"
                okta.groups.reader = "%s"
                """.formatted(entries, GATEWAY_ORIGIN, TokenMcpIntegrationTest.READER_GROUP));
    }

    @BeforeEach
    public void freshUpstreamsAndReadOnlyPolicy() {
        for (var upstream : List.of(WITH, WITHOUT)) {
            upstream.forgetCalls();
            upstream.respondingNormally();
            upstream.refusingEveryToken();
        }
        GatewayFixtures.enableWritesOn(componentClient, List.of());
    }

    private record SignedIn(String email, String browserSession, String mcpToken) {}

    private SignedIn signIn() {
        var apps = List.of(new UserSession.App(WITH_APP, "With Header"), new UserSession.App(WITHOUT_APP, "Without Header"));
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

    private static List<String> methodsOf(FakeMcpServer upstream) {
        return upstream.receivedRequests().stream().map(ReceivedRequest::method).toList();
    }

    @Test
    public void theTestEnvironmentCarriesTheValue() {
        assertThat(System.getenv(TokenMcpFixtures.EXTRA_HEADER_ENV)).as("set by the Maven test configuration").isEqualTo(VALUE);
    }

    @Test
    public void connecting_sendsTheHeaderOnTheInitializeTheNotificationAndTheListing() {
        var token = "upstreamtoken-" + UUID.randomUUID();
        WITH.acceptingOnlyBearer(token);

        connect(signIn(), "with-header", token);

        assertThat(methodsOf(WITH)).contains("initialize", "notifications/initialized", "tools/list");
        assertThat(WITH.receivedRequests()).allSatisfy(request -> assertThat(request.header(HEADER)).isEqualTo(VALUE));
    }

    @Test
    public void aToolCall_sendsTheHeaderOnTheInitializeTheNotificationAndTheCall() {
        var token = "upstreamtoken-" + UUID.randomUUID();
        WITH.acceptingOnlyBearer(token);
        var user = signIn();
        connect(user, "with-header", token);
        WITH.forgetCalls();

        callTool(user, "With_get_item");

        assertThat(methodsOf(WITH)).contains("initialize", "notifications/initialized", "tools/call");
        assertThat(WITH.receivedRequests()).allSatisfy(request -> {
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

        assertThat(methodsOf(WITHOUT)).contains("initialize", "tools/list", "tools/call");
        assertThat(WITHOUT.receivedRequests()).allSatisfy(request -> assertThat(request.header(HEADER)).isNull());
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
