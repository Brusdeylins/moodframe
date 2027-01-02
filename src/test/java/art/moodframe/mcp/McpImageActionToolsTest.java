package art.moodframe.mcp;

import art.moodframe.config.ApplicationConfig;
import art.moodframe.config.ConfigMocks;
import art.moodframe.config.LibraryPaths;
import art.moodframe.database.DatabaseManager;
import art.moodframe.database.TestDatabase;
import art.moodframe.model.ApiProvider;
import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.model.GeneratedImage;
import art.moodframe.model.GenerationCost;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.ImageGenerationRequest;
import art.moodframe.repository.ChatFiles;
import art.moodframe.repository.ChatGroupQueries;
import art.moodframe.repository.ChatRepository;
import art.moodframe.repository.ChatTrashRepository;
import art.moodframe.service.brainstorm.MoodAnalysisService;
import art.moodframe.service.chat.ChatHistoryService;
import art.moodframe.service.chat.ChatLibrary;
import art.moodframe.service.chat.ThumbnailManager;
import art.moodframe.service.generation.EntryActions;
import art.moodframe.service.generation.GenerationService;
import art.moodframe.service.generation.RequestResponseService;
import art.moodframe.service.library.LibraryEvents;
import art.moodframe.service.library.MoodService;
import art.moodframe.service.library.TestLibraryServices;
import art.moodframe.service.provider.MockProviders;
import art.moodframe.service.trash.TrashCenter;
import art.moodframe.util.ImageSize;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * The tools {@code cut_out}, {@code upscale} and {@code preview_image_action} and what {@code get_entry},
 * {@code get_chat} and {@code get_capabilities} tell of the orders, against a library in a throwaway {@code user.home},
 * a real {@link ThumbnailManager} and a provider that answers at once: the order of the full view, the refusals, and
 * the Gemini parameters an entry keeps.
 */
class McpImageActionToolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    static Path tempDir;

    private static String home;
    private static ChatRepository repository;
    private static ChatLibrary chats;
    private static ThumbnailManager thumbnails;
    private static Provider provider;
    private static McpTools tools;
    private static McpTools withoutKey;

    @BeforeAll
    static void createTheLibrary() throws Exception {
        home = System.getProperty("user.home");
        System.setProperty("user.home", tempDir.toString());
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        }
        catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        started.await(10, TimeUnit.SECONDS);
        Platform.setImplicitExit(false);

        Path database = tempDir.resolve("db").resolve("actions.db");
        TestDatabase.open(database.toString());
        LibraryEvents events = new LibraryEvents();
        DatabaseManager manager = new DatabaseManager(database);
        repository = new ChatRepository(manager);
        ChatTrashRepository chatTrash = new ChatTrashRepository(manager, ChatFiles.NONE);
        chats = new ChatLibrary(new ChatHistoryService(repository, chatTrash, new ChatGroupQueries(manager), null),
                events);
        MoodService moods = TestLibraryServices.moods(TestLibraryServices.blocks(events),
                TestLibraryServices.palettes(events), events);

        /*  Google Gemini and BFL with a key  */
        ApplicationConfig config = config(true);
        thumbnails = new ThumbnailManager(LibraryPaths.under(tempDir));
        provider = new Provider();
        tools = tools(config, moods, events, new GenerationService(config, chats, moods, provider,
                MockProviders.preparing(config), thumbnails, Runnable::run));
        ApplicationConfig noKey = config(false);
        withoutKey = tools(noKey, moods, events, new GenerationService(noKey, chats, moods, provider,
                MockProviders.preparing(noKey), thumbnails, Runnable::run));
    }

    @AfterAll
    static void restoreHome() {
        thumbnails.shutdown();
        System.setProperty("user.home", home);
    }

    private static ApplicationConfig config(boolean gemini) {
        ApplicationConfig config = ConfigMocks.config();
        when(config.paths()).thenReturn(LibraryPaths.under(tempDir));
        when(config.accounts().isEnabled(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().isEnabled(ApiProvider.GOOGLE_GEMINI)).thenReturn(gemini);
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(gemini);
        when(config.accounts().getOpenAiModels()).thenReturn(List.of());
        when(config.generation().getFlux2SafetyTolerance()).thenReturn(2);
        return config;
    }

    private static McpTools tools(ApplicationConfig config, MoodService moods, LibraryEvents events,
            GenerationService generation) {
        return McpTools.all(config, chats, moods, TestLibraryServices.blocks(events),
                TestLibraryServices.palettes(events), TestLibraryServices.frames(events),
                TestLibraryServices.favorites(events), TestLibraryServices.savedImages(tempDir.resolve("saved"), events),
                null, new TrashCenter(), events, generation, new MoodAnalysisService(null, null, config), thumbnails, null);
    }

    /*  ===== Calls and images =====  */

    /*  the result of a tool call, which must succeed  */
    private static JsonNode call(String tool, String arguments) throws Exception {
        ObjectNode response = tools.call(tool, JSON.readTree(arguments));
        assertFalse(response.path("isError").asBoolean(), () -> tool + " failed: " + response);
        return response.path("structuredContent");
    }

    /*  asserts that a tool refuses with a message naming the reason, and that nothing is ordered or sent  */
    private static void refused(McpTools with, String tool, String arguments, String reason) throws Exception {
        int sent = provider.sent.size();
        int entries = chats.read((List<Chat> all) -> all.stream().mapToInt((Chat chat) -> chat.getEntries().size())
                .sum());
        ObjectNode response = with.call(tool, JSON.readTree(arguments));
        assertTrue(response.path("isError").asBoolean(), () -> tool + " should fail: " + response);
        String message = response.path("content").get(0).path("text").asText();
        assertTrue(message.contains(reason), () -> tool + ": " + message);
        assertEquals(sent, provider.sent.size(), tool + " sends nothing");
        assertEquals(entries, (int) chats.read((List<Chat> all) -> all.stream()
                .mapToInt((Chat chat) -> chat.getEntries().size()).sum()), tool + " orders nothing");
    }

    /*  waits until the JavaFX thread ran what was queued before  */
    private static void drainFxThread() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(done::countDown);
        assertTrue(done.await(10, TimeUnit.SECONDS));
    }

    /*  a PNG in the image folder of the library, opaque or with one transparent pixel  */
    private static Path png(String name, int width, int height, boolean transparent) throws Exception {
        Path folder = Files.createDirectories(tempDir.resolve("images"));
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                image.setRGB(x, y, 0xFF808080);
        if (transparent)
            image.setRGB(0, 0, 0x00808080);
        Path file = folder.resolve(name);
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    /*  a finished entry of Nano Banana 3 in a chat with one image of a file, made by an action or generated  */
    private static GeneratedImage libraryImage(Chat chat, Path file, EntryAction action, boolean video)
            throws Exception {
        ImageSize size = ImageSize.read(file);
        ChatEntry entry = new ChatEntry.Builder().chatId(chat.getId()).userPrompt("a red kite")
                .status(ChatEntry.Status.COMPLETED).model(GenerationModel.entryModelOf(
                        GenerationModel.NANO_BANANA3_1K.name())).action(action).build();
        GeneratedImage image = new GeneratedImage.Builder().chatEntryId(entry.getId())
                .localFilePath(file.toString()).filename(file.getFileName().toString()).sortOrder(0)
                .downloadStatus(GeneratedImage.DownloadStatus.CACHED).imageWidth(size != null ? size.width() : 0)
                .imageHeight(size != null ? size.height() : 0).mimeType(video ? "video/mp4" : "image/png")
                .isVideo(video).build();
        entry.getImages().add(image);
        chats.addEntry(chat, entry);
        repository.saveGeneratedImage(image);
        return image;
    }

    private static GeneratedImage libraryImage(Chat chat, Path file) throws Exception {
        return libraryImage(chat, file, null, false);
    }

    private static ImageGenerationRequest lastSent() {
        return provider.sent.get(provider.sent.size() - 1);
    }

    /*  ===== The orders =====  */

    @Test
    void cutOutOrdersTheCutOutOfTheFullViewIntoTheChatOfTheImage() throws Exception {
        Chat chat = chats.createChat("Cut out");
        Path file = png("kite.png", 64, 36, false);
        GeneratedImage source = libraryImage(chat, file);
        String target = EntryActions.cutOutTarget(ImageSize.read(file));

        /*  The preview sends nothing and tells the order that follows  */
        int sent = provider.sent.size();
        JsonNode preview = call("preview_image_action", "{\"action\":\"CUT_OUT\",\"imageId\":\"" + source.getId()
                + "\"}");
        assertEquals(sent, provider.sent.size(), "the preview sends nothing");
        assertEquals(target, preview.path("resolution").asText());
        assertEquals(EntryActions.model(target).name(), preview.path("model").asText());

        int entries = chat.getEntries().size();
        JsonNode result = call("cut_out", "{\"imageId\":\"" + source.getId() + "\"}");
        drainFxThread();
        assertEquals(entries + 1, chat.getEntries().size(), "one new entry in the chat of the image");
        ChatEntry entry = chats.findEntry(result.path("entryId").asText());
        assertEquals(chat.getId(), entry.getChatId());
        assertEquals(ChatEntry.Source.MCP, entry.getSource());
        assertEquals(new EntryAction(EntryAction.Kind.CUT_OUT, target, file.toString()), entry.getAction());
        assertEquals(EntryAction.Kind.CUT_OUT.prompt(), entry.getUserPrompt());
        assertEquals(Boolean.TRUE, entry.getTransparentBackground());
        assertEquals("COMPLETED", result.path("status").asText());
        assertEquals(1, result.path("images").size(), "the images once done");

        ImageGenerationRequest request = lastSent();
        assertEquals(Boolean.TRUE, request.getTransparentBackground());
        assertEquals(target, request.getImageSize());
        assertNull(request.getTask());
        assertEquals(1, request.getInputImageCount(), "the image as reference image");
        assertEquals(preview.path("resolution").asText(), result.path("resolution").asText());
        assertEquals(preview.path("cost").asDouble(), McpTools.usd(provider.sentCosts.get(
                provider.sentCosts.size() - 1)), "the estimate of the entry as sent");

        /*  get_entry and get_chat tell the action and its source  */
        JsonNode details = call("get_entry", "{\"entryId\":\"" + entry.getId() + "\"}");
        assertEquals("MCP", details.path("source").asText());
        assertEquals(JSON.readTree("{\"transparentBackground\":true}"), details.path("params"));
        assertEquals("CUT_OUT", details.path("action").path("kind").asText());
        assertEquals(target, details.path("action").path("resolution").asText());
        assertEquals(source.getId(), details.path("action").path("sourceImageId").asText());
        assertEquals(file.toString(), details.path("action").path("sourcePath").asText());
        JsonNode page = call("get_chat", "{\"chatId\":\"" + chat.getId() + "\"}").path("entries");
        assertTrue(page.get(0).path("action").isNull(), "a generation");
        assertEquals("CUT_OUT", page.get(page.size() - 1).path("action").asText());
    }

    @Test
    void upscaleOrdersTheUpscaleOfTheFullViewAtTheRequestedResolution() throws Exception {
        Chat chat = chats.createChat("Upscale");
        Path file = png("lighthouse.png", 64, 36, false);
        GeneratedImage source = libraryImage(chat, file);

        /*  Without a resolution the smallest the image allows; the preview sends nothing  */
        int sent = provider.sent.size();
        assertEquals("2K", call("preview_image_action", "{\"action\":\"UPSCALE\",\"imageId\":\"" + source.getId()
                + "\"}").path("resolution").asText());
        JsonNode preview = call("preview_image_action", "{\"action\":\"UPSCALE\",\"imageId\":\"" + source.getId()
                + "\",\"resolution\":\"4K\"}");
        assertEquals(sent, provider.sent.size(), "the preview sends nothing");
        assertEquals("4K", preview.path("resolution").asText());
        assertEquals(GenerationModel.NANO_BANANA3_4K.name(), preview.path("model").asText());
        assertEquals(McpTools.usd(GenerationCost.quote(GenerationModel.NANO_BANANA3_4K, null, null, 1).perImage()),
                preview.path("cost").asDouble());

        JsonNode result = call("upscale", "{\"imageId\":\"" + source.getId() + "\",\"resolution\":\"4K\"}");
        ChatEntry entry = chats.findEntry(result.path("entryId").asText());
        assertEquals(chat.getId(), entry.getChatId());
        assertEquals(ChatEntry.Source.MCP, entry.getSource());
        assertEquals(new EntryAction(EntryAction.Kind.UPSCALE, "4K", file.toString()), entry.getAction());
        ImageGenerationRequest request = lastSent();
        assertEquals("UPSCALE", request.getTask());
        assertEquals("4K", request.getImageSize());
        assertEquals("4K", result.path("resolution").asText());
        assertEquals(preview.path("cost").asDouble(), McpTools.usd(provider.sentCosts.get(
                provider.sentCosts.size() - 1)), "the estimate of the entry as sent");
    }

    @Test
    void anUpscaleKeepsAndReportsTheTransparencyOfItsSource() throws Exception {
        Chat chat = chats.createChat("Transparent upscale");
        GeneratedImage transparent = libraryImage(chat, png("glass.png", 64, 36, true));
        GeneratedImage opaque = libraryImage(chat, png("stone.png", 64, 36, false));

        String transparentEntry = call("upscale", "{\"imageId\":\"" + transparent.getId() + "\"}").path("entryId")
                .asText();
        assertNotEquals(Boolean.TRUE, lastSent().getTransparentBackground(), "Gemini refuses it for an upscale");
        String opaqueEntry = call("upscale", "{\"imageId\":\"" + opaque.getId() + "\"}").path("entryId").asText();
        assertNotEquals(Boolean.TRUE, lastSent().getTransparentBackground());
        drainFxThread();

        ChatEntry stored = repository.findChatEntryById(transparentEntry).orElseThrow();
        assertEquals(Boolean.TRUE, stored.getTransparentBackground());
        assertNull(stored.getGoogleSearch());
        assertNull(stored.getImageSearch());
        assertNull(stored.getThinkingLevel());
        assertEquals(JSON.readTree("{\"transparentBackground\":true}"), call("get_entry", "{\"entryId\":\""
                + transparentEntry + "\"}").path("params"));
        assertEquals(Boolean.FALSE, repository.findChatEntryById(opaqueEntry).orElseThrow()
                .getTransparentBackground());
        assertEquals(JSON.readTree("{\"transparentBackground\":false}"), call("get_entry", "{\"entryId\":\""
                + opaqueEntry + "\"}").path("params"));
    }

    /*  ===== The parameters of an entry =====  */

    @Test
    void anEntryKeepsAndReportsTheGeminiParametersItsOrderSent() throws Exception {
        String chatId = call("create_chat", "{\"name\":\"Parameters\"}").path("id").asText();
        String gemini = call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a harbor\",\"model\":\""
                + GenerationModel.NANO_BANANA3_1K.name() + "\",\"params\":{\"googleSearch\":true,\"imageSearch\":"
                + "true,\"transparentBackground\":true,\"thinkingLevel\":\"high\"}}").path("entryId").asText();
        String flux = call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a harbor\",\"model\":\""
                + GenerationModel.FLUX2_PRO.name() + "\"}").path("entryId").asText();
        drainFxThread();

        /*  Stored, read back and reported exactly as sent  */
        ChatEntry stored = repository.findChatEntryById(gemini).orElseThrow();
        assertEquals(Boolean.TRUE, stored.getGoogleSearch());
        assertEquals(Boolean.TRUE, stored.getImageSearch());
        assertEquals(Boolean.TRUE, stored.getTransparentBackground());
        assertEquals("high", stored.getThinkingLevel());
        assertEquals(JSON.readTree("{\"googleSearch\":true,\"imageSearch\":true,\"transparentBackground\":true,"
                + "\"thinkingLevel\":\"high\"}"), call("get_entry", "{\"entryId\":\"" + gemini + "\"}")
                .path("params"));

        /*  FLUX takes none of them; an entry from before stores none  */
        assertEquals(JSON.createObjectNode(), call("get_entry", "{\"entryId\":\"" + flux + "\"}").path("params"));
        Chat chat = chats.find(chatId);
        ChatEntry before = new ChatEntry.Builder().chatId(chatId).userPrompt("an old harbor")
                .status(ChatEntry.Status.COMPLETED).model(GenerationModel.NANO_BANANA3_1K.name()).build();
        chats.addEntry(chat, before);
        ChatEntry read = repository.findChatEntryById(before.getId()).orElseThrow();
        assertNull(read.getGoogleSearch());
        assertNull(read.getTransparentBackground());
        assertEquals(JSON.createObjectNode(), call("get_entry", "{\"entryId\":\"" + before.getId() + "\"}")
                .path("params"));
        assertTrue(call("get_entry", "{\"entryId\":\"" + before.getId() + "\"}").path("action").isNull());
    }

    @Test
    void anOrderWithoutThinkingLevelSendsTheDefaultTheCapabilitiesList() throws Exception {
        String chatId = call("create_chat", "{\"name\":\"Default thinking\"}").path("id").asText();
        String entryId = call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a harbor\",\"model\":\""
                + GenerationModel.NANO_BANANA3_1K.name() + "\"}").path("entryId").asText();
        drainFxThread();

        /*  The default of get_capabilities, which CHANGELOG 2.1.9 names "Medium (default)"  */
        assertEquals("medium", LibraryTools.parameters(GenerationModel.NANO_BANANA3_1K).path("thinkingLevel")
                .path("default").asText());
        assertEquals("medium", lastSent().getThinkingMode());
        assertEquals(JSON.readTree("{\"thinkingLevel\":\"medium\"}"), call("get_entry", "{\"entryId\":\"" + entryId
                + "\"}").path("params"));
    }

    @Test
    void anOrderWithReferenceImagesTakesNoThinkingLevel() throws Exception {
        String chatId = call("create_chat", "{\"name\":\"Thinking with images\"}").path("id").asText();
        String order = "\"prompt\":\"a harbor\",\"model\":\"" + GenerationModel.NANO_BANANA3_1K.name()
                + "\",\"referenceImages\":[" + JSON.writeValueAsString(png("reference.png", 64, 36, false)
                .toString()) + "]";

        /*  Refused with an explicit thinking level, nothing ordered or sent  */
        String high = ",\"params\":{\"thinkingLevel\":\"high\"}}";
        refused(tools, "generate", "{\"chatId\":\"" + chatId + "\"," + order + high, "'thinkingLevel'");
        refused(tools, "preview_generation", "{" + order + high, "'thinkingLevel'");

        /*  Without it, the request carries none and the entry keeps none  */
        String entryId = call("generate", "{\"chatId\":\"" + chatId + "\"," + order + "}").path("entryId").asText();
        drainFxThread();
        assertEquals(1, lastSent().getInputImageCount());
        assertNull(lastSent().getThinkingMode());
        assertFalse(call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("params").has("thinkingLevel"));
    }

    /*  ===== Capabilities and the source of an action =====  */

    @Test
    void theCapabilitiesTellTheImageActionsWithTheirCostPerResolution() throws Exception {
        JsonNode actions = call("get_capabilities", "{}").path("imageActions");
        assertTrue(actions.path("available").asBoolean());
        assertEquals("4K", actions.path("cutOut").path("maxResolution").asText());
        assertEquals(JSON.valueToTree(List.of("2K", "4K", "8K")), actions.path("upscale").path("resolutions"));
        for (String resolution : EntryActions.CUT_OUT_TARGETS)
            assertEquals(McpTools.usd(GenerationCost.quote(EntryActions.model(resolution), null, null, 1).perImage()),
                    actions.path("cutOut").path("cost").path(resolution).asDouble(), resolution);
        for (String resolution : EntryActions.UPSCALE_TARGETS)
            assertEquals(McpTools.usd(GenerationCost.quote(EntryActions.model(resolution), null, null, 1).perImage()),
                    actions.path("upscale").path("cost").path(resolution).asDouble(), resolution);
        assertEquals(0.0504, actions.path("upscale").path("cost").path("2K").asDouble());

        ObjectNode response = withoutKey.call("get_capabilities", JSON.createObjectNode());
        assertFalse(response.path("structuredContent").path("imageActions").path("available").asBoolean(),
                "no key of Google Gemini");
    }

    @Test
    void theActionOfAnEntryNamesItsSourceImageUntilItIsDeleted() throws Exception {
        Chat chat = chats.createChat("Sources");
        GeneratedImage source = libraryImage(chat, png("heron.png", 64, 36, false));
        String entryId = call("cut_out", "{\"imageId\":\"" + source.getId() + "\"}").path("entryId").asText();
        drainFxThread();
        JsonNode action = call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("action");
        assertEquals("CUT_OUT", action.path("kind").asText());
        assertEquals(source.getId(), action.path("sourceImageId").asText());

        call("delete_image", "{\"imageId\":\"" + source.getId() + "\"}");
        action = call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("action");
        assertTrue(action.path("sourceImageId").isNull(), action::toString);
        assertEquals(source.getLocalFilePath(), action.path("sourcePath").asText());
    }

    /*  ===== Refusals =====  */

    private static final List<String> PAID = List.of("cut_out", "upscale");

    /*  the paid tools and the preview of both actions with the same image  */
    private static void allRefuse(McpTools with, String imageId, String reason) throws Exception {
        for (String tool : PAID)
            refused(with, tool, "{\"imageId\":\"" + imageId + "\"}", reason);
        for (String action : List.of("CUT_OUT", "UPSCALE"))
            refused(with, "preview_image_action", "{\"action\":\"" + action + "\",\"imageId\":\"" + imageId + "\"}",
                    reason);
    }

    @Test
    void refusesWithoutAKeyOfGoogleGemini() throws Exception {
        GeneratedImage image = libraryImage(chats.createChat("No key"), png("no-key.png", 64, 36, false));
        allRefuse(withoutKey, image.getId(), "needs a key of Google Gemini");
    }

    @Test
    void refusesAnUnknownImage() throws Exception {
        allRefuse(tools, "no-such-image", "No image with the ID 'no-such-image', see get_entry");
    }

    @Test
    void refusesADeletedImage() throws Exception {
        Chat chat = chats.createChat("Deleted image");
        libraryImage(chat, png("kept.png", 64, 36, false));
        GeneratedImage image = libraryImage(chat, png("deleted.png", 64, 36, false));
        call("delete_image", "{\"imageId\":\"" + image.getId() + "\"}");
        allRefuse(tools, image.getId(), "No image with the ID '" + image.getId() + "', see get_entry");
    }

    @Test
    void refusesAnImageOfAChatInTheTrash() throws Exception {
        Chat chat = chats.createChat("Chat in the trash");
        GeneratedImage image = libraryImage(chat, png("trashed-chat.png", 64, 36, false));
        call("delete_chat", "{\"chatId\":\"" + chat.getId() + "\"}");
        allRefuse(tools, image.getId(), "No image with the ID '" + image.getId() + "', see get_entry");
    }

    @Test
    void refusesAVideo() throws Exception {
        Path file = Files.createDirectories(tempDir.resolve("images")).resolve("clip.mp4");
        Files.write(file, new byte[] { 0, 0, 0, 24, 'f', 't', 'y', 'p' });
        GeneratedImage video = libraryImage(chats.createChat("Video"), file, null, true);
        allRefuse(tools, video.getId(), "is a video");
    }

    @Test
    void refusesAnImageWhoseFileCannotBeRead() throws Exception {
        Path file = Files.createDirectories(tempDir.resolve("images")).resolve("broken.png");
        Files.writeString(file, "not an image");
        GeneratedImage image = libraryImage(chats.createChat("Broken"), file);
        allRefuse(tools, image.getId(), "cannot be read");
    }

    @Test
    void refusesToCutOutAnImageAlreadyCutOut() throws Exception {
        Chat chat = chats.createChat("Cut out already");
        Path cutOutFile = png("cut-out.png", 64, 36, false);
        GeneratedImage cutOut = libraryImage(chat, cutOutFile,
                new EntryAction(EntryAction.Kind.CUT_OUT, "1K", cutOutFile.toString()), false);
        GeneratedImage transparent = libraryImage(chat, png("transparent.png", 64, 36, true));
        for (GeneratedImage image : List.of(cutOut, transparent)) {
            refused(tools, "cut_out", "{\"imageId\":\"" + image.getId() + "\"}", "is cut out already");
            refused(tools, "preview_image_action", "{\"action\":\"CUT_OUT\",\"imageId\":\"" + image.getId() + "\"}",
                    "is cut out already");
        }
    }

    @Test
    void refusesAnUpscaleTheImageDoesNotAllow() throws Exception {
        Chat chat = chats.createChat("Upscale refused");
        GeneratedImage small = libraryImage(chat, png("small.png", 64, 36, false));
        refused(tools, "upscale", "{\"imageId\":\"" + small.getId() + "\",\"resolution\":\"8K\"}",
                "cannot be upscaled to 8K; it allows 2K, 4K");
        refused(tools, "preview_image_action", "{\"action\":\"UPSCALE\",\"imageId\":\"" + small.getId()
                + "\",\"resolution\":\"8K\"}", "cannot be upscaled to 8K; it allows 2K, 4K");

        /*  An image as large as the largest target allows none  */
        GeneratedImage large = libraryImage(chat, png("large.png", GenerationModel.NANO_BANANA3_8K.getMaxResolution(),
                4, false));
        refused(tools, "upscale", "{\"imageId\":\"" + large.getId() + "\"}", "cannot be upscaled: no resolution");
        refused(tools, "preview_image_action", "{\"action\":\"UPSCALE\",\"imageId\":\"" + large.getId() + "\"}",
                "cannot be upscaled: no resolution");
    }

    /*  ===== The provider =====  */

    /**
     * Answers every request at once on the JavaFX thread with one stored image file per image, as the providers do in
     * the end, and keeps what was sent.
     */
    private static class Provider implements RequestResponseService {

        private final List<Consumer<ChatEntry>> listeners = new CopyOnWriteArrayList<>();
        final List<ImageGenerationRequest> sent = new CopyOnWriteArrayList<>();
        final List<Double> sentCosts = new CopyOnWriteArrayList<>();

        @Override
        public void addEntryListener(Consumer<ChatEntry> listener) {
            listeners.add(listener);
        }

        @Override
        public void removeEntryListener(Consumer<ChatEntry> listener) {
            listeners.remove(listener);
        }

        @Override
        public void addImageListener(Consumer<GeneratedImage> listener) {
        }

        @Override
        public void removeImageListener(Consumer<GeneratedImage> listener) {
        }

        @Override
        public void setOnSafetyToleranceLowered(IntConsumer callback) {
        }

        @Override
        public CompletableFuture<Void> submitImageGeneration(ImageGenerationRequest request, ChatEntry chatEntry,
                File attachedImageFile) {
            sent.add(request);
            sentCosts.add(chatEntry.getCost());
            Platform.runLater(() -> {
                try {
                    File file = tempDir.resolve(chatEntry.getId() + ".png").toFile();
                    ImageIO.write(new BufferedImage(64, 36, BufferedImage.TYPE_INT_RGB), "png", file);
                    GeneratedImage image = new GeneratedImage.Builder().chatEntryId(chatEntry.getId())
                            .localFilePath(file.getPath()).filename(file.getName()).sortOrder(0)
                            .downloadStatus(GeneratedImage.DownloadStatus.CACHED).imageWidth(64).imageHeight(36)
                            .fileSizeBytes(file.length()).mimeType("image/png")
                            .baseCost(request.getBaseCostPerImage()).build();
                    repository.saveGeneratedImage(image);
                    chatEntry.getImages().add(image);
                    chatEntry.setStatus(ChatEntry.Status.COMPLETED);
                    repository.saveChatEntry(chatEntry);
                }
                catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                listeners.forEach((Consumer<ChatEntry> listener) -> listener.accept(chatEntry));
            });
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void markFailed(ChatEntry chatEntry, Throwable failure) {
        }

        @Override
        public CompletableFuture<Boolean> cancelEntry(ChatEntry chatEntry) {
            return CompletableFuture.completedFuture(false);
        }

        @Override
        public void shutdown() {
        }
    }
}
