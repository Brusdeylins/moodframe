package art.moodframe.service.chat;

import art.moodframe.model.AttachedImage;
import art.moodframe.util.ImageImportException;
import art.moodframe.util.TestImages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageAttachmentServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void attachesAnImageAboveTheLimitAsAJpegWithinTheLimit() throws Exception {
        BufferedImage noise = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(1);
        for (int y = 0; y < noise.getHeight(); y++)
            for (int x = 0; x < noise.getWidth(); x++)
                noise.setRGB(x, y, random.nextInt(0x1000000));
        File png = tempDir.resolve("large.png").toFile();
        ImageIO.write(noise, "png", png);

        ImageAttachmentService service = new ImageAttachmentService();
        assertTrue(png.length() > 100L * 1024, "the test image must exceed the limit");

        AttachedImage attachment = service.createAttachment(png, 100L * 1024);

        assertTrue(attachment.getImageFile().getName().endsWith(".jpg"));
        assertTrue(attachment.getImageFile().length() <= 100L * 1024);
        assertEquals(4.0 / 3.0, (double) attachment.getWidth() / attachment.getHeight(), 0.01);
    }

    @Test
    void scalesAnImageAboveSixteenMegapixelsDownEvenIfItsFileIsSmall() throws Exception {
        File png = tempDir.resolve("wide.png").toFile();
        ImageIO.write(new BufferedImage(5000, 4000, BufferedImage.TYPE_INT_RGB), "png", png);

        AttachedImage attachment = new ImageAttachmentService().createAttachment(png);

        assertTrue((long) attachment.getWidth() * attachment.getHeight() <= ImageAttachmentService.MAX_PIXELS);
        assertEquals(1.25, (double) attachment.getWidth() / attachment.getHeight(), 0.01);
    }

    @Test
    void keepsAnImageWithinTheLimit() throws Exception {
        File png = tempDir.resolve("small.png").toFile();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", png);

        AttachedImage attachment = new ImageAttachmentService().createAttachment(png);

        assertEquals(png, attachment.getImageFile());
    }

    /** A converted image is a file of MoodFrame, which goes once the attachment is let go; a file of the user stays. */
    @Test
    void discardDeletesOnlyTheConvertedFileOfAnAttachment() throws Exception {
        ImageAttachmentService service = new ImageAttachmentService();
        Path webp = Files.write(tempDir.resolve("kept.webp"), Base64.getDecoder().decode(TestImages.WEBP_LOSSLESS));
        File png = tempDir.resolve("kept.png").toFile();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", png);

        AttachedImage converted = service.attachImage(webp.toFile(), ImageAttachmentService.DEFAULT_MAX_FILE_SIZE);
        assertTrue(converted.isTemporary());
        assertTrue(TestImages.importedFiles().contains(converted.getSourceFile().toPath()));
        service.discard(converted);
        assertFalse(converted.getSourceFile().exists(), "the converted file goes");

        AttachedImage own = service.attachImage(png, ImageAttachmentService.DEFAULT_MAX_FILE_SIZE);
        assertFalse(own.isTemporary());
        service.discard(own);
        assertTrue(png.isFile() && webp.toFile().isFile(), "the files of the user stay");
    }

    @Test
    void attachesEveryFormatAsPngOrJpegStandingUpright() throws Exception {
        ImageAttachmentService service = new ImageAttachmentService();
        File gif = tempDir.resolve("drawing.gif").toFile();
        ImageIO.write(new BufferedImage(30, 10, BufferedImage.TYPE_BYTE_INDEXED), "gif", gif);
        Path webp = Files.write(tempDir.resolve("lossless.webp"), Base64.getDecoder().decode(TestImages.WEBP_LOSSLESS));
        Path svg = Files.writeString(tempDir.resolve("logo.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\" "
                + "width=\"20\" height=\"10\"><rect width=\"10\" height=\"10\"/></svg>");

        AttachedImage drawing = service.attachImage(gif, ImageAttachmentService.DEFAULT_MAX_FILE_SIZE);
        assertTrue(drawing.isValid());
        assertEquals("image/png", drawing.getMimeType());
        assertTrue(drawing.getSourceFile().getName().endsWith("drawing.png"), "the image as taken in");
        assertEquals(30, drawing.getWidth());
        assertEquals("image/png", service.attachImage(webp.toFile(), ImageAttachmentService.DEFAULT_MAX_FILE_SIZE)
                .getMimeType());
        AttachedImage logo = service.attachImage(svg.toFile(), ImageAttachmentService.DEFAULT_MAX_FILE_SIZE);
        assertEquals(2048, logo.getWidth());
        assertEquals(1024, logo.getHeight());

        AttachedImage photo = service.attachImage(TestImages.rotatedJpeg(tempDir.resolve("photo.jpg"), 40, 20).toFile(),
                ImageAttachmentService.DEFAULT_MAX_FILE_SIZE);
        assertEquals(20, photo.getWidth(), "upright");
        assertEquals("image/jpeg", photo.getMimeType());
        AttachedImage cmyk = service.attachImage(TestImages.cmykJpeg(tempDir.resolve("print.jpg")).toFile(),
                ImageAttachmentService.DEFAULT_MAX_FILE_SIZE);
        assertEquals(3, ImageIO.read(cmyk.getImageFile()).getColorModel().getNumComponents(), "RGB");

        File text = Files.writeString(tempDir.resolve("notes.png"), "no image").toFile();
        assertEquals(ImageImportException.Reason.UNSUPPORTED, assertThrows(ImageImportException.class,
                () -> service.attachImage(text, ImageAttachmentService.DEFAULT_MAX_FILE_SIZE)).reason());
    }

    @Test
    void aShrunkImageWithAlphaStaysATransparentPng() throws Exception {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(10, 10, 0xff336699);
        File png = tempDir.resolve("cut.png").toFile();
        ImageIO.write(image, "png", png);

        File shrunk = new ImageAttachmentService().shrinkToLimit(png, png.length());
        BufferedImage read = ImageIO.read(shrunk);
        assertTrue(shrunk.getName().endsWith(".png"), shrunk.getName());
        assertTrue(read.getColorModel().hasAlpha());
        assertEquals(0, read.getRGB(0, 0) >>> 24, "the transparent background stays transparent");
    }

    /** Only transparent pixels keep a PNG: an opaque RGBA PNG over the limit becomes a JPEG at full size. */
    @Test
    void anOpaqueRgbaPngShrinksAsAJpegAndATransparentOneStaysAPng() throws Exception {
        BufferedImage image = new BufferedImage(200, 150, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                image.setRGB(x, y, 0xff000000 | random.nextInt(0x1000000));
        File opaque = tempDir.resolve("opaque.png").toFile();
        ImageIO.write(image, "png", opaque);
        assertTrue(ImageIO.read(opaque).getColorModel().hasAlpha(), "an RGBA PNG");

        File shrunk = new ImageAttachmentService().shrinkToLimit(opaque, opaque.length() - 1);
        assertTrue(shrunk.getName().endsWith(".jpg"), shrunk.getName());
        BufferedImage read = ImageIO.read(shrunk);
        assertEquals(200, read.getWidth(), "at full size");
        assertEquals(150, read.getHeight());

        image.setRGB(0, 0, 0x00ffffff);
        File transparent = tempDir.resolve("transparent.png").toFile();
        ImageIO.write(image, "png", transparent);
        File kept = new ImageAttachmentService().shrinkToLimit(transparent, transparent.length() - 1);
        assertTrue(kept.getName().endsWith(".png"), kept.getName());
    }

    /** Another limit takes the image as imported, not the copy: larger again, and the converted file stays. */
    @Test
    void anAttachmentIsMadeAnewForAnotherLimitOfTheImageAsImported() throws Exception {
        BufferedImage noise = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int y = 0; y < noise.getHeight(); y++)
            for (int x = 0; x < noise.getWidth(); x++)
                noise.setRGB(x, y, random.nextInt());
        File png = tempDir.resolve("refit.png").toFile();
        ImageIO.write(noise, "png", png);
        ImageAttachmentService service = new ImageAttachmentService();
        long large = png.length();

        AttachedImage original = service.attachImage(png, large);
        assertFalse(service.needsRefit(original, large * 2), "the original fits a larger limit, too");
        assertTrue(service.needsRefit(original, large / 4));
        AttachedImage small = service.refitAsync(original, large / 4).get(20, TimeUnit.SECONDS);
        assertTrue(small.getImageFile().length() <= large / 4, "size " + small.getImageFile().length());
        assertEquals(png, small.getSourceFile());
        assertEquals(png, small.getOriginFile());

        assertTrue(service.needsRefit(small, large));
        AttachedImage back = service.refitAsync(small, large).get(20, TimeUnit.SECONDS);
        assertEquals(png, back.getImageFile());
        assertEquals(400, back.getWidth());
    }
}
