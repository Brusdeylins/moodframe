package art.moodframe.util;

import art.moodframe.util.ImageImportException.Reason;
import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.jpeg.JpegDirectory;
import com.github.weisj.jsvg.SVGDocument;
import com.github.weisj.jsvg.parser.DocumentLimits;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.parser.resources.ResourcePolicy;
import com.github.weisj.jsvg.view.FloatSize;
import com.github.weisj.jsvg.view.ViewBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.spi.IIORegistry;
import javax.imageio.spi.ImageReaderSpi;
import javax.imageio.spi.ImageWriterSpi;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Takes in every image that comes into MoodFrame, exactly once: recognizes its format by the content and hands on a
 * PNG or JPEG standing upright. PNG and JPEG stay byte-identical unless their Exif orientation is not 1; everything
 * else becomes a PNG (alpha, or opaque from a lossless source, unless larger than 8 MB) or a JPEG 0.92. HEIC and AVIF
 * are decoded only by a codec of the operating system, a CMYK JPEG by the TwelveMonkeys reader, an SVG by JSVG.
 *
 * <p>A converted image is written into its own folder below {@code <tmp>/moodframe-import} with the base name of the
 * original, so a name suggested from it stays the same. Everything reads and writes files and may decode up to
 * {@value #MAX_PIXELS} pixels, so it runs off the JavaFX thread.</p>
 *
 * @since 2.1.7
 */
public final class ImageImport {

    private static final Logger logger = LoggerFactory.getLogger(ImageImport.class);

    /** The most pixels of an image taken in: a 61 MP camera image or an 8K image (8192 x 8192) fits. */
    public static final long MAX_PIXELS = 67_108_864L;

    /** The largest file taken in: 100 MB. */
    public static final long MAX_BYTES = 100L * 1024 * 1024;

    /*  An opaque image from a lossless source becomes a JPEG if its PNG is larger  */
    static final long PNG_LIMIT = 8L * 1024 * 1024;

    /*  The long edge of a rendered SVG, the quality of a written JPEG, the time a converter of the system may take  */
    static final int SVG_EDGE = 2048;
    static final float JPEG_QUALITY = 0.92f;
    static final Duration TIMEOUT = Duration.ofSeconds(30);

    /*  What libheif prints for an image it has no decoder for (libheif/error.cc): with decoder plugins, built without
        them, and before them (1.12: "Unsupported feature: Unsupported codec")  */
    private static final List<String> DECODER_MISSING = List.of(
            "No decoding plugin installed for this compression format",
            "Support for this compression format has not been built in",
            "Unsupported codec");

    /*  The folder of the converted images, one subfolder per image  */
    private static final Path FOLDER = Path.of(System.getProperty("java.io.tmpdir"), "moodframe-import");

    /*  Decodes an HEIC or AVIF of the Windows codecs into a PNG and writes its orientation; the paths come in the
        environment, never inside the script  */
    private static final String WINDOWS_SCRIPT = """
            $ErrorActionPreference = 'Stop'
            Add-Type -AssemblyName PresentationCore
            $in = [IO.File]::OpenRead($env:MOODFRAME_IMPORT_SOURCE)
            try {
                $decoder = [Windows.Media.Imaging.BitmapDecoder]::Create($in,
                    [Windows.Media.Imaging.BitmapCreateOptions]::PreservePixelFormat,
                    [Windows.Media.Imaging.BitmapCacheOption]::OnLoad)
                $frame = $decoder.Frames[0]
                $orientation = 1
                try {
                    $value = $frame.Metadata.GetQuery('System.Photo.Orientation')
                    if ($value) { $orientation = [int]$value }
                } catch { }
                $encoder = New-Object Windows.Media.Imaging.PngBitmapEncoder
                $encoder.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($frame))
                $out = [IO.File]::Create($env:MOODFRAME_IMPORT_TARGET)
                try { $encoder.Save($out) } finally { $out.Close() }
                [Console]::Out.WriteLine($orientation)
            } finally { $in.Close() }
            """;

    /** An image taken in. */
    public record Imported(Path file, int width, int height, ImageFormat source, boolean converted) {

        /**
         * Deletes a converted file with its folder, once nothing needs it any more; a file of the user stays.
         */
        public void discard() {
            if (converted)
                ImageImport.discard(file);
        }
    }

    /** Decodes an HEIC or AVIF into a PNG by a codec of the operating system. */
    interface Converter {

        /**
         * Converts an image into a PNG.
         *
         * @param source the HEIC or AVIF
         * @param format its format, {@link ImageFormat#HEIC} or {@link ImageFormat#AVIF}
         * @param png    the PNG to write, in a private folder
         * @return the Exif orientation the converter reports for the image, 1 for none; the PNG may carry its own
         * @throws IOException an {@link ImageImportException} with the reason if the conversion fails
         */
        int toPng(Path source, ImageFormat format, Path png) throws IOException;
    }

    /*  The converter of this system, found on first use; empty if it has none, null before  */
    private static Optional<Converter> converter;

    /*  TwelveMonkeys orders its JPEG reader and writer before those of the JDK, which would route every JPEG of the
        thumbnails and the encoders through them: the JDK ones go first again, the CMYK reader is picked explicitly  */
    static {
        IIORegistry registry = IIORegistry.getDefaultInstance();
        preferJdk(registry, ImageReaderSpi.class, "com.sun.imageio.plugins.jpeg.JPEGImageReaderSpi");
        preferJdk(registry, ImageWriterSpi.class, "com.sun.imageio.plugins.jpeg.JPEGImageWriterSpi");
    }

    private ImageImport() {
    }

    private static <T> void preferJdk(IIORegistry registry, Class<T> category, String jdkClass) {
        T jdk = null;
        T twelveMonkeys = null;
        for (Iterator<T> providers = registry.getServiceProviders(category, false); providers.hasNext(); ) {
            T provider = providers.next();
            String name = provider.getClass().getName();
            if (name.equals(jdkClass))
                jdk = provider;
            else if (name.startsWith("com.twelvemonkeys.imageio.plugins.jpeg."))
                twelveMonkeys = provider;
        }
        if (jdk != null && twelveMonkeys != null) {
            registry.unsetOrdering(category, twelveMonkeys, jdk);
            registry.setOrdering(category, jdk, twelveMonkeys);
        }
    }

    /**
     * Takes in an image file.
     *
     * @param source the file, of any name; the content decides
     * @return the image: the file itself for a PNG or JPEG named so and standing upright, else a converted file
     * @throws ImageImportException if it is no image MoodFrame reads, too large or unreadable
     */
    public static Imported normalize(Path source) throws IOException {
        String name = source.getFileName().toString();
        if (!Files.isRegularFile(source))
            throw new ImageImportException(Reason.UNREADABLE, name, new NoSuchFileException(source.toString()));
        if (Files.size(source) > MAX_BYTES)
            throw new ImageImportException(Reason.TOO_LARGE, name, null);
        byte[] head;
        try (InputStream input = Files.newInputStream(source)) {
            head = input.readNBytes(ImageFormat.HEAD);
        }
        ImageFormat format = ImageFormat.of(head);
        String extension = extensionOf(name);

        /*  Camera RAW (DNG, CR2, NEF) carries the TIFF signature, but only its preview would be read  */
        if (format == null || format == ImageFormat.TIFF && !format.extensions().contains(extension))
            throw new ImageImportException(Reason.UNSUPPORTED, name, null);
        try {
            return switch (format) {
                case PNG, JPEG -> photo(source, name, format);
                case HEIC, AVIF -> converted(source, name, format);
                case SVG -> store(svg(Files.readAllBytes(source), name), name, format, true);
                default -> decoded(source, name, format, format != ImageFormat.WEBP || lossless(head));
            };
        }
        catch (ImageImportException e) {
            throw e;
        }
        catch (IIOException | EOFException | RuntimeException e) {
            /*  The decoder fails, mostly on the content; UNREADABLE is never refused for good, see permanent()  */
            throw new ImageImportException(Reason.UNREADABLE, name, e);
        }
        catch (IOException e) {
            /*  Reading or writing failed, e.g. a full temp folder: a later try may pass  */
            throw new ImageImportException(Reason.UNREADABLE, name, e, false);
        }
    }

    /**
     * Takes in the pixels of the clipboard: a PNG, or a JPEG 0.92 if an opaque PNG would exceed 8 MB.
     *
     * @param pixels the image
     * @param name   the name of the file, without extension, e.g. {@code clipboard-1733050000000}
     * @return the converted image
     * @throws ImageImportException if it is too large or cannot be written
     */
    public static Imported normalize(BufferedImage pixels, String name) throws IOException {
        if ((long) pixels.getWidth() * pixels.getHeight() > MAX_PIXELS)
            throw new ImageImportException(Reason.TOO_LARGE, name, null);
        return store(pixels, name, ImageFormat.PNG, true);
    }

    /**
     * Takes in an SVG given as text, e.g. from the clipboard, rendered with its long edge at {@value #SVG_EDGE} px.
     *
     * @param markup the SVG
     * @param name   the name of the file, without extension
     * @return the converted image
     * @throws ImageImportException if it is no SVG, too large or cannot be rendered
     */
    public static Imported normalizeSvg(String markup, String name) throws IOException {
        byte[] bytes = markup.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES)
            throw new ImageImportException(Reason.TOO_LARGE, name, null);
        try {
            return store(svg(bytes, name), name, ImageFormat.SVG, true);
        }
        catch (ImageImportException e) {
            throw e;
        }
        catch (IOException | RuntimeException e) {
            throw new ImageImportException(Reason.UNREADABLE, name, e);
        }
    }

    /**
     * Decodes an image file of any format, upright and in RGB, e.g. for the analysis of its mood.
     *
     * @param source the file
     * @return the image
     * @throws ImageImportException if it is no image MoodFrame reads, too large or unreadable
     */
    public static BufferedImage decode(Path source) throws IOException {
        Imported imported = normalize(source);
        try {
            BufferedImage image = ImageIO.read(imported.file().toFile());
            if (image == null)
                throw new ImageImportException(Reason.UNREADABLE, source.getFileName().toString(), null);
            return image;
        }
        finally {
            imported.discard();
        }
    }

    /**
     * Tells by the header and the metadata alone, without decoding the pixels, whether {@link #normalize(Path)} hands
     * a file on as it is: a PNG or JPEG named after its format that stands upright and is no CMYK JPEG.
     *
     * @param file the file
     * @return true if taking it in leaves it as it is
     * @throws IOException if the file cannot be read
     */
    public static boolean isTakenIn(Path file) throws IOException {
        byte[] head;
        try (InputStream input = Files.newInputStream(file)) {
            head = input.readNBytes(ImageFormat.HEAD);
        }
        ImageFormat format = ImageFormat.of(head);
        return (format == ImageFormat.PNG || format == ImageFormat.JPEG)
                && format.extensions().contains(extensionOf(file.getFileName().toString())) && upright(metadata(file));
    }

    /**
     * Deletes a converted file with its folder, once nothing needs it any more; a file outside the folder of the
     * converted images stays, so a file of the user is never deleted.
     *
     * @param file the file, e.g. that of an {@link Imported} that was converted
     */
    public static void discard(Path file) {
        Path folder = file.toAbsolutePath().normalize().getParent();
        if (folder == null || !FOLDER.toAbsolutePath().normalize().equals(folder.getParent()))
            return;
        try {
            Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
        }
        catch (IOException e) {
            logger.debug("Failed to remove the imported image {}: {}", file, e.getMessage());
        }
    }

    /**
     * Removes the converted images of earlier runs that are older than a day.
     */
    public static void sweep() {
        if (!Files.isDirectory(FOLDER))
            return;
        Instant limit = Instant.now().minus(Duration.ofDays(1));
        try (Stream<Path> folders = Files.list(FOLDER)) {
            for (Path folder : folders.toList()) {
                if (Files.getLastModifiedTime(folder).toInstant().isBefore(limit))
                    deleteFolder(folder);
            }
        }
        catch (IOException e) {
            logger.warn("Failed to clean up the imported images in {}: {}", FOLDER, e.getMessage());
        }
    }

    /*  ===== the formats =====  */

    /*  A PNG or JPEG: itself if taken in already (isTakenIn), a copy if only the name is wrong, else decoded,
        turned upright and written again; a CMYK or YCCK JPEG goes through the TwelveMonkeys reader  */
    private static Imported photo(Path source, String name, ImageFormat format) throws IOException {
        ImageSize size = ImageSize.read(source);
        if (size == null)
            throw new ImageImportException(Reason.UNREADABLE, name, null);
        if ((long) size.width() * size.height() > MAX_PIXELS)
            throw new ImageImportException(Reason.TOO_LARGE, name, null);
        if (isTakenIn(source))
            return new Imported(source, size.width(), size.height(), format, false);
        Metadata metadata = metadata(source);
        if (upright(metadata)) {
            Path copy = target(name, format.extensions().get(0));
            Files.copy(source, copy);
            return new Imported(copy, size.width(), size.height(), format, true);
        }
        BufferedImage image = isCmyk(metadata) ? cmyk(source, name) : ImageIO.read(source.toFile());
        if (image == null)
            throw new ImageImportException(Reason.UNREADABLE, name, null);
        image = oriented(image, orientation(metadata));
        return format == ImageFormat.PNG ? write(image, name, "png", format) : write(rgb(image), name, "jpg", format);
    }

    /*  A CMYK or Adobe YCCK JPEG, converted to RGB by TwelveMonkeys with its embedded ICC profile  */
    private static BufferedImage cmyk(Path source, String name) throws IOException {
        for (Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg"); readers.hasNext(); ) {
            ImageReader reader = readers.next();
            if (!reader.getClass().getName().startsWith("com.twelvemonkeys.")) {
                reader.dispose();
                continue;
            }
            try (ImageInputStream input = ImageIO.createImageInputStream(source.toFile())) {
                reader.setInput(input, true, true);
                return reader.read(0);
            }
            finally {
                reader.dispose();
            }
        }
        throw new ImageImportException(Reason.UNREADABLE, name, new IOException("No reader for CMYK JPEG"), false);
    }

    /*  A GIF, BMP, TIFF or WebP: the first frame or page by its ImageIO reader, upright  */
    private static Imported decoded(Path source, String name, ImageFormat format, boolean lossless)
            throws IOException {
        BufferedImage image;
        try (ImageInputStream input = ImageIO.createImageInputStream(source.toFile())) {
            Iterator<ImageReader> readers = input != null ? ImageIO.getImageReaders(input) : null;
            if (readers == null || !readers.hasNext())
                throw new ImageImportException(Reason.UNREADABLE, name, null);
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, false, true);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS)
                    throw new ImageImportException(Reason.TOO_LARGE, name, null);
                image = reader.read(0);
            }
            finally {
                reader.dispose();
            }
        }
        return store(oriented(image, orientation(metadata(source))), name, format, lossless);
    }

    /*  A lossless WebP: a "VP8L" chunk, directly or after the "VP8X" header  */
    private static boolean lossless(byte[] head) {
        return new String(head, StandardCharsets.ISO_8859_1).indexOf("VP8L", 12) >= 0;
    }

    /*  An HEIC or AVIF, decoded by the converter of the system into a PNG, which then goes the way of every
        decoded image; the private folder of the conversion is always removed  */
    private static Imported converted(Path source, String name, ImageFormat format) throws IOException {
        Converter system = converter().orElseThrow(() -> new ImageImportException(Reason.CODEC_MISSING, name,
                null));
        Path folder = Files.createTempDirectory(folder(), "convert-");
        try {
            Path png = folder.resolve("converted.png");
            int reported = system.toPng(source, format, png);
            ImageSize size = ImageSize.read(png);
            if (size == null)
                throw new ImageImportException(Reason.UNREADABLE, name, null);
            if ((long) size.width() * size.height() > MAX_PIXELS)
                throw new ImageImportException(Reason.TOO_LARGE, name, null);
            BufferedImage image = ImageIO.read(png.toFile());
            if (image == null)
                throw new ImageImportException(Reason.UNREADABLE, name, null);
            return store(oriented(image, reported != 1 ? reported : orientation(metadata(png))), name, format, false);
        }
        finally {
            deleteFolder(folder);
        }
    }

    /*  An SVG, rendered with its long edge at 2048 px; no file or network is reached from it  */
    private static BufferedImage svg(byte[] bytes, String name) throws IOException {
        LoaderContext context = LoaderContext.builder().externalResourcePolicy(ResourcePolicy.DENY_EXTERNAL)
                .documentLimits(new DocumentLimits(DocumentLimits.DEFAULT_MAX_NESTING_DEPTH,
                        DocumentLimits.DEFAULT_MAX_USE_NESTING_DEPTH, 100_000)).build();
        SVGDocument document = new SVGLoader().load(new ByteArrayInputStream(bytes), null, context);
        if (document == null)
            throw new ImageImportException(Reason.UNREADABLE, name, null);

        /*  Scaled by the graphics, not by the view box, so an SVG without its own view box grows along  */
        FloatSize size = document.size();
        if (!(size.width > 0 && size.height > 0))
            throw new ImageImportException(Reason.UNREADABLE, name, null);
        double scale = SVG_EDGE / Math.max(size.width, size.height);
        BufferedImage image = new BufferedImage(Math.max(1, (int) Math.round(size.width * scale)),
                Math.max(1, (int) Math.round(size.height * scale)), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            graphics.scale(scale, scale);
            document.render((Component) null, graphics, new ViewBox(0, 0, size.width, size.height));
        }
        finally {
            graphics.dispose();
        }
        return image;
    }

    /*  ===== writing =====  */

    /*  A decoded image: PNG with alpha or from a lossless source unless an opaque one exceeds 8 MB, else JPEG  */
    private static Imported store(BufferedImage image, String name, ImageFormat source, boolean lossless)
            throws IOException {
        boolean alpha = hasAlpha(image);
        if (alpha || lossless) {
            Imported png = write(alpha ? argb(image) : rgb(image), name, "png", source);
            if (alpha || Files.size(png.file()) <= PNG_LIMIT)
                return png;
            png.discard();
        }
        return write(rgb(image), name, "jpg", source);
    }

    /*  Writes an image as PNG or JPEG 0.92 by the writers of the JDK into a folder of its own; ImageIO reports a full
        or unwritable folder as IIOException, rethrown as plain IOException so it does not count as damaged content  */
    private static Imported write(BufferedImage image, String name, String extension, ImageFormat source)
            throws IOException {
        Path file = target(name, extension);
        try {
            if (extension.equals("png")) {
                if (!ImageIO.write(image, "png", file.toFile()))
                    throw new IOException("No PNG writer");
            }
            else {
                ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
                try (ImageOutputStream output = ImageIO.createImageOutputStream(file.toFile())) {
                    writer.setOutput(output);
                    writer.write(null, new IIOImage(image, null, null), param);
                }
                finally {
                    writer.dispose();
                }
            }
        }
        catch (IIOException e) {
            throw new IOException(e.getMessage(), e);
        }
        return new Imported(file, image.getWidth(), image.getHeight(), source, true);
    }

    /*  A new file with the base name of the original in a private folder of its own, removed on exit at the latest  */
    private static Path target(String name, String extension) throws IOException {
        Path folder = Files.createTempDirectory(folder(), "import-");
        folder.toFile().deleteOnExit();
        String base = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
        Path file = folder.resolve((base.isBlank() ? "image" : base) + "." + extension);
        file.toFile().deleteOnExit();
        return file;
    }

    private static Path folder() throws IOException {
        return Files.createDirectories(FOLDER);
    }

    private static void deleteFolder(Path folder) {
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList())
                Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
        }
        catch (IOException e) {
            logger.debug("Failed to remove {}: {}", folder, e.getMessage());
        }
    }

    /*  ===== pixels =====  */

    /**
     * Tells whether an image is transparent: alpha counts only if a pixel is not fully opaque, a channel that is only
     * declared does not.
     *
     * @param image the image
     * @return true if a pixel is not fully opaque
     */
    public static boolean hasAlpha(BufferedImage image) {
        if (!image.getColorModel().hasAlpha())
            return false;
        int width = image.getWidth();
        int[] row = new int[width];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int pixel : row) {
                if (pixel >>> 24 != 0xFF)
                    return true;
            }
        }
        return false;
    }

    private static BufferedImage argb(BufferedImage image) {
        return as(image, BufferedImage.TYPE_INT_ARGB);
    }

    private static BufferedImage rgb(BufferedImage image) {
        return as(image, BufferedImage.TYPE_INT_RGB);
    }

    private static BufferedImage as(BufferedImage image, int type) {
        if (image.getType() == type)
            return image;
        BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(), type);
        Graphics2D graphics = converted.createGraphics();
        graphics.drawImage(image, 0, 0, null);
        graphics.dispose();
        return converted;
    }

    /**
     * Turns an image upright by its Exif orientation.
     *
     * @param image       the image as stored
     * @param orientation the Exif orientation, 1 to 8; 1 and any other value leave the image as it is
     * @return the image upright, width and height swapped for 5 to 8
     */
    static BufferedImage oriented(BufferedImage image, int orientation) {
        if (orientation < 2 || orientation > 8)
            return image;
        int width = image.getWidth();
        int height = image.getHeight();

        /*  (m00, m10, m01, m11, m02, m12) maps the stored pixels onto the upright image  */
        AffineTransform transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            default -> new AffineTransform(0, -1, 1, 0, 0, width);
        };
        boolean swap = orientation >= 5;
        BufferedImage upright = new BufferedImage(swap ? height : width, swap ? width : height,
                image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = upright.createGraphics();
        graphics.drawImage(image, transform, null);
        graphics.dispose();
        return upright;
    }

    /*  ===== metadata =====  */

    /*  The metadata of an image file, null if it cannot be read: then it counts as upright  */
    private static Metadata metadata(Path file) {
        try {
            return ImageMetadataReader.readMetadata(file.toFile());
        }
        catch (ImageProcessingException | IOException | RuntimeException e) {
            logger.debug("No metadata of {}: {}", file.getFileName(), e.getMessage());
            return null;
        }
    }

    /*  The Exif orientation of the first image, 1 without one  */
    private static int orientation(Metadata metadata) {
        if (metadata == null)
            return 1;
        for (ExifIFD0Directory directory : metadata.getDirectoriesOfType(ExifIFD0Directory.class)) {
            Integer orientation = directory.getInteger(ExifDirectoryBase.TAG_ORIENTATION);
            if (orientation != null && orientation >= 1 && orientation <= 8)
                return orientation;
        }
        return 1;
    }

    /*  A CMYK or Adobe YCCK JPEG: 4 components  */
    private static boolean isCmyk(Metadata metadata) {
        JpegDirectory jpeg = metadata != null ? metadata.getFirstDirectoryOfType(JpegDirectory.class) : null;
        return jpeg != null && Integer.valueOf(4).equals(jpeg.getInteger(JpegDirectory.TAG_NUMBER_OF_COMPONENTS));
    }

    /*  Upright as stored: Exif orientation 1 or none, and no CMYK JPEG, which needs decoding as well  */
    private static boolean upright(Metadata metadata) {
        return orientation(metadata) == 1 && !isCmyk(metadata);
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    /*  ===== the converter of the system =====  */

    /**
     * Names the system for the converter and for the message of a missing one.
     *
     * @return {@code mac}, {@code windows} or {@code linux}, the latter for every other Unix too
     */
    static String platform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("mac") ? "mac" : os.contains("win") ? "windows" : "linux";
    }

    /*  The converter of this system, looked up once  */
    static synchronized Optional<Converter> converter() {
        if (converter == null)
            converter = Optional.ofNullable(detect());
        return converter;
    }

    /*  For the tests: a fake converter, empty for a system without one, null to look up the real one again  */
    static synchronized void useConverter(Optional<Converter> fake) {
        converter = fake;
    }

    /*  macOS: sips, always there, for AVIF from macOS 13; Windows: the WIC codecs through PowerShell, if the
        HEIF/HEVC resp. AV1 extensions are installed; Linux: heif-dec of libheif in the PATH, or its old name
        heif-convert  */
    private static Converter detect() {
        switch (platform()) {
            case "mac" -> {
                Path sips = Path.of("/usr/bin/sips");
                if (!Files.isExecutable(sips))
                    return null;
                return (Path source, ImageFormat format, Path png) -> {
                    String version = System.getProperty("os.version", "");

                    /*  sips of macOS 11 and 12 knows no AVIF, so it does not even run  */
                    if (failure("mac", version, format, "") == Reason.CODEC_MISSING)
                        throw new ImageImportException(Reason.CODEC_MISSING, source.getFileName().toString(), null);
                    run(new ProcessBuilder(sips.toString(), "-s", "format", "png", source.toString(), "--out",
                            png.toString()), png, TIMEOUT, (String printed) -> failure("mac", version, format, printed),
                            source);
                    return 1;
                };
            }
            case "windows" -> {
                Path powershell = Programs.find("powershell");
                if (powershell == null)
                    return null;
                String script = Base64.getEncoder().encodeToString(WINDOWS_SCRIPT.getBytes(StandardCharsets.UTF_16LE));
                return (Path source, ImageFormat format, Path png) -> {
                    ProcessBuilder builder = new ProcessBuilder(powershell.toString(), "-NoProfile",
                            "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", script);
                    builder.environment().put("MOODFRAME_IMPORT_SOURCE", source.toString());
                    builder.environment().put("MOODFRAME_IMPORT_TARGET", png.toString());

                    String output = run(builder, png, TIMEOUT, (String printed) -> failure("windows", "", format,
                            printed), source).strip();
                    String last = output.substring(output.lastIndexOf('\n') + 1).strip();
                    return last.matches("[1-8]") ? Integer.parseInt(last) : 1;
                };
            }
            default -> {
                Path heifDec = Programs.find("heif-dec");
                Path decoder = heifDec != null ? heifDec : Programs.find("heif-convert");
                if (decoder == null)
                    return null;
                return (Path source, ImageFormat format, Path png) -> {
                    run(new ProcessBuilder(decoder.toString(), source.toString(), png.toString()), png, TIMEOUT,
                            (String printed) -> failure("linux", "", format, printed), source);
                    return 1;
                };
            }
        }
    }

    /**
     * Tells why the converter of a system fails on an HEIC or AVIF, so a missing decoder asks for its installation
     * and only a damaged file counts as unreadable. sips reads AVIF from macOS 13 on (an older JDK names Big Sur
     * {@code 10.16}); libheif names a missing decoder in what heif-dec prints; on Windows every failing WIC decoder
     * counts as a missing codec.
     *
     * @param platform  {@code mac}, {@code windows} or {@code linux}, see {@link #platform()}
     * @param osVersion the version of the system, {@code os.version}; only macOS needs it
     * @param format    {@link ImageFormat#HEIC} or {@link ImageFormat#AVIF}
     * @param output    what the converter printed, empty before it ran
     * @return {@link Reason#CODEC_MISSING} for a missing decoder, else {@link Reason#UNREADABLE}
     */
    static Reason failure(String platform, String osVersion, ImageFormat format, String output) {
        return switch (platform) {
            case "mac" -> {
                String major = osVersion.strip().split("\\.")[0];
                yield format == ImageFormat.AVIF && major.matches("\\d{1,3}") && Integer.parseInt(major) < 13
                        ? Reason.CODEC_MISSING : Reason.UNREADABLE;
            }
            case "windows" -> Reason.CODEC_MISSING;
            default -> DECODER_MISSING.stream().anyMatch(output::contains) ? Reason.CODEC_MISSING : Reason.UNREADABLE;
        };
    }

    /**
     * Runs a converter program without a shell, at most for the timeout, its output into a log next to its result.
     *
     * @param builder the program with its arguments
     * @param output  the file it writes
     * @param timeout the longest time it may take
     * @param failure the reason of a failing conversion, by what the program printed
     * @param source  the image, for the message
     * @return what the program printed
     * @throws IOException an {@link ImageImportException}: on a timeout {@link Reason#UNREADABLE}, not permanent, on
     *                     an exit code other than 0 or without the output the failure
     */
    static String run(ProcessBuilder builder, Path output, Duration timeout, Function<String, Reason> failure,
                      Path source) throws IOException {
        String name = source.getFileName().toString();
        Path log = output.resolveSibling(output.getFileName() + ".log");
        builder.redirectErrorStream(true).redirectOutput(log.toFile());
        Process process = builder.start();
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                throw new ImageImportException(Reason.UNREADABLE, name, new IOException("The converter "
                        + builder.command().get(0) + " took longer than " + timeout.toSeconds() + " s"), false);
            }
            String printed = new String(Files.readAllBytes(log), Charset.defaultCharset());
            if (process.exitValue() != 0 || !Files.isRegularFile(output) || Files.size(output) == 0)
                throw new ImageImportException(failure.apply(printed), name, new IOException("The converter "
                        + builder.command().get(0) + " failed with exit code " + process.exitValue() + ": "
                        + printed.strip()));
            return printed;
        }
        catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while converting " + name);
        }
        finally {
            try {
                Files.deleteIfExists(log);
            }
            catch (IOException e) {
                logger.debug("Failed to remove {}: {}", log, e.getMessage());
            }
        }
    }

    /*  Lists the converted folders, for the tests  */
    static List<Path> folders() throws IOException {
        if (!Files.isDirectory(FOLDER))
            return List.of();
        try (Stream<Path> folders = Files.list(FOLDER)) {
            return new ArrayList<>(folders.toList());
        }
    }
}
