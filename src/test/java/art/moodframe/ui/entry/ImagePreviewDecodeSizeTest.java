package art.moodframe.ui.entry;

import art.moodframe.util.ImageSize;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The full view decodes an image beyond 4K bounded to the screen, so an 8K image takes no 256 MB of heap at the fit.
 */
class ImagePreviewDecodeSizeTest {

    private static final ImageSize SCREEN = new ImageSize(3024, 1964);

    @Test
    void decodesAnImageUpTo4KAtItsFullSize() {
        assertNull(ImagePreviewOverlay.decodeSize(new ImageSize(4096, 4096), SCREEN));
        assertNull(ImagePreviewOverlay.decodeSize(new ImageSize(2048, 1152), SCREEN));
        assertNull(ImagePreviewOverlay.decodeSize(null, SCREEN));
    }

    @Test
    void decodesAn8KImageBoundedToTheScreen() {
        assertEquals(new ImageSize(1964, 1964), ImagePreviewOverlay.decodeSize(new ImageSize(8192, 8192), SCREEN));
        assertEquals(new ImageSize(3024, 1701), ImagePreviewOverlay.decodeSize(new ImageSize(8192, 4608), SCREEN));
    }
}
