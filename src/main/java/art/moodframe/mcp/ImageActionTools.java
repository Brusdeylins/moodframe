package art.moodframe.mcp;

import art.moodframe.config.ApplicationConfig;
import art.moodframe.model.ApiProvider;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.service.chat.ChatLibrary;
import art.moodframe.service.chat.ThumbnailManager;
import art.moodframe.service.generation.EntryActions;
import art.moodframe.service.generation.GenerationOrder;
import art.moodframe.service.generation.GenerationService;
import art.moodframe.util.ImageSize;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

/**
 * The tools of the actions "Cut out" and "Upscale" of the full view: {@code cut_out} and {@code upscale} place the
 * very order of the full view ({@link EntryActions}) through the {@link GenerationService}, a new entry in the chat of
 * the image with the action and the source MCP; {@code preview_image_action} tells its format and cost without any
 * request. They refuse what the full view does not offer.
 *
 * @since 2.1.10
 */
class ImageActionTools {

    private static final List<String> KINDS = Stream.of(EntryAction.Kind.values()).map(Enum::name).toList();

    /*  an image checked for an action, with the resolution the action orders  */
    private record Checked(String imageId, ChatTools.Found image, File file, ImageSize size, String target) {
    }

    private final ApplicationConfig config;
    private final ChatLibrary chats;
    private final ThumbnailManager thumbnails;
    private final GenerationService generation;

    /**
     * Creates the tools.
     *
     * @param config     tells whether a key of Google Gemini is there
     * @param chats      the chats of the main window
     * @param thumbnails tells whether an image is really transparent, as the full view asks it
     * @param generation carries out the orders
     */
    ImageActionTools(ApplicationConfig config, ChatLibrary chats, ThumbnailManager thumbnails,
            GenerationService generation) {
        this.config = config;
        this.chats = chats;
        this.thumbnails = thumbnails;
        this.generation = generation;
    }

    /**
     * Adds the tools.
     *
     * @param tools where they are added
     */
    void addTo(McpTools tools) {
        ObjectNode image = McpTools.JSON.createObjectNode();
        image.set("imageId", McpTools.string("The ID of an image of a shown entry, see get_entry"));
        ObjectNode resolution = McpTools.choice("The resolution of the upscaled image, larger than the image; 8K "
                + "only for an image of more than 2K; without one, the smallest the image allows",
                EntryActions.UPSCALE_TARGETS, null);
        ObjectNode wait = McpTools.integer("Seconds to wait for the result; 0 returns at once", 0,
                GenerateTools.MAX_WAIT, GenerateTools.DEFAULT_WAIT);

        ObjectNode cutOut = image.deepCopy();
        cutOut.set("wait", wait);
        tools.add("cut_out", "Frees the subject of an image on a transparent background exactly as 'Cut out' of the "
                + "full view of MoodFrame: Nano Banana 3 with a fixed prompt, at the resolution closest to the image "
                + "(at most " + EntryAction.MAX_CUT_OUT + "), as a new entry in the chat of the image with action "
                + "CUT_OUT. This costs money at the provider, see preview_image_action for the cost. Answers like "
                + "generate. Refused without a key of Google Gemini, for a video, an image whose file cannot be read "
                + "and an image already cut out (made by cut_out, or transparent).",
                McpTools.input(cutOut, "imageId"), (JsonNode arguments) -> order(arguments, EntryAction.Kind.CUT_OUT));

        ObjectNode upscale = image.deepCopy();
        upscale.set("resolution", resolution);
        upscale.set("wait", wait);
        tools.add("upscale", "Enlarges an image exactly as 'Upscale' of the full view of MoodFrame: Nano Banana 3 at "
                + "the resolution, as a new entry in the chat of the image with action UPSCALE; a transparent image "
                + "stays transparent. This costs money at the provider, see preview_image_action for the cost. "
                + "Answers like generate. Refused without a key of Google Gemini, for a video, an image whose file "
                + "cannot be read and a resolution the image does not allow.",
                McpTools.input(upscale, "imageId"), (JsonNode arguments) -> order(arguments, EntryAction.Kind.UPSCALE));

        ObjectNode preview = McpTools.JSON.createObjectNode();
        preview.set("action", McpTools.choice("The action whose order is told", KINDS, null));
        preview.setAll(image);
        preview.set("resolution", resolution.deepCopy().put("description", "Only for UPSCALE: "
                + resolution.path("description").asText()));
        tools.add("preview_image_action", "Tells what cut_out or upscale would order, without any request and without "
                + "cost: the model, the aspect ratio and the resolution it makes, the estimated cost per image and "
                + "the cost in USD (null if unknown). Refuses exactly as these tools do.",
                McpTools.input(preview, "action", "imageId"), this::preview);
    }

