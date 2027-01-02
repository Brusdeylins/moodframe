package art.moodframe.mcp;

import art.moodframe.repository.ChatGroupQueries;
import art.moodframe.repository.ChatTrashRepository;
import art.moodframe.service.generation.ModelLabels;
import art.moodframe.service.library.TestLibraryServices;
import art.moodframe.config.ApplicationConfig;
import art.moodframe.config.ConfigMocks;
import art.moodframe.database.DatabaseManager;
import art.moodframe.database.TestDatabase;
import art.moodframe.model.ApiProvider;
import art.moodframe.model.AspectRatios;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.GeneratedImage;
import art.moodframe.model.GenerationCost;
import art.moodframe.model.GenerationModel;
import art.moodframe.util.I18nManager;
import art.moodframe.model.ImageGenerationRequest;
import art.moodframe.model.ModelFamilies;
import art.moodframe.model.Mood;
import art.moodframe.model.PromptBlock;
import art.moodframe.model.SavedImage;
import art.moodframe.repository.ChatFiles;
import art.moodframe.repository.ChatRepository;
import art.moodframe.service.brainstorm.MoodAnalysisService;
import art.moodframe.service.chat.ChatHistoryService;
import art.moodframe.service.chat.ChatLibrary;
import art.moodframe.service.chat.ChatTrashGroup;
import art.moodframe.service.chat.ImageTrashGroup;
import art.moodframe.service.generation.GenerationService;
import art.moodframe.service.generation.RequestResponseService;
import art.moodframe.service.library.BlockTrashGroup;
import art.moodframe.service.library.ColorStyleService;
import art.moodframe.service.library.FavoriteService;
import art.moodframe.service.library.FrameService;
import art.moodframe.service.library.FrameTrashGroup;
import art.moodframe.service.library.LibraryEvents;
import art.moodframe.service.library.MoodService;
import art.moodframe.service.library.MoodTrashGroup;
import art.moodframe.service.library.PromptBlockService;
import art.moodframe.service.library.SavedImageService;
import art.moodframe.service.library.SavedImageTrashGroup;
import art.moodframe.service.prompt.PromptComposer;
import art.moodframe.service.trash.TrashCenter;
import art.moodframe.service.provider.MockProviders;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * The tools that change the library and generate, against a library in a throwaway {@code user.home} and a provider
 * that answers at once: what they store, what the main window learns of, the read-only standard entries, the trash
 * and the generation through the {@link GenerationService}.
 */
class McpEditToolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String MODEL = GenerationModel.FLUX2_PRO.name();

    @TempDir
    static Path tempDir;

    private static String home;
    private static ChatLibrary chats;
    private static MoodService moods;
    private static PromptBlockService blocks;
    private static ColorStyleService colors;
    private static FrameService frames;
    private static FavoriteService favorites;
    private static SavedImageService savedImages;
    private static Provider provider;
    private static McpTools tools;
    private static final List<String> reported = new CopyOnWriteArrayList<>();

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

        Path database = tempDir.resolve("db").resolve("edit.db");
        TestDatabase.open(database.toString());
        LibraryEvents events = new LibraryEvents();
        events.addListener((LibraryEvents.Kind kind, String id) -> reported.add(kind + ":" + id), Platform::runLater);
        DatabaseManager manager = new DatabaseManager(database);
        ChatRepository repository = new ChatRepository(manager);
        ChatTrashRepository chatTrash = new ChatTrashRepository(manager, ChatFiles.NONE);
        chats = new ChatLibrary(new ChatHistoryService(repository, chatTrash, new ChatGroupQueries(manager), null),
                events);
        blocks = TestLibraryServices.blocks(events);
        colors = TestLibraryServices.palettes(events);
        moods = TestLibraryServices.moods(blocks, colors, events);
        frames = TestLibraryServices.frames(events);
        favorites = TestLibraryServices.favorites(events);
        savedImages = TestLibraryServices.savedImages(tempDir.resolve("library-images"), events);
        TrashCenter trash = new TrashCenter();
        trash.register(new ChatTrashGroup(chatTrash));
        trash.register(new ImageTrashGroup(repository, chatTrash, null, null));
        trash.register(new BlockTrashGroup(blocks, colors, moods));
        trash.register(new MoodTrashGroup(moods));
        trash.register(new FrameTrashGroup(frames));
        trash.register(new SavedImageTrashGroup(savedImages));
        trash.addListener(chats);

        /*  Only BFL is enabled with a key; no language model for the analysis of images  */
        ApplicationConfig config = ConfigMocks.config();
        when(config.paths()).thenReturn(art.moodframe.config.LibraryPaths.under(tempDir));
        when(config.accounts().isEnabled(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().getOpenAiModels()).thenReturn(List.of());

        provider = new Provider(repository);
        GenerationService generation = new GenerationService(config, chats, moods, provider,
                MockProviders.preparing(config), Runnable::run);
        tools = McpTools.all(config, chats, moods, blocks, colors, frames, favorites, savedImages, null, trash,
                events, generation, new MoodAnalysisService(null, null, config), null, null);
    }

    @AfterAll
    static void restoreHome() {
        System.setProperty("user.home", home);
    }

    /*  ===== Calls =====  */

    /*  the result of a tool call, which must succeed  */
    private static JsonNode call(String tool, String arguments) throws Exception {
        ObjectNode response = tools.call(tool, JSON.readTree(arguments));
        assertFalse(response.path("isError").asBoolean(), () -> tool + " failed: " + response);
        return response.path("structuredContent");
    }

    /*  the message of a tool call, which must fail  */
    private static String error(String tool, String arguments) throws Exception {
        ObjectNode response = tools.call(tool, JSON.readTree(arguments));
        assertTrue(response.path("isError").asBoolean(), () -> tool + " should fail: " + response);
        return response.path("content").get(0).path("text").asText();
    }

    /*  waits until the JavaFX thread ran what was queued before, the reports of the changes included  */
    private static void drainFxThread() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(done::countDown);
        assertTrue(done.await(10, TimeUnit.SECONDS));
    }

    private static List<String> ids(JsonNode list) {
        return StreamSupport.stream(list.spliterator(), false).map((JsonNode item) -> item.path("id").asText())
                .toList();
    }

    /*  ===== Chats =====  */

    @Test
    void createsRenamesAndDeletesAChat() throws Exception {
        String chatId = call("create_chat", "{\"name\":\"Harbors\"}").path("id").asText();
        assertEquals("Harbors", chats.find(chatId).getName());
        call("rename_chat", "{\"chatId\":\"" + chatId + "\",\"name\":\"Harbors at Dawn\"}");
        assertEquals("Harbors at Dawn", chats.find(chatId).getName());
        drainFxThread();
        assertTrue(reported.contains("CHAT:" + chatId), "the main window learns of the chat");

        assertTrue(call("delete_chat", "{\"chatId\":\"" + chatId + "\"}").path("inTrash").asBoolean());
        assertFalse(ids(call("list_chats", "{}").path("chats")).contains(chatId));
        assertTrue(ids(call("list_trash", "{}").path("chats")).contains(chatId));
        assertTrue(error("rename_chat", "{\"chatId\":\"" + chatId + "\",\"name\":\"x\"}").contains("No chat"));

        call("restore", "{\"kind\":\"chats\",\"id\":\"" + chatId + "\"}");
        assertTrue(ids(call("list_chats", "{}").path("chats")).contains(chatId), "the chat is back");
    }

    @Test
    void theChatToolsDoNotWaitForTheJavaFxThread() throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Platform.runLater(() -> {
            blocked.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(blocked.await(10, TimeUnit.SECONDS));
        String chatId;
        try {
            /*  while the JavaFX thread is busy, the tools change and read the chats on the thread of the call  */
            chatId = CompletableFuture.supplyAsync(() -> {
                try {
                    String id = call("create_chat", "{\"name\":\"Busy window\"}").path("id").asText();
                    call("rename_chat", "{\"chatId\":\"" + id + "\",\"name\":\"Busy window, renamed\"}");
                    assertEquals("Busy window, renamed", call("get_chat", "{\"chatId\":\"" + id + "\"}")
                            .path("chat").path("name").asText());
                    assertTrue(ids(call("list_chats", "{}").path("chats")).contains(id));
                    return id;
                }
                catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).get(10, TimeUnit.SECONDS);
            assertFalse(reported.contains("CHAT:" + chatId), "the main window learns of it once its thread is free");
        }
        finally {
            release.countDown();
        }
        drainFxThread();
        assertTrue(reported.contains("CHAT:" + chatId));
    }

    /*  ===== Moods =====  */

    @Test
    void createsAndChangesOwnMoodsOnly() throws Exception {
        JsonNode created = call("create_mood", "{\"name\":\"Harbor Mood\",\"blocks\":{\"style\":"
                + "\"Black-and-White Film\",\"light\":\"std:light:chiaroscuro\",\"color\":\"Silver Screen\"}}");
        String moodId = created.path("id").asText();
        Mood stored = moods.find(moodId);
        assertEquals("Harbor Mood", stored.getName());
        assertEquals(blocks.find(PromptBlock.Type.STYLE, "Black-and-White Film").getId(),
                stored.getReference(Mood.Field.STYLE), "a block by its name");
        assertEquals(colors.getStyleByName("Silver Screen").getId(), stored.getReference(Mood.Field.COLOR));
        assertNull(stored.getReference(Mood.Field.ATMOSPHERE), "a missing field stays empty");

        call("update_mood", "{\"moodId\":\"" + moodId + "\",\"name\":\"Harbor Mood 2\",\"blocks\":{\"light\":null}}");
        stored = moods.find(moodId);
        assertEquals("Harbor Mood 2", stored.getName());
        assertNull(stored.getReference(Mood.Field.LIGHT), "null empties the field");
        assertNotNull(stored.getReference(Mood.Field.STYLE), "a missing field stays as it is");
        drainFxThread();
        assertTrue(reported.contains("MOOD:" + moodId));

        /*  Standard moods are read-only, a taken name and an unknown block are refused  */
        assertTrue(error("update_mood", "{\"moodId\":\"std:mood:film-noir\",\"name\":\"Mine\"}")
                .contains("standard mood"));
        assertTrue(error("delete_mood", "{\"moodId\":\"std:mood:film-noir\"}").contains("create_mood"));
        assertTrue(error("create_mood", "{\"name\":\"Film Noir\"}").contains("Film Noir (1)"),
                "the next free name is proposed");
        assertTrue(error("create_mood", "{\"name\":\"Other\",\"blocks\":{\"style\":\"No Such Style\"}}")
                .contains("No style block"));

        call("delete_mood", "{\"moodId\":\"" + moodId + "\"}");
        assertNull(moods.find(moodId));
        assertTrue(ids(call("list_trash", "{}").path("moods")).contains(moodId));
        call("restore", "{\"kind\":\"moods\",\"id\":\"" + moodId + "\"}");
        assertNotNull(moods.find(moodId));
    }

    @Test
    void proposesTheBlocksOfAnImageWithoutStoringThem() throws Exception {
        BufferedImage image = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(0x1E, 0x50, 0xA0));
        graphics.fillRect(0, 0, 100, 100);
        graphics.setColor(new Color(0xF0, 0xB4, 0x28));
        graphics.fillRect(100, 0, 100, 100);
        graphics.dispose();
        Path file = tempDir.resolve("harbor.png");
        ImageIO.write(image, "png", file.toFile());
        int palettes = colors.getAllStyles().size();

        JsonNode found = call("mood_from_image", "{\"image\":" + JSON.writeValueAsString(file.toString()) + "}");
        JsonNode palette = found.path("blocks").path("color");
        assertTrue(palette.path("new").asBoolean());
        assertFalse(palette.path("colors").isEmpty(), "the palette comes from the pixels");
        assertEquals(art.moodframe.util.I18nManager.getTextIn(java.util.Locale.ENGLISH, "mood.image.no.model"),
                found.path("notice").asText(), "without a language model, the notice says why, in English");
        assertEquals(palettes, colors.getAllStyles().size(), "nothing is stored");
        assertTrue(error("mood_from_image", "{\"image\":\"no-such-image\"}").contains("No image"));

        /*  Every format MoodFrame reads, a CMYK JPEG too; a text file is refused with its reason in English  */
        Path webp = Files.write(tempDir.resolve("harbor.webp"), java.util.Base64.getDecoder().decode(
                art.moodframe.util.TestImages.WEBP_LOSSLESS));
        assertFalse(call("mood_from_image", "{\"image\":" + JSON.writeValueAsString(webp.toString()) + "}")
                .path("blocks").path("color").path("colors").isEmpty());
        Path cmyk = art.moodframe.util.TestImages.cmykJpeg(tempDir.resolve("print.jpg"));
        assertFalse(call("mood_from_image", "{\"image\":" + JSON.writeValueAsString(cmyk.toString()) + "}")
                .path("blocks").path("color").path("colors").isEmpty());
        Path text = Files.writeString(tempDir.resolve("notes.png"), "no image");
        assertTrue(error("mood_from_image", "{\"image\":" + JSON.writeValueAsString(text.toString()) + "}")
                .contains("is not an image format MoodFrame reads"));
    }

    /*  ===== Building blocks =====  */

    @Test
    void createsChangesAndDeletesBlocksOfEveryType() throws Exception {
        String atmosphere = call("create_block", "{\"type\":\"atmosphere\",\"name\":\"Harbor Fog\","
                + "\"text\":\"thick fog over the harbor\"}").path("id").asText();
        assertEquals("thick fog over the harbor", blocks.find(PromptBlock.Type.ATMOSPHERE, atmosphere).getText());
        String style = call("create_block", "{\"type\":\"style\",\"name\":\"Ink\",\"text\":\"ink drawing\","
                + "\"photographic\":false}").path("id").asText();
        assertFalse(blocks.find(PromptBlock.Type.STYLE, style).isPhotographic());
        String palette = call("create_block", "{\"type\":\"color\",\"name\":\"Harbor Blues\","
                + "\"colors\":[\"#1e50a0\",\"#F0B428\"]}").path("id").asText();
        assertEquals(List.of("#1E50A0", "#F0B428"), colors.getStyleById(palette).getColors().stream()
                .filter((String color) -> color != null && !color.isEmpty()).toList());
        String camera = call("create_block", "{\"type\":\"camera\",\"name\":\"Harbor Cam\","
                + "\"settings\":{\"body\":\"FULL_FRAME\",\"lens\":\"MM_35\",\"shot\":\"WIDE\"}}").path("id").asText();

        /*  A camera changes setting by setting  */
        call("update_block", "{\"type\":\"camera\",\"blockId\":\"" + camera + "\",\"settings\":{\"lens\":\"MM_85\"}}");
        JsonNode settings = call("get_block", "{\"type\":\"camera\",\"blockId\":\"" + camera + "\"}")
                .path("settings");
        assertEquals("MM_85", settings.path("lens").asText());
        assertEquals("FULL_FRAME", settings.path("body").asText(), "a missing setting stays");
        call("update_block", "{\"type\":\"color\",\"blockId\":\"" + palette + "\",\"name\":\"Harbor Blues 2\"}");
        assertEquals("Harbor Blues 2", colors.getStyleById(palette).getName());
        assertEquals(2, colors.getStyleById(palette).getColors().stream()
                .filter((String color) -> color != null && !color.isEmpty()).count(), "the colors stay");
        drainFxThread();
        assertTrue(reported.contains("CAMERA:" + camera));

        /*  Content of another type, wrong colors, standard blocks and taken names are refused  */
        assertTrue(error("create_block", "{\"type\":\"camera\",\"name\":\"X\",\"text\":\"t\"}")
                .contains("does not apply"));
        assertTrue(error("create_block", "{\"type\":\"color\",\"name\":\"X\",\"colors\":[\"blue\"]}")
                .contains("#RRGGBB"));
        assertTrue(error("create_block", "{\"type\":\"camera\",\"name\":\"X\",\"settings\":{\"lens\":\"MM_1\"}}")
                .contains("MM_35"));
        assertTrue(error("update_block", "{\"type\":\"style\",\"blockId\":\"std:style:watercolor\","
                + "\"text\":\"t\"}").contains("standard style block"));
        assertTrue(error("create_block", "{\"type\":\"atmosphere\",\"name\":\"Harbor Fog\",\"text\":\"t\"}")
                .contains("Harbor Fog (1)"));

        /*  Deleting names the moods that use the block  */
        call("create_mood", "{\"name\":\"Blue Harbor\",\"blocks\":{\"color\":\"" + palette + "\"}}");
        JsonNode deleted = call("delete_block", "{\"type\":\"color\",\"blockId\":\"" + palette + "\"}");
        assertEquals(List.of("Blue Harbor"), JSON.convertValue(deleted.path("moods"), List.class));
        assertNull(colors.getStyleById(palette));
        call("delete_block", "{\"type\":\"atmosphere\",\"blockId\":\"" + atmosphere + "\"}");
        call("restore", "{\"kind\":\"blocks\",\"id\":\"" + atmosphere + "\"}");
        assertNotNull(blocks.find(PromptBlock.Type.ATMOSPHERE, atmosphere));
    }

    /*  ===== Frames and favorites =====  */

    @Test
    void createsChangesAndDeletesFramesAndSetsFavorites() throws Exception {
        String frameId = call("create_frame", "{\"name\":\"Harbor Poster\",\"aspectRatio\":\"2:3\","
                + "\"resolution\":\"4K\"}").path("id").asText();
        assertEquals("4K", frames.find(frameId).getResolution());
        call("update_frame", "{\"frameId\":\"" + frameId + "\",\"aspectRatio\":\"3:4\",\"resolution\":null}");
        assertEquals("3:4", frames.find(frameId).getAspectRatio());
        assertNull(frames.find(frameId).getResolution());
        assertTrue(error("update_frame", "{\"frameId\":\"std:frame:social-post\",\"name\":\"x\"}")
                .contains("standard frame"));
        assertTrue(error("create_frame", "{\"name\":\"X\",\"aspectRatio\":\"11:7\"}").contains("aspectRatio"));

        call("set_favorite", "{\"kind\":\"frame\",\"id\":\"" + frameId + "\",\"favorite\":true}");
        assertTrue(favorites.isFavorite(FavoriteService.Kind.FRAME, frameId));
        call("set_favorite", "{\"kind\":\"frame\",\"id\":\"" + frameId + "\",\"favorite\":true}");
        assertTrue(favorites.isFavorite(FavoriteService.Kind.FRAME, frameId), "setting it twice keeps it");
        call("set_favorite", "{\"kind\":\"style\",\"id\":\"std:style:watercolor\",\"favorite\":true}");
        assertTrue(favorites.isFavorite(FavoriteService.Kind.STYLE, "std:style:watercolor"),
                "standard entries can be favorites");
        call("set_favorite", "{\"kind\":\"frame\",\"id\":\"" + frameId + "\",\"favorite\":false}");
        assertFalse(favorites.isFavorite(FavoriteService.Kind.FRAME, frameId));
        assertTrue(error("set_favorite", "{\"kind\":\"mood\",\"id\":\"nope\",\"favorite\":true}").contains("No mood"));

        call("delete_frame", "{\"frameId\":\"" + frameId + "\"}");
        assertNull(frames.find(frameId));
        call("restore", "{\"kind\":\"frames\",\"id\":\"" + frameId + "\"}");
        assertNotNull(frames.find(frameId));
        assertTrue(error("restore", "{\"kind\":\"frames\",\"id\":\"" + frameId + "\"}").contains("trash"));
    }

    /*  ===== Generation =====  */

    private static final String ORDER = "\"prompt\":\"a harbor at dawn\",\"model\":\"" + MODEL + "\","
            + "\"moodId\":\"std:mood:film-noir\",\"blocks\":{\"atmosphere\":null},"
            + "\"frameId\":\"Social Post\",\"aspectRatio\":\"16:9\",\"count\":2";

    @Test
    void thePreviewNamesTheModelInEnglishWhateverTheLanguageOfTheWindow() throws Exception {
        Locale before = I18nManager.getCurrentLocale();
        I18nManager.setLocale(Locale.GERMAN);
        try {
            assertEquals(GenerationModel.FLUX2_PRO.getDisplayName(),
                    call("preview_generation", "{" + ORDER + "}").path("name").asText());
        }
        finally {
            I18nManager.setLocale(before);
        }
    }

    @Test
    void previewTellsWhatTheMainWindowSends() throws Exception {
        int sent = provider.sent.size();
        JsonNode preview = call("preview_generation", "{" + ORDER + "}");

        /*  As the main window composes and maps it: the blocks of the mood without the emptied atmosphere  */
        Mood filmNoir = moods.find("std:mood:film-noir");
        PromptComposer.Selection selection = moods.selection(filmNoir);
        String expected = new PromptComposer(MockProviders.preparing().get(GenerationModel.fromId(MODEL).getProvider())
                .maxPromptLength(GenerationModel.fromId(MODEL).getApiModelId())).compose("a harbor at dawn",
                new PromptComposer.Selection(selection.style(), null, selection.light(), selection.camera(),
                        selection.palette()));
        String item = ModelLabels.itemOf(MODEL);
        assertEquals(expected, preview.path("prompt").asText());
        assertTrue(preview.path("fits").asBoolean());
        assertEquals(AspectRatios.nearestForItem("16:9", item), preview.path("aspectRatio").asText());
        assertEquals(ModelFamilies.resolutionOf(item), preview.path("resolution").textValue());
        assertEquals(McpTools.usd(GenerationCost.estimate(GenerationModel.FLUX2_PRO, null) * 2),
                preview.path("cost").asDouble());
        assertTrue(preview.path("moodChanged").asBoolean(), "the emptied atmosphere changes the mood");
        assertTrue(preview.path("frameChanged").asBoolean(), "the aspect ratio changes the frame");
        assertEquals(sent, provider.sent.size(), "nothing is sent");

        /*  The order sent makes the same prompt, format and cost  */
        String chatId = call("create_chat", "{\"name\":\"Preview\"}").path("id").asText();
        JsonNode generated = call("generate", "{\"chatId\":\"" + chatId + "\"," + ORDER + "}");
        ChatEntry entry = chats.findEntry(generated.path("entryId").asText());
        assertEquals(preview.path("prompt").asText(), entry.getEnhancedPrompt());
        assertEquals(preview.path("aspectRatio").asText(), entry.getSize());
        assertEquals(preview.path("cost").asDouble(), McpTools.usd(provider.sentCosts.get(
                provider.sentCosts.size() - 1)), "the estimate of the entry as sent");
        ImageGenerationRequest request = provider.sent.get(provider.sent.size() - 1);
        assertEquals(preview.path("prompt").asText(), request.getPrompt());
        assertEquals(preview.path("aspectRatio").asText(), request.getAspectRatio());
        assertEquals("std:mood:film-noir", entry.getMood().baseId(), "the changed mood is the base of the copy");
    }

    @Test
    void previewWithAReferenceImageTellsTheEditIntroOfTheCamera() throws Exception {
        File photo = tempDir.resolve("reference.png").toFile();
        ImageIO.write(new BufferedImage(64, 36, BufferedImage.TYPE_INT_RGB), "png", photo);
        String order = "\"prompt\":\"a harbor at dawn\",\"model\":\"" + MODEL + "\",\"blocks\":{\"camera\":"
                + "\"Classic Portrait\"},\"referenceImages\":[" + JSON.writeValueAsString(photo.getPath()) + "]";

        String prompt = call("preview_generation", "{" + order + "}").path("prompt").asText();
        assertTrue(prompt.contains(PromptComposer.EDIT_CAMERA_INTRO + " Camera: "), prompt);

        /*  The order sent makes the same prompt  */
        String chatId = call("create_chat", "{\"name\":\"Edit\"}").path("id").asText();
        JsonNode generated = call("generate", "{\"chatId\":\"" + chatId + "\"," + order + "}");
        assertEquals(prompt, chats.findEntry(generated.path("entryId").asText()).getEnhancedPrompt());
        assertEquals(prompt, provider.sent.get(provider.sent.size() - 1).getPrompt());

        /*  A reference converted for the provider leaves no file behind once it is sent  */
        Path webp = Files.write(tempDir.resolve("reference.webp"), java.util.Base64.getDecoder().decode(
                art.moodframe.util.TestImages.WEBP_LOSSLESS));
        java.util.Set<Path> before = art.moodframe.util.TestImages.importedFiles();
        call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a harbor\",\"model\":\"" + MODEL
                + "\",\"referenceImages\":[" + JSON.writeValueAsString(webp.toString()) + "]}");
        assertEquals(before, art.moodframe.util.TestImages.importedFiles());
    }

    @Test
    void aModelNoLongerOfferedGivesWayToItsSuccessor() throws Exception {

        /*  Only BFL has a key here, so the refusal names the successor that was looked for  */
        assertTrue(error("preview_generation", "{\"prompt\":\"a harbor\",\"model\":\"NANO_BANANA2_2K\"}")
                .contains("'NANO_BANANA3_2K'"));
        assertTrue(error("preview_generation", "{\"prompt\":\"a harbor\",\"model\":\"NANO_BANANA2_LITE\"}")
                .contains("'NANO_BANANA3_1K'"));
        assertTrue(error("preview_generation", "{\"prompt\":\"a harbor\",\"model\":\"NANO_BANANA3_4K\"}")
                .contains("'NANO_BANANA3_4K'"));
    }

    @Test
    void generatesIntoTheChatAndDeletesToTheTrash() throws Exception {
        String chatId = call("create_chat", "{\"name\":\"Generated\"}").path("id").asText();
        JsonNode result = call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a lighthouse\","
                + "\"model\":\"" + MODEL + "\",\"count\":2,\"wait\":10}");
        assertEquals("COMPLETED", result.path("status").asText());
        assertEquals(2, result.path("images").size());
        ImageGenerationRequest request = provider.sent.get(provider.sent.size() - 1);
        double price = GenerationCost.perImage(GenerationModel.FLUX2_PRO, request.getWidth(), request.getHeight(),
                null);
        assertTrue(price > 0);
        assertEquals(McpTools.usd(2 * price), result.path("cost").asDouble(), "a FLUX entry costs its images");
        for (JsonNode image : result.path("images")) {
            assertTrue(Files.isRegularFile(Path.of(image.path("path").asText())));
            assertTrue(image.path("downloadName").asText().matches("Generated \\d{4}-\\d\\d-\\d\\d "
                    + "\\d\\d\\.\\d\\d\\.\\d\\d\\.(png|jpeg|webp)"), image.path("downloadName").asText());
        }
        assertFalse(result.has("hint"));
        String entryId = result.path("entryId").asText();
        assertTrue(ids(call("get_chat", "{\"chatId\":\"" + chatId + "\"}").path("entries")).contains(entryId));

        /*  The entry is one of an AI agent, as the chat and the entry tell  */
        assertEquals(ChatEntry.Source.MCP, chats.findEntry(entryId).getSource());
        assertEquals("MCP", call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("source").asText());
        for (JsonNode listed : call("get_chat", "{\"chatId\":\"" + chatId + "\"}").path("entries"))
            assertEquals("MCP", listed.path("source").asText());
        drainFxThread();
        assertTrue(reported.contains("ENTRY:" + entryId), "the main window learns of the entry");

        /*  An image to the trash, then the entry; restore brings the entry back with its images  */
        String imageId = result.path("images").get(0).path("id").asText();
        JsonNode deleted = call("delete_image", "{\"imageId\":\"" + imageId + "\"}");
        assertFalse(deleted.path("entryInTrash").asBoolean());
        assertEquals(1, call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("images").size());
        call("delete_entry", "{\"entryId\":\"" + entryId + "\"}");
        assertTrue(error("get_entry", "{\"entryId\":\"" + entryId + "\"}").contains("No chat entry"));
        assertTrue(ids(call("list_trash", "{}").path("images")).contains(entryId));
        call("restore", "{\"kind\":\"images\",\"id\":\"" + entryId + "\"}");
        assertEquals(2, call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("images").size());

        /*  Unknown models, parameters the model does not take and too many references are refused  */
        assertTrue(error("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"x\",\"model\":\"NO_MODEL\"}")
                .contains("get_capabilities"));
        assertTrue(error("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"x\",\"model\":\"" + MODEL
                + "\",\"params\":{\"thinkingLevel\":\"high\"}}").contains("thinkingLevel"));
        String reference = JSON.writeValueAsString(result.path("images").get(1).path("path").asText());
        assertTrue(error("preview_generation", "{\"prompt\":\"x\",\"model\":\"" + MODEL + "\",\"referenceImages\":["
                + String.join(",", Collections.nCopies(9, reference)) + "]}").contains("at most 8"));
    }

    @Test
    void listsTheSavedImagesAndGeneratesWithOneByItsName() throws Exception {
        File logo = tempDir.resolve("acme-logo.png").toFile();
        ImageIO.write(new BufferedImage(48, 24, BufferedImage.TYPE_INT_ARGB), "png", logo);
        SavedImage saved = savedImages.save(logo.toPath(), "ACME Logo", "white logo, small in the lower right",
                "Show the lettering in white").image();

        JsonNode listed = call("list_saved_images", "{}").path("savedImages");
        JsonNode first = StreamSupport.stream(listed.spliterator(), false)
                .filter((JsonNode item) -> item.path("name").asText().equals("ACME Logo")).findFirst().orElseThrow();
        assertEquals(saved.id(), first.path("id").asText());
        assertEquals(48, first.path("width").asInt());
        assertEquals(24, first.path("height").asInt());
        assertEquals("PNG", first.path("format").asText());
        assertEquals("white logo, small in the lower right", first.path("description").asText());
        assertEquals("Show the lettering in white", first.path("instruction").asText());
        assertTrue(Files.isRegularFile(Path.of(first.path("path").asText())));

        /*  The saved image goes to the provider as reference with its instruction, and the entry keeps it  */
        String chatId = call("create_chat", "{\"name\":\"Logos\"}").path("id").asText();
        JsonNode generated = call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a poster with the logo\","
                + "\"model\":\"" + MODEL + "\",\"savedImages\":[\"ACME Logo\"],\"wait\":10}");
        assertEquals("COMPLETED", generated.path("status").asText());
        assertEquals(1, provider.sent.get(provider.sent.size() - 1).getInputImageCount());
        assertEquals("a poster with the logo\nImage 1: Show the lettering in white",
                provider.sent.get(provider.sent.size() - 1).getPrompt());
        assertEquals(List.of(saved.id()), chats.findEntry(generated.path("entryId").asText()).getSavedImageIds());

        /*  After a reference image, the saved image is image 2; the preview shows the same prompt  */
        String reference = JSON.writeValueAsString(logo.getPath());
        String order = "\"prompt\":\"a poster\",\"model\":\"" + MODEL + "\",\"referenceImages\":[" + reference
                + "],\"savedImages\":[\"ACME Logo\"]";
        assertEquals("a poster\nImage 2: Show the lettering in white",
                call("preview_generation", "{" + order + "}").path("prompt").asText());
        generated = call("generate", "{\"chatId\":\"" + chatId + "\"," + order + ",\"wait\":10}");
        assertEquals("COMPLETED", generated.path("status").asText());
        assertEquals("a poster\nImage 2: Show the lettering in white",
                provider.sent.get(provider.sent.size() - 1).getPrompt());

        /*  An unknown name and more images than the model takes are refused  */
        assertTrue(error("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"x\",\"model\":\"" + MODEL
                + "\",\"savedImages\":[\"No Logo\"]}").contains("list_saved_images"));
        assertTrue(error("preview_generation", "{\"prompt\":\"x\",\"model\":\"" + MODEL + "\",\"referenceImages\":["
                + String.join(",", Collections.nCopies(8, reference)) + "],\"savedImages\":[\"ACME Logo\"]}")
                .contains("at most 8"));
    }

    @Test
    void cancelsARunningEntry() throws Exception {
        String chatId = call("create_chat", "{\"name\":\"Cancelled\"}").path("id").asText();
        provider.hold = true;
        try {
            JsonNode result = call("generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a storm\","
                    + "\"model\":\"" + MODEL + "\",\"wait\":0}");
            String entryId = result.path("entryId").asText();
            assertTrue(result.has("hint"), "a running entry points to get_entry");
            assertTrue(error("delete_entry", "{\"entryId\":\"" + entryId + "\"}").contains("cancel_generation"));

            assertEquals("CANCELLED", call("cancel_generation", "{\"entryId\":\"" + entryId + "\"}")
                    .path("status").asText());
            assertEquals("CANCELLED", call("get_entry", "{\"entryId\":\"" + entryId + "\"}").path("status").asText());
            assertTrue(error("cancel_generation", "{\"entryId\":\"" + entryId + "\"}").contains("not running"));
            call("delete_entry", "{\"entryId\":\"" + entryId + "\"}");
        }
        finally {
            provider.hold = false;
        }
    }

    /*  ===== The provider =====  */

    /**
     * Answers every request at once on the JavaFX thread with one stored image file per image, as the providers do in
     * the end; while held, a request keeps running until it is cancelled.
     */
    private static class Provider implements RequestResponseService {

        private final ChatRepository repository;
        private final List<Consumer<ChatEntry>> listeners = new CopyOnWriteArrayList<>();
        final List<ImageGenerationRequest> sent = new CopyOnWriteArrayList<>();
        final List<Double> sentCosts = new CopyOnWriteArrayList<>();
        volatile boolean hold;

        Provider(ChatRepository repository) {
            this.repository = repository;
        }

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
            boolean held = hold;
            Platform.runLater(() -> {
                chatEntry.setStatus(ChatEntry.Status.PROCESSING);
                try {
                    if (!held) {
                        for (int i = 0; i < request.getImageCount(); i++) {
                            File file = tempDir.resolve(chatEntry.getId() + "-" + i + ".png").toFile();
                            ImageIO.write(new BufferedImage(64, 36, BufferedImage.TYPE_INT_RGB), "png", file);
                            GeneratedImage image = new GeneratedImage.Builder().chatEntryId(chatEntry.getId())
                                    .localFilePath(file.getPath()).filename(file.getName()).sortOrder(i)
                                    .downloadStatus(GeneratedImage.DownloadStatus.CACHED).imageWidth(64)
                                    .imageHeight(36).fileSizeBytes(file.length()).mimeType("image/png")
                                    .baseCost(request.getBaseCostPerImage()).build();
                            repository.saveGeneratedImage(image);
                            chatEntry.getImages().add(image);
                        }

                        /*  as the providers settle it: the entry costs the sum of its images  */
                        chatEntry.setCost(chatEntry.getImages().stream()
                                .mapToDouble((GeneratedImage image) -> image.getBaseCost()).sum());
                        chatEntry.setStatus(ChatEntry.Status.COMPLETED);
                    }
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
            CompletableFuture<Boolean> cancelled = new CompletableFuture<>();
            Platform.runLater(() -> {
                boolean running = chatEntry.getStatus() == ChatEntry.Status.PENDING
                        || chatEntry.getStatus() == ChatEntry.Status.PROCESSING;
                if (running) {
                    chatEntry.setStatus(ChatEntry.Status.CANCELLED);
                    listeners.forEach((Consumer<ChatEntry> listener) -> listener.accept(chatEntry));
                }
                cancelled.complete(running);
            });
            return cancelled;
        }

        @Override
        public void shutdown() {
        }
    }

    @Test
    void theImageSearchNeedsTheGoogleSearch() throws Exception {

        /*  An own set of tools with Gemini enabled; the library and the provider are those of the other tests  */
        ApplicationConfig config = ConfigMocks.config();
        when(config.paths()).thenReturn(art.moodframe.config.LibraryPaths.under(tempDir));
        when(config.accounts().isEnabled(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        when(config.accounts().getOpenAiModels()).thenReturn(List.of());
        McpTools gemini = McpTools.all(config, chats, moods, blocks, colors, frames, favorites, savedImages, null,
                new TrashCenter(), new LibraryEvents(), new GenerationService(config, chats, moods, provider,
                        MockProviders.preparing(config), Runnable::run), new MoodAnalysisService(null, null, config),
                null, null);
        GenerationModel model = GenerationModel.NANO_BANANA3_1K;
        String order = "\"prompt\":\"a harbor\",\"model\":\"" + model.name() + "\",\"count\":1,\"params\":";
        String chatId = call("create_chat", "{\"name\":\"Search\"}").path("id").asText();

        /*  The image search alone is refused, nothing is sent  */
        int sent = provider.sent.size();
        for (String tool : List.of("preview_generation", "generate")) {
            ObjectNode response = gemini.call(tool, JSON.readTree("{\"chatId\":\"" + chatId + "\"," + order
                    + "{\"imageSearch\":true}}"));
            assertTrue(response.path("isError").asBoolean(), () -> tool + " should fail: " + response);
            String message = response.path("content").get(0).path("text").asText();
            assertTrue(message.contains("'imageSearch'") && message.contains("'googleSearch'"), message);
        }
        assertEquals(sent, provider.sent.size(), "nothing is sent");

        /*  Together with the Google Search both are booked; without the image search the order is taken  */
        ObjectNode both = gemini.call("preview_generation", JSON.readTree("{" + order
                + "{\"googleSearch\":true,\"imageSearch\":true}}"));
        assertFalse(both.path("isError").asBoolean(), both::toString);
        assertEquals(McpTools.usd(GenerationCost.estimate(model, null) + 2 * GenerationCost.SEARCH_PER_REQUEST),
                both.path("structuredContent").path("cost").asDouble());
        ObjectNode without = gemini.call("preview_generation", JSON.readTree("{" + order + "{\"imageSearch\":false}}"));
        assertFalse(without.path("isError").asBoolean(), without::toString);
    }

    @Test
    void theParamsTellThatTheSearchesAndTheTransparencyAreOffWithoutAValue() {
        for (JsonNode tool : tools.list()) {
            String name = tool.path("name").asText();
            if (!name.equals("generate") && !name.equals("preview_generation"))
                continue;
            String description = tool.path("inputSchema").path("properties").path("params").path("description")
                    .asText();
            assertTrue(description.contains("googleSearch, imageSearch and transparentBackground are off without a "
                    + "value"), name + ": " + description);
        }
        assertEquals(2, StreamSupport.stream(tools.list().spliterator(), false).filter((JsonNode tool) -> List.of(
                "generate", "preview_generation").contains(tool.path("name").asText())).count());
    }

    /**
     * The tools tell how to get a transparent background: with the models to choose from that make it, or, without a
     * key of Google Gemini, that none does; the description follows a key added later.
     */
    @Test
    void theToolsTellWhichModelsMakeATransparentBackground() throws Exception {
        ApplicationConfig config = ConfigMocks.config();
        when(config.paths()).thenReturn(art.moodframe.config.LibraryPaths.under(tempDir));
        when(config.accounts().isEnabled(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().isUsable(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().getOpenAiModels()).thenReturn(List.of());
        McpTools own = tools(config);
        String flux = "{\"prompt\":\"x\",\"model\":\"FLUX2_PRO\",\"params\":{\"transparentBackground\":true}}";
        String banana = "{\"prompt\":\"x\",\"model\":\"NANO_BANANA3_1K\"}";

        JsonNode none = call(own, "get_capabilities", "{}").path("transparentBackground");
        assertEquals(0, none.path("models").size());
        assertTrue(none.path("hint").asText().contains("not available now"), none::toString);
        assertTrue(generateDescription(own).contains("not available now"), generateDescription(own));
        assertTrue(message(own, flux).contains("not available now"), message(own, flux));
        assertTrue(message(own, banana).contains("Google Gemini is disabled or has no API key"), message(own, banana));

        /*  With a key of Google Gemini, the same tools name its models  */
        when(config.accounts().isEnabled(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        when(config.accounts().isUsable(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        JsonNode some = call(own, "get_capabilities", "{}").path("transparentBackground");
        List<String> models = StreamSupport.stream(some.path("models").spliterator(), false).map(JsonNode::asText)
                .toList();
        assertTrue(models.contains("NANO_BANANA3_1K"), models::toString);
        assertTrue(models.stream().allMatch((String id) -> GenerationModel.fromId(id)
                .supportsTransparentBackground()), models::toString);
        String hint = "transparentBackground to true with one of the models " + String.join(", ", models);
        assertTrue(generateDescription(own).contains(hint), generateDescription(own));
        assertTrue(message(own, flux).contains(hint), message(own, flux));
    }

    private static String generateDescription(McpTools own) {
        return StreamSupport.stream(own.list().spliterator(), false).filter((JsonNode tool) -> tool.path("name")
                .asText().equals("generate")).findFirst().orElseThrow().path("description").asText();
    }

    /*  the error of a preview of own tools, which must fail  */
    private static String message(McpTools own, String arguments) throws Exception {
        ObjectNode response = own.call("preview_generation", JSON.readTree(arguments));
        assertTrue(response.path("isError").asBoolean(), response::toString);
        return response.path("content").get(0).path("text").asText();
    }

    @Test
    void theParametersAreCheckedAgainstTheTableOfTheModel() throws Exception {
        String flex = "{\"prompt\":\"x\",\"model\":\"FLUX2_FLEX\",\"params\":";
        call("preview_generation", flex + "{\"guidance\":1.5,\"steps\":50,\"seed\":7,\"safetyTolerance\":5}}");
        assertTrue(error("preview_generation", flex + "{\"guidance\":1.4}}")
                .contains("The parameter 'guidance' must be a number from 1.5 to 10"));
        assertTrue(error("preview_generation", flex + "{\"guidance\":10.5}}")
                .contains("The parameter 'guidance' must be a number from 1.5 to 10"));
        assertTrue(error("preview_generation", flex + "{\"steps\":51}}")
                .contains("The argument 'steps' must be an integer from 1 to 50"));
        assertTrue(error("preview_generation", flex + "{\"safetyTolerance\":6}}")
                .contains("The argument 'safetyTolerance' must be an integer from 0 to 5"));
        assertTrue(error("preview_generation", flex + "{\"seed\":1.5}}")
                .contains("The parameter 'seed' must be an integer"));
    }

    /*  an own set of tools on the configuration; the library and the provider are those of the other tests  */
    private static McpTools tools(ApplicationConfig config) {
        return McpTools.all(config, chats, moods, blocks, colors, frames, favorites, savedImages, null,
                new TrashCenter(), new LibraryEvents(), new GenerationService(config, chats, moods, provider,
                        MockProviders.preparing(config), Runnable::run), new MoodAnalysisService(null, null, config),
                null, null);
    }

    /*  the result of a call of own tools, which must succeed  */
    private static JsonNode call(McpTools own, String tool, String arguments) throws Exception {
        ObjectNode response = own.call(tool, JSON.readTree(arguments));
        assertFalse(response.path("isError").asBoolean(), () -> tool + " failed: " + response);
        return response.path("structuredContent");
    }

    /*  the parameters get_capabilities lists for a model  */
    private static JsonNode parametersOf(JsonNode capabilities, GenerationModel model) {
        for (JsonNode listed : capabilities.path("models"))
            if (listed.path("id").asText().equals(model.name()))
                return listed.path("parameters");
        throw new AssertionError(model.name() + " is not listed: " + capabilities);
    }

    @Test
    void mcpOrdersTakeTheDefaultsOfTheProviderWhateverTheSlidersOfThePanel() throws Exception {

        /*  The sliders of the panel stand far from the defaults of the provider  */
        ApplicationConfig config = ConfigMocks.config();
        when(config.paths()).thenReturn(art.moodframe.config.LibraryPaths.under(tempDir));
        when(config.accounts().isEnabled(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().getOpenAiModels()).thenReturn(List.of());
        when(config.generation().getFlux2SafetyTolerance()).thenReturn(5);
        when(config.generation().getFlux2FlexGuidance()).thenReturn(9.0);
        when(config.generation().getFlux2FlexSteps()).thenReturn(10);
        McpTools own = tools(config);

        /*  get_capabilities lists the defaults of the BFL API reference  */
        JsonNode capabilities = call(own, "get_capabilities", "{}");
        JsonNode flex = parametersOf(capabilities, GenerationModel.FLUX2_FLEX);
        assertEquals(2, flex.path("safetyTolerance").path("default").asInt());
        assertEquals(5.0, flex.path("guidance").path("default").asDouble());
        assertEquals(50, flex.path("steps").path("default").asInt());
        assertEquals(2, parametersOf(capabilities, GenerationModel.FLUX2_PRO).path("safetyTolerance").path("default")
                .asInt());

        /*  generate without params sends exactly these  */
        String chatId = call("create_chat", "{\"name\":\"Provider Defaults\"}").path("id").asText();
        for (GenerationModel model : List.of(GenerationModel.FLUX2_FLEX, GenerationModel.FLUX2_PRO)) {
            call(own, "generate", "{\"chatId\":\"" + chatId + "\",\"prompt\":\"a lighthouse\",\"model\":\""
                    + model.name() + "\",\"wait\":10}");
            ImageGenerationRequest request = provider.sent.get(provider.sent.size() - 1);
            assertEquals(2, request.getSafetyTolerance(), model.name());
            assertEquals(model == GenerationModel.FLUX2_FLEX ? 5.0 : null, request.getGuidance(), model.name());
            assertEquals(model == GenerationModel.FLUX2_FLEX ? 50 : null, request.getSteps(), model.name());
        }
    }

    @Test
    void mcpOrdersChangeNoConfigurationValue() throws Exception {
        ApplicationConfig config = ConfigMocks.withBflAndGemini();
        config.setFlux2SafetyTolerance(5);
        config.generation().setFlux2FlexGuidance(9.0);
        config.generation().setFlux2FlexSteps(10);
        config.flushConfiguration();
        String before = Files.readString(config.paths().configFile());
        McpTools own = tools(config);

        String chatId = call("create_chat", "{\"name\":\"Untouched Settings\"}").path("id").asText();
        for (GenerationModel model : List.of(GenerationModel.FLUX2_FLEX, GenerationModel.NANO_BANANA3_1K)) {
            String order = "\"prompt\":\"a lighthouse\",\"model\":\"" + model.name() + "\"";
            call(own, "preview_generation", "{" + order + "}");
            assertEquals("COMPLETED", call(own, "generate", "{\"chatId\":\"" + chatId + "\"," + order
                    + ",\"wait\":10}").path("status").asText(), model.name());
        }

        config.flushConfiguration();
        assertEquals(before, Files.readString(config.paths().configFile()));
        assertEquals(5, config.getFlux2SafetyTolerance());
        assertEquals(9.0, config.generation().getFlux2FlexGuidance());
        assertEquals(10, config.generation().getFlux2FlexSteps());
    }
}
