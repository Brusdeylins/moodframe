package art.moodframe.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The encoding of a reference image keeps its transparency, also when it is scaled down to the limit.
 */
class ImageEncoderTest {

    private static Path cutOut(Path dir, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++)
            for (int x = width / 2; x < width; x++)
                image.setRGB(x, y, 0xFF336699);
        Path file = dir.resolve("cut-out-" + width + ".png");
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    private static BufferedImage decode(String base64) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(base64)));
    }

    @Test
    void aTransparentReferenceKeepsItsAlpha(@TempDir Path dir) throws Exception {
        for (int width : new int[] { 400, 4096 }) {
            BufferedImage sent = decode(ImageEncoder.encodeImageToBase64(cutOut(dir, width, 256).toFile()));

            assertTrue(sent.getColorModel().hasAlpha(), "width " + width);
            assertEquals(0, sent.getRGB(1, 1) >>> 24, "width " + width);
            assertEquals(0xFF, sent.getRGB(sent.getWidth() - 2, 1) >>> 24, "width " + width);
        }
    }
}
