package art.moodframe.mcp;

import art.moodframe.model.Chat;
import art.moodframe.model.ChatCost;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.model.EntryFrame;
import art.moodframe.model.EntryMood;
import art.moodframe.model.GeneratedImage;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.ModelParameters;
import art.moodframe.service.chat.ChatLibrary;
import art.moodframe.service.library.LibraryEvents;
import art.moodframe.util.DownloadsFolder;
import art.moodframe.util.ImageFormat;
import art.moodframe.util.ImageImport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The tools that read the chats: {@code list_chats}, {@code get_chat}, {@code get_entry} and {@code get_image}, and
 * {@code download_image}, which copies an image like the download button. They see what the main window shows,
 * nothing in the trash, and read the models through {@link ChatLibrary#read} on the thread of the call, without
 * waiting for the JavaFX thread; files are read outside of it.
 *
 * @since 2.1.0
 */
class ChatTools {

    /*  the long edge of a preview  */
    private static final int PREVIEW_EDGE = 1024;

    private static final List<String> SIZES = List.of("preview", "original");

    /*  an image found in the chats, copied out of the models, with its chat and entry  */
    record Found(String entryId, String path, boolean video, int width, int height, String chatName,
            LocalDateTime createdAt, Chat chat, ChatEntry entry) {

        /*  the name the download button gives the file, without numbering; reads the file, null without one  */
        String downloadName() {
            return path != null && Files.isRegularFile(Path.of(path))
                    ? DownloadsFolder.fileName(new File(path), chatName, createdAt) : null;
        }
    }

    private final ChatLibrary chats;
    private final LibraryEvents events;
    private final Path downloads;

    /**
     * Creates the tools.
     *
     * @param chats     the chats of the main window
     * @param events    where a download is reported for the status bar
     * @param downloads the Downloads folder of the user, {@code LibraryPaths.downloads()}
     */
    ChatTools(ChatLibrary chats, LibraryEvents events, Path downloads) {
        this.chats = chats;
        this.events = events;
        this.downloads = downloads;
    }

    /**
     * Adds the tools.
     *
     * @param tools where they are added
     */
    void addTo(McpTools tools) {
        tools.add("list_chats", "Lists the chats of MoodFrame in their order: id, name, number of entries, total cost "
                + "in USD (deleted images included), created and changed.",
                McpTools.input(McpTools.JSON.createObjectNode()), this::listChats);

        ObjectNode chat = McpTools.JSON.createObjectNode();
        chat.set("chatId", McpTools.string("The ID of the chat, see list_chats"));
        chat.set("offset", McpTools.integer("The number of entries to skip", 0, Integer.MAX_VALUE, 0));
        chat.set("limit", McpTools.integer("The maximum number of entries", 1, 100, 20));
        tools.add("get_chat", "Gets the entries of a chat page by page, oldest first: prompt of the user, mood, frame, "
                + "model (name and fixed id), status, image IDs, cost in USD, source (UI for the send button of "
                + "MoodFrame, MCP for generate, cut_out and upscale), action (CUT_OUT or UPSCALE for an entry made "
                + "by cut_out or upscale or the full view of MoodFrame, null for a generation).",
                McpTools.input(chat, "chatId"), this::getChat);

        ObjectNode entry = McpTools.JSON.createObjectNode();
        entry.set("entryId", McpTools.string("The ID of the chat entry, see get_chat"));
        tools.add("get_entry", "Gets a chat entry: status, error text, prompt of the user and final prompt, model, "
                + "mood and frame as used, cost in USD, source (UI for the send button of MoodFrame, MCP for "
                + "generate, cut_out and upscale), params (the parameters googleSearch, imageSearch, "
                + "transparentBackground and thinkingLevel the order sent; one it did not send is left out, {} for an "
                + "entry from before MoodFrame 2.1.10), action (null for a generation, else kind CUT_OUT or UPSCALE, "
                + "resolution, sourceImageId, the ID of the source image, null once it is deleted, and sourcePath) "
                + "and the images with file path, pixel size, file size and downloadName, the file name the download "
                + "button of MoodFrame gives the image (see download_image).",
                McpTools.input(entry, "entryId"), this::getEntry);

        ObjectNode image = McpTools.JSON.createObjectNode();
        image.set("imageId", McpTools.string("The ID of the image, see get_entry or get_chat"));
        image.set("size", McpTools.choice("'preview' scales the long edge to " + PREVIEW_EDGE + " px (JPEG, PNG for a "
                + "transparent image), 'original' returns the file as it is", SIZES, "preview"));
        tools.add("get_image", "Gets an image as MCP image content, as preview or original, with its file path and "
                + "downloadName, the file name the download button of MoodFrame gives it, like 'Lighthouse series "
                + "2026-11-16 17.36.17.png'; use it to save the image, or download_image.",
                McpTools.input(image, "imageId"), this::getImage);

        ObjectNode download = McpTools.JSON.createObjectNode();
        download.set("imageId", McpTools.string("The ID of the image or video, see get_entry or get_chat"));
        download.set("directory", McpTools.string("The absolute path of an existing folder; without one, "
                + "~/Downloads"));
        tools.add("download_image", "Copies the original file of an image or video into a folder like the download "
                + "button of MoodFrame: named by its chat and creation time like 'Lighthouse series 2026-11-16 "
                + "17.36.17.png', an existing file is kept and the copy numbered ' 2', ' 3'. Returns fileName and the "
                + "full path; the status bar of MoodFrame tells the download.",
                McpTools.input(download, "imageId"), this::downloadImage);
    }

    /*  what the main window shows: chats, entries and images not in the trash  */
    static boolean shown(Chat chat) {
        return !chat.isDeleted();
    }

    static boolean shown(ChatEntry entry) {
        return entry.getDeletedAt() == null;
    }

    static boolean shown(GeneratedImage image) {
        return !image.isInTrash() && image.getDeletedAt() == null;
    }

    private McpTools.Result listChats(JsonNode arguments) {
        ObjectNode result = McpTools.JSON.createObjectNode();
        result.set("chats", chats.read((List<Chat> all) -> {
            ArrayNode list = McpTools.JSON.createArrayNode();
            all.stream().filter(ChatTools::shown).forEach((Chat chat) -> list.add(summary(chat)));
            return list;
        }));
        return new McpTools.Result(result);
    }

    private McpTools.Result getChat(JsonNode arguments) throws McpTools.ToolException {
        String chatId = McpTools.text(arguments, "chatId");
        int offset = McpTools.number(arguments, "offset", 0, Integer.MAX_VALUE, 0);
        int limit = McpTools.number(arguments, "limit", 1, 100, 20);
        ObjectNode result = chats.read((List<Chat> all) -> {
            Chat chat = all.stream().filter((Chat candidate) -> candidate.getId().equals(chatId) && shown(candidate))
                    .findFirst().orElse(null);
            if (chat == null)
                return null;
            List<ChatEntry> entries = chat.getEntries().stream().filter(ChatTools::shown).toList();
            ObjectNode page = McpTools.JSON.createObjectNode();
            page.set("chat", summary(chat));
            page.put("total", entries.size()).put("offset", offset).put("limit", limit);
            ArrayNode items = page.putArray("entries");
            entries.stream().skip(offset).limit(limit).forEach((ChatEntry entry) -> items.add(entrySummary(entry)));
            return page;
        });
        if (result == null)
            throw new McpTools.ToolException("No chat with the ID '" + chatId + "', see list_chats");
        return new McpTools.Result(result);
    }

    private McpTools.Result getEntry(JsonNode arguments) throws McpTools.ToolException {
        String entryId = McpTools.text(arguments, "entryId");
        List<Found> images = new ArrayList<>();
        ObjectNode result = chats.read((List<Chat> all) -> {
            for (Chat chat : all)
                for (ChatEntry entry : chat.getEntries())
                    if (shown(chat) && shown(entry) && entry.getId().equals(entryId)) {
                        entry.getImages().stream().filter(ChatTools::shown)
                                .forEach((GeneratedImage image) -> images.add(found(chat, entry, image)));
                        return entryDetails(entry, all);
                    }
            return null;
        });
        if (result == null)
            throw new McpTools.ToolException("No chat entry with the ID '" + entryId + "', see get_chat");
        putDownloadNames((ArrayNode) result.path("images"), images);
        return new McpTools.Result(result);
    }

    private McpTools.Result getImage(JsonNode arguments) throws McpTools.ToolException, IOException {
        String imageId = McpTools.text(arguments, "imageId");
        String size = McpTools.choice(arguments, "size", SIZES, "preview");
        Found found = find(chats, imageId);

        /*  The original as it is; a preview only if the image is larger, else the original serves as preview  */
        byte[] data = Files.readAllBytes(Path.of(found.path()));
        String mimeType = mimeType(data);
        int width = found.width();
        int height = found.height();
        if ("preview".equals(size)) {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
            if (image == null)
                throw new McpTools.ToolException("No preview for the format of '" + imageId + "', ask for the "
                        + "original");
            width = image.getWidth();
            height = image.getHeight();
            if (Math.max(width, height) > PREVIEW_EDGE) {
                double scale = (double) PREVIEW_EDGE / Math.max(width, height);
                width = Math.max(1, (int) Math.round(width * scale));
                height = Math.max(1, (int) Math.round(height * scale));
                if (ImageImport.hasAlpha(image)) {
                    data = png(image, width, height);
                    mimeType = "image/png";
                }
                else {
                    data = jpeg(image, width, height);
                    mimeType = "image/jpeg";
                }
            }
        }

        ObjectNode result = McpTools.JSON.createObjectNode().put("imageId", imageId).put("entryId", found.entryId())
                .put("path", found.path()).put("downloadName", found.downloadName()).put("size", size)
                .put("mimeType", mimeType).put("width", width).put("height", height).put("bytes", data.length);
        return new McpTools.Result(result, new McpTools.Image(data, mimeType));
    }

    private McpTools.Result downloadImage(JsonNode arguments) throws McpTools.ToolException, IOException {
        String imageId = McpTools.text(arguments, "imageId");
        String directory = McpTools.optionalText(arguments, "directory");

        /*  ~/Downloads is created if missing, as by the download button; a given folder must exist  */
        Path folder = downloads;
        if (directory != null) {
            try {
                folder = Path.of(directory);
            }
            catch (InvalidPathException e) {
                folder = null;
            }
            if (folder == null || !folder.isAbsolute() || !Files.isDirectory(folder))
                throw new McpTools.ToolException("The argument 'directory' must be the absolute path of an "
                        + "existing folder, not '" + directory + "'");
        }
        Found found = file(chats, imageId);
        String fileName = DownloadsFolder.copy(new File(found.path()), found.chatName(), found.createdAt(),
                folder.toFile());
        events.changed(LibraryEvents.Kind.DOWNLOAD, fileName);
        return new McpTools.Result(McpTools.JSON.createObjectNode().put("imageId", imageId)
                .put("fileName", fileName).put("path", folder.resolve(fileName).toString()));
    }

    /*  a shown image or video with its file  */
    private static Found file(ChatLibrary chats, String imageId) throws McpTools.ToolException {
        Found found = chats.read((List<Chat> all) -> all.stream().filter(ChatTools::shown)
                .flatMap((Chat chat) -> chat.getEntries().stream().filter(ChatTools::shown)
                        .flatMap((ChatEntry entry) -> entry.getImages().stream()
                                .filter((GeneratedImage image) -> image.getId().equals(imageId) && shown(image))
                                .map((GeneratedImage image) -> found(chat, entry, image))))
                .findFirst().orElse(null));
        if (found == null)
            throw new McpTools.ToolException("No image with the ID '" + imageId + "', see get_entry");
        if (found.path() == null || !Files.isRegularFile(Path.of(found.path())))
            throw new McpTools.ToolException("The file of the image '" + imageId + "' is not available");
        return found;
    }

    /**
     * Finds a shown image with its file, which must not be a video.
     *
     * @param chats   the chats
     * @param imageId the ID of the image
     * @return the image with its chat and entry
     * @throws McpTools.ToolException if there is no such image, its file is missing or it is a video
     */
    static Found find(ChatLibrary chats, String imageId) throws McpTools.ToolException {
        Found found = file(chats, imageId);
        if (found.video())
            throw new McpTools.ToolException("'" + imageId + "' is a video, its file is " + found.path());
        return found;
    }

    /**
     * Copies an image with what names its download, inside {@link ChatLibrary#read}.
     *
     * @param chat  the chat of the image
     * @param entry the entry of the image
     * @param image the image
     * @return the copy
     */
    static Found found(Chat chat, ChatEntry entry, GeneratedImage image) {
        return new Found(image.getChatEntryId(), image.getLocalFilePath(), image.isVideo(), image.getImageWidth(),
                image.getImageHeight(), chat.getName(), image.getCreatedAt(), chat, entry);
    }

    /**
     * Puts the names the download button gives the files into the JSON of the images; reads the files, so outside
     * {@link ChatLibrary#read}.
     *
     * @param nodes  the JSON of the images
     * @param images the images in the same order
     */
    static void putDownloadNames(ArrayNode nodes, List<Found> images) {
        for (int i = 0; i < images.size(); i++)
            ((ObjectNode) nodes.get(i)).put("downloadName", images.get(i).downloadName());
    }

    /**
     * The file of an image the client names: an image of the chats by its ID, or an image file by its absolute path.
     *
     * @param chats     the chats
     * @param reference the ID of an image or the absolute path of a file
     * @return the file
     * @throws McpTools.ToolException if it is neither, or a video
     */
    static Path imageFile(ChatLibrary chats, String reference) throws McpTools.ToolException {
        Path path;
        try {
            path = Path.of(reference);
        }
        catch (InvalidPathException e) {
            path = null;
        }
        if (path == null || !path.isAbsolute())
            return Path.of(find(chats, reference).path());
        if (!Files.isRegularFile(path))
            throw new McpTools.ToolException("No file at '" + reference + "'");
        return path;
    }

    /*  the image scaled down, as JPEG on white  */
    static byte[] jpeg(BufferedImage image, int width, int height) throws IOException {
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = scaled.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.drawImage(image, 0, 0, width, height, Color.WHITE, null);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(scaled, "jpg", out);
        return out.toByteArray();
    }

    /*  the image scaled down, as PNG with its alpha channel  */
    static byte[] png(BufferedImage image, int width, int height) throws IOException {
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = scaled.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.drawImage(image, 0, 0, width, height, null);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(scaled, "png", out))
            throw new IOException("No PNG writer");
        return out.toByteArray();
    }

    /*  the MIME type by the first bytes of the file  */
    private static String mimeType(byte[] data) {
        return ImageFormat.mimeTypeOf(data, "application/octet-stream");
    }

    /*  ===== JSON of the models, built inside ChatLibrary#read =====  */

    private static ObjectNode summary(Chat chat) {
        List<ChatEntry> entries = chat.getEntries().stream().filter(ChatTools::shown).toList();

        /*  as the header of the chat: all it cost, deleted entries and images included  */
        double cost = ChatCost.total(chat);
        return McpTools.JSON.createObjectNode().put("id", chat.getId()).put("name", chat.getName())
                .put("entries", entries.size()).put("cost", McpTools.usd(cost))
                .put("createdAt", McpTools.time(chat.getCreatedAt()))
                .put("updatedAt", McpTools.time(chat.getUpdatedAt()));
    }

    private static ObjectNode entrySummary(ChatEntry entry) {
        ObjectNode node = McpTools.JSON.createObjectNode().put("id", entry.getId())
                .put("prompt", entry.getUserPrompt());
        node.set("mood", moodSummary(entry.getMood()));
        node.set("frame", frameSummary(entry.getFrame()));
        node.put("model", GenerationModel.entryDisplayName(entry.getModel()))
                .put("modelId", GenerationModel.idOf(entry.getModel()))
                .put("status", entry.getStatus().name());
        ArrayNode images = node.putArray("imageIds");
        entry.getImages().stream().filter(ChatTools::shown)
                .forEach((GeneratedImage image) -> images.add(image.getId()));
        node.put("cost", McpTools.usd(entry.getCost())).put("createdAt", McpTools.time(entry.getCreatedAt()))
                .put("source", entry.getSource().name());
        return node.put("action", entry.getAction() != null ? entry.getAction().kind().name() : null);
    }

    private static ObjectNode entryDetails(ChatEntry entry, List<Chat> all) {
        ObjectNode node = McpTools.JSON.createObjectNode().put("id", entry.getId()).put("chatId", entry.getChatId())
                .put("status", entry.getStatus().name()).put("error", entry.getErrorMessage())
                .put("prompt", entry.getUserPrompt()).put("finalPrompt", entry.getEnhancedPrompt())
                .put("model", GenerationModel.entryDisplayName(entry.getModel()))
                .put("modelId", GenerationModel.idOf(entry.getModel()));
        node.set("mood", entry.getMood() != null ? McpTools.parse(entry.getMood().toJson()) : null);
        node.set("frame", entry.getFrame() != null ? McpTools.parse(entry.getFrame().toJson()) : null);
        node.put("cost", McpTools.usd(entry.getCost())).put("createdAt", McpTools.time(entry.getCreatedAt()))
                .put("completedAt", McpTools.time(entry.getCompletedAt())).put("source", entry.getSource().name());
        node.set("params", params(entry));
        node.set("action", action(entry.getAction(), all));
        ArrayNode images = node.putArray("images");
        entry.getImages().stream().filter(ChatTools::shown).forEach((GeneratedImage image) -> images.addObject()
                .put("id", image.getId()).put("path", image.getLocalFilePath()).put("width", image.getImageWidth())
                .put("height", image.getImageHeight()).put("fileSize", image.getFileSizeBytes())
                .put("mimeType", image.getMimeType()).put("video", image.isVideo())
                .put("downloadStatus", image.getDownloadStatus() != null ? image.getDownloadStatus().name() : null));
        return node;
    }

    /*  the Gemini parameters the order of an entry sent, under the names of get_capabilities; unset ones left out  */
    private static ObjectNode params(ChatEntry entry) {
        ObjectNode params = McpTools.JSON.createObjectNode();
        if (entry.getGoogleSearch() != null)
            params.put(ModelParameters.GOOGLE_SEARCH.name(), entry.getGoogleSearch());
        if (entry.getImageSearch() != null)
            params.put(ModelParameters.IMAGE_SEARCH.name(), entry.getImageSearch());
        if (entry.getTransparentBackground() != null)
            params.put(ModelParameters.TRANSPARENT_BACKGROUND.name(), entry.getTransparentBackground());
        if (entry.getThinkingLevel() != null)
            params.put(ModelParameters.THINKING_LEVEL.name(), entry.getThinkingLevel());
        return params;
    }

    /*  the action an entry was made by, with the shown image of its source file; null for a generation  */
    private static ObjectNode action(EntryAction action, List<Chat> all) {
        if (action == null)
            return null;
        String path = action.sourcePath();
        String sourceImageId = path == null ? null : all.stream().filter(ChatTools::shown)
                .flatMap((Chat chat) -> chat.getEntries().stream().filter(ChatTools::shown))
                .flatMap((ChatEntry entry) -> entry.getImages().stream())
                .filter((GeneratedImage image) -> shown(image) && path.equals(image.getLocalFilePath()))
                .map(GeneratedImage::getId).findFirst().orElse(null);
        return McpTools.JSON.createObjectNode().put("kind", action.kind().name()).put("resolution", action.target())
                .put("sourceImageId", sourceImageId).put("sourcePath", path);
    }

    /*  the mood of an entry: the chosen one, or the one a changed combination started from  */
    private static ObjectNode moodSummary(EntryMood mood) {
        if (mood == null)
            return null;
        boolean changed = mood.baseId() != null;
        ObjectNode node = McpTools.JSON.createObjectNode().put("id", changed ? mood.baseId() : mood.moodId())
                .put("name", changed ? mood.baseName() : mood.moodName()).put("changed", changed);
        ObjectNode blocks = node.putObject("blocks");
        mood.blocks().forEach((field, block) -> blocks.put(field.name().toLowerCase(Locale.ROOT), block.name()));
        return node;
    }

    /*  the frame of an entry: the chosen one, or the one a changed setting started from  */
    private static ObjectNode frameSummary(EntryFrame frame) {
        if (frame == null)
            return null;
        boolean changed = frame.baseId() != null;
        return McpTools.JSON.createObjectNode().put("id", changed ? frame.baseId() : frame.frameId())
                .put("name", changed ? frame.baseName() : frame.frameName()).put("changed", changed)
                .put("aspectRatio", frame.aspectRatio()).put("resolution", frame.resolution());
    }
}
