package art.moodframe.ui.support;

import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What the views take of an image from the clipboard, with a clipboard of the test. */
class ImageInputTest {

    private static final String SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"4\" height=\"4\"/>";

    @TempDir
    static Path folder;

    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        }
        catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @Test
    void theImageOfTheClipboardIsReadOnce() {
        Clipboard clipboard = mock(Clipboard.class);
        Image image = new WritableImage(2, 2);
        when(clipboard.hasImage()).thenReturn(true);
        when(clipboard.getImage()).thenReturn(image);

        assertEquals(new ImageInput.Clip.OfPixels(image), ImageInput.clip(clipboard));
        verify(clipboard, times(1)).getImage();
    }

    @Test
    void anSvgAsTextIsAnImageWhichOnlyItsTextTells() {
        Clipboard clipboard = mock(Clipboard.class);
        when(clipboard.hasString()).thenReturn(true);
        when(clipboard.getString()).thenReturn("  " + SVG);
        assertTrue(ImageInput.needsText(clipboard), "a timer leaves the text alone");
        assertTrue(ImageInput.holdsImage(clipboard));
        assertEquals(new ImageInput.Clip.OfSvg("  " + SVG), ImageInput.clip(clipboard));

        when(clipboard.getString()).thenReturn("a note about <svg>");
        assertFalse(ImageInput.holdsImage(clipboard));
        when(clipboard.hasImage()).thenReturn(true);
        assertFalse(ImageInput.needsText(clipboard), "pixels tell without the text");
    }

    @Test
    void discardDeletesOnlyAFileMoodFrameWrote() throws Exception {
        Path user = Files.writeString(folder.resolve("clipboard-1.png"), "a file of the user");
        new ImageInput.Pasted(user, false).discard();
        new ImageInput.Pasted(user, true).discard();
        assertTrue(Files.isRegularFile(user), "outside the folder of the converted images, it stays");
    }
}
