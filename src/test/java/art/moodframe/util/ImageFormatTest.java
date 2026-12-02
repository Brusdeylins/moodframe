package art.moodframe.util;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Recognizes the formats by their first bytes, not by the name, and builds the filter of the file chooser.
 */
class ImageFormatTest {

    @Test
    void recognizesEverySignature() {
        assertEquals(ImageFormat.PNG, ImageFormat.of(bytes(0x89, 'P', 'N', 'G', '\r', '\n')));
        assertEquals(ImageFormat.JPEG, ImageFormat.of(bytes(0xFF, 0xD8, 0xFF, 0xE0)));
        assertEquals(ImageFormat.GIF, ImageFormat.of("GIF89a".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(ImageFormat.BMP, ImageFormat.of("BM....".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(ImageFormat.TIFF, ImageFormat.of(bytes('I', 'I', 0x2A, 0x00)));
        assertEquals(ImageFormat.TIFF, ImageFormat.of(bytes('M', 'M', 0x00, 0x2A)));
        assertEquals(ImageFormat.WEBP, ImageFormat.of("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(ImageFormat.HEIC, ImageFormat.of(ftyp("heic", "mif1", "heic")));
        assertEquals(ImageFormat.HEIC, ImageFormat.of(ftyp("mif1", "mif1", "miaf")));
        assertEquals(ImageFormat.AVIF, ImageFormat.of(ftyp("mif1", "mif1", "avif")));
        assertNull(ImageFormat.of(ftyp("mp42", "isom", "mp41")), "a video");
        assertEquals(ImageFormat.SVG, ImageFormat.of("\uFEFF<?xml version=\"1.0\"?>\n<svg/>".getBytes(
                StandardCharsets.UTF_8)));
        assertEquals(ImageFormat.SVG, ImageFormat.of("  <svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(
                StandardCharsets.UTF_8)));
        assertNull(ImageFormat.of("<html><body/></html>".getBytes(StandardCharsets.UTF_8)));
        assertNull(ImageFormat.of(new byte[0]));
    }

    @Test
    void theMimeTypeComesFromTheContent() {
        assertEquals("image/jpeg", ImageFormat.mimeTypeOfBase64("/9j/4AAQSkZJRgABAQ", "image/png"));
        assertEquals("image/png", ImageFormat.mimeTypeOfBase64("iVBORw0KGgoAAAANSUhEUg", "image/jpeg"));
        assertEquals("image/webp", ImageFormat.mimeTypeOfBase64("UklGRiIAAABXRUJQVlA4IBYAAAAw", "image/png"));
        assertEquals("image/png", ImageFormat.mimeTypeOfBase64("QUJD", "image/png"), "unknown");
        assertEquals("image/png", ImageFormat.mimeTypeOfBase64("not base64!", "image/png"));
        assertEquals("application/octet-stream", ImageFormat.mimeTypeOf(new byte[3], "application/octet-stream"));
    }

    @Test
    void theNameDecidesOnlyWhatIsOfferedAndInAnyCase() {
        assertTrue(ImageFormat.importable("IMG_1234.HEIC"));
        assertTrue(ImageFormat.importable("logo.svg"));
        assertTrue(ImageFormat.importable("scan.TIFF"));
        assertFalse(ImageFormat.importable("notes.txt"));
        assertFalse(ImageFormat.importable("noextension"));
        assertTrue(ImageFormat.patterns().contains("*.heic"));
        assertTrue(ImageFormat.patterns().contains("*.HEIC"));
        assertTrue(ImageFormat.patterns().contains("*.avif"));
        assertTrue(ImageFormat.patterns().contains("*.JPEG"));
    }

    private static byte[] bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++)
            bytes[i] = (byte) values[i];
        return bytes;
    }

    /*  an "ftyp" box with a major brand, the minor version and two compatible brands  */
    private static byte[] ftyp(String major, String first, String second) {
        return ByteBuffer.allocate(28).putInt(24).put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put(major.getBytes(StandardCharsets.US_ASCII)).putInt(0)
                .put(first.getBytes(StandardCharsets.US_ASCII)).put(second.getBytes(StandardCharsets.US_ASCII))
                .putInt(0).array();
    }
}
