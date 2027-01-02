package art.moodframe.ui.controller;

import art.moodframe.model.AttachedImage;
import art.moodframe.model.BrainstormDraft;
import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.ColorStyle;
import art.moodframe.model.Frame;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.ModelFamilies;
import art.moodframe.model.Mood;
import art.moodframe.model.PromptBlock;
import art.moodframe.model.SavedImage;
import art.moodframe.service.chat.ImageAttachmentService;
import art.moodframe.service.generation.GenerationOrder;
import art.moodframe.service.generation.GenerationService;
import art.moodframe.service.library.FrameService;
import art.moodframe.service.library.MoodService;
import art.moodframe.service.library.PromptBlockService;
import art.moodframe.service.library.SavedImageService;
import art.moodframe.service.prompt.PromptComposer;
import art.moodframe.ui.brainstorm.BrainstormDialog;
import art.moodframe.ui.panel.MoodFramePanelController;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Builds the order of a draft the brainstorm generates in the background: what "Adopt" and the send button would
 * order together, without changing a field of the main window, so the next image of the same brainstorm starts from
 * the same choices. A value the draft does not adopt is the one of the window. A new building block goes into the
 * prompt and the copy at the entry only; the list of the user gets it with "Adopt".
 *
 * @param generation  picks the variant of the target model
 * @param moods       the moods
 * @param frames      the frames
 * @param savedImages the saved images, null for none
 * @since 2.1.14
 */
