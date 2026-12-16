package io.akka.mcp.gateway.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class WorkspaceSlidesMcpClientTest {

    private static WorkspaceSlidesMcpClient client() {
        return new WorkspaceSlidesMcpClient(null, "https://slidesmcp.googleapis.com/mcp/v1", "0oaGoogleAppIdUnderTest");
    }

    @Test
    public void identifiesItselfAsWorkspaceSlides() {
        assertThat(client().getMcpId()).isEqualTo("google-workspace-slides");
        assertThat(client().getMcpName()).isEqualTo("Google Workspace — Slides");
        assertThat(client().getRequiredOktaAppId()).isEqualTo("0oaGoogleAppIdUnderTest");
    }

    @Test
    public void canHandle_onlySlidesPrefixedTools() {
        assertThat(client().canHandle("Workspace_GoogleSlides_read_presentation")).isTrue();
        assertThat(client().canHandle("Workspace_GoogleSheets_get_values")).isFalse();
        assertThat(client().canHandle(null)).isFalse();
    }

    @Test
    public void requiresThePresentationsScope() {
        assertThat(WorkspaceSlidesMcpClient.REQUIRED_SCOPE).isEqualTo("https://www.googleapis.com/auth/presentations");
    }

    @Test
    public void isConnected_notConfigured_isFalse() {
        var unconfigured = new WorkspaceSlidesMcpClient(null, "", "0oaGoogleAppIdUnderTest");
        assertThat(unconfigured.isConnected("user@example.com")).isFalse();
    }

    @Test
    public void howTo_tellsPreSlidesConnectionsToReconnect() {
        var howTo = client().howTo("https://gateway.example.com");
        assertThat(howTo.markdownBody()).contains("https://gateway.example.com").contains("disconnect and connect it");
    }
}
