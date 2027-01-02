package art.moodframe.service.brainstorm;

import art.moodframe.model.CameraSettings;
import art.moodframe.model.ColorStyle;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.Mood;
import art.moodframe.model.PromptBlock;
import art.moodframe.service.generation.ModelLabels;
import art.moodframe.service.library.PromptBlockService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrainstormPromptBuilderTest {

    private final BrainstormContext context = new BrainstormContext(
            List.of(new PromptBlock("std:style:pixel-art", PromptBlock.Type.STYLE, "Pixel Art", "retro pixel art",
                    PromptBlock.GROUP_ART, false)),
            List.of(new ColorStyle("Ocean Breeze", List.of("#48BDFF", "#0096C7"), true)),
            List.of(GenerationModel.FLUX2_PRO, GenerationModel.OMNI_360P),
            "Target model: FLUX.2 [pro]");

    @Test
    void fillsEveryPlaceholderOfTheShippedTemplate() throws Exception {
        String template = new String(getClass().getResourceAsStream("/brainstorm/system-prompt.txt").readAllBytes());

        String prompt = BrainstormPromptBuilder.build(template, "German", context, "");

        assertFalse(prompt.contains("{{"), "no placeholder may stay in the prompt");
        assertTrue(prompt.contains("Chat with the user in German"));
    }

    @Test
    void shipsTheSettingSectionWithAllStructuresAndPatterns() throws Exception {
        String template = new String(getClass().getResourceAsStream("/brainstorm/system-prompt.txt").readAllBytes());

        String prompt = BrainstormPromptBuilder.build(template, "German", context, "");

        assertTrue(prompt.contains("\n# Setting\n"), "the section \"Setting\" is part of the system prompt");
        for (String structure : List.of("Timeline: Horizontal timeline", "Steps: Step-by-step guide",
                "Flowchart: Flowchart titled", "Mind Map: Mind map with", "Comparison: Side-by-side comparison",
                "Data Chart: Data infographic", "Hierarchy: Hierarchy diagram", "Cycle: Circular process diagram",
                "Architecture: System architecture diagram"))
            assertTrue(prompt.contains("\n- " + structure), structure);
        assertTrue(prompt.contains("[N] people: [who, role, rough age, clothing only if it matters]."),
                "the pattern of the person scene");
        assertTrue(prompt.contains("[Product, material, color] standing/lying on [surface] in front of [background]."),
                "the pattern of the product setup");
    }

    @Test
    void shipsTheRoundsWithTheirProgressFieldsAndTheAdoptionEvent() throws Exception {
        String template = new String(getClass().getResourceAsStream("/brainstorm/system-prompt.txt").readAllBytes());

        String prompt = BrainstormPromptBuilder.build(template, "German", context, "");

        assertTrue(prompt.contains("\n# Rounds\n"), "the section \"Rounds\" is part of the system prompt");
        assertFalse(prompt.contains("do not restart the 8 steps"), "the section replaces the old rule");
        assertTrue(prompt.contains("\"done_steps\": ["), "the output format asks for the done steps");
        assertTrue(prompt.contains("\"round\": number of the image"), "the output format asks for the round");
        assertTrue(prompt.contains("{\"event\":\"draft_adopted\",\"settings\":{...}}"), "the adoption event is explained");
        assertTrue(prompt.contains("\n6. Setting: ") && prompt.contains("\n7. Mood & camera: "),
                "the steps carry the names of the stepper");
    }

    @Test
    void listsStylesColorStylesModelsAndRatios() {
        String prompt = BrainstormPromptBuilder.build(
                "{{STYLES}}|{{COLOR_STYLES}}|{{MODELS}}|{{ASPECT_RATIOS}}|{{CURRENT_STATE}}|{{CURRENT_DRAFT}}",
                "English", context, "{\"prompt\":\"p\"}");

        assertTrue(prompt.contains("- Pixel Art (Art): retro pixel art"), "a style names its group");
        assertTrue(prompt.contains("- Ocean Breeze: #48BDFF, #0096C7"));
        assertTrue(prompt.contains("- FLUX.2 [pro] | image |"));
        assertTrue(prompt.contains("- Gemini Omni | video | resolutions: 360p"));
        assertTrue(prompt.contains("Video models (Gemini Omni): 16:9, 9:16"));
        assertTrue(prompt.contains("Target model: FLUX.2 [pro]"));
        assertTrue(prompt.endsWith("{\"prompt\":\"p\"}"));
    }

    @Test
    void offersFlux3ImageAndKleinWithTheirTiersPricesAndRatios() {
        List<GenerationModel> models = List.of(GenerationModel.FLUX3_IMAGE_768, GenerationModel.FLUX3_IMAGE_1K,
                GenerationModel.FLUX3_IMAGE_1_5K, GenerationModel.FLUX3_IMAGE_2K, GenerationModel.FLUX3_IMAGE_4K,
                GenerationModel.FLUX3_KLEIN_1K, GenerationModel.FLUX3_KLEIN_4K);
        BrainstormContext flux3 = new BrainstormContext(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), models, "", models.stream().map(ModelLabels::displayName).toList(),
                Set.of(), List.of(), List.of());

        String prompt = BrainstormPromptBuilder.build("{{MODELS}}|{{ASPECT_RATIOS}}", "English", flux3, "");

        assertTrue(prompt.contains("- FLUX 3 Image | image | resolutions: 768 ($0.041), 1K ($0.048), 1.5K ($0.07), "
                + "2K ($0.10), 4K ($0.607) |"), prompt);
        assertTrue(prompt.contains("- FLUX 3 Image Klein | image | resolutions: 1K ($0.009), 4K ($0.036) |"), prompt);
        assertTrue(prompt.contains("- FLUX 3 Image and FLUX 3 Image Klein: 21:9, 2:1, 16:9, 3:2, 7:5, 4:3, 5:4, 1:1, "
                + "4:5, 3:4, 5:7, 2:3, 9:16, 1:2, 9:21"), prompt);
    }

    @Test
    void listsOneLinePerFamilyWithItsResolutionsAndPrices() {
        BrainstormContext variants = new BrainstormContext(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(GenerationModel.NANO_BANANA2_1K, GenerationModel.NANO_BANANA2_2K,
                        GenerationModel.NANO_BANANA2_4K, GenerationModel.OPENAI_IMAGE),
                "", List.of(ModelLabels.displayName(GenerationModel.NANO_BANANA2_1K),
                        ModelLabels.displayName(GenerationModel.NANO_BANANA2_2K),
                        ModelLabels.displayName(GenerationModel.NANO_BANANA2_4K),
                        GenerationModel.OPENAI_PREFIX + "qwen-image-2.1"), Set.of(), List.of(), List.of());

        String models = BrainstormPromptBuilder.build("{{MODELS}}", "English", variants, "");

        assertTrue(models.contains("- Nano Banana 2 | image | resolutions: 1K ($0.067), 2K ($0.101), 4K ($0.151) | "
                + "reference images: " + GenerationModel.NANO_BANANA2_1K.getMaxInputImages() + " |"), models);
        assertTrue(models.contains("- OpenAI · qwen-image-2.1 | image | resolutions: 2K, 4K |"), models);
        assertFalse(models.contains("Nano Banana 2 4K"), models);
    }

    @Test
    void listsAtmospheresLightsAndCamerasButNoMoods() throws Exception {
        PromptBlock style = new PromptBlock("std:style:watercolor", PromptBlock.Type.STYLE, "Watercolor",
                "watercolor painting", PromptBlock.GROUP_ART, false);
        PromptBlock calm = new PromptBlock("std:atmosphere:calm", PromptBlock.Type.ATMOSPHERE, "Calm",
                "calm, quiet, a sense of stillness", null, false);
        PromptBlock blueHour = new PromptBlock("std:light:blue-hour", PromptBlock.Type.LIGHT, "Blue Hour",
                "cool blue twilight", null, false);
        ColorStyle palette = new ColorStyle("Arctic Ice", List.of("#E0F7FA"), true);
        palette.setId("std:color:arctic-ice");
        PromptBlock street = PromptBlockService.camera("std:camera:street-35mm", "Street 35mm", new CameraSettings(
                CameraSettings.Body.COMPACT_35MM, CameraSettings.Lens.MM_35, null, null, null, null, null));

        Mood morning = new Mood("std:mood:quiet-morning", "Quiet Morning");
        morning.setReference(Mood.Field.STYLE, style.getId());
        morning.setReference(Mood.Field.ATMOSPHERE, calm.getId());
        morning.setReference(Mood.Field.LIGHT, blueHour.getId());
        morning.setReference(Mood.Field.COLOR, palette.getId());
        morning.setReference(Mood.Field.CAMERA, "std:camera:street-35mm");
        Mood trashed = new Mood("own", "Only Trashed Blocks");
        trashed.setReference(Mood.Field.STYLE, "trashed-style");

        BrainstormContext library = new BrainstormContext(List.of(style), List.of(calm), List.of(blueHour),
                List.of(street), List.of(palette), List.of(morning, trashed), List.of(), "", List.of(), Set.of(),
                List.of(), List.of());
        String prompt = BrainstormPromptBuilder.build("{{ATMOSPHERES}}|{{LIGHTS}}", "English", library, "");

        assertEquals("- Calm: calm, quiet, a sense of stillness|- Blue Hour: cool blue twilight", prompt);

        /*  The moods come from the tools of the assistant, not from the system prompt  */
        String template;
        try (java.io.InputStream in = BrainstormPromptBuilder.class.getResourceAsStream("/brainstorm/system-prompt.txt")) {
            template = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        String system = BrainstormPromptBuilder.build(template, "English", library, "");
        assertFalse(system.contains("Quiet Morning"), "no mood is listed");
        assertFalse(system.contains("{{"), "every placeholder is filled");
        assertTrue(system.contains("list_moods"), "the tools of the moods are named");

        String cameras = BrainstormPromptBuilder.build("{{CAMERAS}}|{{CAMERA_SETTINGS}}", "English", library, "");
        assertTrue(cameras.startsWith("- Street 35mm: {"), cameras);
        assertTrue(cameras.contains("\"lens\":\"MM_35\"") && !cameras.contains("model"), cameras);
        assertTrue(cameras.contains("- lens: MM_14, MM_24, MM_35, "), cameras);
        assertTrue(cameras.endsWith("- shot: EXTREME_WIDE, WIDE, MEDIUM, CLOSE_UP, DETAIL"), cameras);
    }

    @Test
    void marksAMissingDraft() {
        String prompt = BrainstormPromptBuilder.build("{{CURRENT_DRAFT}}", "English", context, "");

        assertTrue(prompt.contains("none yet"));
    }
}