    private McpTools.Result order(JsonNode arguments, EntryAction.Kind kind) throws McpTools.ToolException {
        Checked checked = check(arguments, kind);
        int wait = McpTools.number(arguments, "wait", 0, GenerateTools.MAX_WAIT, GenerateTools.DEFAULT_WAIT);
        GenerationOrder order;
        try {
            order = EntryActions.prepare(checked.image().chat(), kind, checked.target(), checked.file(),
                    ChatEntry.Source.MCP);
        }
        catch (IOException e) {
            throw new McpTools.ToolException("The file of the image '" + checked.imageId() + "' cannot be read: "
                    + e.getMessage());
        }
        return GenerateTools.submit(chats, generation, order, wait);
    }

    private McpTools.Result preview(JsonNode arguments) throws McpTools.ToolException {
        EntryAction.Kind kind = EntryAction.Kind.valueOf(McpTools.choice(arguments, "action", KINDS, null));
        Checked checked = check(arguments, kind);

        /*  The path stands in for the encoded image: the preview only counts it  */
        GenerationOrder order = EntryActions.order(checked.image().chat(), kind, checked.target(), checked.file(),
                checked.size(), checked.file().getPath(), ChatEntry.Source.MCP);
        GenerationService.Preview preview = generation.preview(order);
        ObjectNode result = McpTools.JSON.createObjectNode().put("action", kind.name())
                .put("imageId", checked.imageId());
        GenerateTools.format(result, order, preview);
        result.set("costPerImage", GenerateTools.cost(preview.costPerImage()));
        result.set("cost", GenerateTools.cost(preview.cost()));
        return new McpTools.Result(result);
    }

    /*  the image of the arguments and the resolution of the action, refused as the full view does not offer it  */
    private Checked check(JsonNode arguments, EntryAction.Kind kind) throws McpTools.ToolException {
        if (!config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI))
            throw new McpTools.ToolException("Cut out and Upscale order Nano Banana 3, which needs a key of Google "
                    + "Gemini; enter it in the settings of MoodFrame");
        String imageId = McpTools.text(arguments, "imageId");
        ChatTools.Found image = ChatTools.find(chats, imageId);
        File file = new File(image.path());
        ImageSize size = ImageSize.read(file.toPath());
        if (size == null)
            throw new McpTools.ToolException("The file of the image '" + imageId + "' cannot be read as an image: "
                    + image.path());

        if (kind == EntryAction.Kind.CUT_OUT) {
            if (EntryActions.alreadyCutOut(image.entry(), image.path(), thumbnails))
                throw new McpTools.ToolException("The image '" + imageId + "' is cut out already (made by Cut out, "
                        + "or transparent); upscale keeps its transparency");
            return new Checked(imageId, image, file, size, EntryActions.cutOutTarget(size));
        }

        /*  "Upscale" offers the targets larger than the image, the smallest of them without a choice  */
        String pixels = size.width() + " x " + size.height();
        List<String> allowed = EntryActions.UPSCALE_TARGETS.stream()
                .filter((String target) -> EntryActions.upscales(size, target)).toList();
        if (allowed.isEmpty())
            throw new McpTools.ToolException("The image '" + imageId + "' (" + pixels + " px) cannot be upscaled: "
                    + "no resolution of " + String.join(", ", EntryActions.UPSCALE_TARGETS) + " is larger");
        String target = arguments.hasNonNull("resolution")
                ? McpTools.choice(arguments, "resolution", EntryActions.UPSCALE_TARGETS, null) : allowed.get(0);
        if (!allowed.contains(target))
            throw new McpTools.ToolException("The image '" + imageId + "' (" + pixels + " px) cannot be upscaled to "
                    + target + "; it allows " + String.join(", ", allowed));
        return new Checked(imageId, image, file, size, target);
    }
}
