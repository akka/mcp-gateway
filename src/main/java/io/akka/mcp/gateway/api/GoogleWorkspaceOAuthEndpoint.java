package io.akka.mcp.gateway.api;

import akka.javasdk.annotations.Acl;
import akka.javasdk.annotations.http.HttpEndpoint;
import akka.javasdk.client.ComponentClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.typesafe.config.Config;
import io.akka.mcp.gateway.application.GoogleWorkspaceConnectionEntity;
import io.akka.mcp.gateway.application.McpClients;
import io.akka.mcp.gateway.application.RemoteMcpClient;
import io.akka.mcp.gateway.application.WorkspaceDocsMcpClient;
import io.akka.mcp.gateway.application.WorkspaceSheetsMcpClient;
import io.akka.mcp.gateway.application.WorkspaceSlidesMcpClient;
import io.akka.mcp.gateway.domain.GoogleWorkspaceConnection;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@HttpEndpoint("/googleworkspace/oauth")
@Acl(allow = @Acl.Matcher(principal = Acl.Principal.INTERNET))
public class GoogleWorkspaceOAuthEndpoint extends AbstractStaticOAuthEndpoint {

    private static final String GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token";

    // Union of scopes for Drive, Docs, Sheets, Slides, Gmail, Calendar, granted together under one client-id so a file
    // touched by one product's MCP is reachable from the others (drive.file is per-client-id, not per-server).
    // Taken from the per-server lists in https://developers.google.com/workspace/guides/configure-mcp-servers,
    // leaving out full `drive`, `https://mail.google.com/` (permanent delete) and full `calendar`
    // (calendar settings/ACLs).
    private static final String GOOGLE_WORKSPACE_SCOPE = String.join(" ",
            "openid",
            "email",
            // Drive: read any file, write only files the app created or the user opened with it
            "https://www.googleapis.com/auth/drive.readonly",
            "https://www.googleapis.com/auth/drive.file",
            // Docs, Sheets and Slides: read and write every document, spreadsheet and presentation the user can edit
            "https://www.googleapis.com/auth/documents",
            WorkspaceSheetsMcpClient.REQUIRED_SCOPE,
            WorkspaceSlidesMcpClient.REQUIRED_SCOPE,
            // Gmail: search/read and drafts. No gmail.modify, so applying/removing labels is deliberately
            // unsupported. Note gmail.compose also permits sending mail.
            "https://www.googleapis.com/auth/gmail.readonly",
            "https://www.googleapis.com/auth/gmail.compose",
            // Calendar: list calendars, read/write events, free/busy
            "https://www.googleapis.com/auth/calendar.calendarlist.readonly",
            "https://www.googleapis.com/auth/calendar.events",
            "https://www.googleapis.com/auth/calendar.events.freebusy");

    private final String workspaceRedirectUri;
    private final String workspaceClientId;
    private final String workspaceClientSecret;
    private final List<RemoteMcpClient> workspaceClients;

    public GoogleWorkspaceOAuthEndpoint(ComponentClient componentClient, Config config) {
        super(componentClient, config);
        this.workspaceRedirectUri = config.getString("google-workspace.redirect-uri");
        this.workspaceClientId = config.getString("google-workspace.client-id");
        this.workspaceClientSecret = config.getString("google-workspace.client-secret");
        this.workspaceClients = McpClients.workspaceClients(componentClient, config);
    }

    @Override
    protected ConnectionStatus fetchConnectionStatus(String email) {
        var connection = componentClient
                .forKeyValueEntity(email)
                .method(GoogleWorkspaceConnectionEntity::getStatus)
                .invoke();
        return new ConnectionStatus(connection.isConnected(), connection.tokenExpiresAt());
    }

    @Override protected String getClientId() { return workspaceClientId; }
    @Override protected String getAuthorizationEndpoint() { return GOOGLE_AUTH_ENDPOINT; }
    @Override protected String getTokenEndpoint() { return GOOGLE_TOKEN_ENDPOINT; }
    @Override protected String getScope() { return GOOGLE_WORKSPACE_SCOPE; }
    @Override protected String getExtraAuthParams() { return "&access_type=offline&prompt=consent"; }

    @Override
    protected void storePendingOAuth(String email, String state, String codeVerifier, String clientId, String tokenEndpoint) {
        componentClient.forKeyValueEntity(email).method(GoogleWorkspaceConnectionEntity::initiatePkceOAuth)
                .invoke(new GoogleWorkspaceConnectionEntity.InitiateCommand(state, codeVerifier, clientId, tokenEndpoint));
    }

    @Override protected String getRedirectUri() { return workspaceRedirectUri; }
    @Override protected String getClientSecret() { return workspaceClientSecret; }

    @Override
    protected Optional<PendingOAuthState> validatePendingState(String email, String state) {
        var connection = componentClient.forKeyValueEntity(email).method(GoogleWorkspaceConnectionEntity::getStatus).invoke();
        if (!connection.isValidOAuthState(state)) return Optional.empty();
        return Optional.of(new PendingOAuthState(connection.clientId(), connection.codeVerifier(), connection.tokenEndpoint()));
    }

    @Override
    protected void storeToken(String email, String accessToken, String refreshToken, Instant expiresAt, String state) {
        componentClient.forKeyValueEntity(email).method(GoogleWorkspaceConnectionEntity::storeToken)
                .invoke(new GoogleWorkspaceConnectionEntity.StoreTokenCommand(accessToken, refreshToken, expiresAt, state));
    }

    @Override
    protected void onTokenStored(String email, JsonNode tokenJson) {
        if (!tokenJson.hasNonNull("scope")) return;
        componentClient.forKeyValueEntity(email).method(GoogleWorkspaceConnectionEntity::recordGrantedScopes)
                .invoke(new GoogleWorkspaceConnectionEntity.RecordGrantedScopesCommand(
                        GoogleWorkspaceConnection.scopesFrom(tokenJson.get("scope").asText())));
    }

    @Override
    protected void clearConnection(String email) {
        componentClient.forKeyValueEntity(email).method(GoogleWorkspaceConnectionEntity::disconnect).invoke();
    }

    @Override
    protected Optional<String> fetchAccessToken(String email) {
        var connection = componentClient.forKeyValueEntity(email).method(GoogleWorkspaceConnectionEntity::getStatus).invoke();
        return connection.isConnected() ? Optional.of(connection.accessToken()) : Optional.empty();
    }

    @Override protected String getProviderLabel() { return "Google Workspace"; }

    // /test uses this — Docs is a representative sanity check for the shared connection.
    @Override
    protected RemoteMcpClient createMcpClient() {
        return workspaceClients.stream()
                .filter(client -> client.getMcpId().equals(WorkspaceDocsMcpClient.MCP_ID))
                .findFirst()
                .orElseThrow();
    }

    // After connect, prime the tools/list cache for every downstream Workspace MCP.
    @Override
    protected List<RemoteMcpClient> mcpClientsToWarm() {
        return workspaceClients;
    }
}
