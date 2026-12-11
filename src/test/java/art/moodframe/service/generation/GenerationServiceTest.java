package art.moodframe.service.generation;

import art.moodframe.config.ApplicationConfig;
import art.moodframe.config.ConfigMocks;
import art.moodframe.model.ApiProvider;
import art.moodframe.model.CameraSettings;
import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.model.EntryFrame;
import art.moodframe.model.EntryMood;
import art.moodframe.model.Frame;
import art.moodframe.model.GenerationCost;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.ImageGenerationRequest;
import art.moodframe.model.Mood;
import art.moodframe.model.PromptBlock;
import art.moodframe.model.SavedImage;
import art.moodframe.service.chat.ChatHistoryService;
import art.moodframe.service.chat.ChatLibrary;
import art.moodframe.service.chat.ThumbnailManager;
import art.moodframe.service.library.LibraryEvents;
import art.moodframe.service.library.MoodService;
import art.moodframe.service.library.PromptBlockService;
import art.moodframe.service.prompt.PromptComposer;
import art.moodframe.util.I18nManager;
import art.moodframe.service.provider.GenerationJobInfo;
import art.moodframe.service.provider.MockProviders;
import art.moodframe.service.provider.gemini.GeminiApiService;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.File;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Carries out generation orders without the JavaFX interface, the provider replaced by a mock; the chats change on the
 * JavaFX thread of the Monocle headless platform.
 */
class GenerationServiceTest {

    private static final GenerationOrder.Target WIDE_2K = new GenerationOrder.Target(null, false, "16:9", "2K");

