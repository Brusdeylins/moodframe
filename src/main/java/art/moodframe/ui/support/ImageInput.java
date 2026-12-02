package art.moodframe.ui.support;

import art.moodframe.util.I18nManager;
import art.moodframe.util.ImageFormat;
import art.moodframe.util.ImageImport;
import art.moodframe.util.ImageImportException;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.stage.FileChooser;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * The one place where the views take an image from the user: the file chooser, a drop and the clipboard. A view checks
 * only the name of a file; its content decides when a service takes it in through {@link ImageImport}.
 *
 * @since 2.1.7
 */
public final class ImageInput {

    /** What the clipboard holds of an image. */
    public sealed interface Clip permits Clip.OfFile, Clip.OfPixels, Clip.OfSvg {

        /**
         * A copied file, e.g. from the Finder or the Explorer.
         *
         * @param file the file
         */
        record OfFile(File file) implements Clip {
        }

        /**
         * The pixels of an image, e.g. copied in a browser.
         *
         * @param image the image
         */
        record OfPixels(Image image) implements Clip {
        }

        /**
         * An SVG as text, e.g. copied in a drawing program.
         *
         * @param markup the SVG
         */
        record OfSvg(String markup) implements Clip {
        }
    }

    /**
     * An image pasted as a file.
     *
     * @param file      the file
     * @param temporary true if MoodFrame wrote it for the paste (pixels, SVG), false for a copied file of the user,
     *                  which is never deleted
     */
    public record Pasted(Path file, boolean temporary) {

        /**
         * Deletes the file once nothing needs it any more, if MoodFrame wrote it; reads the disk, so off the JavaFX
         * thread.
         */
        public void discard() {
            if (temporary)
                ImageImport.discard(file);
        }
    }

    /*  The data format drawing programs put an SVG on the clipboard under  */
    private static final DataFormat SVG = DataFormat.lookupMimeType("image/svg+xml") != null
            ? DataFormat.lookupMimeType("image/svg+xml") : new DataFormat("image/svg+xml");

    private ImageInput() {
    }

