package art.moodframe.ui.controller;

import art.moodframe.config.ApplicationConfig;
import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.model.EntryGroup;
import art.moodframe.model.GeneratedImage;
import art.moodframe.service.chat.ChatLibrary;
import art.moodframe.service.generation.EntryActions;
import art.moodframe.ui.entry.ImagePreviewOverlay;
import art.moodframe.ui.support.DiskWorker;
import javafx.scene.layout.StackPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The full view of the chat view ({@link ChatViewController}): the images of an entry in the
 * {@link ImagePreviewOverlay}, with the steps to the previous and the next entry that has an image to show, or the
 * images of the images view as a gallery.
 */
final class EntryFullView {

    private static final Logger logger = LoggerFactory.getLogger(EntryFullView.class);

    /** What the full view needs from the chat view: the shown entries and where their images go. */
    interface Host {

        /** The open chat, null for none. */
        Chat chat();

        /** The open group, null for none. */
        EntryGroup group();

        /** The entries the chat view shows, null for none. */
        List<ChatEntry> shownEntries();

        /** The file of an image, in the trash for a chat there. */
        String imagePath(GeneratedImage image, boolean isChatDeleted);

        /** Starts a new prompt from the file of an image. */
        void edit(String path);

        /** Copies the file of an image into the Downloads folder. */
        void download(String path);

        /** Shows a status message. */
        void status(String message);

        /** Whether "Cut out" and "Upscale" can order, which needs a key of Google Gemini; a host without: never. */
        default boolean takesImageActions() {
            return false;
        }

        /**
         * Orders "Cut out" or "Upscale" of an image as a new entry in the chat of its entry.
         *
         * @param entry  the entry of the image
         * @param kind   the action
         * @param target the resolution of "Upscale", null for "Cut out"
         * @param path   the file of the image
         */
        default void imageAction(ChatEntry entry, EntryAction.Kind kind, String target, String path) {
        }

        /**
         * Whether an image is really transparent, which disables "Cut out" for it; reads the disk, off the JavaFX
         * thread. A host without thumbnails: never.
         *
         * @param path the file of the image
         * @return true for an image with a pixel that is not fully opaque
         */
        default boolean isTransparent(String path) {
            return false;
        }
    }

    private final Host host;
    private ImagePreviewOverlay overlay;

    /*  The entry whose images the full view shows, for the steps to its neighbors  */
    private ChatEntry shownEntry;

    /*  The entry of each image of the gallery, by its file; null while the full view shows an entry  */
    private Map<String, ChatEntry> galleryEntries;

    /*  Whether an image is really transparent, by its file, once read  */
    private final Map<String, Boolean> transparency = new ConcurrentHashMap<>();

    /**
     * Creates the full view on the host pane of the window, hidden.
     *
     * @param config      tells whether the frame of the full view turns
     * @param overlayHost the pane the full view covers
     * @param host        the chat view
     */
    EntryFullView(ApplicationConfig config, StackPane overlayHost, Host host) {
        this.host = host;
        try {
            overlay = new ImagePreviewOverlay(config);

            // Add overlay to the main stack pane (covers entire window except header)
            overlayHost.getChildren().add(overlay);
            overlay.setOnCloseRequested((nothing) -> overlay.setVisible(false));

            // Set up chat navigation callbacks
            overlay.setOnPrevChatRequested(() -> showNeighbor(-1));
            overlay.setOnNextChatRequested(() -> showNeighbor(1));
            overlay.setOnEditThisRequested(host::edit);
            overlay.setOnDownloadRequested(host::download);
            overlay.setOnCutOutRequested((String path) -> imageAction(EntryAction.Kind.CUT_OUT, null, path));
            overlay.setOnUpscaleRequested((String path, String target) ->
                    imageAction(EntryAction.Kind.UPSCALE, target, path));

            // Forward overlay status messages (e.g. download feedback) to the footer
            overlay.setOnStatusMessage(host::status);
        } catch (Exception e) {
            logger.error("Failed to setup image preview overlay", e);
        }
    }

    /** Whether the full view shows. */
    boolean isShowing() {
        return overlay != null && overlay.isVisible();
    }

    /** Closes the full view, if open, and stops and disposes a video it plays. */
    void close() {
        if (isShowing())
            overlay.closeOverlay();
    }

    /** Closes the full view, a video included, and stops it listening to the language, once the window closes. */
    void dispose() {
        if (overlay != null)
            overlay.dispose();
    }

    /**
     * Pages through images of the images view, each with its line and with "Cut out" and "Upscale" into the chat of
     * its entry.
     *
     * @param paths    the files of the images
     * @param captions the line of each image
     * @param entries  the entry of each image
     * @param start    the index of the image to start with
     */
    void showGallery(List<String> paths, List<String> captions, List<ChatEntry> entries, int start) {
        if (overlay == null)
            return;
        shownEntry = null;
        Map<String, ChatEntry> byPath = new HashMap<>();
        for (int i = 0; i < paths.size(); i++)
            byPath.put(paths.get(i), entries.get(i));
        galleryEntries = byPath;
        offerImageActions();
        overlay.setCutOutDone((String path) -> alreadyCutOut(byPath.get(path), path));
        overlay.showGallery(paths, captions, start);
    }

