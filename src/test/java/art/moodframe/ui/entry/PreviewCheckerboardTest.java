package art.moodframe.ui.entry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The full view lays a checkerboard under a PNG that may be transparent, told by its header alone: an alpha channel or
 * a {@code tRNS} chunk of a palette.
 */
class PreviewCheckerboardTest {

    @TempDir
    Path dir;

    @Test
    void aPngWithAlphaChannelOrTransparentPaletteGetsTheCheckerboard() throws Exception {
        File alpha = dir.resolve("cut.png").toFile();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", alpha);
        File palette = dir.resolve("palette.png").toFile();
        IndexColorModel colors = new IndexColorModel(8, 2, new byte[] { 0, -1 }, new byte[] { 0, -1 },
                new byte[] { 0, -1 }, 0);
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_INDEXED, colors), "png", palette);
        File opaque = dir.resolve("photo.png").toFile();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", opaque);
        File jpeg = dir.resolve("photo.jpg").toFile();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "jpg", jpeg);

        assertTrue(ImagePreviewOverlay.mayBeTransparent(alpha));
        assertTrue(ImagePreviewOverlay.mayBeTransparent(palette), "a transparent palette entry in tRNS");
        assertFalse(ImagePreviewOverlay.mayBeTransparent(opaque));
        assertFalse(ImagePreviewOverlay.mayBeTransparent(jpeg));
        assertFalse(ImagePreviewOverlay.mayBeTransparent(dir.resolve("missing.png").toFile()));
    }
}
