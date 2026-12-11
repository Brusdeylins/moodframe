package art.moodframe.mcp;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The previews of {@code get_image}: a JPEG knows no transparency, so an opaque image is shown on white; a
 * transparent image keeps its alpha channel as PNG.
 */
class McpPreviewTest {

    @Test
    void theJpegPreviewOfATransparentImageIsOpaqueOnWhite() throws Exception {
        BufferedImage cutOut = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 100; y++)
            for (int x = 100; x < 200; x++)
                cutOut.setRGB(x, y, 0xFF000000);

        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(ChatTools.jpeg(cutOut, 100, 50)));

        assertFalse(preview.getColorModel().hasAlpha());
        assertEquals(100, preview.getWidth());
        int background = preview.getRGB(10, 25);
        int subject    = preview.getRGB(90, 25);
        assertTrue((background & 0xFF) > 245 && (background >> 8 & 0xFF) > 245 && (background >> 16 & 0xFF) > 245,
                Integer.toHexString(background));
        assertTrue((subject & 0xFF) < 10, Integer.toHexString(subject));
    }

    @Test
    void thePngPreviewOfATransparentImageKeepsItsAlpha() throws Exception {
        BufferedImage cutOut = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 100; y++)
            for (int x = 100; x < 200; x++)
                cutOut.setRGB(x, y, 0xFF000000);

        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(ChatTools.png(cutOut, 100, 50)));

        assertTrue(preview.getColorModel().hasAlpha());
        assertEquals(100, preview.getWidth());
        assertEquals(50, preview.getHeight());
        assertTrue(preview.getRGB(10, 25) >>> 24 < 0xFF, Integer.toHexString(preview.getRGB(10, 25)));
        assertEquals(0xFF, preview.getRGB(90, 25) >>> 24, Integer.toHexString(preview.getRGB(90, 25)));
    }
}
