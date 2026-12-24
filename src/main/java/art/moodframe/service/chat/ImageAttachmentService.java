package art.moodframe.service.chat;

import art.moodframe.model.AttachedImage;
import art.moodframe.net.IoExecutor;
import art.moodframe.util.ImageImport;
import art.moodframe.util.ImageSize;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import java.util.Iterator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Service for handling image attachment operations including file validation,
 * Base64 encoding, and image processing for BFL FLUX API compatibility.
 * 
 * @since 1.0.0
 */
public class ImageAttachmentService {
    
    private static final Logger logger = LoggerFactory.getLogger(ImageAttachmentService.class);
    
    /** The file size limit without another one given: 10 MB, that of BFL. */
    public static final long DEFAULT_MAX_FILE_SIZE = 10L * 1024 * 1024;

    /*  FLUX 3 rejects reference images above 16 megapixels (HTTP 400), larger ones are scaled down  */
    static final long MAX_PIXELS = 16_000_000L;

    /**
     * Creates an AttachedImage from a file within the default size limit, see {@link #createAttachment(File, long)}.
     *
     * @param file the image file to attach
     * @return the AttachedImage instance with metadata
     * @throws IOException if file processing fails
     * @throws IllegalArgumentException if file is invalid
     */
    public AttachedImage createAttachment(File file) throws IOException, IllegalArgumentException {
        return createAttachment(file, DEFAULT_MAX_FILE_SIZE);
    }

    /**
     * Creates an AttachedImage from a file of any format MoodFrame reads, taken in by {@link ImageImport}.
     * This method performs synchronous operations and should be called from a background thread.
     *
     * @param file        the image file to attach
     * @param maxFileSize the file size limit of the provider in bytes; a larger image is attached as a JPEG copy
     * @return the AttachedImage instance with metadata
     * @throws IOException if file processing fails, an {@link art.moodframe.util.ImageImportException} if the file is
     *                     no image MoodFrame reads, too large or unreadable
     * @throws IllegalArgumentException if file is invalid
     */
    public AttachedImage createAttachment(File file, long maxFileSize) throws IOException, IllegalArgumentException {
        if (file == null || !file.exists()) {
            throw new IllegalArgumentException("File does not exist");
        }
        
        if (!file.isFile()) {
            throw new IllegalArgumentException("Path is not a file");
        }

        /*  Every format becomes a PNG or JPEG standing upright; too large (e.g. a 4K PNG) or too many pixels for the
            provider: a JPEG copy within its limits  */
        ImageImport.Imported imported = ImageImport.normalize(file.toPath());
        try {
            AttachedImage attachment = withinLimit(imported.file().toFile(),
                    new ImageSize(imported.width(), imported.height()), maxFileSize);
            attachment.setOriginFile(file);
            attachment.setTemporary(imported.converted());
            return attachment;
        }
        catch (IOException | RuntimeException e) {
            imported.discard();
            throw e;
        }
    }

    /*  An attachment of an image as imported: the image itself, or a copy if it exceeds the limits  */
    private AttachedImage withinLimit(File source, ImageSize sourceSize, long maxFileSize) throws IOException {
        File attached = source;
        ImageSize size = sourceSize;
        if (source.length() > maxFileSize || (long) size.width() * size.height() > MAX_PIXELS) {
            attached = shrinkToLimit(source, maxFileSize);
            size = ImageSize.read(attached.toPath());
            if (size == null)
                throw new IOException("Failed to read the size of " + attached.getName());
        }
        AttachedImage attachment = new AttachedImage(attached);
        attachment.setSourceFile(source);
        attachment.setMaxFileSize(maxFileSize);
        attachment.setWidth(size.width());
        attachment.setHeight(size.height());
        return attachment;
    }

