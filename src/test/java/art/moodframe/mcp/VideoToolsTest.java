package art.moodframe.mcp;

import art.moodframe.config.ApplicationConfig;
import art.moodframe.config.ConfigMocks;
import art.moodframe.model.ApiProvider;
import art.moodframe.service.brainstorm.VideoAnalysisService;
import art.moodframe.service.brainstorm.YouTubeInfoService;
import art.moodframe.service.provider.ProviderException;
import art.moodframe.service.provider.gemini.GeminiApiService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The tool {@code analyze_video} on a mocked Gemini and lookup of the videos. */
class VideoToolsTest {

    private static final String LINK = "https://youtu.be/dQw4w9WgXcQ";

    private final ApplicationConfig config = ConfigMocks.config();
    private final GeminiApiService gemini = mock(GeminiApiService.class);
    private final YouTubeInfoService youTube = mock(YouTubeInfoService.class);
    private final McpTools tools = new McpTools();

    @BeforeEach
    void setUp() {
        new VideoTools(config, new VideoAnalysisService(gemini, youTube)).addTo(tools);
        gemini(true, true);
        when(youTube.info("dQw4w9WgXcQ")).thenReturn(CompletableFuture.completedFuture(
                new YouTubeInfoService.Info("Roter Sand", 213)));
    }

    private void gemini(boolean key, boolean enabled) {
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(key);
        when(config.accounts().isEnabled(ApiProvider.GOOGLE_GEMINI)).thenReturn(enabled);
    }

    private JsonNode call(String arguments) {
        return tools.call("analyze_video", McpTools.parse(arguments));
    }

    private String error(String arguments) {
        JsonNode result = call(arguments);
        assertTrue(result.path("isError").asBoolean(), result.toString());
        return result.path("content").get(0).path("text").asText();
    }

    @Test
    void geminiWatchesThePartOfTheVideoWithTheQuestion() {
        ArgumentCaptor<String> instruction = ArgumentCaptor.forClass(String.class);
        when(gemini.analyzeYouTubeVideo(eq("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), eq(42), eq(65),
                instruction.capture())).thenReturn(CompletableFuture.completedFuture("- [0:50] 52 m high"));

        JsonNode result = call("{\"url\":\"" + LINK + "\",\"question\":\"How high is it?\",\"startSeconds\":42,"
                + "\"endSeconds\":65}");

        assertFalse(result.path("isError").asBoolean(), result.toString());
        JsonNode video = result.path("structuredContent");
        assertEquals("- [0:50] 52 m high", video.path("text").asText());
        assertEquals("Roter Sand", video.path("title").asText());
        assertEquals(213, video.path("durationSeconds").asInt());
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s", video.path("url").asText());
        assertTrue(instruction.getValue().contains("How high is it?") && instruction.getValue().contains("English"),
                instruction.getValue());
    }

    @Test
    void withoutAKeyOfGeminiItTellsSoAndContactsNobody() {
        gemini(false, true);
        assertTrue(error("{\"url\":\"" + LINK + "\"}").startsWith("No API key for Google Gemini"));
        gemini(true, false);
        assertTrue(error("{\"url\":\"" + LINK + "\"}").contains("is disabled"));

        verifyNoInteractions(gemini, youTube);
    }

    @Test
    void aWrongLinkOrRangeIsRefused() {
        assertTrue(error("{\"url\":\"https://example.org/v\"}").contains("no link of a YouTube video"));
        assertTrue(error("{\"url\":\"" + LINK + "\",\"startSeconds\":65,\"endSeconds\":42}").contains("endSeconds"));
        assertTrue(error("{}").contains("'url' is required"));
        verifyNoInteractions(gemini, youTube);
    }

    @Test
    void theWholeVideoNeedsNoQuestionAndAnUnknownTitleIsNull() {
        when(youTube.info("dQw4w9WgXcQ")).thenReturn(CompletableFuture.completedFuture(
                new YouTubeInfoService.Info("", 0)));
        when(gemini.analyzeYouTubeVideo(anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(CompletableFuture.completedFuture("A lighthouse"));

        JsonNode video = call("{\"url\":\"" + LINK + "\"}").path("structuredContent");

        assertTrue(video.path("title").isNull() && video.path("durationSeconds").isNull(), video.toString());
        verify(gemini).analyzeYouTubeVideo(anyString(), eq(0), eq(0), anyString());
    }

    @Test
    void aFailureOfGeminiIsToldInEnglish() {
        when(gemini.analyzeYouTubeVideo(anyString(), anyInt(), anyInt(), anyString())).thenReturn(
                CompletableFuture.failedFuture(ProviderException.localized("brainstorm.video.error.timeout")));

        String message = error("{\"url\":\"" + LINK + "\"}");

        assertTrue(message.startsWith("The tool failed: ") && !message.contains("brainstorm."), message);
    }
}
