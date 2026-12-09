package art.moodframe.util;

import art.moodframe.util.ImageImportException.Reason;
import com.twelvemonkeys.imageio.color.ColorSpaces;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Takes in every format: PNG and JPEG stay byte-identical unless rotated, the others become PNG or JPEG standing
 * upright, a CMYK JPEG becomes RGB, an HEIC goes through the converter of the system, and every refusal has its reason.
 * No image decoded here has more than 16 MP, so the suite stays within its heap.
 */
class ImageImportTest {

    /*  1×1 WebP images of the Google WebP FAQ (https://developers.google.com/speed/webp/faq)  */
    private static final String WEBP_LOSSY = "UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA";
    private static final String WEBP_LOSSLESS = TestImages.WEBP_LOSSLESS;
    private static final String WEBP_ALPHA = "UklGRkoAAABXRUJQVlA4WAoAAAAQAAAAAAAAAAAAQUxQSAwAAAARBxAR/Q9ERP8DAABWUDgg"
            + "GAAAABQBAJ0BKgEAAQAAAP4AAA3AAP7mtQAAAA==";
    private static final String WEBP_ANIMATION = "UklGRlIAAABXRUJQVlA4WAoAAAASAAAAAAAAAAAAQU5JTQYAAAD/////AABBTk1GJgAA"
            + "AAAAAAAAAAAAAAAAAGQAAABWUDhMDQAAAC8AAAAQBxAREYiI/gcA";

    @TempDir
    Path dir;

    @AfterEach
    void lookUpTheRealConverterAgain() {
        ImageImport.useConverter(null);
    }

    @Test
    void aPngAndAJpegStayAsTheyAre() throws Exception {
        Path png = image("logo.png", "png", 40, 20, true);
        Path jpg = image("photo.jpg", "jpg", 40, 20, false);

        ImageImport.Imported pngImported = ImageImport.normalize(png);
        ImageImport.Imported jpgImported = ImageImport.normalize(jpg);

        assertEquals(png, pngImported.file());
        assertFalse(pngImported.converted());
        assertEquals(ImageFormat.PNG, pngImported.source());
        assertEquals(jpg, jpgImported.file());
        assertEquals(40, jpgImported.width());
        assertEquals(20, jpgImported.height());

        /*  The content decides: a JPEG named .png is copied byte for byte under its own extension  */
        Path misnamed = Files.copy(jpg, dir.resolve("photo.png"));
        ImageImport.Imported copy = ImageImport.normalize(misnamed);
        assertTrue(copy.file().toString().endsWith("photo.jpg"));
        assertArrayEquals(Files.readAllBytes(jpg), Files.readAllBytes(copy.file()));
        copy.discard();
        assertFalse(Files.exists(copy.file()));
    }

    @Test
    void gifBmpAndTiffBecomePngOfTheSameSize() throws Exception {
        for (String format : new String[] { "gif", "bmp", "tif" }) {
            ImageImport.Imported imported = ImageImport.normalize(image("drawing." + format,
                    format.equals("tif") ? "tiff" : format, 30, 10, false));

            assertTrue(imported.file().toString().endsWith("drawing.png"), format);
            assertEquals(30, imported.width());
            assertEquals(10, imported.height());
            assertEquals(30, ImageIO.read(imported.file().toFile()).getWidth());
            assertTrue(imported.converted());
        }
    }

    @Test
    void aWebpBecomesJpegWhenLossyAndPngWhenLosslessOrTransparent() throws Exception {
        assertTrue(ImageIO.getImageReadersBySuffix("webp").hasNext(), "the WebP reader is registered");
        assertTrue(ImageImport.normalize(bytes("lossy.webp", WEBP_LOSSY)).file().toString().endsWith(".jpg"));
        assertTrue(ImageImport.normalize(bytes("lossless.webp", WEBP_LOSSLESS)).file().toString().endsWith(".png"));
        ImageImport.Imported alpha = ImageImport.normalize(bytes("alpha.webp", WEBP_ALPHA));
        assertTrue(alpha.file().toString().endsWith(".png"));
        assertTrue(ImageIO.read(alpha.file().toFile()).getColorModel().hasAlpha(), "the alpha stays");
        ImageImport.Imported animation = ImageImport.normalize(bytes("animation.webp", WEBP_ANIMATION));
        assertEquals(1, animation.width(), "the first frame");
    }

