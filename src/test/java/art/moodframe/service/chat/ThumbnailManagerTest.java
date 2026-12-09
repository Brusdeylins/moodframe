package art.moodframe.service.chat;

import art.moodframe.config.LibraryPaths;
import art.moodframe.util.ImageSize;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The size of new and old thumbnails and their enlargement on demand; the format by real transparency: a PNG for an
 * image with a pixel that is not fully opaque, else a JPEG, never both.
 */
class ThumbnailManagerTest {

    @TempDir
    static Path tempDir;

    private static ThumbnailManager thumbnails;
    private static Path images;

    /*  The thumbnail manager works in the library of a temporary home  */
    @BeforeAll
    static void createManager() throws Exception {
        thumbnails = new ThumbnailManager(LibraryPaths.under(tempDir));
        images = thumbnails.getOriginalImagesDirectory();
        java.nio.file.Files.createDirectories(images);
    }

    @AfterAll
    static void shutdown() {
        thumbnails.shutdown();
    }

    /** Writes an image file of a size into the images directory. */
    private static String original(String name, int width, int height) throws Exception {
        File file = images.resolve(name + ".png").toFile();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", file);
        return file.getAbsolutePath();
    }

    private static ImageSize thumbnailSize(String original) {
        return ImageSize.read(Path.of(thumbnails.getThumbnailPath(original)));
    }

    @Test
    void aNewThumbnailHas800PxOnItsLongerSide() throws Exception {
        String landscape = original("landscape", 2000, 1000);
        String portrait = original("portrait", 900, 1800);

        thumbnails.getThumbnail(landscape).get(30, TimeUnit.SECONDS);
        thumbnails.getThumbnail(portrait).get(30, TimeUnit.SECONDS);
        assertEquals(new ImageSize(800, 400), thumbnailSize(landscape));
        assertEquals(new ImageSize(400, 800), thumbnailSize(portrait));
    }

    @Test
    void anOldThumbnailOf400PxStaysUntilItIsEnlargedOnDemand() throws Exception {
        String original = original("old", 1600, 1200);
        File thumbnail = new File(thumbnails.getThumbnailPath(original));
        ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "jpg", thumbnail);
        assertTrue(thumbnail.setLastModified(new File(original).lastModified() + 1000));

        /*  Neither the start nor showing it replaces it, only the request of a view that shows it too small  */
        assertTrue(thumbnails.thumbnailExists(original));
        assertEquals(thumbnail, thumbnails.getThumbnail(original).get(30, TimeUnit.SECONDS));
        assertEquals(new ImageSize(400, 300), thumbnailSize(original));

        CompletableFuture<Boolean> enlarged = thumbnails.enlargeThumbnail(original);
        assertTrue(enlarged.get(30, TimeUnit.SECONDS));
        assertEquals(new ImageSize(800, 600), thumbnailSize(original));
        assertSame(enlarged, thumbnails.enlargeThumbnail(original));
    }

    @Test
    void aThumbnailOfFullSizeIsNotCreatedAnew() throws Exception {
        String small = original("small", 600, 300);
        String large = original("large", 1200, 1200);
        thumbnails.getThumbnail(small).get(30, TimeUnit.SECONDS);
        thumbnails.getThumbnail(large).get(30, TimeUnit.SECONDS);

        assertFalse(thumbnails.enlargeThumbnail(small).get(30, TimeUnit.SECONDS));
        assertFalse(thumbnails.enlargeThumbnail(large).get(30, TimeUnit.SECONDS));
        assertFalse(thumbnails.enlargeThumbnail(images.resolve("missing.png").toString()).get(30, TimeUnit.SECONDS));
        assertEquals(new ImageSize(600, 300), thumbnailSize(small));
        assertEquals(new ImageSize(800, 800), thumbnailSize(large));
    }

    /** Writes a PNG with an alpha channel, transparent in its left tenth or fully opaque. */
    private static String withAlpha(String name, boolean transparent) throws Exception {
        BufferedImage image = new BufferedImage(1000, 500, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++)
                image.setRGB(x, y, transparent && x < 100 ? 0x00000000 : 0xFF336699);
        }
        File file = images.resolve(name + ".png").toFile();
        ImageIO.write(image, "png", file);
        return file.getAbsolutePath();
    }

    private static Path png(String original) {
        return Path.of(thumbnails.getThumbnailPaths(original).get(0));
    }

    private static Path jpeg(String original) {
        return Path.of(thumbnails.getThumbnailPaths(original).get(1));
    }

    @Test
    void anOpaqueRgbaPngGetsAJpegThumbnailAndOneWithTransparentPixelsAPng() throws Exception {
        String opaque = withAlpha("screenshot", false);
        String transparent = withAlpha("cut-out", true);

        assertEquals(jpeg(opaque).toFile(), thumbnails.getThumbnail(opaque).get(30, TimeUnit.SECONDS));
        assertEquals(png(transparent).toFile(), thumbnails.getThumbnail(transparent).get(30, TimeUnit.SECONDS));
        assertFalse(Files.exists(png(opaque)));
        assertFalse(Files.exists(jpeg(transparent)));
        assertTrue(ImageIO.read(png(transparent).toFile()).getColorModel().hasAlpha(), "the alpha stays");
        assertEquals(0, ImageIO.read(png(transparent).toFile()).getRGB(0, 0) >>> 24, "the left edge stays transparent");
        assertEquals(png(transparent).toString(), thumbnails.getThumbnailPath(transparent));
        assertEquals(jpeg(opaque).toString(), thumbnails.getThumbnailPath(opaque));
    }

    @Test
    void theJpegThumbnailOfAnOpaqueRgbaPngStaysAsItIs() throws Exception {
        String opaque = withAlpha("old-screenshot", false);
        Path thumbnail = jpeg(opaque);
        ImageIO.write(new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB), "jpg", thumbnail.toFile());
        long modified = new File(opaque).lastModified() + 1000;
        assertTrue(thumbnail.toFile().setLastModified(modified));

        assertTrue(thumbnails.thumbnailExists(opaque));
        assertEquals(thumbnail.toFile(), thumbnails.getThumbnail(opaque).get(30, TimeUnit.SECONDS));
        assertEquals(modified, thumbnail.toFile().lastModified(), "not created anew");
        assertFalse(Files.exists(png(opaque)));
    }

    @Test
    void aThumbnailWrittenInTheOtherFormatLeavesNoStaleOneBehind() throws Exception {
        String image = withAlpha("changing", true);
        Path oldJpeg = jpeg(image);
        ImageIO.write(new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB), "jpg", oldJpeg.toFile());
        assertTrue(oldJpeg.toFile().setLastModified(new File(image).lastModified() - 60_000));

        /*  the image became transparent after its JPEG thumbnail: a PNG takes its place  */
        assertEquals(png(image).toFile(), thumbnails.getThumbnail(image).get(30, TimeUnit.SECONDS));
        assertFalse(Files.exists(oldJpeg));

        /*  and opaque again: the JPEG comes back, the PNG goes  */
        assertTrue(png(image).toFile().setLastModified(new File(image).lastModified() - 60_000));
        withAlpha("changing", false);
        assertTrue(new File(image).setLastModified(png(image).toFile().lastModified() + 60_000));
        assertEquals(jpeg(image).toFile(), thumbnails.getThumbnail(image).get(30, TimeUnit.SECONDS));
        assertFalse(Files.exists(png(image)));
    }
}