    /*  "Cut out" and "Upscale" make a new entry in the chat of the entry, not in one in the trash  */
    private void offerImageActions() {
        Chat chat = host.chat();
        overlay.setImageActions(chat == null || !chat.isDeleted(), host.takesImageActions());
    }

    /*  An image of a cut-out entry is cut out already, else one that is really transparent (read once per file), as
        EntryActions#alreadyCutOut decides it  */
    private CompletableFuture<Boolean> alreadyCutOut(ChatEntry entry, String path) {
        if (EntryActions.alreadyCutOut(entry, path, null))
            return CompletableFuture.completedFuture(true);
        Boolean known = transparency.get(path);
        if (known != null)
            return CompletableFuture.completedFuture(known);
        return CompletableFuture.supplyAsync(() -> {
            boolean transparent = host.isTransparent(path);
            transparency.put(path, transparent);
            return transparent;
        }, DiskWorker.get());
    }

    /*  "Cut out" and "Upscale" of an image of the shown entry or, in the gallery, of the entry of the image  */
    private void imageAction(EntryAction.Kind kind, String target, String path) {
        ChatEntry entry = galleryEntries != null ? galleryEntries.get(path) : shownEntry;
        if (entry != null)
            host.imageAction(entry, kind, target, path);
    }

    /**
     * Shows the images of an entry whose file is there.
     *
     * @param entry      the chat entry containing images to display
     * @param startIndex the index of the image to start with
     */
    void showEntry(ChatEntry entry, int startIndex) {
        if (overlay == null || entry == null || ChatLibrary.imagesOf(entry).isEmpty())
            return;

        // Extract image paths from chat entry, checking both active and trash locations
        List<String> imagePaths = ChatLibrary.imagesOf(entry).stream()
                .map(this::pathOf)
                .filter(path -> path != null && !path.isEmpty())
                .filter(path -> new File(path).exists()) // Only include existing files
                .toList();
        if (imagePaths.isEmpty())
            return;

        // Ensure startIndex is within bounds of valid images
        int safeStartIndex = Math.max(0, Math.min(startIndex, imagePaths.size() - 1));

        offerImageActions();
        overlay.setCutOutDone((String path) -> alreadyCutOut(entry, path));
        overlay.showImages(imagePaths, safeStartIndex);

        // Track the current chat entry for navigation
        shownEntry = entry;
        galleryEntries = null;
        overlay.updateChatNavigationButtons(hasNeighbor(-1), hasNeighbor(1));
    }

    /*  the file of an image of the open chat, in the trash for a chat there  */
    private String pathOf(GeneratedImage image) {
        Chat chat = host.chat();
        return host.imagePath(image, chat != null && chat.isDeleted());
    }

    /**
     * Shows the first image of the previous or the next entry that has one whose file is there: of the open group, or
     * of the open chat.
     *
     * @param step -1 for the previous entry, 1 for the next
     */
    private void showNeighbor(int step) {
        if (host.chat() == null && host.group() == null || shownEntry == null)
            return;
        List<ChatEntry> entries = host.group() != null ? host.shownEntries() : ChatLibrary.entriesOf(host.chat());
        if (entries == null)
            return;
        int currentIndex = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).getId().equals(shownEntry.getId())) {
                currentIndex = i;
                break;
            }
        }
        if (currentIndex == -1)
            return;
        for (int i = currentIndex + step; i >= 0 && i < entries.size(); i += step) {
            int first = firstShownImage(entries.get(i));
            if (first >= 0) {
                showEntry(entries.get(i), first);
                return;
            }
        }
    }

    /**
     * Whether a previous or a next shown entry has an image whose file is there.
     *
     * @param step -1 for the previous entry, 1 for the next
     */
    private boolean hasNeighbor(int step) {
        List<ChatEntry> entries = host.shownEntries();
        if (host.chat() == null && host.group() == null || entries == null || shownEntry == null)
            return false;
        int currentIndex = entries.indexOf(shownEntry);
        for (int i = currentIndex + step; i >= 0 && i < entries.size(); i += step) {
            if (firstShownImage(entries.get(i)) >= 0)
                return true;
        }
        return false;
    }

    /**
     * The index of the first image of an entry the full view can show: downloaded, with its file there (also in the
     * trash). A finished entry may hold failed images as well.
     *
     * @param entry the chat entry
     * @return the index, -1 for none
     */
    private int firstShownImage(ChatEntry entry) {
        if (entry == null)
            return -1;
        List<GeneratedImage> images = ChatLibrary.imagesOf(entry);
        for (int i = 0; i < images.size(); i++) {
            GeneratedImage image = images.get(i);
            if (image.getDownloadStatus() != GeneratedImage.DownloadStatus.CACHED)
                continue;
            String path = pathOf(image);
            if (path != null && !path.isEmpty() && new File(path).exists())
                return i;
        }
        return -1;
    }
}
