package io.akka.mcp.gateway.api;

import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.akka.mcp.gateway.application.OAuthRegistrationEntity;
import io.akka.mcp.gateway.application.OAuthTokenConnectionEntity;
import io.akka.mcp.gateway.application.TokenConnectionEntity;
import io.akka.mcp.gateway.domain.OAuthClientRegistration;
import io.akka.mcp.gateway.domain.OAuthTokenConnection.Tokens;
import io.akka.mcp.gateway.domain.UserSession;
import io.akka.mcp.gateway.testsupport.FakeMcpServer;
import io.akka.mcp.gateway.testsupport.FakeMcpServer.AdvertisedTool;
import io.akka.mcp.gateway.testsupport.FakeOAuthServer;
import io.akka.mcp.gateway.testsupport.GatewayFixtures;
import io.akka.mcp.gateway.testsupport.LogCapture;
import io.akka.mcp.gateway.testsupport.TokenMcpFixtures;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An OAuth connector with a client the operator registered does not register the gateway. The gateway authenticates to the
 * token endpoint with that client's secret for the code exchange and every renewal, and keeps the secret out of every answer and log line. A fake server with PKCE and client secrets stands in
 * for the real one, and the test plays the browser.
 */
public class TokenMcpOAuthPreRegisteredClientIntegrationTest extends TestKitSupport {

    private static final String READER_GROUP = "mcp-gateway-reader";
    private static final String APP_ID = "oauth-preregistered-app-id-under-test";
    private static final String GATEWAY_ORIGIN = "http://localhost:9000";
    private static final String GET_ITEM = TokenMcpFixtures.TOOL_PREFIX + "get_item";
    private static final String STATUS_PATH = "/token-mcp/" + TokenMcpFixtures.ID + "/status";
    private static final String CLIENT_ID = TokenMcpFixtures.OAUTH_CLIENT_ID;
    private static final String SECRET = TokenMcpFixtures.OAUTH_CLIENT_SECRET;
    private static final String SECRET_ENV = TokenMcpFixtures.OAUTH_CLIENT_SECRET_ENV;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final FakeMcpServer UPSTREAM = FakeMcpServer.start().advertising(new AdvertisedTool("get_item", true));
    private static final FakeOAuthServer OAUTH = FakeOAuthServer.mountedOn(UPSTREAM);
    private static final AtomicBoolean TOOLS_CACHED = new AtomicBoolean();

    @AfterAll
    public static void stopFakeUpstream() {
        UPSTREAM.close();
    }

    @Override
    protected TestKit.Settings testKitSettings() {
        return TestKit.Settings.DEFAULT.withAdditionalConfig("""
                %s
                mcp.base-url = "%s"
                okta.groups.reader = "%s"
                """.formatted(TokenMcpFixtures.preRegisteredOAuthSetting(UPSTREAM.url(), APP_ID), GATEWAY_ORIGIN, READER_GROUP));
    }

    @BeforeEach
    public void freshUpstreamWithTheRegisteredClient() {
        UPSTREAM.forgetCalls();
        UPSTREAM.respondingNormally();
        UPSTREAM.advertising(new AdvertisedTool("get_item", true));
        OAUTH.reset().withPreRegisteredClient(CLIENT_ID, SECRET);
        componentClient.forKeyValueEntity(TokenMcpFixtures.ID).method(OAuthRegistrationEntity::forget).invoke();
        GatewayFixtures.enableWritesOn(componentClient, List.of());
    }

    private record SignedIn(String email, String browserSession, String mcpToken) {}

    private record Reply(int status, String body, String location) {}

    private SignedIn signIn() {
        var apps = List.of(new UserSession.App(APP_ID, TokenMcpFixtures.NAME));
        var email = "preregistered-" + UUID.randomUUID() + "@lightbend.com";
        return new SignedIn(email, GatewayFixtures.browserSession(componentClient, email, List.of(), apps),
                GatewayFixtures.mcpToken(componentClient, email, List.of(READER_GROUP), apps));
    }

