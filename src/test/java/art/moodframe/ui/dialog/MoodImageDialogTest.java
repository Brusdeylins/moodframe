package art.moodframe.ui.dialog;

import art.moodframe.config.ConfigMocks;
import art.moodframe.model.Mood;
import art.moodframe.model.PromptBlock;
import art.moodframe.service.brainstorm.BrainstormContext;
import art.moodframe.service.brainstorm.MoodAnalysisService;
import art.moodframe.util.I18nManager;
import art.moodframe.util.ImageImport;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Builds the dialog on the JavaFX thread without showing it and adopts what it found in an image; while an image is
 * taken in, the dialog takes no further one.
 */
class MoodImageDialogTest {

    @TempDir
    static Path folder;

    private static File imageFile;

    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        }
        catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        started.await(10, TimeUnit.SECONDS);

        BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 20; y++) {
            for (int x = 0; x < 20; x++)
                image.setRGB(x, y, 0x204060);
        }
        imageFile = folder.resolve("image.png").toFile();
        ImageIO.write(image, "png", imageFile);
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            }
            catch (Exception e) {
                failure.set(e);
            }
            finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "the JavaFX thread did not answer in time");
        if (failure.get() != null)
            throw failure.get();
        return result.get();
    }

    /** Builds the dialog for the image, waits for the analysis without language model and adopts the result. */
    private static MoodImageDialog.Result adopt(Set<Mood.Field> locked) throws Exception {
        BrainstormContext context = new BrainstormContext(
                List.of(new PromptBlock("std:style:pixel-art", PromptBlock.Type.STYLE, "Pixel Art", "retro pixel art",
                        PromptBlock.GROUP_ART, false)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), "", List.of(), locked, List.of(),
                List.of());
        MoodAnalysisService service = new MoodAnalysisService(null, null, ConfigMocks.config());
        AtomicReference<MoodImageDialog.Result> adopted = new AtomicReference<>();
        MoodImageDialog dialog = onFx(() -> new MoodImageDialog(null, service, context, imageFile, adopted::set));

        Button apply = onFx(() -> (Button) dialog.getScene().lookup(".accent"));
        for (int i = 0; i < 100 && onFx(apply::isDisabled); i++)
            Thread.sleep(50);
        onFx(() -> {
            apply.fire();
            return null;
        });
        return adopted.get();
    }

    @Test
    void adoptsTheColorsOfTheImageAsNewPalette() throws Exception {
        MoodImageDialog.Result result = adopt(Set.of());

        assertEquals(Set.of(Mood.Field.COLOR), result.blocks().keySet());
        assertEquals(List.of("#204060"), result.blocks().get(Mood.Field.COLOR).colors());
        assertEquals(I18nManager.getText("mood.image.palette"), result.blocks().get(Mood.Field.COLOR).name());
        assertTrue(result.blocks().get(Mood.Field.COLOR).isNew());
    }

    @Test
    void aLockedFieldIsNotAdopted() throws Exception {
        assertEquals(Set.of(), adopt(Set.of(Mood.Field.COLOR)).blocks().keySet());
    }

    /** A file still being taken in (e.g. an HEIC) when pixels are pasted is dropped once done, the pixels stay. */
    @Test
    void pastedPixelsWinOverAFileStillBeingTakenIn() throws Exception {
        BrainstormContext context = new BrainstormContext(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), "", List.of(), Set.of(), List.of(), List.of());
        MoodAnalysisService service = new MoodAnalysisService(null, null, ConfigMocks.config());
        MoodImageDialog dialog = onFx(() -> new MoodImageDialog(null, service, context, null, (result) -> { }));

        /*  The file is taken in only once the pixels are shown  */
        CountDownLatch pasted = new CountDownLatch(1);
        AtomicReference<Path> late = new AtomicReference<>();
        onFx(() -> dialog.load(() -> {
            assertTrue(pasted.await(20, TimeUnit.SECONDS));
            ImageImport.Imported imported = ImageImport.normalize(new BufferedImage(30, 30,
                    BufferedImage.TYPE_INT_RGB), "late");
            late.set(imported.file());
            return imported;
        }));
        Image pixels = new Image(imageFile.toURI().toString());
        assertTrue(onFx(() -> dialog.takePixels(pixels)));
        pasted.countDown();

        for (int i = 0; i < 400 && (late.get() == null || Files.exists(late.get())); i++)
            Thread.sleep(50);
        assertFalse(Files.exists(late.get()), "the late file is dropped");
        assertSame(pixels, onFx(() -> ((ScrollPane) dialog.getScene().getRoot().lookup(".scroll-pane")).getContent()
                .lookupAll("ImageView").stream().map(ImageView.class::cast).map(ImageView::getImage)
                .filter(Objects::nonNull).findFirst().orElse(null)), "the pasted pixels stay");
    }

    /**
     * While a file is taken in, the empty image field shows the circle, choosing and pasting wait and "Apply" waits
     * until the new image is analyzed; closing the dialog meanwhile leaves nothing running and drops the late file.
     */
    @Test
    void aSlowImportShowsTheCircleAndTakesNoFurtherImage() throws Exception {
        BrainstormContext context = new BrainstormContext(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), "", List.of(), Set.of(), List.of(), List.of());
        MoodAnalysisService service = new MoodAnalysisService(null, null, ConfigMocks.config());
        MoodImageDialog dialog = onFx(() -> new MoodImageDialog(null, service, context, imageFile, (result) -> { }));
        Button apply = onFx(() -> (Button) dialog.getScene().lookup(".accent"));
        waitFor(() -> !onFx(apply::isDisabled));

        CountDownLatch release = new CountDownLatch(1);
        onFx(() -> dialog.load(() -> {
            assertTrue(release.await(20, TimeUnit.SECONDS));
            return ImageImport.normalize(imageFile.toPath());
        }));
        assertTrue(onFx(dialog::isImporting));
        assertTrue(onFx(apply::isDisabled), "Apply waits from the start of the import");
        assertTrue(onFx(() -> imageButtons(dialog).size() == 2
                && imageButtons(dialog).stream().allMatch(Button::isDisabled)), "choosing and pasting wait");
        assertFalse(onFx(() -> content(dialog).lookup("ImageView").isVisible()), "the old image gives way");
        waitFor(() -> onFx(dialog::showsBusyCircle));

        release.countDown();
        waitFor(() -> !onFx(dialog::isImporting) && !onFx(apply::isDisabled));
        assertTrue(onFx(() -> content(dialog).lookup("ImageView").isVisible()), "the new image shows");
        assertFalse(onFx(() -> imageButtons(dialog).stream().anyMatch(Button::isDisabled)));
        waitFor(() -> !onFx(dialog::showsBusyCircle));

        /*  closing meanwhile: nothing runs on, the late file goes  */
        onFx(() -> {
            dialog.show();
            return null;
        });
        CountDownLatch late = new CountDownLatch(1);
        AtomicReference<Path> lateFile = new AtomicReference<>();
        onFx(() -> dialog.load(() -> {
            assertTrue(late.await(20, TimeUnit.SECONDS));
            ImageImport.Imported imported = ImageImport.normalize(new BufferedImage(30, 30,
                    BufferedImage.TYPE_INT_RGB), "closed");
            lateFile.set(imported.file());
            return imported;
        }));
        onFx(() -> {
            dialog.close();
            return null;
        });
        assertFalse(onFx(dialog::isImporting), "closing ends the import");
        assertFalse(onFx(dialog::showsBusyCircle));
        late.countDown();
        waitFor(() -> lateFile.get() != null && !Files.exists(lateFile.get()));
    }

    private static Node content(MoodImageDialog dialog) {
        return ((ScrollPane) dialog.getScene().getRoot().lookup(".scroll-pane")).getContent();
    }

    /*  the buttons that paste and choose an image  */
    private static List<Button> imageButtons(MoodImageDialog dialog) {
        List<String> texts = List.of(I18nManager.getText("mood.image.paste"), I18nManager.getText("mood.image.file"));
        return content(dialog).lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter((Button button) -> texts.contains(button.getText())).toList();
    }

    private static void waitFor(Callable<Boolean> condition) throws Exception {
        for (int i = 0; i < 400 && !condition.call(); i++)
            Thread.sleep(50);
        assertTrue(condition.call(), "the condition did not hold in time");
    }
}
