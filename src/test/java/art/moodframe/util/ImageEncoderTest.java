package art.moodframe.util;

import art.moodframe.model.ApiProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
            BufferedImage sent = decode(ImageEncoder.encodeImageToBase64(cutOut(dir, width, 256).toFile(),
                    ApiProvider.GOOGLE_GEMINI.getMaxFileSize()));

            assertTrue(sent.getColorModel().hasAlpha(), "width " + width);
            assertEquals(0, sent.getRGB(1, 1) >>> 24, "width " + width);
            assertEquals(0xFF, sent.getRGB(sent.getWidth() - 2, 1) >>> 24, "width " + width);
        }
    }

    /** The limit is that of the provider: a transparent PNG above 10 MB goes to Gemini (20 MB), not to BFL. */
    @Test
    void theFileSizeLimitIsThatOfTheProvider(@TempDir Path dir) throws Exception {
        BufferedImage image = new BufferedImage(1800, 1800, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                image.setRGB(x, y, random.nextInt());
        Path file = dir.resolve("large.png");
        ImageIO.write(image, "png", file.toFile());
        long size = file.toFile().length();
        assertTrue(size > ApiProvider.BFL.getMaxFileSize() && size < ApiProvider.GOOGLE_GEMINI.getMaxFileSize(),
                "size " + size);

        BufferedImage sent = decode(ImageEncoder.encodeImageToBase64(file.toFile(),
                ApiProvider.GOOGLE_GEMINI.getMaxFileSize()));
        assertTrue(sent.getColorModel().hasAlpha());
        assertThrows(IllegalArgumentException.class, () -> ImageEncoder.encodeImageToBase64(file.toFile(),
                ApiProvider.BFL.getMaxFileSize()));
    }
}
