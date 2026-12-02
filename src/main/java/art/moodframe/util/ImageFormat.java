package art.moodframe.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The image formats MoodFrame takes in, recognized by the content of a file, not by its name.
 *
 * @since 2.1.7
 */
public enum ImageFormat {
    PNG("image/png", "png"),
    JPEG("image/jpeg", "jpg", "jpeg"),
    GIF("image/gif", "gif"),
    BMP("image/bmp", "bmp"),
    TIFF("image/tiff", "tif", "tiff"),
    WEBP("image/webp", "webp"),
    HEIC("image/heic", "heic", "heif"),
    AVIF("image/avif", "avif"),
    SVG("image/svg+xml", "svg");

    /** The names of the formats for the messages, in the order a user looks for them. */
    public static final String NAMES = "PNG, JPEG, HEIC, AVIF, WebP, SVG, GIF, TIFF, BMP";

    /*  The bytes read from the start of a file to recognize its format  */
    static final int HEAD = 4096;

    /*  The brands of an ISO base media file (HEIF) that carry an HEVC image or a still image of any codec  */
    private static final Set<String> HEIC_BRANDS = Set.of("heic", "heix", "heim", "heis", "hevc", "hevx", "hevm",
            "hevs", "mif1", "msf1");

    private final String mimeType;
    private final List<String> extensions;

    ImageFormat(String mimeType, String... extensions) {
        this.mimeType = mimeType;
        this.extensions = List.of(extensions);
    }

    /**
     * Gets the MIME type.
     *
     * @return e.g. {@code image/png}
     */
    public String mimeType() {
        return mimeType;
    }

    /**
     * Gets the file extensions in lowercase, the usual one first.
     *
     * @return e.g. {@code jpg, jpeg}
     */
    public List<String> extensions() {
        return extensions;
    }

    /**
     * Recognizes the format of the first bytes of an image.
     *
     * @param head the first bytes, best {@value #HEAD} or all of a smaller file
     * @return the format, null if it is none of these
     */
    public static ImageFormat of(byte[] head) {
        if (startsWith(head, 0, 0x89, 'P', 'N', 'G'))
            return PNG;
        if (startsWith(head, 0, 0xFF, 0xD8, 0xFF))
            return JPEG;
        if (startsWith(head, 0, 'G', 'I', 'F', '8'))
            return GIF;
        if (startsWith(head, 0, 'B', 'M'))
            return BMP;
        if (startsWith(head, 0, 'I', 'I', 0x2A, 0x00) || startsWith(head, 0, 'M', 'M', 0x00, 0x2A))
            return TIFF;
        if (startsWith(head, 0, 'R', 'I', 'F', 'F') && startsWith(head, 8, 'W', 'E', 'B', 'P'))
            return WEBP;
        if (startsWith(head, 4, 'f', 't', 'y', 'p'))
            return isoMedia(head);
        return svg(head) ? SVG : null;
    }

    /**
     * Recognizes the format of an image file by its first bytes.
     *
     * @param file the file
     * @return the format, null if it is none of these
     * @throws IOException if the file cannot be read
     */
    public static ImageFormat of(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            return of(input.readNBytes(HEAD));
        }
    }

    /**
     * Gets the MIME type of the first bytes of an image.
     *
     * @param head     the first bytes
     * @param fallback the type of an unknown format
     * @return the MIME type
     */
    public static String mimeTypeOf(byte[] head, String fallback) {
        ImageFormat format = head != null ? of(head) : null;
        return format != null ? format.mimeType : fallback;
    }

    /**
     * Gets the MIME type of an image in Base64, by its first bytes.
     *
     * @param base64   the image in Base64, without a data URI prefix
     * @param fallback the type of an unknown format or of no Base64
     * @return the MIME type
     */
    public static String mimeTypeOfBase64(String base64, String fallback) {
        if (base64 == null)
            return fallback;

        /*  64 characters are 48 bytes, enough for every signature but that of SVG  */
        String start = base64.substring(0, Math.min(base64.length(), 64) / 4 * 4);
        try {
            return mimeTypeOf(Base64.getDecoder().decode(start), fallback);
        }
        catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    /**
     * Tells if a file name has the extension of a format MoodFrame takes in, in any case; the content decides only
     * when it is imported.
     *
     * @param fileName the name of the file
     * @return true for e.g. {@code IMG_1234.HEIC}
     */
    public static boolean importable(String fileName) {
        if (fileName == null)
            return false;
        int dot = fileName.lastIndexOf('.');
        String extension = dot >= 0 ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        for (ImageFormat format : values()) {
            if (format.extensions.contains(extension))
                return true;
        }
        return false;
    }

    /**
     * Gets the patterns of a file chooser filter, in lower and upper case, as GTK filters case-sensitively.
     *
     * @return e.g. {@code *.png, *.PNG, *.jpg, *.JPG, ...}
     */
    public static List<String> patterns() {
        List<String> patterns = new ArrayList<>();
        for (ImageFormat format : values()) {
            for (String extension : format.extensions) {
                patterns.add("*." + extension);
                patterns.add("*." + extension.toUpperCase(Locale.ROOT));
            }
        }
        return patterns;
    }

    /*  The brands of the "ftyp" box: AVIF if one is an AV1 brand, else HEIC for an HEIF brand, else none  */
    private static ImageFormat isoMedia(byte[] head) {
        int size = (int) Math.min(number(head, 0), head.length);
        boolean heif = false;
        for (int offset = 8; offset + 4 <= size; offset += 4) {

            /*  the minor version at offset 12 is no brand  */
            if (offset == 12)
                continue;
            String brand = new String(head, offset, 4, StandardCharsets.US_ASCII);
            if (brand.equals("avif") || brand.equals("avis"))
                return AVIF;
            heif |= HEIC_BRANDS.contains(brand);
        }
        return heif ? HEIC : null;
    }

    /*  An XML text whose first element is an SVG: after a BOM and white space it starts with "<" and the head holds
        "<svg"  */
    private static boolean svg(byte[] head) {
        String text = new String(head, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF"))
            text = text.substring(1);
        return text.stripLeading().startsWith("<") && text.contains("<svg");
    }

    /*  The unsigned big-endian number of 4 bytes at an offset  */
    private static long number(byte[] bytes, int offset) {
        long value = 0;
        for (int i = 0; i < 4; i++)
            value = value << 8 | bytes[offset + i] & 0xFF;
        return value;
    }

    private static boolean startsWith(byte[] bytes, int offset, int... signature) {
        if (bytes.length < offset + signature.length)
            return false;
        for (int i = 0; i < signature.length; i++) {
            if ((bytes[offset + i] & 0xFF) != signature[i])
                return false;
        }
        return true;
    }
}