    private Reply get(String path, SignedIn user) {
        var response = httpClient.GET(path).addHeader("Cookie", "SESSION=" + user.browserSession()).invoke();
        return new Reply(response.status().intValue(), response.body().utf8String(),
                response.httpResponse().getHeader("Location").map(header -> header.value()).orElse(""));
    }

    private Reply startConnecting(SignedIn user) {
        return get(TokenMcpFixtures.oauthPath(TokenMcpFixtures.ID + "/connect"), user);
    }

    private Reply returnToGateway(SignedIn user, String code, String state) {
        return get("/token-mcp-oauth/callback?code=" + code + "&state=" + state, user);
    }

    private Reply completeSignIn(SignedIn user) {
        var started = startConnecting(user);
        assertThat(started.status()).as("sign-in starts with a redirect").isEqualTo(302);
        return returnToGateway(user, OAUTH.approve(started.location()), FakeOAuthServer.queryOf(URI.create(started.location())).get("state"));
    }

    private boolean connected(SignedIn user) throws Exception {
        return MAPPER.readTree(get(STATUS_PATH, user).body()).path("connected").asBoolean();
    }

    private JsonNode callTool(SignedIn user, String toolName) throws Exception {
        var response = httpClient.POST("/mcp")
                .addHeader("Authorization", "Bearer " + user.mcpToken())
                .withRequestBody(Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/call", "params", Map.of("name", toolName, "arguments", Map.of())))
                .responseBodyAs(String.class)
                .invoke();
        return MAPPER.readTree(response.body());
    }

    private static boolean isToolError(JsonNode response) {
        return response.path("result").path("isError").asBoolean(false);
    }

    private static String toolText(JsonNode response) {
        return response.path("result").path("content").path(0).path("text").asText();
    }

    private static String basicHeader() {
        var credentials = URLEncoder.encode(CLIENT_ID, StandardCharsets.UTF_8) + ":" + URLEncoder.encode(SECRET, StandardCharsets.UTF_8);
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    private Optional<OAuthClientRegistration> keptRegistration() {
        return componentClient.forKeyValueEntity(TokenMcpFixtures.ID).method(OAuthRegistrationEntity::get).invoke().registration();
    }

    private SignedIn userWithTokens(Duration issuedAgo, Duration expiresIn) {
        if (!TOOLS_CACHED.get()) {
            cacheTheTools();
            TOOLS_CACHED.set(true);
        }
        return seededUser(issuedAgo, expiresIn);
    }

    private void cacheTheTools() {
        var user = seededUser(Duration.ofMinutes(1), Duration.ofHours(1));
        var test = httpClient.POST("/token-mcp/" + TokenMcpFixtures.ID + "/test")
                .addHeader("Cookie", "SESSION=" + user.browserSession()).addHeader("Origin", GATEWAY_ORIGIN).invoke();
        assertThat(test.body().utf8String()).as("caching the tools").contains(GET_ITEM);
    }

    private SignedIn seededUser(Duration issuedAgo, Duration expiresIn) {
        var user = signIn();
        var direct = OAUTH.issueDirectly();
        var now = Instant.now();
        var tokens = Tokens.issued(direct.accessToken(), Optional.of(direct.refreshToken()), now.minus(issuedAgo), now.plus(expiresIn), CLIENT_ID,
                UPSTREAM.url() + "/oauth2/token", UPSTREAM.url() + "/mcp");
        componentClient.forKeyValueEntity(TokenConnectionEntity.keyFor(TokenMcpFixtures.ID, user.email()))
                .method(OAuthTokenConnectionEntity::connect).invoke(tokens);
        return user;
    }

    @Test
    public void signingIn_registersNothingAlthoughTheServerOffersRegistration_sendsTheRegisteredClientId_andAuthenticatesTheCodeExchangeWithHttpBasic()
            throws Exception {
        var user = signIn();
        var started = startConnecting(user);

        assertThat(started.status()).isEqualTo(302);
        assertThat(FakeOAuthServer.queryOf(URI.create(started.location())).get("client_id")).isEqualTo(CLIENT_ID);

        var callback = returnToGateway(user, OAUTH.approve(started.location()), FakeOAuthServer.queryOf(URI.create(started.location())).get("state"));

        assertThat(callback.status()).isEqualTo(302);
        assertThat(OAUTH.registrations()).isEmpty();
        assertThat(keptRegistration()).isEmpty();
        assertThat(OAUTH.tokenRequestAuthorizations()).containsExactly(basicHeader());
        assertThat(OAUTH.tokenRequests()).singleElement().satisfies(form ->
                assertThat(form).containsEntry("grant_type", "authorization_code").doesNotContainKeys("client_id", "client_secret"));
        assertThat(connected(user)).isTrue();
        assertThat(toolText(callTool(user, GET_ITEM))).isEqualTo("handled get_item");
    }

    @Test
    public void aServerWithoutARegistrationEndpoint_canBeSignedInTo() throws Exception {
        OAUTH.withoutARegistrationEndpoint();
        var user = signIn();

        assertThat(completeSignIn(user).status()).isEqualTo(302);

        assertThat(connected(user)).isTrue();
    }

    @Test
    public void aRenewal_authenticatesWithTheSecret_andKeepsTheUserConnected() throws Exception {
        var user = userWithTokens(Duration.ofHours(1), Duration.ofSeconds(-5));

        var reply = callTool(user, GET_ITEM);

        assertThat(isToolError(reply)).as(toolText(reply)).isFalse();
        assertThat(OAUTH.refreshGrants()).isEqualTo(1);
        assertThat(OAUTH.tokenRequestAuthorizations()).containsExactly(basicHeader());
        assertThat(connected(user)).isTrue();
    }

    @Test
    public void aSecretTheServerDoesNotAccept_failsClosedAtSignIn() throws Exception {
        OAUTH.withPreRegisteredClient(CLIENT_ID, "a-different-secret");
        var user = signIn();

        assertThat(completeSignIn(user).status()).isEqualTo(502);

        assertThat(OAUTH.issued()).isEmpty();
        assertThat(connected(user)).isFalse();
    }

    @Test
    public void aSecretTheServerDoesNotAcceptAtRenewal_isTriedAgainLater_andDisconnectsNoOne() throws Exception {
        OAUTH.withPreRegisteredClient(CLIENT_ID, "a-different-secret");
        var user = userWithTokens(Duration.ofHours(1), Duration.ofSeconds(-5));

        var reply = callTool(user, GET_ITEM);

        assertThat(isToolError(reply)).isTrue();
        assertThat(OAUTH.refreshGrants()).isZero();
        assertThat(connected(user)).isTrue();
    }

    @Test
    public void theSecret_isInNoLogLineAndNoAnswer() throws Throwable {
        var answers = new ArrayList<String>();
        var signingIn = signIn();
        var renewing = userWithTokens(Duration.ofHours(1), Duration.ofSeconds(-5));

        var logged = LogCapture.during(() -> {
            answers.add(completeSignIn(signingIn).body());
            answers.add(callTool(renewing, GET_ITEM).toString());
            OAUTH.withPreRegisteredClient(CLIENT_ID, "a-different-secret");
            answers.add(completeSignIn(signIn()).body());
            answers.add(callTool(userWithTokens(Duration.ofHours(1), Duration.ofSeconds(-5)), GET_ITEM).toString());
        });

        var everything = String.join("\n", logged) + String.join("\n", answers);
        assertThat(everything).doesNotContain(SECRET).doesNotContain(URLEncoder.encode(SECRET, StandardCharsets.UTF_8))
                .doesNotContain(basicHeader().substring("Basic ".length()));
    }
}
