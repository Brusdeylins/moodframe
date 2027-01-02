package art.moodframe.service.brainstorm;

import art.moodframe.service.provider.gemini.GeminiApiService;

/**
 * Lets Gemini watch a public YouTube video and answer a question about it, for the brainstorm and the MCP tools. Each
 * analysis is one paid request to Gemini. Both methods wait for the network, so off the JavaFX thread.
 *
 * @since 2.1.15
 */
public class VideoAnalysisService {

    private static final String INSTRUCTION = "Someone plans an image or a video with an assistant and gave "
            + "this YouTube video%s. The request: \"%s\"\n"
            + "Watch it and answer the request; if it asks nothing, describe what matters for the picture (content, "
            + "look, people, text on screen). Then list the facts shown or said in the video that could go into the "
            + "picture (numbers, names, terms), one per line as \"- [m:ss] fact\", with its time in the whole video. "
            + "Write in %s, at most 300 words.";

    private final GeminiApiService gemini;
    private final YouTubeInfoService youTube;

    /**
     * Creates the service.
     *
     * @param gemini  the Gemini client, which watches the videos
     * @param youTube the lookup of the titles and lengths of the videos, null for none
     */
    public VideoAnalysisService(GeminiApiService gemini, YouTubeInfoService youTube) {
        this.gemini = gemini;
        this.youTube = youTube;
    }

    /**
     * Looks up the title and the length of a video.
     *
     * @param clip the video
     * @return the title and the length, empty values if unknown; never fails
     */
    public YouTubeInfoService.Info info(YouTubeClip clip) {
        return youTube != null ? youTube.info(clip.videoId()).join() : new YouTubeInfoService.Info("", 0);
    }

    /**
     * Lets Gemini watch a video, only the clip of its range.
     *
     * @param clip     the video with its range
     * @param question what to answer, empty to describe what matters for a picture
     * @param language the name of the language of the answer, for example "German"
     * @return the answer and the facts of the video with their times
     * @throws java.util.concurrent.CompletionException if Gemini could not watch the video
     */
    public String analyze(YouTubeClip clip, String question, String language) {
        String range = clip.hasRange() ? " (only the part " + clip.rangeLabel() + " counts)" : "";
        return gemini.analyzeYouTubeVideo(clip.watchUrlAt(0), clip.startSeconds(), clip.endSeconds(),
                INSTRUCTION.formatted(range, question, language)).join();
    }
}
