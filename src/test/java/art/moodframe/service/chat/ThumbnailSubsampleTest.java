package art.moodframe.service.chat;

import art.moodframe.config.LibraryPaths;
import art.moodframe.util.ImageSize;
import art.moodframe.util.SyntheticPng;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A thumbnail of an image beyond 4K reads only every n-th pixel, so an 8K image is never decoded in full for it.
 */
class ThumbnailSubsampleTest {

    @TempDir
    Path dir;

    @Test
    void readsAnImageBeyond4KSubsampledAndOneUpTo4KInFull() throws Exception {
        File large = dir.resolve("large.png").toFile();
        ImageIO.write(new BufferedImage(4100, 4100, BufferedImage.TYPE_BYTE_GRAY), "png", large);
        File small = dir.resolve("small.png").toFile();
        ImageIO.write(new BufferedImage(1024, 768, BufferedImage.TYPE_BYTE_GRAY), "png", small);

        assertEquals(2050, ThumbnailManager.readSubsampled(large).getWidth());
        assertEquals(1024, ThumbnailManager.readSubsampled(small).getWidth());
    }

    @Test
    void anImageOf8KGetsAThumbnailOf800PxFromEveryFifthPixel() throws Exception {
        Path image = SyntheticPng.gray(Files.createDirectories(dir.resolve("images")).resolve("8k.png"), 8192, 8192);
        assertEquals(1639, ThumbnailManager.readSubsampled(image.toFile()).getWidth(), "every fifth pixel");

        ThumbnailManager thumbnails = new ThumbnailManager(LibraryPaths.under(dir));
        try {
            File thumbnail = thumbnails.getThumbnail(image.toString()).get(30, TimeUnit.SECONDS);
            assertEquals(new ImageSize(800, 800), ImageSize.read(thumbnail.toPath()));
        }
        finally {
            thumbnails.shutdown();
        }
    }
}
