package art.moodframe.util;

import com.twelvemonkeys.imageio.color.ColorSpaces;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Transparency;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Image files for the tests of the image import, built in code: a JPEG with an Exif orientation, a real CMYK JPEG
 * and the WebP images of the Google WebP FAQ.
 */
public final class TestImages {

    /** A lossless 1×1 WebP of the Google WebP FAQ (https://developers.google.com/speed/webp/faq), in Base64. */
    public static final String WEBP_LOSSLESS = "UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==";

    /** An Exif block in big-endian order with the orientation 6, rotate 90° clockwise. */
    static final byte[] EXIF_ROTATED = HexFormat.of().parseHex("4D4D002A00000008000101120003000000010006000000000000");

    private TestImages() {
    }

    /**
     * Writes a JPEG whose pixels are stored lying, with the Exif orientation 6, in an APP1 segment after the APP0.
     *
     * @param file   the file
     * @param width  the stored width, the height upright
     * @param height the stored height, the width upright
     * @return the file
     * @throws IOException if it cannot be written
     */
    public static Path rotatedJpeg(Path file, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++)
            for (int y = 0; y < height; y++)
                image.setRGB(x, y, x * 3 << 16 | y * 5 << 8 | 0x40);
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", plain);
        byte[] jpeg = plain.toByteArray();
        int app0 = 4 + ((jpeg[4] & 0xFF) << 8 | jpeg[5] & 0xFF);
        ByteBuffer app1 = ByteBuffer.allocate(4 + 6 + EXIF_ROTATED.length).put((byte) 0xFF).put((byte) 0xE1)
                .putShort((short) (2 + 6 + EXIF_ROTATED.length)).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
                .put(EXIF_ROTATED);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(Arrays.copyOfRange(jpeg, 0, app0));
        out.writeBytes(app1.array());
        out.writeBytes(Arrays.copyOfRange(jpeg, app0, jpeg.length));
        return Files.write(file, out.toByteArray());
    }

    /**
     * Writes a real CMYK JPEG of pure cyan, 16 × 16, by the TwelveMonkeys writer from a CMYK raster.
     *
     * @param file the file
     * @return the file
     * @throws IOException if it cannot be written
     */
    public static Path cmykJpeg(Path file) throws IOException {
        ComponentColorModel model = new ComponentColorModel(ColorSpaces.getColorSpace(ColorSpaces.CS_GENERIC_CMYK),
                false, false, Transparency.OPAQUE, DataBuffer.TYPE_BYTE);
        WritableRaster raster = model.createCompatibleWritableRaster(16, 16);
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++)
                raster.setPixel(x, y, new int[] { 255, 0, 0, 0 });
        ImageWriter writer = twelveMonkeysJpegWriter();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(file.toFile())) {
            writer.setOutput(output);
            writer.write(null, new IIOImage(new BufferedImage(model, raster, false, null), null, null),
                    writer.getDefaultWriteParam());
        }
        finally {
            writer.dispose();
        }
        return file;
    }

    /**
     * Writes a damaged WebP: the lossless one cut off in its image data, so its reader fails with an EOFException.
     *
     * @param file the file
     * @return the file
     * @throws IOException if it cannot be written
     */
    public static Path damagedWebp(Path file) throws IOException {
        return Files.write(file, Arrays.copyOf(Base64.getDecoder().decode(WEBP_LOSSLESS), 26));
    }

    /**
     * Finds the JPEG writer of TwelveMonkeys, which the image import puts after the one of the JDK.
     *
     * @return the writer
     */
    static ImageWriter twelveMonkeysJpegWriter() {
        for (Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg"); writers.hasNext(); ) {
            ImageWriter writer = writers.next();
            if (writer.getClass().getName().startsWith("com.twelvemonkeys."))
                return writer;
        }
        throw new IllegalStateException("no TwelveMonkeys JPEG writer");
    }

    /**
     * Lists the converted files below {@code <tmp>/moodframe-import}, to tell which ones an import left behind.
     *
     * @return the files, empty without the folder
     * @throws IOException if the folder cannot be read, e.g. while a file goes
     */
    public static Set<Path> importedFiles() throws IOException {
        Path folder = Path.of(System.getProperty("java.io.tmpdir"), "moodframe-import");
        if (!Files.isDirectory(folder))
            return Set.of();
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).collect(Collectors.toSet());
        }
    }
}
