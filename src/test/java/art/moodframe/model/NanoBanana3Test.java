package art.moodframe.model;

import art.moodframe.service.generation.EntryActions;
import art.moodframe.util.ImageSize;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Nano Banana 3: its resolutions and prices, the successors of the deprecated Gemini models, the grounding costs and the
 * actions of the full view.
 */
class NanoBanana3Test {

    @Test
    void isSelectableAtFourResolutionsWithItsPrices() {
        List<GenerationModel> models = List.of(GenerationModel.NANO_BANANA3_1K, GenerationModel.NANO_BANANA3_2K,
                GenerationModel.NANO_BANANA3_4K, GenerationModel.NANO_BANANA3_8K);
        assertEquals(List.of("1K", "2K", "4K", "8K"), models.stream().map(GenerationModel::getResolutionLabel).toList());
        assertEquals(List.of(0.0336, 0.0504, 0.113, 0.3402),
                models.stream().map(GenerationModel::getPricePerImage).toList());
        for (GenerationModel model : models) {
            assertEquals("Nano Banana 3", model.getFamilyName());
            assertEquals("gemini-nano-banana-3", model.getApiModelId());
            assertTrue(GenerationModel.selectable().contains(model), model.name());
            assertTrue(model.supportsExtendedAspectRatios() && model.supportsTransparentBackground()
                    && model.supportsImageSearch() && model.supportsUpscale(), model.name());
            assertEquals(14, model.getMaxInputImages());
        }
        assertEquals(8192, GenerationModel.NANO_BANANA3_8K.getMaxResolution());
    }

    @Test
    void ordersItsSuccessorForADeprecatedModel() {
        assertEquals(GenerationModel.NANO_BANANA3_2K, GenerationModel.orderable(GenerationModel.NANO_BANANA2_2K));
        assertEquals(GenerationModel.NANO_BANANA3_4K, GenerationModel.orderable(GenerationModel.NANO_BANANA2_4K));
        for (GenerationModel model : List.of(GenerationModel.NANO_BANANA2_512, GenerationModel.NANO_BANANA2_1K,
                GenerationModel.NANO_BANANA2_LITE, GenerationModel.GEMINI_FLASH_1K)) {
            assertTrue(model.isDeprecated(), model.name());
            assertFalse(GenerationModel.selectable().contains(model), model.name());
            assertEquals(GenerationModel.NANO_BANANA3_1K, GenerationModel.orderable(model), model.name());
        }
        assertEquals(GenerationModel.GEMINI_PRO_2K, GenerationModel.orderable(GenerationModel.GEMINI_PRO_2K));
        assertNull(GenerationModel.GEMINI_PRO_2K.successor());
        assertEquals("Nano Banana 3", ModelFamilies.orderableFamilyOf(GenerationModel.NANO_BANANA2_2K.getDisplayName()));
    }

    @Test
    void chargesGoogleSearchAndImageSearchPerRequest() {
        assertEquals(0.014, GenerationCost.search(GenerationModel.NANO_BANANA3_1K, true, false), 1e-9);
        assertEquals(0.028, GenerationCost.search(GenerationModel.NANO_BANANA3_1K, true, true), 1e-9);
        assertEquals(0.0, GenerationCost.search(GenerationModel.NANO_BANANA3_1K, false, true), 1e-9);
        assertEquals(0.03, GenerationCost.search(GenerationModel.GEMINI_PRO_2K, true, true), 1e-9);
    }

    @Test
    void offersOnlyUpscalesBeyondTheSourceAnd8KFromA2KSource() {
        ImageSize oneK = new ImageSize(1024, 1024);
        assertFalse(EntryActions.upscales(oneK, "1K"));
        assertTrue(EntryActions.upscales(oneK, "2K"));
        assertTrue(EntryActions.upscales(oneK, "4K"));
        assertFalse(EntryActions.upscales(oneK, "8K"), "8K needs a source of the 2K tier");
        assertTrue(EntryActions.upscales(new ImageSize(2048, 2048), "8K"));
        assertFalse(EntryActions.upscales(new ImageSize(4096, 4096), "4K"));
        assertEquals("1K", EntryActions.cutOutTarget(new ImageSize(1024, 768)));
        assertEquals("2K", EntryActions.cutOutTarget(new ImageSize(2048, 1152)));
        assertEquals("4K", EntryActions.cutOutTarget(new ImageSize(8192, 8192)), "a cut out goes up to 4K");
        assertEquals(GenerationModel.NANO_BANANA3_4K, EntryActions.model("4K"));
    }

    @Test
    void allowsTheTargetOfTheFullViewOrItsClosestOne() {
        ImageSize oneK = new ImageSize(1024, 1024);
        assertEquals("4K", EntryActions.allowedTarget(EntryAction.Kind.UPSCALE, oneK, "4K"));
        assertEquals("2K", EntryActions.allowedTarget(EntryAction.Kind.UPSCALE, oneK, "1K"), "the smallest larger one");
        assertEquals("2K", EntryActions.allowedTarget(EntryAction.Kind.UPSCALE, oneK, "8K"), "8K needs the 2K tier");
        assertEquals("8K", EntryActions.allowedTarget(EntryAction.Kind.UPSCALE, new ImageSize(4096, 2304), "8K"));
        assertNull(EntryActions.allowedTarget(EntryAction.Kind.UPSCALE, new ImageSize(8192, 64), "8K"),
                "nothing is larger than 8K");
        assertEquals("4K", EntryActions.allowedTarget(EntryAction.Kind.CUT_OUT, oneK, "8K"), "a cut out up to 4K");
        assertEquals("2K", EntryActions.allowedTarget(EntryAction.Kind.CUT_OUT, oneK, "2K"));
    }

    @Test
    void allowsTheTargetOfTheSourceWithoutAStoredOne() {

        /*  2K is the smallest of 2K, 4K and 8K beyond 1,024 px; the cut out closest to 2,048 px is 2K, not 1K  */
        assertEquals("2K", EntryActions.allowedTarget(EntryAction.Kind.UPSCALE, new ImageSize(1024, 1024), null));
        assertEquals("2K", EntryActions.allowedTarget(EntryAction.Kind.CUT_OUT, new ImageSize(2048, 2048), null));
    }
}