    private final ApplicationConfig config = ConfigMocks.config();
    private final ChatHistoryService chatHistory = mock(ChatHistoryService.class);
    private final ChatLibrary chats = new ChatLibrary(chatHistory, new LibraryEvents());
    private final RequestResponseService requests = mock(RequestResponseService.class);
    private final GenerationService service = new GenerationService(config, chats, null, requests,
            MockProviders.preparing(config), Runnable::run);
    private final Chat chat = new Chat.Builder().id("chat-1").name("Test").build();

    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        started.await(10, TimeUnit.SECONDS);
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void enableEveryProvider() {
        when(config.accounts().isEnabled(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().isEnabled(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        when(config.accounts().isEnabled(ApiProvider.OPENAI)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.BFL)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        when(config.accounts().hasApiKey(ApiProvider.OPENAI)).thenReturn(true);
        when(config.getOpenAiModels()).thenReturn(List.of("gpt-image-1", "qwen-image-2.1"));
        when(requests.submitImageGeneration(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
    }

    private static GenerationOrder.Parameters parameters(Integer videoSeconds) {
        return new GenerationOrder.Parameters(null, 2, null, false, null, null, null, null, videoSeconds);
    }

    private GenerationOrder order(String prompt, PromptComposer.Selection blocks, String modelId, int imageCount,
            GenerationOrder.Target target) {
        return new GenerationOrder(chat, prompt, blocks, null, false, target, modelId, imageCount, parameters(null),
                null, List.of(), ChatEntry.Source.UI);
    }

    private GenerationOrder order(String modelId, GenerationOrder.Target target) {
        return order("an apple", null, modelId, 1, target);
    }

    /*  a saved image with a prompt instruction, null for none  */
    private static SavedImage saved(String name, String instruction) {
        return new SavedImage(name, name, name + ".png", 8, 8, name, "what it shows", instruction, false,
                LocalDateTime.now(), null);
    }

    /*  an order with an attachment and one reference image per position, a saved image or null at each  */
    private GenerationOrder withSaved(String prompt, String modelId, List<SavedImage> saved) {
        return new GenerationOrder(chat, prompt, null, null, false, WIDE_2K, modelId, 1, parameters(null),
                new File("attached.png"), saved.stream().map((SavedImage image) -> "aW1hZ2U=").toList(),
                ChatEntry.Source.UI, saved);
    }

    /*  the requests handed to the provider, in their order  */
    private List<ImageGenerationRequest> sent() {
        ArgumentCaptor<ImageGenerationRequest> request = ArgumentCaptor.forClass(ImageGenerationRequest.class);
        verify(requests, org.mockito.Mockito.atLeastOnce()).submitImageGeneration(request.capture(), any(), any());
        return request.getAllValues();
    }

    private static GenerationService.Failure failure(org.junit.jupiter.api.function.Executable submit) {
        return assertThrows(GenerationService.GenerationException.class, submit).getFailure();
    }

    @Test
    void sendsThePromptOfTheUserAloneOrWithTheBuildingBlocks() throws Exception {
        ChatEntry plain = service.submit(order("FLUX2_PRO", WIDE_2K)).entry();
        assertEquals("an apple", plain.getEnhancedPrompt());
        assertEquals("None", plain.getStyle());

        PromptBlock style = new PromptBlock("style-1", PromptBlock.Type.STYLE, "Watercolor", "soft watercolor", null,
                false);
        PromptComposer.Selection blocks = new PromptComposer.Selection(style, null, null, null, null);
        ChatEntry styled = service.submit(order("an apple", blocks, "FLUX2_PRO", 1, WIDE_2K)).entry();
        String composed = new PromptComposer(2000).compose("an apple", blocks);
        assertTrue(composed.startsWith("Image style: soft watercolor."), composed);
        assertEquals("an apple", styled.getUserPrompt(), "the entry keeps the prompt of the user for copying");
        assertEquals(composed, styled.getEnhancedPrompt());
        assertEquals("Watercolor", styled.getStyle());

        List<ImageGenerationRequest> requests = sent();
        assertEquals("an apple", requests.get(0).getPrompt());
        assertNull(requests.get(0).getStylePreset());
        assertEquals(composed, requests.get(1).getPrompt());
        assertEquals("Watercolor", requests.get(1).getStylePreset());
        assertEquals(List.of(plain, styled), chat.getEntries());
    }

    @Test
    void asksToChangeOnlyTheCameraOfAReferenceImage() throws Exception {
        PromptBlock camera = PromptBlockService.camera("camera-1", "Slow", new CameraSettings(null, null, null,
                CameraSettings.Shutter.MOTION_BLUR, null, null, null));
        PromptComposer.Selection blocks = new PromptComposer.Selection(null, null, null, camera, null);
        GenerationOrder edit = new GenerationOrder(chat, "a woman on a ledge", blocks, null, false, WIDE_2K,
                "NANO_BANANA2_1K", 1, parameters(null), null, List.of("aW1hZ2U="), ChatEntry.Source.UI);

        assertEquals(new PromptComposer(2000).compose("a woman on a ledge", blocks, true),
                service.preview(edit).prompt());
        assertTrue(service.preview(edit).prompt().contains("\n" + PromptComposer.EDIT_CAMERA_INTRO + " Camera: "));
        assertFalse(service.preview(order("a woman on a ledge", blocks, "NANO_BANANA2_1K", 1, WIDE_2K)).prompt()
                .contains(PromptComposer.EDIT_CAMERA_INTRO), "no intro without reference image");
        service.submit(edit);
        assertTrue(sent().get(0).getPrompt().contains(PromptComposer.EDIT_CAMERA_INTRO));
    }

    @Test
    void refusesAPromptTooLongForTheModelBeforeAnythingIsStored() throws Exception {
        String prompt = "a".repeat(1990);
        PromptBlock style = new PromptBlock("style-1", PromptBlock.Type.STYLE, "Watercolor", "soft watercolor", null,
                false);
        GenerationService.GenerationException tooLong = assertThrows(GenerationService.GenerationException.class,
                () -> service.submit(order(prompt, new PromptComposer.Selection(style, null, null, null, null),
                        "FLUX2_PRO", 1, WIDE_2K)));
        assertEquals(GenerationService.Failure.PROMPT_TOO_LONG, tooLong.getFailure());
        assertEquals(2000, tooLong.getMaxPromptLength());
        assertTrue(tooLong.getPromptLength() > 2000, "the building blocks count");
        verify(requests, never()).submitImageGeneration(any(), any(), any());
        verifyNoInteractions(chatHistory);
        assertTrue(chat.getEntries().isEmpty());

        /*  Google takes long prompts  */
        assertDoesNotThrow(() -> service.submit(order("a".repeat(2001), null, "NANO_BANANA2_1K", 1, WIDE_2K)));
        assertEquals(GenerationService.Failure.EMPTY_PROMPT,
                failure(() -> service.submit(order(" ", null, "FLUX2_PRO", 1, WIDE_2K))));
    }

    @Test
    void addsTheInstructionOfASavedImageAsOneLineNamedByItsPosition() throws Exception {
        SavedImage logo = saved("msg-Logo", "Show the lettering and the dot\n  in white on a dark background");
        GenerationOrder order = withSaved("a poster", "FLUX2_PRO", Arrays.asList(null, logo));
        String expected = "a poster\nImage 2: Show the lettering and the dot in white on a dark background";

        assertEquals(expected, service.preview(order).prompt(), "one line, its line break joined, no name");
        ChatEntry entry = service.submit(order).entry();
        assertEquals(expected, sent().get(0).getPrompt());
        assertEquals(expected, entry.getEnhancedPrompt(), "the entry keeps the final prompt");
        assertEquals("a poster", entry.getUserPrompt(), "the copy button gets the prompt without the line");
        assertEquals(List.of(logo.id()), entry.getSavedImageIds());

        /*  Reused and sent again with the saved image, the line is added once  */
        service.submit(withSaved(entry.getUserPrompt(), "FLUX2_PRO", Arrays.asList(null, logo)));
        assertEquals(expected, sent().get(1).getPrompt());

        /*  A saved image without instruction adds nothing  */
        assertEquals("a poster", service.preview(withSaved("a poster", "FLUX2_PRO",
                Arrays.asList(null, saved("Word Mark", null)))).prompt());
    }

    @Test
    void aModelTakingOneImageCountsOnlyImage1() throws Exception {
        SavedImage logo = saved("msg-Logo", "Show the logo in white");

        assertEquals("a wave", service.preview(withSaved("a wave", "OMNI_720P", Arrays.asList(null, logo))).prompt(),
                "image 2 is not sent");
        assertEquals("a wave\nImage 1: Show the logo in white",
                service.preview(withSaved("a wave", "OMNI_720P", List.of(logo))).prompt(), "the start frame is sent");
    }

    @Test
    void keepsTheInstructionsOfTwoSavedImagesApart() throws Exception {
        GenerationOrder order = withSaved("a poster", "NANO_BANANA2_1K",
                List.of(saved("Logo", "Show the logo in white"), saved("Product", "Keep the label readable")));

        service.submit(order);
        assertEquals("a poster\nImage 1: Show the logo in white\nImage 2: Keep the label readable",
                sent().get(0).getPrompt());
    }

    @Test
    void refusesAPromptPushedOverTheLimitByAnInstruction() {
        GenerationOrder order = withSaved("a".repeat(1990), "FLUX2_PRO",
                List.of(saved("Logo", "Show the logo in white")));

        assertFalse(service.preview(order).fits());
        GenerationService.GenerationException tooLong = assertThrows(GenerationService.GenerationException.class,
                () -> service.submit(order));
        assertEquals(GenerationService.Failure.PROMPT_TOO_LONG, tooLong.getFailure());
        assertEquals(1990 + "\nImage 1: Show the logo in white".length(), tooLong.getPromptLength());
        verify(requests, never()).submitImageGeneration(any(), any(), any());
    }

    @Test
    void refusesEveryProviderWithoutItsKey() {
        when(config.accounts().hasApiKey(ApiProvider.BFL)).thenReturn(false);
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(false);
        when(config.accounts().hasApiKey(ApiProvider.OPENAI)).thenReturn(false);
        for (String modelId : List.of("FLUX2_PRO", "FLUX3_IMAGE_1K", "NANO_BANANA2_1K", "OMNI_720P", "gpt-image-1"))
            assertEquals(GenerationService.Failure.MISSING_KEY,
                    failure(() -> service.submit(order(modelId, WIDE_2K))), modelId);
        verify(requests, never()).submitImageGeneration(any(), any(), any());

        /*  A key opens its own provider only  */
        when(config.accounts().hasApiKey(ApiProvider.GOOGLE_GEMINI)).thenReturn(true);
        assertDoesNotThrow(() -> service.submit(order("NANO_BANANA2_1K", WIDE_2K)));
        assertEquals(GenerationService.Failure.MISSING_KEY, failure(() -> service.submit(order("FLUX2_PRO", WIDE_2K))));
    }

    @Test
    void refusesAnUnknownModelAndAnOrderWithoutChat() {
        assertEquals(GenerationService.Failure.UNKNOWN_MODEL,
                failure(() -> service.submit(order("dall-e-9", WIDE_2K))), "not listed by the gateway");
        assertEquals(GenerationService.Failure.UNKNOWN_MODEL,
                failure(() -> service.submit(order("OPENAI_IMAGE", WIDE_2K))), "the placeholder is no model");
        assertEquals(GenerationService.Failure.NO_CHAT, failure(() -> service.submit(new GenerationOrder(null,
                "an apple", null, null, false, WIDE_2K, "FLUX2_PRO", 1, parameters(null), null, List.of(),
                ChatEntry.Source.UI))));
        verify(requests, never()).submitImageGeneration(any(), any(), any());
    }

    @Test
    void mapsTheFrameToTheFormatAndResolutionOfEachModel() throws Exception {
        Frame frame = new Frame("frame-1", "Wide");
        GenerationOrder.Target target = new GenerationOrder.Target(frame, false, "16:9", "2K");
        ChatEntry flux = service.submit(order("FLUX2_PRO", target)).entry();
        ChatEntry gptImage = service.submit(order("gpt-image-1", target)).entry();
        ChatEntry nanoBanana = service.submit(order("NANO_BANANA2_2K", target)).entry();
        ChatEntry qwen = service.submit(order("qwen-image-2.1", new GenerationOrder.Target(null, false, "16:9", "1K")))
                .entry();
        ChatEntry square = service.submit(order("FLUX2_PRO", new GenerationOrder.Target(null, false, null, null)))
                .entry();

        assertEquals("16:9", flux.getSize());
        assertEquals("3:2", gptImage.getSize(), "gpt-image has no 16:9, 3:2 comes closest");
        assertEquals(GenerationModel.OPENAI_PREFIX + "gpt-image-1", gptImage.getModel());
        assertEquals(new EntryFrame("frame-1", "Wide", "16:9", "2K"), flux.getFrame());
        assertEquals("16:9", square.getSize(), "the entry shows 16:9 without target");

        List<ImageGenerationRequest> requests = sent();
        assertEquals("flux.2-pro", requests.get(0).getModel());
        assertEquals("16:9", requests.get(0).getAspectRatio());
        assertEquals(16.0 / 9, (double) requests.get(0).getWidth() / requests.get(0).getHeight(), 0.02);
        assertEquals("gpt-image-1", requests.get(1).getModel());
        assertEquals("3:2", requests.get(1).getAspectRatio());
        assertEquals("2K", requests.get(2).getImageSize());
        assertEquals("16:9", requests.get(2).getAspectRatio());
        assertEquals("2K", requests.get(3).getImageSize(), "Qwen-Image is too weak at 1K");
        assertEquals("1:1", requests.get(4).getAspectRatio());
        assertEquals(requests.get(4).getWidth(), requests.get(4).getHeight());

        /*  The family takes the variant closest to the target  */
        assertEquals("NANO_BANANA3_2K", service.modelFor("Nano Banana 2", "2K"), "the successor of Nano Banana 2");
        assertEquals("NANO_BANANA3_4K", service.modelFor("Nano Banana 2", "4K"));
        assertNull(service.modelFor("Unknown", "2K"));
    }

    @Test
    void estimatesTheCostOfAllImages() throws Exception {
        ChatEntry images = service.submit(order("an apple", null, "FLUX3_IMAGE_1K", 3, WIDE_2K)).entry();
        assertEquals(3 * GenerationModel.FLUX3_IMAGE_1K.getPricePerImage(), images.getCost(), 1e-9);

        ChatEntry video = service.submit(new GenerationOrder(chat, "a wave", null, null, false, WIDE_2K, "OMNI_720P",
                1, parameters(5), null, List.of(), ChatEntry.Source.UI)).entry();
        assertEquals(GenerationModel.OMNI_720P.videoPrice(5), video.getCost(), 1e-9);

        List<ImageGenerationRequest> requests = sent();
        assertEquals(3, requests.get(0).getImageCount());
        assertEquals(GenerationModel.FLUX3_IMAGE_1K.getPricePerImage(), requests.get(0).getBaseCostPerImage(), 1e-9);
        assertEquals(1, requests.get(1).getImageCount());
        assertEquals(5, requests.get(1).getVideoDuration());
    }

    @Test
    void previewAndEntryCountGoogleSearchLikeTheStoredImages() throws Exception {
        GenerationOrder.Parameters search = new GenerationOrder.Parameters(null, 2, null, false, null, true, null,
                null, null);
        GenerationOrder order = new GenerationOrder(chat, "a harbor", null, null, false, WIDE_2K, "NANO_BANANA2_1K",
                2, search, null, List.of(), ChatEntry.Source.UI);
        double perImage = GenerationModel.NANO_BANANA2_1K.getPricePerImage() + GenerationCost.SEARCH_PER_IMAGE;

        GenerationService.Preview preview = service.preview(order);
        assertEquals(perImage, preview.costPerImage(), 1e-9);
        assertEquals(2 * perImage, preview.cost(), 1e-9);
        assertEquals(2 * perImage, service.submit(order).entry().getCost(), 1e-9);

        /*  OpenAI has no known price  */
        assertEquals(0.0, service.preview(order("gpt-image-1", WIDE_2K)).cost(), 1e-9);
    }

    /*  an order of an action of the full view, with Google Search and image search switched on in the panel, as
        "Reuse" of an action entry places it  */
    private GenerationOrder action(EntryAction.Kind kind, String target) {
        GenerationOrder.Parameters searching = new GenerationOrder.Parameters(null, 2, null, false, null, true, null,
                null, null, true, null);
        return new GenerationOrder(chat, kind.prompt(), null, null, false,
                new GenerationOrder.Target(null, false, "1:1", target), EntryActions.model(target).name(), 1,
                searching, null, List.of("aW1hZ2U="), ChatEntry.Source.UI, List.of(),
                new EntryAction(kind, target, "source.png"));
    }

    @Test
    void anUpscaleBooksNoSearchAndAsksForNoneThoughThePanelSearches() throws Exception {
        GenerationOrder upscale = action(EntryAction.Kind.UPSCALE, "4K");
        double price = GenerationModel.NANO_BANANA3_4K.getPricePerImage();
        assertEquals(price, service.preview(upscale).cost(), 1e-9, "the estimate");
        ChatEntry entry = service.submit(upscale).entry();
        assertEquals(price, entry.getCost(), 1e-9, "the first cost of the entry");
        assertEquals(upscale.action(), entry.getAction());

        ImageGenerationRequest request = sent().get(0);
        assertEquals("UPSCALE", request.getTask());
        assertNotEquals(Boolean.TRUE, request.getEnableGoogleSearch());
        assertNotEquals(Boolean.TRUE, request.getEnableImageSearch());
        assertNotEquals(Boolean.TRUE, request.getTransparentBackground());
        assertEquals(0.0, mock(GeminiApiService.class, CALLS_REAL_METHODS)
                .extraCosts(request, new GenerationJobInfo()).search(), 1e-9, "the cost booked with the result");
    }

    @Test
    void aCutOutAsksForTheTransparentBackgroundAndSearchesAsThePanelSays() throws Exception {
        GenerationOrder cutOut = action(EntryAction.Kind.CUT_OUT, "2K");
        double perImage = GenerationModel.NANO_BANANA3_2K.getPricePerImage()
                + GenerationCost.search(GenerationModel.NANO_BANANA3_2K, true, true);
        assertEquals(perImage, service.submit(cutOut).entry().getCost(), 1e-9);

        /*  and a generation with the switch of the panel, which is no action  */
        GenerationOrder.Parameters transparent = new GenerationOrder.Parameters(null, 2, null, false, null, null,
                null, null, null, null, true);
        service.submit(new GenerationOrder(chat, "a lamp", null, null, false, WIDE_2K, "NANO_BANANA3_1K", 1,
                transparent, null, List.of(), ChatEntry.Source.UI));

        List<ImageGenerationRequest> requests = sent();
        assertEquals(Boolean.TRUE, requests.get(0).getTransparentBackground());
        assertNull(requests.get(0).getTask());
        assertEquals(Boolean.TRUE, requests.get(0).getEnableGoogleSearch());
        assertEquals(Boolean.TRUE, requests.get(0).getEnableImageSearch());
        assertEquals(Boolean.TRUE, requests.get(1).getTransparentBackground());
        assertNull(requests.get(1).getTask());
    }

    @Test
    void anEntryWithAReferenceImageKeepsNoThinkingLevelAsItsRequestSendsNone() throws Exception {
        GenerationOrder.Parameters high = new GenerationOrder.Parameters(null, 2, null, false, "high", null, null,
                null, null);
        ChatEntry withImage = service.submit(new GenerationOrder(chat, "a lamp", null, null, false, WIDE_2K,
                "NANO_BANANA3_1K", 1, high, null, List.of("aW1hZ2U="), ChatEntry.Source.UI)).entry();
        assertNull(withImage.getThinkingLevel());

        ChatEntry without = service.submit(new GenerationOrder(chat, "a lamp", null, null, false, WIDE_2K,
                "NANO_BANANA3_1K", 1, high, null, List.of(), ChatEntry.Source.UI)).entry();
        assertEquals("high", without.getThinkingLevel());
    }

    @Test
    void namesTheModelByAnIdThatDoesNotDependOnTheLanguage() throws Exception {
        Locale before = I18nManager.getCurrentLocale();
        try {
            I18nManager.setLocale(Locale.ENGLISH);
            String english = ModelLabels.displayName(GenerationModel.FLUX2_PRO);
            assertEquals("FLUX2_PRO", GenerationModel.idOf(english));

            I18nManager.setLocale(Locale.GERMAN);
            String german = ModelLabels.displayName(GenerationModel.FLUX2_PRO);
            assertNotEquals(english, german);
            assertEquals("FLUX2_PRO", GenerationModel.idOf(german));
            assertEquals(german, ModelLabels.itemOf("FLUX2_PRO"));
            assertEquals("gpt-image-1", GenerationModel.idOf(ModelLabels.itemOf("gpt-image-1")));

            ChatEntry entry = service.submit(order("FLUX2_PRO", WIDE_2K)).entry();
            assertEquals("FLUX2_PRO", entry.getModel(), "stored by its fixed id");
            assertEquals("flux.2-pro", sent().get(0).getModel());
        } finally {
            I18nManager.setLocale(before);
        }
    }

    @Test
    void handsTheMoodTheAttachmentAndTheReferenceImagesOn() throws Exception {
        MoodService moods = mock(MoodService.class);
        Mood mood = new Mood("mood-1", "Calm");
        EntryMood copy = new EntryMood("mood-1", "Calm", Map.of());
        when(moods.snapshot(eq(mood), eq(true), any())).thenReturn(copy);
        GenerationService withMoods = new GenerationService(config, chats, moods, requests,
                MockProviders.preparing(config), Runnable::run);
        File attachment = new File("attached.png");

        ChatEntry entry = withMoods.submit(new GenerationOrder(chat, "an apple", null, mood, true, WIDE_2K,
                "FLUX3_IMAGE_1K", 1, parameters(null), attachment, List.of("first", "second"),
                ChatEntry.Source.UI)).entry();
        assertSame(copy, entry.getMood());

        ArgumentCaptor<ImageGenerationRequest> request = ArgumentCaptor.forClass(ImageGenerationRequest.class);
        verify(requests).submitImageGeneration(request.capture(), eq(entry), eq(attachment));
        assertEquals(List.of("first", "second"), request.getValue().getInputImages());
    }

    @Test
    void reportsTheStateTheEntryEndsIn() throws Exception {
        GenerationService.Submission submission = service.submit(order("FLUX2_PRO", WIDE_2K));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<ChatEntry>> listener = ArgumentCaptor.forClass(Consumer.class);
        verify(requests).addEntryListener(listener.capture());
        assertTrue(submission.submitted().isDone());

        ChatEntry entry = submission.entry();
        entry.setStatus(ChatEntry.Status.PROCESSING);
        listener.getValue().accept(entry);
        assertFalse(submission.finished().isDone());

        entry.setStatus(ChatEntry.Status.COMPLETED);
        listener.getValue().accept(entry);
        assertEquals(ChatEntry.Status.COMPLETED, submission.finished().getNow(null));
        verify(requests).removeEntryListener(listener.getValue());
    }

    @Test
    void aFailedSubmissionFailsItsFutureAndIsMarkedFailedOnceByTheRequests() throws Exception {
        IllegalArgumentException refused = new IllegalArgumentException("refused");
        when(requests.submitImageGeneration(any(), any(), any())).thenReturn(CompletableFuture.failedFuture(refused));

        GenerationService.Submission submission = service.submit(order("FLUX2_PRO", WIDE_2K));
        java.util.concurrent.ExecutionException failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> submission.submitted().get(10, TimeUnit.SECONDS));
        assertSame(refused, failure.getCause());
        verify(requests, never()).markFailed(any(), any());
    }

    @Test
    void storesTheEntryOffTheCallingThreadAndDispatchesItOnlyOnceItIsStored() throws Exception {
        List<Runnable> storing = new java.util.ArrayList<>();
        GenerationService queued = new GenerationService(config, chats, null, requests,
                MockProviders.preparing(config), storing::add);

        GenerationService.Submission submission = queued.submit(order("FLUX2_PRO", WIDE_2K));
        assertEquals(ChatEntry.Status.PENDING, submission.entry().getStatus(), "the entry to show at once");
        verifyNoInteractions(chatHistory);
        verify(requests, never()).submitImageGeneration(any(), any(), any());
        assertFalse(chat.getEntries().contains(submission.entry()));

        storing.forEach(Runnable::run);
        verify(chatHistory).saveChatEntry(submission.entry());
        assertTrue(chat.getEntries().contains(submission.entry()));
        assertTrue(submission.stored().isDone());
        verify(requests).submitImageGeneration(any(), eq(submission.entry()), any());
        assertTrue(submission.submitted().isDone());
    }

    @Test
    void anEntryThatCannotBeAddedFailsWithoutDispatch() {
        GenerationService rejecting = new GenerationService(config, chats, null, requests,
                MockProviders.preparing(config),
                (Runnable task) -> {
                    throw new java.util.concurrent.RejectedExecutionException("closed");
                });

        GenerationService.Submission submission = assertDoesNotThrow(() -> rejecting.submit(order("FLUX2_PRO",
                WIDE_2K)));
        assertTrue(submission.stored().isCompletedExceptionally());
        assertTrue(submission.submitted().isCompletedExceptionally());
        verify(requests).markFailed(eq(submission.entry()), any());
        verify(requests, never()).submitImageGeneration(any(), any(), any());
    }

    @Test
    void anUpscaleOfAnUnreadableSourceGoesOutAsOpaque() throws Exception {
        ThumbnailManager thumbnails = mock(ThumbnailManager.class);
        when(thumbnails.isTransparent("source.png")).thenThrow(new IllegalStateException("broken"));
        GenerationService checking = new GenerationService(config, chats, null, requests,
                MockProviders.preparing(config), thumbnails, Runnable::run);

        GenerationService.Submission submission = checking.submit(action(EntryAction.Kind.UPSCALE, "4K"));
        assertDoesNotThrow(() -> submission.submitted().get(10, TimeUnit.SECONDS));
        ImageGenerationRequest request = sent().get(0);
        assertEquals("UPSCALE", request.getTask());
        assertNotEquals(Boolean.TRUE, request.getTransparentBackground());
        verify(requests, never()).markFailed(any(), any());
    }

    @Test
    void anUpscaleSendsNoTransparentBackgroundButItsEntryKeepsTheTransparencyOfItsSource() throws Exception {
        ThumbnailManager thumbnails = mock(ThumbnailManager.class);
        when(thumbnails.isTransparent("source.png")).thenReturn(true, false);
        GenerationService checking = new GenerationService(config, chats, null, requests,
                MockProviders.preparing(config), thumbnails, Runnable::run);

        GenerationService.Submission transparent = checking.submit(action(EntryAction.Kind.UPSCALE, "4K"));
        assertDoesNotThrow(() -> transparent.submitted().get(10, TimeUnit.SECONDS));
        GenerationService.Submission opaque = checking.submit(action(EntryAction.Kind.UPSCALE, "4K"));
        assertDoesNotThrow(() -> opaque.submitted().get(10, TimeUnit.SECONDS));

        List<ImageGenerationRequest> upscales = sent();
        assertEquals("UPSCALE", upscales.get(0).getTask());
        assertNotEquals(Boolean.TRUE, upscales.get(0).getTransparentBackground(), "Gemini refuses it for an upscale");
        assertNotEquals(Boolean.TRUE, upscales.get(1).getTransparentBackground());
        assertEquals(Boolean.TRUE, transparent.entry().getTransparentBackground(), "the transparent source");
        assertEquals(Boolean.FALSE, opaque.entry().getTransparentBackground(), "the opaque source");
    }

    @Test
    void anUpscaleWhoseCheckIsRejectedFailsAndIsMarkedFailedOnce() {
        java.util.concurrent.atomic.AtomicInteger tasks = new java.util.concurrent.atomic.AtomicInteger();
        GenerationService closing = new GenerationService(config, chats, null, requests,
                MockProviders.preparing(config), mock(ThumbnailManager.class),
                (Runnable task) -> {
                    if (tasks.getAndIncrement() > 0)
                        throw new java.util.concurrent.RejectedExecutionException("closed");
                    task.run();
                });

        GenerationService.Submission submission = assertDoesNotThrow(() -> closing.submit(
                action(EntryAction.Kind.UPSCALE, "4K")));
        assertTrue(submission.stored().isDone());
        assertFalse(submission.stored().isCompletedExceptionally(), "the entry is stored");
        assertTrue(submission.submitted().isCompletedExceptionally());
        verify(requests, times(1)).markFailed(eq(submission.entry()), any());
        verify(requests, never()).submitImageGeneration(any(), any(), any());
    }

    @Test
    void aHandOffThatThrowsFailsItsFutureAndIsMarkedFailedOnce() {
        when(requests.submitImageGeneration(any(), any(), any()))
                .thenThrow(new java.util.concurrent.RejectedExecutionException("closed"));

        GenerationService.Submission submission = assertDoesNotThrow(() -> service.submit(order("FLUX2_PRO",
                WIDE_2K)));
        assertTrue(submission.submitted().isCompletedExceptionally());
        verify(requests, times(1)).markFailed(eq(submission.entry()), any());
    }
}
