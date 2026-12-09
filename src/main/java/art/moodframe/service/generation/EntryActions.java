package art.moodframe.service.generation;

import art.moodframe.model.AspectRatios;
import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.ModelFamilies;
import art.moodframe.util.ImageSize;

import java.io.File;
import java.util.List;
import java.util.stream.Stream;

/**
 * The orders of the actions "Cut out" and "Upscale" of the full view: Nano Banana 3 with the source image as
 * reference image, in the chat of the source, at the resolution the action picks.
 *
 * @since 2.1.9
 */
public final class EntryActions {

    /** The family the actions order with. */
    public static final String FAMILY = "Nano Banana 3";

    /** The targets "Upscale" offers, from small to large. */
    public static final List<String> UPSCALE_TARGETS = List.of("2K", "4K", "8K");

    /*  the resolutions "Cut out" picks from, up to EntryAction.MAX_CUT_OUT  */
    private static final List<String> CUT_OUT_TARGETS = List.of("1K", "2K", EntryAction.MAX_CUT_OUT);

    /*  Google takes 8K only from a 2K-tier input: more than 2,048 tiles of 32 x 32 pixels or a long side of 4,096  */
    private static final long MIN_PIXELS_FOR_8K = 2048L * 32 * 32;
    private static final int MIN_EDGE_FOR_8K = 4096;

    private EntryActions() {
    }

    /**
     * Gets the variant of Nano Banana 3 of a resolution.
     *
     * @param target the resolution, for example {@code 4K}
     * @return the model, null for a resolution it does not make
     */
    public static GenerationModel model(String target) {
        return Stream.of(GenerationModel.values())
                .filter((GenerationModel model) -> FAMILY.equals(model.getFamilyName())
                        && target.equals(model.getResolutionLabel()))
                .findFirst().orElse(null);
    }

    /**
     * Gets the resolution "Cut out" orders for a source: the one closest to its long edge, at most 4K.
     *
     * @param source the pixel size of the source image
     * @return the resolution
     */
    public static String cutOutTarget(ImageSize source) {
        return ModelFamilies.nearest(String.valueOf(Math.max(source.width(), source.height())), CUT_OUT_TARGETS);
    }

    /**
     * Tells whether "Upscale" takes a source to a target: the target is larger than its long edge, and 8K needs a
     * source of the 2K tier (Google refuses smaller ones, they go to 2K first).
     *
     * @param source the pixel size of the source image
     * @param target the target, one of {@link #UPSCALE_TARGETS}
     * @return true if the target is offered
     */
    public static boolean upscales(ImageSize source, String target) {
        GenerationModel model = model(target);
        if (model == null || model.getMaxResolution() <= Math.max(source.width(), source.height()))
            return false;
        return !"8K".equals(target) || (long) source.width() * source.height() > MIN_PIXELS_FOR_8K
                || Math.max(source.width(), source.height()) >= MIN_EDGE_FOR_8K;
    }

    /**
     * Gets the resolution an action orders for a source, as the full view offers it: "Upscale" one of
     * {@link #UPSCALE_TARGETS} it {@link #upscales}, else the smallest of them it does; "Cut out" one up to
     * {@link EntryAction#MAX_CUT_OUT}, else the closest of them; without a target the one of {@link #cutOutTarget}.
     *
     * @param kind   the action
     * @param source the pixel size of the source image
     * @param target the resolution wanted, for example the one of a reused entry (may be null)
     * @return the target itself if it is allowed, else the closest allowed one; null for an upscale without one
     */
    public static String allowedTarget(EntryAction.Kind kind, ImageSize source, String target) {
        if (kind == EntryAction.Kind.CUT_OUT)
            return target != null ? ModelFamilies.nearest(target, CUT_OUT_TARGETS) : cutOutTarget(source);
        if (target != null && UPSCALE_TARGETS.contains(target) && upscales(source, target))
            return target;
        return UPSCALE_TARGETS.stream().filter((String candidate) -> upscales(source, candidate)).findFirst()
                .orElse(null);
    }

    /**
     * Builds the order of an action: the fixed prompt, Nano Banana 3 at the target resolution, the aspect ratio of
     * the source and the source as reference image; no thinking level (the API default), as for any order with an
     * attached image.
     *
     * @param chat        the chat of the source, which takes the new entry
     * @param kind        the action
     * @param target      the resolution of the result
     * @param source      the file of the source image
     * @param size        the pixel size of the source image
     * @param reference   the source image in Base64, as the request sends it
     * @param transparent whether the result gets a transparent background: always for "Cut out", for "Upscale" of a
     *                    really transparent source
     * @return the order
     */
    public static GenerationOrder order(Chat chat, EntryAction.Kind kind, String target, File source, ImageSize size,
            String reference, boolean transparent) {
        String aspectRatio = AspectRatios.nearest(size.width() + ":" + size.height(), AspectRatios.ALL);
        GenerationOrder.Parameters parameters = new GenerationOrder.Parameters(null, 2, null, false, null, null, null,
                null, null, null, transparent);
        return new GenerationOrder(chat, kind.prompt(), null, null, false,
                new GenerationOrder.Target(null, false, aspectRatio, target), model(target).name(), 1, parameters,
                null, List.of(reference), ChatEntry.Source.UI, List.of(),
                new EntryAction(kind, target, source.getPath()));
    }
}