    /**
     * Creates the file chooser of an image, with one filter of all formats in lower and upper case.
     *
     * @return the chooser
     */
    public static FileChooser chooser() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18nManager.getText("filechooser.image.title"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                I18nManager.getText("filechooser.image.filter"), ImageFormat.patterns()));
        return chooser;
    }

    /**
     * Gets the image file of a drag by its name only, so it is cheap enough for every drag event.
     *
     * @param board the content of the drag
     * @return the first file if its name is that of an image, else null
     */
    public static File dropped(Dragboard board) {
        if (!board.hasFiles() || board.getFiles().isEmpty())
            return null;
        File file = board.getFiles().get(0);
        return ImageFormat.importable(file.getName()) ? file : null;
    }

    /**
     * Tells if the clipboard holds an image: an image file, the pixels of an image or an SVG, as its data format or as
     * text. Reads the text only if nothing else tells, see {@link #needsText}.
     *
     * @param clipboard the clipboard
     * @return true if pasting would find an image
     */
    public static boolean holdsImage(Clipboard clipboard) {
        if (clipboard.hasFiles())
            return !clipboard.getFiles().isEmpty() && ImageFormat.importable(clipboard.getFiles().get(0).getName());
        return clipboard.hasImage() || clipboard.hasContent(SVG)
                || clipboard.hasString() && isSvg(clipboard.getString());
    }

    /**
     * Tells cheaply if only the text of the clipboard could tell whether it holds an image, so a timer leaves
     * {@link #holdsImage} to a user action instead of reading the text again and again.
     *
     * @param clipboard the clipboard
     * @return true if it holds text and nothing else of an image
     */
    public static boolean needsText(Clipboard clipboard) {
        return !clipboard.hasFiles() && !clipboard.hasImage() && !clipboard.hasContent(SVG) && clipboard.hasString();
    }

    /**
     * Gets the image of the clipboard: a file list first, as the Finder puts the icon of a copied file next to it,
     * then the pixels, then an SVG, as its data format or as text.
     *
     * @param clipboard the clipboard
     * @return the image, null for none
     */
    public static Clip clip(Clipboard clipboard) {
        if (clipboard.hasFiles())
            return clipboard.getFiles().isEmpty() ? null : new Clip.OfFile(clipboard.getFiles().get(0));
        Image image = clipboard.hasImage() ? clipboard.getImage() : null;
        if (image != null && image.getPixelReader() != null)
            return new Clip.OfPixels(image);
        String svg = text(clipboard.getContent(SVG));
        if (svg == null && clipboard.hasString())
            svg = clipboard.getString();
        return svg != null && isSvg(svg) ? new Clip.OfSvg(svg) : null;
    }

    /**
     * Pastes the image of the clipboard as a file: a copied file as it is, pixels and an SVG taken in on the disk
     * worker as a temporary {@code clipboard-<millis>.png} (or {@code .jpg}). Called on the JavaFX thread, which reads
     * the pixels at once.
     *
     * @param clipboard the clipboard
     * @return completes on the JavaFX thread with the file, null if the clipboard holds no image; fails with an
     *         {@link ImageImportException} if it cannot be taken in
     */
    public static CompletableFuture<Pasted> paste(Clipboard clipboard) {
        String name = "clipboard-" + System.currentTimeMillis();
        CompletableFuture<Pasted> taken = switch (clip(clipboard)) {
            case Clip.OfFile file -> CompletableFuture.completedFuture(new Pasted(file.file().toPath(), false));
            case Clip.OfPixels pixels -> {
                Image image = pixels.image();
                int width = (int) image.getWidth();
                int height = (int) image.getHeight();
                int[] argb = new int[width * height];
                image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argb, 0,
                        width);
                yield CompletableFuture.supplyAsync(() -> {
                    BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                    buffered.setRGB(0, 0, width, height, argb, 0, width);
                    try {
                        return new Pasted(ImageImport.normalize(buffered, name).file(), true);
                    }
                    catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }, DiskWorker.get());
            }
            case Clip.OfSvg svg -> CompletableFuture.supplyAsync(() -> {
                try {
                    return new Pasted(ImageImport.normalizeSvg(svg.markup(), name).file(), true);
                }
                catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, DiskWorker.get());
            case null -> CompletableFuture.completedFuture(null);
        };
        CompletableFuture<Pasted> pasted = new CompletableFuture<>();
        taken.whenComplete((Pasted file, Throwable failure) -> Platform.runLater(() -> {
            if (failure != null)
                pasted.completeExceptionally(failure);
            else
                pasted.complete(file);
        }));
        return pasted;
    }

    /**
     * Gets the message of a failure to take in an image for the user: that of the {@link ImageImportException} in the
     * language of the user interface, else that of the innermost cause.
     *
     * @param failure the failure, e.g. a {@link java.util.concurrent.CompletionException}
     * @return the message
     */
    public static String message(Throwable failure) {
        Throwable cause = failure;
        while (!(cause instanceof ImageImportException) && cause.getCause() != null)
            cause = cause.getCause();
        return cause.getLocalizedMessage();
    }

    /*  An SVG as text: starts with its element or an XML declaration and holds the element  */
    private static boolean isSvg(String text) {
        String start = text.stripLeading();
        return (start.startsWith("<svg") || start.startsWith("<?xml")) && start.contains("<svg");
    }

    /*  An SVG data format may come as text or as bytes  */
    private static String text(Object content) {
        return switch (content) {
            case String text -> text;
            case byte[] bytes -> new String(bytes, StandardCharsets.UTF_8);
            case ByteBuffer buffer -> StandardCharsets.UTF_8.decode(buffer.duplicate()).toString();
            case null, default -> null;
        };
    }
}
