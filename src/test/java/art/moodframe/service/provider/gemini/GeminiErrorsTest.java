package art.moodframe.service.provider.gemini;

import art.moodframe.service.provider.ApiHttpException;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The error answers of Gemini become exceptions with their status and a localized message. */
class GeminiErrorsTest {

    private static String error(String message) {
        return "{\"error\": {\"code\": 400, \"message\": \"" + message + "\"}}";
    }

    @Test
    void geminiKeepsTheStatusSoTheAccountCheckCanDecide() {
        ApiHttpException auth = GeminiErrors.http(403, error("API key not valid"), GeminiErrors.Call.IMAGE);
        assertEquals(403, auth.getStatusCode());
        assertTrue(ApiHttpException.isDefinite(auth));
        assertEquals("Gemini API authentication failed. Please check your API key in the settings.",
                auth.getMessage(Locale.ENGLISH));
        assertEquals("Gemini API Authentifizierung fehlgeschlagen. Bitte überprüfen Sie Ihren API-Schlüssel in den "
                + "Einstellungen.", auth.getMessage(Locale.GERMAN));

        ApiHttpException quota = GeminiErrors.http(429, error("Quota exceeded. Try again in 30s. Details"),
                GeminiErrors.Call.IMAGE);
        assertFalse(ApiHttpException.isDefinite(quota));
        assertEquals("Gemini API quota exceeded. Try again in 30s.", quota.getMessage(Locale.ENGLISH));
    }

    /*  an answer with HTTP 429 as Gemini sends it: the exceeded quota and the time to wait  */
    private static String exceeded(String quotaId, String retryDelay) {
        return """
                {"error": {"code": 429, "status": "RESOURCE_EXHAUSTED",
                  "message": "You exceeded your current quota, please check your plan and billing details. More",
                  "details": [
                    {"@type": "type.googleapis.com/google.rpc.QuotaFailure", "violations": [{"quotaId": "%s"}]},
                    {"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "%s"}]}}
                """.formatted(quotaId, retryDelay);
    }

    @Test
    void geminiTellsTheFreeTierForEveryCallAndStaysUndecided() {
        for (GeminiErrors.Call call : GeminiErrors.Call.values()) {
            ApiHttpException free = GeminiErrors.http(429,
                    exceeded("GenerateRequestsPerDayPerProjectPerModel-FreeTier", "55s"), call);
            assertTrue(free.getMessage(Locale.ENGLISH).contains("is on the free tier"), call.name());
            assertTrue(free.getMessage(Locale.GERMAN).contains("Gratis-Modus"), call.name());
            assertFalse(ApiHttpException.isDefinite(free), call.name());
        }
    }

    @Test
    void geminiTellsWhichLimitIsExceededElseItsReason() {
        assertEquals("The daily limit of the Gemini API is reached. Google resets it at midnight Pacific Time.",
                GeminiErrors.http(429, exceeded("GenerateRequestsPerDayPerProjectPerModel", "55s"),
                        GeminiErrors.Call.CHAT).getMessage(Locale.ENGLISH));
        assertEquals("Gemini API quota exceeded. Please try again in 55s.",
                GeminiErrors.http(429, exceeded("GenerateRequestsPerMinutePerProjectPerModel", "55s"),
                        GeminiErrors.Call.OMNI).getMessage(Locale.ENGLISH));
        assertEquals("Gemini API quota exceeded: You exceeded your current quota. On the free tier, please enable "
                + "billing in Google AI Studio, otherwise try again later.", GeminiErrors.http(429,
                error("You exceeded your current quota. More"), GeminiErrors.Call.CHAT).getMessage(Locale.ENGLISH));
        assertEquals("Gemini API quota exceeded. Please wait a moment and try again.",
                GeminiErrors.http(429, "", GeminiErrors.Call.CHAT).getMessage(Locale.ENGLISH));
        assertEquals("The AI did not respond (HTTP 503)",
                GeminiErrors.http(503, "", GeminiErrors.Call.CHAT).getMessage(Locale.ENGLISH));
    }

    @Test
    void geminiNamesTheCauseOfAnInvalidRequestPerCall() {
        assertEquals("Invalid prompt. Please check your input.", GeminiErrors.http(400,
                error("The prompt is too long"), GeminiErrors.Call.IMAGE).getMessage(Locale.ENGLISH));
        assertEquals("Invalid request: Unsupported aspect ratio", GeminiErrors.http(400,
                error("Unsupported aspect ratio. Use 16:9"), GeminiErrors.Call.IMAGE).getMessage(Locale.ENGLISH));
        assertEquals("The input image is too large", GeminiErrors.http(400,
                error("The input image is too large"), GeminiErrors.Call.OMNI).getMessage(Locale.ENGLISH));
        assertEquals("Video is not publicly accessible", GeminiErrors.http(403,
                error("The video is private"), GeminiErrors.Call.VIDEO_ANALYSIS).getMessage(Locale.ENGLISH));
        assertEquals("Gemini API server error. Please try again later.",
                GeminiErrors.http(503, "Service Unavailable", GeminiErrors.Call.IMAGE).getMessage(Locale.ENGLISH));
    }

    @Test
    void geminiShowsItsReasonUnlessTheInputImageItselfIsRefused() {
        assertEquals("Invalid request: Transparent image generation is not supported by this model",
                GeminiErrors.http(400, error("Transparent image generation is not supported by this model."),
                        GeminiErrors.Call.IMAGE).getMessage(Locale.ENGLISH));
        assertEquals("Invalid image. Please use another image.", GeminiErrors.http(400,
                error("Invalid image"), GeminiErrors.Call.IMAGE).getMessage(Locale.ENGLISH));
        assertEquals("Invalid image. Please use another image.", GeminiErrors.http(400,
                error("Unable to process input image"), GeminiErrors.Call.IMAGE).getMessage(Locale.ENGLISH));
    }
}
