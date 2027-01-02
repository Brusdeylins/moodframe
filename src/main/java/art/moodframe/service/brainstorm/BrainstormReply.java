package art.moodframe.service.brainstorm;

import art.moodframe.model.BrainstormDraft;
import art.moodframe.model.ResearchNote;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * A parsed AI reply of the brainstorm chat: the chat text, quick replies and the updated draft.
 *
 * @since 1.7.0
 */
public class BrainstormReply {

    /** The number of steps of the brainstorm process. */
    public static final int MAX_STEP = 8;

    private final int step;
    private final String message;
    private final List<String> quickReplies;
    private final BrainstormDraft draft;
    private List<ResearchNote> research = List.of();
    private List<Integer> skippedSteps = List.of();
    private List<Integer> doneSteps = List.of();
    private int round = 1;
    private boolean adoption;
    private int imagesToGenerate;

    private BrainstormReply(int step, String message, List<String> quickReplies, BrainstormDraft draft) {
        this.step = step;
        this.message = message;
        this.quickReplies = quickReplies;
        this.draft = draft;
    }

    /**
     * Parses the raw text of an AI reply.
     *
     * <p>Tolerates a surrounding Markdown code fence or text around the JSON object.</p>
     *
     * @param raw the raw reply text
     * @return the parsed reply
     * @throws IllegalArgumentException if the text holds no valid reply JSON
     */
    public static BrainstormReply parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("empty reply");
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("reply holds no JSON object");
        }

        try {
            JSONObject json = new JSONObject(raw.substring(start, end + 1));
            String message = json.optString("message", "").trim();
            if (message.isEmpty()) {
                throw new IllegalArgumentException("reply has no message");
            }

            List<String> quickReplies = new ArrayList<>();
            JSONArray replies = json.optJSONArray("quick_replies");
            for (int i = 0; replies != null && i < replies.length() && quickReplies.size() < 4; i++) {
                String reply = replies.optString(i, "").trim();
                if (!reply.isEmpty()) {
                    quickReplies.add(reply);
                }
            }

            JSONObject draftJson = json.optJSONObject("draft");
            BrainstormDraft draft = draftJson != null ? BrainstormJson.draft(draftJson) : new BrainstormDraft();
            if ("video".equals(json.optString("media_type"))) {
                draft.setMediaType("video");
            }
            BrainstormReply reply = new BrainstormReply(
                    Math.max(1, Math.min(MAX_STEP, json.optInt("step", 1))), message, quickReplies, draft);
            List<Integer> skipped = new ArrayList<>();
            JSONArray skippedArray = json.optJSONArray("skipped_steps");
            for (int i = 0; skippedArray != null && i < skippedArray.length(); i++) {
                int skippedStep = skippedArray.optInt(i, 0);
                if (skippedStep >= 1 && skippedStep <= MAX_STEP && !skipped.contains(skippedStep)) {
                    skipped.add(skippedStep);
                }
            }
            reply.skippedSteps = skipped;
            List<Integer> done = new ArrayList<>();
            JSONArray doneArray = json.optJSONArray("done_steps");
            for (int i = 0; doneArray != null && i < doneArray.length(); i++) {
                int doneStep = doneArray.optInt(i, 0);
                if (doneStep >= 1 && doneStep <= MAX_STEP && !done.contains(doneStep)) {
                    done.add(doneStep);
                }
            }

            /*  An older reply names no done steps: every step before the current one that was not skipped is done  */
            for (int doneStep = 1; doneArray == null && doneStep < reply.step; doneStep++) {
                if (!skipped.contains(doneStep)) {
                    done.add(doneStep);
                }
            }
            reply.doneSteps = done;
            reply.round = Math.max(1, json.optInt("round", 1));
            return reply;
        } catch (JSONException e) {
            throw new IllegalArgumentException("reply is not valid JSON", e);
        }
    }

    /**
     * The answer to a user who confirms adopting the draft in the chat: it has no message and no draft, the window
     * adopts the draft it shows.
     *
     * @return the reply
     */
    static BrainstormReply adoption() {
        BrainstormReply reply = new BrainstormReply(MAX_STEP, "", List.of(), new BrainstormDraft());
        reply.adoption = true;
        return reply;
    }

    /** Whether the user confirmed adopting the shown draft, so the window adopts it instead of showing a message. */
    public boolean isAdoption() {
        return adoption;
    }

    /**
     * The answer to a user who confirms generating the draft in the chat: as {@link #adoption()} without message and
     * draft, the window generates the draft it shows and stays open.
     *
     * @param images the number of images
     * @return the reply
     */
    static BrainstormReply generation(int images) {
        BrainstormReply reply = new BrainstormReply(MAX_STEP, "", List.of(), new BrainstormDraft());
        reply.imagesToGenerate = images;
        return reply;
    }

    /** The number of images the user confirmed to generate of the shown draft in the background, 0 for none. */
    public int getImagesToGenerate() {
        return imagesToGenerate;
    }

    /** Whether the window acts on the shown draft, by adopting or generating it, instead of showing a message. */
    public boolean isAction() {
        return adoption || imagesToGenerate > 0;
    }

    public int getStep() {
        return step;
    }

    public String getMessage() {
        return message;
    }

    public List<String> getQuickReplies() {
        return quickReplies;
    }

    public BrainstormDraft getDraft() {
        return draft;
    }

    /** The steps before the current one that the AI skipped (they are shown struck through). */
    public List<Integer> getSkippedSteps() {
        return skippedSteps;
    }

    /**
     * The finished steps, also those after the current one when a round went back to an earlier step. An older reply
     * without them counts every step before the current one that was not skipped.
     */
    public List<Integer> getDoneSteps() {
        return doneSteps;
    }

    /** The image of the chat this reply works on, counted from 1; an older reply without it is in round 1. */
    public int getRound() {
        return round;
    }

    /** The research the AI did for this reply, in the order of the calls. */
    public List<ResearchNote> getResearch() {
        return research;
    }

    public void setResearch(List<ResearchNote> research) {
        this.research = research;
    }
}