    @Test
    void anSvgIsRenderedWithItsLongEdgeAt2048AndKeepsItsTransparency() throws Exception {
        ImageImport.Imported sized = ImageImport.normalize(text("sized.svg",
                "<svg xmlns=\"http://www.w3.org/2000/svg\" "
                + "width=\"100\" height=\"50\"><rect x=\"50\" width=\"50\" height=\"50\" fill=\"#ff0000\"/></svg>"));
        assertTrue(sized.file().toString().endsWith("sized.png"));
        BufferedImage image = ImageIO.read(sized.file().toFile());
        assertEquals(2048, image.getWidth());
        assertEquals(1024, image.getHeight());
        assertEquals(0, image.getRGB(10, 10) >>> 24, "the empty left half stays transparent");
        assertEquals(0xFFFF0000, image.getRGB(2000, 500), "the rectangle grows along");

        ImageImport.Imported viewBox = ImageImport.normalize(text("box.svg", "\uFEFF<?xml version=\"1.0\"?>\n<svg "
                + "xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 200 100\"><circle cx=\"50\" cy=\"50\" r=\"40\"/>"
                + "</svg>"));
        assertEquals(2048, viewBox.width());
        assertEquals(1024, viewBox.height());
        ImageImport.Imported bare = ImageImport.normalizeSvg("<svg xmlns=\"http://www.w3.org/2000/svg\"><circle "
                + "cx=\"5\" cy=\"5\" r=\"4\"/></svg>", "clipboard-1");
        assertEquals(2048, bare.width(), "300 × 150 without size and view box");
        assertEquals(1024, bare.height());

        /*  No file is read from an SVG  */
        Path secret = image("secret.png", "png", 8, 8, false);
        ImageImport.Imported linked = ImageImport.normalize(text("linked.svg",
                "<svg xmlns=\"http://www.w3.org/2000/svg\" "
                + "xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"8\" height=\"8\"><image width=\"8\" "
                + "height=\"8\" xlink:href=\"" + secret.toUri() + "\"/></svg>"));
        assertEquals(0, ImageIO.read(linked.file().toFile()).getRGB(1000, 1000) >>> 24);

        assertEquals(Reason.UNREADABLE, assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                text("broken.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\"><rect"))).reason());
    }

    @Test
    void orientedTurnsEveryOrientationUpright() {
        /*  a b c / d e f, stored as 3 × 2  */
        BufferedImage stored = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
        int[] pixels = { 1, 2, 3, 4, 5, 6 };
        for (int i = 0; i < 6; i++)
            stored.setRGB(i % 3, i / 3, pixels[i]);
        String[] upright = { "", "1 2 3/4 5 6", "3 2 1/6 5 4", "6 5 4/3 2 1", "4 5 6/1 2 3", "1 4/2 5/3 6",
                "4 1/5 2/6 3", "6 3/5 2/4 1", "3 6/2 5/1 4" };
        for (int orientation = 1; orientation <= 8; orientation++)
            assertEquals(upright[orientation], rows(ImageImport.oriented(stored, orientation)), "orientation "
                    + orientation);
    }

    @Test
    void aRotatedJpegAndPngStandUprightAndAnUnrotatedJpegStaysAsItIs() throws Exception {
        Path rotated = TestImages.rotatedJpeg(dir.resolve("rotated.jpg"), 40, 20);

        ImageImport.Imported upright = ImageImport.normalize(rotated);
        assertTrue(upright.converted());
        assertTrue(upright.file().toString().endsWith("rotated.jpg"));
        assertEquals(20, upright.width());
        assertEquals(40, upright.height());
        assertSame(upright.file(), ImageImport.normalize(upright.file()).file(), "taken in again it stays");

        Path png = image("plain.png", "png", 40, 20, false);
        Path rotatedPng = dir.resolve("rotated.png");
        Files.write(rotatedPng, pngWithExif(Files.readAllBytes(png), TestImages.EXIF_ROTATED));
        ImageImport.Imported uprightPng = ImageImport.normalize(rotatedPng);
        assertEquals(20, uprightPng.width());
        assertEquals(40, uprightPng.height());
        assertTrue(uprightPng.file().toString().endsWith(".png"));

        assertFalse(ImageImport.normalize(image("plain.jpg", "jpg", 40, 20, false)).converted(),
                "orientation 1 or none");
    }

    @Test
    void theHeaderTellsWhatTheImportLeavesAsItIs() throws Exception {
        Path png = image("plain.png", "png", 8, 8, false);
        assertTrue(ImageImport.isTakenIn(png));
        assertTrue(ImageImport.isTakenIn(image("plain.jpg", "jpg", 8, 8, false)));
        assertFalse(ImageImport.isTakenIn(Files.copy(png, dir.resolve("named-wrong.jpg"))), "a PNG named JPEG");
        assertFalse(ImageImport.isTakenIn(TestImages.rotatedJpeg(dir.resolve("lying.jpg"), 8, 4)), "rotated");
        assertFalse(ImageImport.isTakenIn(TestImages.cmykJpeg(dir.resolve("print.jpg"))), "CMYK");
        assertFalse(ImageImport.isTakenIn(image("badge.gif", "gif", 8, 8, false)), "another format");
    }

    @Test
    void aCmykJpegBecomesAnRgbJpegWithPlausibleColors() throws Exception {
        Path cmyk = TestImages.cmykJpeg(dir.resolve("cmyk.jpg"));
        Path ycck = ycckJpeg("ycck.jpg");

        for (Path file : new Path[] { cmyk, ycck }) {
            ImageImport.Imported imported = ImageImport.normalize(file);
            assertTrue(imported.converted(), file.toString());
            assertTrue(imported.file().toString().endsWith(".jpg"));
            BufferedImage image = ImageIO.read(imported.file().toFile());
            assertEquals(3, image.getColorModel().getNumComponents(), "RGB");
            Color cyan = new Color(image.getRGB(4, 4));
            assertTrue(cyan.getRed() < 100 && cyan.getGreen() > 120 && cyan.getBlue() > 150,
                    "pure cyan stays cyan-ish: " + cyan + " in " + file.getFileName());
        }
    }

    @Test
    void theJpegReaderAndWriterOfTheJdkStayFirst() throws Exception {
        ImageImport.sweep();
        Iterator<javax.imageio.ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
        assertTrue(readers.next().getClass().getName().startsWith("com.sun.imageio."));
        assertTrue(ImageIO.getImageWritersByFormatName("jpeg").next().getClass().getName()
                .startsWith("com.sun.imageio."));

        /*  The JDK writes the same bytes as before the TwelveMonkeys plugins came  */
        BufferedImage image = ImageIO.read(image("round.jpg", "jpg", 64, 48, false).toFile());
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        ByteArrayOutputStream second = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", first);
        ImageIO.write(ImageIO.read(new java.io.ByteArrayInputStream(first.toByteArray())), "jpg", second);
        assertEquals(64, ImageIO.read(new java.io.ByteArrayInputStream(second.toByteArray())).getWidth());
        ByteArrayOutputStream jdk = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(jdk)) {
            writer.setOutput(output);
            writer.write(image);
        }
        finally {
            writer.dispose();
        }
        assertArrayEquals(jdk.toByteArray(), first.toByteArray());
    }

    @Test
    void anHeicGoesToTheConverterAndBecomesJpegWhenOpaqueAndPngWithAlpha() throws Exception {
        Path heic = bytes("IMG_0001.HEIC", Base64.getEncoder().encodeToString(heifHead("heic")));
        Path avif = bytes("photo.avif", Base64.getEncoder().encodeToString(heifHead("avif")));
        ImageImport.useConverter(Optional.of((Path source, ImageFormat format, Path png) -> {
            ImageIO.write(pixels(32, 16, source.toString().endsWith(".avif")), "png", png.toFile());
            return 1;
        }));

        ImageImport.Imported photo = ImageImport.normalize(heic);
        assertTrue(photo.file().toString().endsWith("IMG_0001.jpg"));
        assertEquals(ImageFormat.HEIC, photo.source());
        ImageImport.Imported transparent = ImageImport.normalize(avif);
        assertTrue(transparent.file().toString().endsWith("photo.png"));
        assertEquals(ImageFormat.AVIF, transparent.source());

        /*  An orientation the converter reports turns the image upright  */
        ImageImport.useConverter(Optional.of((Path source, ImageFormat format, Path png) -> {
            ImageIO.write(pixels(32, 16, false), "png", png.toFile());
            return 6;
        }));
        assertEquals(16, ImageImport.normalize(heic).width());
        assertTrue(ImageImport.folders().stream().noneMatch((Path folder) -> folder.getFileName().toString()
                .startsWith("convert-")), "the private folders of the conversions are gone");

        ImageImport.useConverter(Optional.empty());
        ImageImportException missing = assertThrows(ImageImportException.class, () -> ImageImport.normalize(heic));
        assertEquals(Reason.CODEC_MISSING, missing.reason());
        assertTrue(missing.getMessage().contains("IMG_0001.HEIC"));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aFailingOrSlowConverterProgramGivesItsReasonAndLeavesNoFiles() throws Exception {
        Path output = dir.resolve("out.png");
        Path source = dir.resolve("IMG_0002.HEIC");
        assertEquals(Reason.CODEC_MISSING, assertThrows(ImageImportException.class, () -> ImageImport.run(
                new ProcessBuilder("sh", "-c", "echo 'Unsupported codec'; exit 1"), output, Duration.ofSeconds(10),
                (String printed) -> printed.contains("codec") ? Reason.CODEC_MISSING : Reason.UNREADABLE, source))
                .reason(), "the reason by what the program printed");
        ImageImportException timeout = assertThrows(ImageImportException.class, () -> ImageImport.run(
                new ProcessBuilder("sleep", "10"), output, Duration.ofMillis(200),
                (String printed) -> Reason.CODEC_MISSING, source));
        assertEquals(Reason.UNREADABLE, timeout.reason(), "a timeout");
        assertFalse(timeout.permanent(), "a timeout may pass at a later try");
        assertFalse(Files.exists(dir.resolve("out.png.log")));
        assertEquals(Reason.UNREADABLE, assertThrows(ImageImportException.class, () -> ImageImport.run(
                new ProcessBuilder("true"), output, Duration.ofSeconds(10), (String printed) -> Reason.UNREADABLE,
                source)).reason(), "no output");
    }

    @Test
    void onlyContentRefusedForGoodIsPermanent() throws Exception {
        assertTrue(assertThrows(ImageImportException.class, () -> ImageImport.normalize(text("words.png",
                "no image either"))).permanent(), "no image format");
        ImageImportException damaged = assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                TestImages.damagedWebp(dir.resolve("damaged.webp"))));
        assertEquals(Reason.UNREADABLE, damaged.reason());
        assertFalse(damaged.permanent(), "a damaged file cannot be told from a locked one");

        /*  A converter that cannot write its result, or no converter at all, may pass at a later try  */
        Path heic = bytes("IMG_0004.HEIC", Base64.getEncoder().encodeToString(heifHead("heic")));
        ImageImport.useConverter(Optional.of((Path source, ImageFormat format, Path png) -> {
            throw new IOException("No space left on device");
        }));
        ImageImportException failed = assertThrows(ImageImportException.class, () -> ImageImport.normalize(heic));
        assertEquals(Reason.UNREADABLE, failed.reason(), "the reason the user sees stays");
        assertFalse(failed.permanent());
        ImageImport.useConverter(Optional.empty());
        ImageImportException missing = assertThrows(ImageImportException.class, () -> ImageImport.normalize(heic));
        assertEquals(Reason.CODEC_MISSING, missing.reason());
        assertFalse(missing.permanent(), "the user may install the codec");
    }

    @Test
    void aMissingDecoderAsksForTheCodecAndOnlyADamagedFileIsUnreadable() {
        assertEquals(Reason.CODEC_MISSING, ImageImport.failure("mac", "12.7.1", ImageFormat.AVIF, ""));
        assertEquals(Reason.CODEC_MISSING, ImageImport.failure("mac", "10.16", ImageFormat.AVIF, ""),
                "Big Sur as an older JDK names it");
        assertEquals(Reason.UNREADABLE, ImageImport.failure("mac", "13.0", ImageFormat.AVIF, ""));
        assertEquals(Reason.UNREADABLE, ImageImport.failure("mac", "12.7.1", ImageFormat.HEIC, ""));
        assertEquals(Reason.UNREADABLE, ImageImport.failure("mac", "", ImageFormat.AVIF, ""), "unknown counts as new");

        /*  What heif-dec of libheif prints without a decoder (plugins, built without, 1.12), and for a damaged file  */
        assertEquals(Reason.CODEC_MISSING, ImageImport.failure("linux", "", ImageFormat.HEIC, "Could not decode "
                + "image: Error while loading plugin: No decoding plugin installed for this compression format"));
        assertEquals(Reason.CODEC_MISSING, ImageImport.failure("linux", "", ImageFormat.AVIF, "Could not decode "
                + "image: Error while loading plugin: Support for this compression format has not been built in"));
        assertEquals(Reason.CODEC_MISSING, ImageImport.failure("linux", "", ImageFormat.HEIC,
                "Could not decode image: 0: Unsupported feature: Unsupported codec"));
        assertEquals(Reason.UNREADABLE, ImageImport.failure("linux", "", ImageFormat.HEIC,
                "Could not read HEIF/AVIF file: Invalid input: No 'ftyp' box"));

        assertEquals(Reason.CODEC_MISSING, ImageImport.failure("windows", "", ImageFormat.HEIC, "anything"));
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void anAvifOnMacOsBelow13NeverRunsSipsAndADamagedHeicIsUnreadable() throws Exception {
        Path avif = bytes("old-mac.avif", Base64.getEncoder().encodeToString(heifHead("avif")));
        Path heic = bytes("damaged.heic", Base64.getEncoder().encodeToString(heifHead("heic")));
        String version = System.getProperty("os.version");
        try {
            System.setProperty("os.version", "12.7.1");
            ImageImportException missing = assertThrows(ImageImportException.class, () -> ImageImport.normalize(avif));
            assertEquals(Reason.CODEC_MISSING, missing.reason());
            assertNull(missing.getCause(), "decided before sips runs");
            assertTrue(missing.getMessage().contains("macOS 13"));
            assertEquals(Reason.UNREADABLE, assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                    heic)).reason(), "sips fails on the damaged file");
        }
        finally {
            System.setProperty("os.version", version);
        }
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void aRealHeicOfMacOsStandsUpright() throws Exception {
        Path rotated = TestImages.rotatedJpeg(dir.resolve("camera-rotated.jpg"), 40, 20);
        Path heic = dir.resolve("IMG_0003.HEIC");
        Process sips = new ProcessBuilder("/usr/bin/sips", "-s", "format", "heic", rotated.toString(), "--out",
                heic.toString()).redirectErrorStream(true).redirectOutput(dir.resolve("sips.log").toFile()).start();
        assertEquals(0, sips.waitFor());

        ImageImport.Imported photo = ImageImport.normalize(heic);
        assertTrue(photo.file().toString().endsWith("IMG_0003.jpg"));
        assertEquals(20, photo.width(), "upright");
        assertEquals(40, photo.height());
    }

    @Test
    void takesAnImageOf8KIn() {
        assertTrue(8192L * 8192L <= ImageImport.MAX_PIXELS, "an 8K image of Nano Banana 3 fits");
    }

    @Test
    void refusesWhatItCannotTakeInWithItsReason() throws Exception {
        assertEquals(Reason.UNSUPPORTED, assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                text("note.png", "no image at all"))).reason());
        Path tiff = image("scan.tif", "tiff", 8, 8, false);
        assertEquals(Reason.UNSUPPORTED, assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                Files.copy(tiff, dir.resolve("raw.dng")))).reason(), "camera RAW carries the TIFF signature");
        assertEquals(Reason.UNREADABLE, assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                dir.resolve("missing.png"))).reason());

        /*  100 MP in the header only: refused before anything is decoded  */
        Path huge = dir.resolve("huge.png");
        Files.write(huge, pngHeaderOnly(10_000, 10_000));
        ImageImportException tooLarge = assertThrows(ImageImportException.class, () -> ImageImport.normalize(huge));
        assertEquals(Reason.TOO_LARGE, tooLarge.reason());
        assertEquals("The image \"huge.png\" is too large (more than 67 megapixels or 100 MB).", tooLarge.getMessage());
        Locale before = I18nManager.getCurrentLocale();
        try {
            I18nManager.setLocale(Locale.GERMAN);
            assertEquals("Das Bild „huge.png“ ist zu groß (mehr als 67 Megapixel oder 100 MB).",
                    tooLarge.getLocalizedMessage());
            assertTrue(new ImageImportException(Reason.UNSUPPORTED, "note.txt", null).getLocalizedMessage()
                    .startsWith("„note.txt“ ist kein Bildformat"));
        }
        finally {
            I18nManager.setLocale(before);
        }
        assertTrue(new ImageImportException(Reason.UNSUPPORTED, "note.txt", null).getMessage()
                .startsWith("\"note.txt\" is not an image format"));
    }

    @Test
    void takesInTheSameImageAlwaysAsTheSameBytesAndOnlyOnce() throws Exception {
        Path gif = image("same.gif", "gif", 20, 20, false);
        ImageImport.Imported first = ImageImport.normalize(gif);
        ImageImport.Imported second = ImageImport.normalize(gif);
        assertArrayEquals(Files.readAllBytes(first.file()), Files.readAllBytes(second.file()));
        assertFalse(ImageImport.normalize(first.file()).converted(), "taken in again it stays");

        ImageImport.Imported clipboard = ImageImport.normalize(pixels(10, 10, true), "clipboard-2");
        assertTrue(clipboard.file().getFileName().toString().equals("clipboard-2.png"));
        assertEquals(Reason.TOO_LARGE, assertThrows(ImageImportException.class, () -> ImageImport.normalize(
                new BufferedImage(9000, 9000, BufferedImage.TYPE_BYTE_BINARY), "clipboard-3")).reason());
    }

    /*  ===== fixtures =====  */

    /*  an image of a format of ImageIO, opaque or half transparent  */
    private Path image(String name, String format, int width, int height, boolean alpha) throws Exception {
        Path file = dir.resolve(name);
        BufferedImage image = pixels(width, height, alpha);
        if (!format.equals("png"))
            image = convert(image, format.equals("gif") ? BufferedImage.TYPE_BYTE_INDEXED : BufferedImage.TYPE_INT_RGB);
        assertTrue(ImageIO.write(image, format, file.toFile()), format);
        return file;
    }

    private static BufferedImage pixels(int width, int height, boolean alpha) {
        BufferedImage image = new BufferedImage(width, height, alpha ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++)
            for (int y = 0; y < height; y++)
                image.setRGB(x, y, (alpha && x < width / 2 ? 0x40000000 : 0xFF000000) | x * 5 << 16 | y * 7 << 8
                        | 0x80);
        return image;
    }

    private static BufferedImage convert(BufferedImage image, int type) {
        BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(), type);
        converted.createGraphics().drawImage(image, 0, 0, null);
        return converted;
    }

    private Path bytes(String name, String base64) throws Exception {
        return Files.write(dir.resolve(name), Base64.getDecoder().decode(base64));
    }

    private Path text(String name, String text) throws Exception {
        return Files.writeString(dir.resolve(name), text);
    }

    /*  the start of an ISO media file with a brand, enough to be recognized  */
    private static byte[] heifHead(String brand) {
        return ByteBuffer.allocate(32).putInt(24).put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put(brand.getBytes(StandardCharsets.US_ASCII)).putInt(0)
                .put("mif1".getBytes(StandardCharsets.US_ASCII))
                .put(brand.getBytes(StandardCharsets.US_ASCII)).array();
    }

    /*  an Adobe YCCK JPEG of pure cyan, written by TwelveMonkeys from a YCCK raster with the Adobe transform 2  */
    private Path ycckJpeg(String name) throws Exception {
        ColorSpace cmyk = ColorSpaces.getColorSpace(ColorSpaces.CS_GENERIC_CMYK);
        WritableRaster raster = new ComponentColorModel(cmyk, false, false, Transparency.OPAQUE, DataBuffer.TYPE_BYTE)
                .createCompatibleWritableRaster(16, 16);
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++)
                raster.setPixel(x, y, new int[] { 255, 0, 0, 0 });
        ImageWriter writer = TestImages.twelveMonkeysJpegWriter();
        Path file = dir.resolve(name);
        try (ImageOutputStream output = ImageIO.createImageOutputStream(file.toFile())) {
            writer.setOutput(output);
            writer.write(null, new IIOImage(ycckRaster(raster), null, adobe(writer, 2)), writer.getDefaultWriteParam());
        }
        finally {
            writer.dispose();
        }
        return file;
    }

    /*  the YCCK of an Adobe JPEG for a CMYK raster: YCbCr of C, M and Y, K inverted  */
    private static Raster ycckRaster(Raster cmyk) {
        WritableRaster ycck = cmyk.createCompatibleWritableRaster();
        int[] pixel = new int[4];
        for (int x = 0; x < cmyk.getWidth(); x++)
            for (int y = 0; y < cmyk.getHeight(); y++) {
                cmyk.getPixel(x, y, pixel);
                double r = pixel[0];
                double g = pixel[1];
                double b = pixel[2];
                ycck.setPixel(x, y, new int[] { clamp(0.299 * r + 0.587 * g + 0.114 * b),
                        clamp(128 - 0.168736 * r - 0.331264 * g + 0.5 * b),
                        clamp(128 + 0.5 * r - 0.418688 * g - 0.081312 * b), 255 - pixel[3] });
            }
        return ycck;
    }

    private static int clamp(double value) {
        return (int) Math.max(0, Math.min(255, Math.round(value)));
    }

    /*  the image metadata of a JPEG with an Adobe marker of a transform: 0 CMYK, 2 YCCK  */
    private static javax.imageio.metadata.IIOMetadata adobe(ImageWriter writer, int transform) throws Exception {
        javax.imageio.metadata.IIOMetadata metadata = writer.getDefaultImageMetadata(
                javax.imageio.ImageTypeSpecifier.createInterleaved(ColorSpaces.getColorSpace(
                        ColorSpaces.CS_GENERIC_CMYK), new int[] { 0, 1, 2, 3 }, DataBuffer.TYPE_BYTE, false, false),
                writer.getDefaultWriteParam());
        javax.imageio.metadata.IIOMetadataNode root = (javax.imageio.metadata.IIOMetadataNode) metadata.getAsTree(
                "javax_imageio_jpeg_image_1.0");
        javax.imageio.metadata.IIOMetadataNode markers = (javax.imageio.metadata.IIOMetadataNode) root
                .getElementsByTagName("markerSequence").item(0);
        org.w3c.dom.NodeList adobes = markers.getElementsByTagName("app14Adobe");
        javax.imageio.metadata.IIOMetadataNode adobe = adobes.getLength() > 0
                ? (javax.imageio.metadata.IIOMetadataNode) adobes.item(0)
                : new javax.imageio.metadata.IIOMetadataNode("app14Adobe");
        adobe.setAttribute("transform", Integer.toString(transform));
        if (adobes.getLength() == 0)
            markers.appendChild(adobe);
        metadata.setFromTree("javax_imageio_jpeg_image_1.0", root);
        return metadata;
    }

    /*  a PNG with an eXIf chunk before its first IDAT  */
    private static byte[] pngWithExif(byte[] png, byte[] exif) {
        int idat = 8;
        while (!new String(png, idat + 4, 4, StandardCharsets.US_ASCII).equals("IDAT"))
            idat += 12 + ByteBuffer.wrap(png, idat, 4).getInt();
        return concat(slice(png, 0, idat), chunk("eXIf", exif), slice(png, idat, png.length));
    }

    /*  signature, IHDR and IEND of a PNG without any pixels  */
    private static byte[] pngHeaderOnly(int width, int height) {
        byte[] header = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8).put((byte) 2).put((byte) 0)
                .put((byte) 0).put((byte) 0).array();
        return concat(new byte[] { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' }, chunk("IHDR", header),
                chunk("IEND", new byte[0]));
    }

    private static byte[] chunk(String type, byte[] data) {
        byte[] typed = concat(type.getBytes(StandardCharsets.US_ASCII), data);
        CRC32 crc = new CRC32();
        crc.update(typed);
        return ByteBuffer.allocate(12 + data.length).putInt(data.length).put(typed).putInt((int) crc.getValue())
                .array();
    }

    private static byte[] slice(byte[] bytes, int from, int to) {
        return java.util.Arrays.copyOfRange(bytes, from, to);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts)
            out.writeBytes(part);
        return out.toByteArray();
    }

    /*  the pixels row by row, e.g. "1 2 3/4 5 6"  */
    private static String rows(BufferedImage image) {
        StringBuilder rows = new StringBuilder();
        for (int y = 0; y < image.getHeight(); y++) {
            if (y > 0)
                rows.append('/');
            for (int x = 0; x < image.getWidth(); x++)
                rows.append(x > 0 ? " " : "").append(image.getRGB(x, y) & 0xFFFFFF);
        }
        return rows.toString();
    }
}