record BrainstormOrder(GenerationService generation, MoodService moods, FrameService frames,
        SavedImageService savedImages) {

    /**
     * What the main window has chosen, read on the JavaFX thread.
     *
     * @param chat          the chat that takes the entry
     * @param selection     the mood with its building blocks and the frame with its target
     * @param referenceMood whether the building blocks also apply to an order with a reference image
     * @param parameters    the parameters of the model
     * @param images        the attached images
     */
    record Window(Chat chat, MoodFramePanelController.Selection selection, boolean referenceMood,
            GenerationOrder.Parameters parameters, GenerationAttachments.Sent images) {
    }

    /**
     * Builds the order; it reads the library and encodes the images, so off the JavaFX thread.
     *
     * @param result     the values of the draft
     * @param imageCount the number of images, a video is always one
     * @param window     what the main window has chosen
     * @return the order
     * @throws IOException if an image cannot be read or encoded
     */
    GenerationOrder build(BrainstormDialog.Result result, int imageCount, Window window) throws IOException {
        MoodFramePanelController.Selection chosen = window.selection();
        String resolution = result.resolution() != null ? result.resolution() : chosen.resolution();
        String aspectRatio = result.aspectRatio() != null ? result.aspectRatio() : chosen.aspectRatio();
        Frame adopted = result.frameId() != null ? frames.find(result.frameId()) : null;
        Frame frame = adopted != null ? adopted : chosen.frame();
        boolean frameChanged = frame != null && (!Objects.equals(aspectRatio, frame.getAspectRatio())
                || frame.getResolution() != null && !frame.getResolution().equals(resolution));

        String variant = result.targetModel() != null
                ? generation.modelFor(ModelFamilies.familyOf(result.targetModel()), resolution) : null;
        String modelId = variant != null ? variant : Objects.requireNonNullElse(
                GenerationModel.idOf(result.targetModel()), GenerationModel.getDefault().name());
        GenerationModel model = GenerationModel.fromId(modelId);

        /*  The images of the window come first, then those of the draft, as far as the model takes them  */
        List<File> files = new ArrayList<>(window.images().files());
        List<SavedImage> saved = new ArrayList<>(window.images().saved());
        for (String id : result.savedImageIds()) {
            SavedImage image = savedImages != null ? savedImages.find(id) : null;
            if (image != null && saved.stream().noneMatch((SavedImage attached) -> attached != null
                    && attached.id().equals(id))) {
                files.add(savedImages.fileOf(image).toFile());
                saved.add(image);
            }
        }
        int sent = Math.min(files.size(), model != null ? model.getMaxInputImages() : 0);
        files = files.subList(0, sent);
        saved = saved.subList(0, sent);
        boolean several = model != null && model.supportsMultiImage();

        /*  The blocks of the window, replaced field by field; a new block is no entry of a list, so its id is its own  */
        Mood mood = result.moodId() != null ? moods.find(result.moodId()) : chosen.mood();
        Map<Mood.Field, String> references = new EnumMap<>(Mood.Field.class);
        references.putAll(chosen.blocks());
        result.blocks().forEach((Mood.Field field, BrainstormDraft.Block block) ->
                references.put(field, block.isNew() ? UUID.randomUUID().toString() : block.id()));
        Mood combination = new Mood(null, null);
        references.forEach(combination::setReference);
        PromptComposer.Selection listed = moods.selection(combination);
        PromptComposer.Selection blocks = sent > 0 && !window.referenceMood()
                ? new PromptComposer.Selection(null, null, null, null, null)
                : new PromptComposer.Selection(block(Mood.Field.STYLE, listed.style(), result, references),
                        block(Mood.Field.ATMOSPHERE, listed.atmosphere(), result, references),
                        block(Mood.Field.LIGHT, listed.light(), result, references),
                        block(Mood.Field.CAMERA, listed.camera(), result, references),
                        palette(listed.palette(), result, references));

        GenerationOrder.Parameters set = window.parameters();
        GenerationOrder.Parameters parameters = new GenerationOrder.Parameters(set.seed(), set.safetyTolerance(),
                set.flux2SafetyTolerance(), set.promptUpsampling(), set.thinkingLevel(), set.googleSearch(),
                set.guidance(), set.steps(),
                result.durationSeconds() != null ? result.durationSeconds() : set.videoSeconds(), set.imageSearch(),
                set.transparentBackground());
        return new GenerationOrder(window.chat(), result.prompt(), blocks, mood, moods.isChanged(mood, references),
                new GenerationOrder.Target(frame, frameChanged, aspectRatio, resolution), modelId,
                model != null && model.isVideoModel() ? 1 : imageCount, parameters,
                sent > 0 && !several ? files.getFirst() : null, several ? encode(files, model) : List.of(),
                ChatEntry.Source.UI, saved);
    }

    /*  the block of a field: the new one of the draft, else the entry of the list  */
    private static PromptBlock block(Mood.Field field, PromptBlock listed, BrainstormDialog.Result result,
            Map<Mood.Field, String> references) {
        BrainstormDraft.Block adopted = result.blocks().get(field);
        if (adopted == null || !adopted.isNew())
            return listed;
        return field == Mood.Field.CAMERA
                ? PromptBlockService.camera(references.get(field), adopted.name(), adopted.settings())
                : new PromptBlock(references.get(field), PromptBlock.Type.valueOf(field.name()), adopted.name(),
                        adopted.text(), null, field == Mood.Field.STYLE);
    }

    private static ColorStyle palette(ColorStyle listed, BrainstormDialog.Result result,
            Map<Mood.Field, String> references) {
        BrainstormDraft.Block adopted = result.blocks().get(Mood.Field.COLOR);
        if (adopted == null || !adopted.isNew())
            return listed;
        ColorStyle palette = new ColorStyle(adopted.name(), adopted.colors());
        palette.setId(references.get(Mood.Field.COLOR));
        return palette;
    }

    /*  the images as Base64 within the file size limit of the provider, as the MCP server encodes them  */
    private static List<String> encode(List<File> files, GenerationModel model) throws IOException {
        ImageAttachmentService attachments = new ImageAttachmentService();
        List<String> encoded = new ArrayList<>();
        for (File file : files) {
            AttachedImage attachment = null;
            try {
                attachment = attachments.attachImage(file, GenerationModel.getMaxFileSize(model.getProvider()));
                encoded.add(attachment.getBase64Data());
            }
            catch (IllegalArgumentException e) {
                throw new IOException(e.getMessage(), e);
            }
            finally {
                if (attachment != null)
                    attachments.discard(attachment);
            }
        }
        return encoded;
    }
}