    /*  Tells if an image has transparent pixels; only a PNG with an alpha channel is decoded for it  */
    private static boolean isTransparent(File file) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(file)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext())
                return false;
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                return reader.getFormatName().equalsIgnoreCase("png")
                        && reader.getImageTypes(0).next().getColorModel().hasAlpha()
                        && ImageImport.hasAlpha(reader.read(0));
            }
            finally {
                reader.dispose();
            }
        }
    }

    /**
     * Tells whether an attachment has to be made anew for another file size limit: its file is too large for it, or
     * a copy made for another limit.
     *
     * @param attachment  the attachment
     * @param maxFileSize the file size limit of the provider in bytes
     * @return whether {@link #refitAsync} is needed
     * @since 2.1.12
     */
    public boolean needsRefit(AttachedImage attachment, long maxFileSize) {
        return attachment.getMaxFileSize() != maxFileSize && (attachment.getFileSizeBytes() > maxFileSize
                || !attachment.getImageFile().equals(attachment.getSourceFile()));
    }

    /**
     * Makes an attachment anew for the file size limit of another provider, always of the image as imported, so
     * switching back and forth loses no quality. The given attachment stays as it is.
     *
     * @param attachment  the attachment
     * @param maxFileSize the file size limit of the provider in bytes
     * @return resolves to the encoded attachment of the same image within the limit
     * @since 2.1.12
     */
    public CompletableFuture<AttachedImage> refitAsync(AttachedImage attachment, long maxFileSize) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                File source = attachment.getSourceFile();
                ImageSize size = ImageSize.read(source.toPath());
                if (size == null)
                    throw new IOException("Failed to read the size of " + source.getName());
                AttachedImage fitted = withinLimit(source, size, maxFileSize);
                fitted.setOriginFile(attachment.getOriginFile());
                fitted.setTemporary(attachment.isTemporary());
                fitted.setTransparent(attachment.isTransparent());
                encodeToBase64(fitted);
                return fitted;
            }
            catch (IOException e) {
                throw new CompletionException(e);
            }
        }, IoExecutor.get());
    }

    /**
     * Deletes the image of an attachment as imported once nothing needs it any more, if MoodFrame wrote it (converted
     * or pasted, see {@link AttachedImage#isTemporary()}); a file of the user stays. Reads the disk, so it runs off
     * the JavaFX thread.
     *
     * @param attachment the attachment let go
     */
    public void discard(AttachedImage attachment) {
        if (attachment.isTemporary())
            ImageImport.discard(attachment.getSourceFile().toPath());
    }

    /**
     * Writes a JPEG copy of an image that exceeds the size or pixel limit, scaled to at most 16 megapixels and
     * further down only if the JPEG is still too large.
     *
     * @param file        the image file
     * @param maxFileSize the file size limit in bytes
     * @return a temporary JPEG file within the size limit
     * @throws IOException if the image cannot be read or written
     * @since 1.9.3
     */
    File shrinkToLimit(File file, long maxFileSize) throws IOException {
        BufferedImage source = ImageIO.read(file);
        if (source == null)
            throw new IllegalArgumentException("Cannot read image file - invalid or corrupted");

        /*  An image with transparent pixels (a cut out) stays a PNG with its transparency, every other one (also an
            opaque RGBA PNG) becomes a JPEG on white  */
        boolean alpha = ImageImport.hasAlpha(source);
        String format = alpha ? "png" : "jpg";
        double scale = Math.min(1.0, Math.sqrt((double) MAX_PIXELS / ((long) source.getWidth() * source.getHeight())));
        for (int attempt = 0; attempt < 5; attempt++) {
            int width  = Math.max(1, (int) Math.floor(source.getWidth() * scale));
            int height = Math.max(1, (int) Math.floor(source.getHeight() * scale));
            BufferedImage rgb = new BufferedImage(width, height,
                    alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = rgb.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            if (!alpha) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, width, height);
            }
            graphics.drawImage(source, 0, 0, width, height, null);
            graphics.dispose();

            File target = File.createTempFile("attachment-", "." + format);
            target.deleteOnExit();
            ImageWriter writer = ImageIO.getImageWritersByFormatName(format).next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (!alpha) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.92f);
            }
            try (ImageOutputStream output = ImageIO.createImageOutputStream(target)) {
                writer.setOutput(output);
                writer.write(null, new IIOImage(rgb, null, null), param);
            }
            finally {
                writer.dispose();
            }

            if (target.length() <= maxFileSize) {
                logger.info("Attachment {} ({} bytes) re-encoded as {} {}x{} ({} bytes)",
                        file.getName(), file.length(), format, width, height, target.length());
                return target;
            }
            scale *= Math.sqrt((double) maxFileSize / target.length()) * 0.9;
            target.delete();
        }
        throw new IllegalArgumentException(String.format("File size %.1f MB exceeds maximum allowed size of %d MB",
                file.length() / (1024.0 * 1024.0), maxFileSize / (1024 * 1024)));
    }

    /**
     * Encodes an AttachedImage to Base64 format for API transmission.
     * This is a potentially expensive operation that should be performed on a background thread.
     * 
     * @param attachment the attachment to encode
     * @throws IOException if encoding fails
     */
    public void encodeToBase64(AttachedImage attachment) throws IOException {
        if (attachment == null || attachment.getImageFile() == null) {
            throw new IllegalArgumentException("Invalid attachment");
        }
        
        File file = attachment.getImageFile();
        if (!file.exists()) {
            throw new IOException("Image file no longer exists: " + file.getAbsolutePath());
        }
        
        try {
            // Read file as bytes and encode to Base64
            byte[] fileBytes = Files.readAllBytes(file.toPath());
            String base64Data = Base64.getEncoder().encodeToString(fileBytes);
            
            attachment.setBase64Data(base64Data);
            
            
        } catch (IOException e) {
            throw new IOException("Failed to encode image to Base64: " + e.getMessage(), e);
        }
    }
    
    /**
     * Creates an AttachedImage asynchronously with Base64 encoding.
     * This method returns a CompletableFuture for non-blocking operation.
     * 
     * @param file        the image file to process
     * @param maxFileSize the file size limit of the provider in bytes
     * @return CompletableFuture that resolves to the processed AttachedImage
     */
    public CompletableFuture<AttachedImage> createAttachmentAsync(File file, long maxFileSize) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                AttachedImage attachment = createAttachment(file, maxFileSize);
                encodeToBase64(attachment);
                attachment.setTransparent(isTransparent(attachment.getImageFile()));
                return attachment;
            } catch (Exception e) {
                logger.error("Failed to create attachment for {}", file.getName(), e);
                throw new RuntimeException(e);
            }
        }, IoExecutor.get());
    }
    
    /**
     * Convenience method for attaching an image file (for drag and drop).
     * Combines createAttachment and encodeToBase64 in one synchronous call.
     * 
     * @param file        the image file to attach
     * @param maxFileSize the file size limit of the provider in bytes
     * @return the processed AttachedImage with Base64 data
     * @throws IOException if processing fails
     */
    public AttachedImage attachImage(File file, long maxFileSize) throws IOException {
        AttachedImage attachment = createAttachment(file, maxFileSize);
        encodeToBase64(attachment);
        return attachment;
    }
}