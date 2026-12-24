package art.moodframe.ui.component;

import art.moodframe.model.AttachedImage;
import art.moodframe.model.GenerationModel;

import art.moodframe.service.chat.ImageAttachmentService;
import art.moodframe.util.I18nManager;
import art.moodframe.ui.support.DiskWorker;
import art.moodframe.ui.support.ImageInput;
import art.moodframe.ui.support.Subscription;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A multi-image attachment panel that allows users to attach multiple images
 * for image-to-image generation with FLUX.2 and Gemini models.
 *
 * <p>Features:</p>
 * <ul>
 *   <li>Dynamic slots based on model capacity (10 for FLUX 3, 8 for FLUX.2, 14 for Gemini, 1 for Omni)</li>
 *   <li>Vertical layout for right sidebar integration</li>
 *   <li>Drag &amp; Drop support per slot</li>
 *   <li>Upload and remove controls per image</li>
 *   <li>"+" button to add more slots</li>
 *   <li>Saved images of the library: the bookmark of a slot saves its image, a saved image shows its name</li>
 *   <li>While an image is taken in, the panel is busy: its slot shows the progress circle and the panel takes no
 *       further image</li>
 * </ul>
 *
 * @since 1.5.0 - FLUX.2 Multi-Image Support
 */
public class MultiImageAttachmentPanel extends ManagedComponent {

    private static final Logger logger = LoggerFactory.getLogger(MultiImageAttachmentPanel.class);

    // Constants
    private static final int DEFAULT_MAX_IMAGES = 1;

    // State
    private final List<AttachedImage> attachedImages = new ArrayList<>();
    private List<AttachedImage> held = List.of();
    final IntegerProperty maxImages = new SimpleIntegerProperty(DEFAULT_MAX_IMAGES);
    private final ObjectProperty<GenerationModel> currentModel = new SimpleObjectProperty<>();

    /*  busy while an image is taken in (the open spans in running); dropping the imports starts a new epoch  */
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper();
    private int running;
    private int epoch;

    // UI components
    VBox slotsContainer;
    final List<ImageSlot> imageSlots = new ArrayList<>();
    private Label headerLabel;
    private HBox headerBox;
    private Button pasteButton;
    private Timeline clipboardPoller;
    private Button addSlotButton;
    private Label maxReachedLabel;

    // Callbacks
    private Consumer<List<AttachedImage>> onImagesChanged;
    private Runnable onFirstImageAttached;
    private Runnable onAllImagesRemoved;
    Consumer<String> onError;
    Consumer<File> onMoodFromImage;
    Consumer<AttachedImage> onSaveImage;

    /*  the name of a saved image by its id, null for one not in use  */
    Function<String, String> savedImageNames = (id) -> null;

    // Service
    private ImageAttachmentService attachmentService;

    /**
     * Creates a new MultiImageAttachmentPanel.
     */
    public MultiImageAttachmentPanel() {
        super();
        initializeUI();
        setupBindings();
        registerI18nListener(this);
        updateTexts();
    }

    /**
     * Initializes the UI components.
     */
    private void initializeUI() {
        setSpacing(10);
        setPadding(new Insets(0));

        // Header
        headerLabel = new Label();
        headerLabel.getStyleClass().add("text-bold");

        // Slots container - will hold image slots vertically
        slotsContainer = new VBox(8);
        slotsContainer.setAlignment(Pos.TOP_CENTER);

        // Add slot button ("+")
        addSlotButton = new Button();
        addSlotButton.getStyleClass().addAll("button-outlined");
        addSlotButton.setMaxWidth(Double.MAX_VALUE);
        addSlotButton.setOnAction(e -> addNewSlot());

        FontIcon addIcon = new FontIcon("mdi2p-plus");
        addIcon.setIconSize(16);
        addIcon.getStyleClass().add("ikonli-font-icon");
        addSlotButton.setGraphic(addIcon);

        // Max reached label (hidden by default)
        maxReachedLabel = new Label();
        maxReachedLabel.getStyleClass().addAll("text-small", "text-muted");
        maxReachedLabel.setVisible(false);
        maxReachedLabel.setManaged(false);

        // Clipboard paste button next to the header
        pasteButton = new Button();
        pasteButton.getStyleClass().add("icon-button");
        pasteButton.setOnAction((e) -> pasteFromClipboard());

        FontIcon pasteIcon = new FontIcon("mdi2c-clipboard-arrow-down-outline");
        pasteIcon.setIconSize(16);
        pasteIcon.getStyleClass().add("ikonli-font-icon");
        pasteButton.setGraphic(pasteIcon);

        /*  Enable the button only while the clipboard holds an image; the timer reads no text, so an SVG as text is
            checked once the mouse comes to the panel  */
        updatePasteButtonState();
        clipboardPoller = new Timeline(new KeyFrame(Duration.seconds(1), (e) -> {
            if (!ImageInput.needsText(Clipboard.getSystemClipboard()))
                updatePasteButtonState();
        }));
        clipboardPoller.setCycleCount(Animation.INDEFINITE);
        clipboardPoller.play();
        addEventHandler(MouseEvent.MOUSE_ENTERED, (MouseEvent event) -> updatePasteButtonState());

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        headerBox = new HBox(2.0, headerLabel, headerSpacer, pasteButton);
        headerBox.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(headerBox, slotsContainer, addSlotButton, maxReachedLabel);

        // Create initial slot
        addNewSlot();
    }

    /**
     * Sets up property bindings.
     */
    private void setupBindings() {
        // Update UI when max images changes
        addSubscription(Subscription.of(maxImages, (obs, oldVal, newVal) -> {
            Platform.runLater(this::updateAddButtonVisibility);
        }));

        // Update max images when model changes
        addSubscription(Subscription.of(currentModel, (obs, oldVal, newVal) -> {
            Platform.runLater(() -> {
                updateMaxImagesForModel(newVal);
                refitImages();
            });
        }));
        addSubscription(Subscription.of(busy, (obs, wasBusy, isBusy) -> updatePasteButtonState()));
    }

    /**
     * A span of the busy state, e.g. the import of one image or a chain of saved images. A model switch that clears
     * or reduces the attachments drops it, and its end is then void.
     */
    public final class Span {

        private final int startEpoch = epoch;
        private boolean ended;

        private Span() {
        }

        /** @return whether the span was dropped, so its result is to be discarded */
        public boolean dropped() {
            return startEpoch != epoch;
        }

        /** Ends the span; the panel is idle again once no span is open. */
        public void end() {
            if (ended || dropped())
                return;
            ended = true;
            busy.set(--running > 0);
        }
    }

    /**
     * Opens a span of the busy state: until it ends, the panel takes no further image from the user.
     *
     * @return the span
     */
    public Span enterBusy() {
        running++;
        busy.set(true);
        return new Span();
    }

    /** @return whether an image is taken in, so no further one is taken and nothing is sent */
    public boolean isBusy() {
        return busy.get();
    }

    /** @return the busy state, see {@link #isBusy()} */
    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /*  drops the running imports: their results are discarded, their circles go and the panel is idle  */
    private void dropImports() {
        if (!isBusy())
            return;
        epoch++;
        running = 0;
        busy.set(false);
        for (ImageSlot slot : imageSlots)
            if (slot.isLoading())
                slot.setLoading(false);
    }

    /**
     * Updates the maximum images based on the selected model.
     */
    private void updateMaxImagesForModel(GenerationModel model) {
        if (model == null) {
            maxImages.set(DEFAULT_MAX_IMAGES);
            return;
        }

        int newMax = model.getMaxInputImages();
        if (newMax <= 0) {
            newMax = DEFAULT_MAX_IMAGES;
        }

        logger.debug("Updated max images for model {}: {} -> {}",
                    model.getApiModelId(), maxImages.get(), newMax);
        setMaxImages(newMax);
    }

    /**
     * Sets the limit of the images; the images above it are removed from the end.
     *
     * @param newMax the limit, at least one
     */
    void setMaxImages(int newMax) {
        maxImages.set(newMax);

        /*  Only the images count, an empty slot takes no place of the limit  */
        while (getAttachmentCount() > newMax) {
            int lastIndex = attachedImages.size() - 1;
            removeImageAt(lastIndex);
        }

        // Remove excess empty slots
        while (imageSlots.size() > Math.max(1, attachedImages.size() + 1) &&
               imageSlots.size() > newMax) {
            removeLastEmptySlot();
        }

        /*  An import whose image no longer fits the limit is dropped  */
        boolean loadsNewImage = imageSlots.stream().anyMatch((ImageSlot slot) -> slot.isLoading() && !slot.hasImage());
        if (loadsNewImage && getAttachmentCount() >= newMax)
            dropImports();

        updateAddButtonVisibility();
    }

    /**
     * Adds a new empty slot for image attachment.
     * A new slot can only be added if all previous slots are filled with images.
     */
    private void addNewSlot() {
        if (imageSlots.size() >= maxImages.get()) {
            logger.debug("Cannot add slot: max images ({}) reached", maxImages.get());
            return;
        }

        // Check if all existing slots have images (except for the first slot which is always allowed)
        if (!imageSlots.isEmpty()) {
            boolean allFilled = imageSlots.stream().allMatch(ImageSlot::hasImage);
            if (!allFilled) {
                logger.debug("Cannot add slot: not all previous slots are filled");
                return;
            }
        }

        ImageSlot slot = new ImageSlot(this);
        imageSlots.add(slot);
        slotsContainer.getChildren().add(slot);

        updateAddButtonVisibility();
        updateSlotNumbers();
    }

    /**
     * Removes the last empty slot (if any).
     */
    private void removeLastEmptySlot() {
        if (imageSlots.isEmpty()) return;

        ImageSlot lastSlot = imageSlots.get(imageSlots.size() - 1);
        if (!lastSlot.hasImage()) {
            if (lastSlot.isLoading())
                dropImports();
            imageSlots.remove(lastSlot);
            slotsContainer.getChildren().remove(lastSlot);
            lastSlot.dispose();
        }
    }

    /**
     * Updates the visibility of the add button.
     * The button is only shown when:
     * - Multi-image is supported (max > 1)
     * - Not at max capacity
     * - All existing slots are filled with images
     */
    void updateAddButtonVisibility() {
        int max = maxImages.get();
        boolean hasCapacity = imageSlots.size() < max;
        boolean showMultiImage = max > 1;
        boolean allSlotsFilled = imageSlots.isEmpty() || imageSlots.stream().allMatch(ImageSlot::hasImage);

        // Show add button only if multi-image enabled, has capacity, and all slots filled
        boolean showAddButton = hasCapacity && showMultiImage && allSlotsFilled;
        addSlotButton.setVisible(showAddButton);
        addSlotButton.setManaged(showAddButton);

        // Show max reached label only when at capacity
        boolean atMaxCapacity = imageSlots.size() >= max && showMultiImage;
        maxReachedLabel.setVisible(atMaxCapacity);
        maxReachedLabel.setManaged(atMaxCapacity);
        maxReachedLabel.setText(I18nManager.getText("attachment.max.reached", max));
    }

    /**
     * Updates the slot number labels.
     */
    void updateSlotNumbers() {
        boolean showNumbers = maxImages.get() > 1;
        for (int i = 0; i < imageSlots.size(); i++) {
            imageSlots.get(i).updateSlotNumber(i + 1, showNumbers);
        }
    }

    /**
     * Attaches an image to a specific slot.
     *
     * @param slotIndex the slot
     * @param imageFile the image
     * @return completes on the JavaFX thread with whether the image is in the slot now
     */
    public CompletableFuture<Boolean> attachImageToSlot(int slotIndex, File imageFile) {
        return attachImageToSlot(slotIndex, imageFile, null, false);
    }

    /*  attaches an image to a slot, as the saved image of this id (null for none); a temporary file goes once the
        attachment is let go  */
    private CompletableFuture<Boolean> attachImageToSlot(int slotIndex, File imageFile, String savedImageId,
            boolean temporary) {
        if (slotIndex < 0 || slotIndex >= imageSlots.size()) {
            logger.warn("Invalid slot index: {}", slotIndex);
            return CompletableFuture.completedFuture(false);
        }

        if (attachmentService == null) {
            logger.error("ImageAttachmentService not set");
            return CompletableFuture.completedFuture(false);
        }

        /*  Images above the limit of the provider are shrunk by the service, async to keep the UI responsive; the
            import keeps the panel busy and lands in its slot, wherever that is then, or is discarded once the slot
            went or the import was dropped  */
        ImageSlot slot = imageSlots.get(slotIndex);
        Span span = enterBusy();
        slot.setLoading(true);
        CompletableFuture<Boolean> attached = new CompletableFuture<>();
        attachmentService.createAttachmentAsync(imageFile, getCurrentMaxFileSize())
            .whenComplete((AttachedImage attachment, Throwable failure) -> Platform.runLater(() -> {
                boolean current = !span.dropped() && imageSlots.contains(slot);
                boolean valid = failure == null && attachment != null && attachment.isValid();
                if (!span.dropped())
                    slot.setLoading(false);
                if (failure != null) {
                    logger.error("Failed to attach image: {}", failure.getMessage(), failure);
                    if (current)
                        report(ImageInput.message(failure));
                }
                else if (valid && current) {
                    attachment.setSavedImageId(savedImageId);
                    attachment.setTemporary(attachment.isTemporary() || temporary);
                    setImageAtSlot(imageSlots.indexOf(slot), attachment);

                    /*  the model may have changed meanwhile  */
                    refitImages();
                }
                else if (attachment != null) {
                    if (current) {
                        logger.warn("Invalid attachment: {}", attachment);
                        report(I18nManager.getText("generation.error.attachment", attachment.getFileName()));
                    }
                    DiskWorker.get().execute(() -> attachmentService.discard(attachment));
                }
                span.end();
                attached.complete(valid && current);
            }));
        return attached;
    }

    /**
     * Enables the paste button only if the system clipboard holds an image, an image file or an SVG, also as text, and
     * no image is taken in.
     */
    private void updatePasteButtonState() {
        pasteButton.setDisable(isBusy() || !ImageInput.holdsImage(Clipboard.getSystemClipboard()));
    }

    /**
     * Attaches the image currently on the system clipboard, if any: a copied file, the pixels or an SVG, taken in on a
     * worker (see {@link ImageInput#paste}). A pasted image is compared with the attached images on a worker, then
     * attached on the JavaFX thread again; only a file MoodFrame wrote for the paste is ever deleted. The panel is
     * busy from the start, and the first empty slot shows the progress circle while the clipboard is read.
     */
    void pasteFromClipboard() {
        if (isBusy())
            return;
        Span span = enterBusy();
        ImageSlot target = imageSlots.stream().filter((ImageSlot slot) -> !slot.hasImage()).findFirst().orElse(null);
        if (target != null)
            target.setLoading(true);
        Runnable done = () -> {
            if (target != null && !span.dropped())
                target.setLoading(false);
            span.end();
        };
        List<File> attached = getAttachedImages().stream().map(AttachedImage::getImageFile)
                .filter(java.util.Objects::nonNull).toList();
        ImageInput.paste(Clipboard.getSystemClipboard()).whenComplete((ImageInput.Pasted pasted, Throwable error) -> {
            if (error != null) {
                logger.error("Failed to paste image from clipboard: {}", error.getMessage(), error);
                Platform.runLater(() -> {
                    report(ImageInput.message(error));
                    done.run();
                });
            }
            else if (pasted == null)
                Platform.runLater(() -> {
                    report(I18nManager.getText("attachment.paste.empty"));
                    done.run();
                });
            else
                CompletableFuture.supplyAsync(() -> isAttached(pasted, attached), DiskWorker.get())
                        .whenComplete((Boolean duplicate, Throwable failure) -> Platform.runLater(() -> {
                            if (span.dropped())
                                DiskWorker.get().execute(pasted::discard);
                            else if (Boolean.TRUE.equals(duplicate))
                                report(I18nManager.getText("attachment.paste.duplicate"));
                            else {
                                attachPasted(pasted).thenRun(done);
                                return;
                            }
                            done.run();
                        }));
        });
    }

    /*  Tells if the same pasted image is attached already, and then removes the pasted file if MoodFrame wrote it  */
    private static boolean isAttached(ImageInput.Pasted pasted, List<File> attached) {
        try {
            byte[] newBytes = Files.readAllBytes(pasted.file());
            for (File existingFile : attached)
                if (existingFile.length() == newBytes.length
                        && Arrays.equals(Files.readAllBytes(existingFile.toPath()), newBytes)) {
                    pasted.discard();
                    return true;
                }
            return false;
        }
        catch (IOException e) {
            logger.warn("Failed to compare the pasted image with the attached ones: {}", e.getMessage());
            return false;
        }
    }

    private void report(String message) {
        if (onError != null)
            onError.accept(message);
    }

    /*  Attaches a pasted image, always appended: into the first empty slot, else a new slot; a file MoodFrame wrote
        for the paste goes if it is not attached. Completes on the JavaFX thread  */
    private CompletableFuture<Boolean> attachPasted(ImageInput.Pasted pasted) {
        int slotIndex = freeSlot();
        if (slotIndex < 0) {
            DiskWorker.get().execute(pasted::discard);
            if (onError != null)
                onError.accept(I18nManager.getText("attachment.max.reached", maxImages.get()));
            return CompletableFuture.completedFuture(false);
        }
        return attachImageToSlot(slotIndex, pasted.file().toFile(), null, pasted.temporary())
                .thenApply((Boolean attached) -> {
                    if (!attached)
                        DiskWorker.get().execute(pasted::discard);
                    return attached;
                });
    }

    /*  the first empty slot, else a new slot as long as the model takes more images; -1 at its limit  */
    private int freeSlot() {
        for (int i = 0; i < imageSlots.size(); i++)
            if (!imageSlots.get(i).hasImage())
                return i;
        if (imageSlots.size() < maxImages.get()) {
            addNewSlot();
            return imageSlots.size() - 1;
        }
        return -1;
    }

    /**
     * Attaches a saved image of the library into the first empty slot, else a new slot, as long as the model takes
     * more images; at its limit the error callback tells it.
     *
     * @param imageFile    the file of the saved image
     * @param savedImageId the id of the saved image
     * @return completes on the JavaFX thread with whether the image is in a slot now
     */
    public CompletableFuture<Boolean> attachSavedImage(File imageFile, String savedImageId) {
        int slotIndex = freeSlot();
        if (slotIndex < 0) {
            if (onError != null)
                onError.accept(I18nManager.getText("attachment.max.reached", maxImages.get()));
            return CompletableFuture.completedFuture(false);
        }
        return attachImageToSlot(slotIndex, imageFile, savedImageId, false);
    }

    /**
     * Removes the attached images of a saved image, with their slots.
     *
     * @param savedImageId the id of the saved image
     */
    public void removeSavedImage(String savedImageId) {
        for (ImageSlot slot : List.copyOf(imageSlots))
            if (slot.hasImage() && savedImageId.equals(slot.attachment().getSavedImageId()))
                removeSlot(slot);
    }

    /**
     * Tells which saved images are attached.
     *
     * @return their ids in the order of the slots
     */
    public List<String> savedImageIds() {
        return getAttachedImages().stream().map(AttachedImage::getSavedImageId).filter(Objects::nonNull).toList();
    }

    /**
     * Marks an attached image as the saved image of the library it is now, which its slot shows.
     *
     * @param attachment   the attached image
     * @param savedImageId the id of the saved image
     */
    public void markSaved(AttachedImage attachment, String savedImageId) {
        attachment.setSavedImageId(savedImageId);
        refreshSavedImages();
    }

    /** Shows the names of the saved images in their slots anew, e.g. after a rename in the library. */
    public void refreshSavedImages() {
        for (ImageSlot slot : imageSlots)
            slot.updateSaved();
    }

    /**
     * Puts controls into the header beside the title, before the paste button.
     *
     * @param actions the controls, e.g. the choice of the saved images
     */
    public void addHeaderActions(Node... actions) {
        headerBox.getChildren().addAll(headerBox.getChildren().indexOf(pasteButton), List.of(actions));
    }

    /*  Makes the images anew for the file size limit of the chosen model, of the images as imported; the panel is
        busy meanwhile, so nothing too large is sent. An image that cannot be made to fit goes with a message  */
    private void refitImages() {
        long maxFileSize = getCurrentMaxFileSize();
        for (ImageSlot slot : List.copyOf(imageSlots)) {
            AttachedImage image = slot.attachment();
            if (image == null || slot.isLoading() || !attachmentService.needsRefit(image, maxFileSize))
                continue;
            Span span = enterBusy();
            slot.setLoading(true, false);
            attachmentService.refitAsync(image, maxFileSize)
                .whenComplete((AttachedImage fitted, Throwable failure) -> Platform.runLater(() -> {
                    if (span.dropped())
                        return;
                    slot.setLoading(false);
                    if (imageSlots.contains(slot) && slot.attachment() == image) {
                        if (failure != null) {
                            logger.error("Failed to fit the image to {} bytes: {}", maxFileSize, image, failure);
                            removeSlot(slot);
                            report(ImageInput.message(failure));
                        }
                        else {
                            fitted.setSavedImageId(image.getSavedImageId());
                            setImageAtSlot(imageSlots.indexOf(slot), fitted);
                        }
                    }

                    /*  the model may have changed once more  */
                    refitImages();
                    span.end();
                }));
        }
    }

    /**
     * Sets an image at a specific slot.
     */
    private void setImageAtSlot(int slotIndex, AttachedImage attachment) {
        // Ensure we have enough entries in the list
        while (attachedImages.size() <= slotIndex) {
            attachedImages.add(null);
        }

        boolean wasEmpty = attachedImages.stream().allMatch(img -> img == null);
        attachedImages.set(slotIndex, attachment);

        // Update the slot UI
        if (slotIndex < imageSlots.size()) {
            imageSlots.get(slotIndex).setAttachment(attachment);
        }

        // Callbacks
        if (wasEmpty && onFirstImageAttached != null) {
            onFirstImageAttached.run();
        }

        notifyImagesChanged();

        // Update add button visibility (now that a slot is filled, we might show the add button)
        updateAddButtonVisibility();
    }

    /**
     * Removes the image of a slot with the slot, and the images behind it move up with their slots, so no empty slot
     * is left before them; the last slot left stays, emptied.
     *
     * @param slot the slot
     */
    void removeSlot(ImageSlot slot) {
        int position = imageSlots.indexOf(slot);
        if (position < 0)
            return;
        if (imageSlots.size() == 1)
            removeImageAt(0);
        else {
            imageSlots.remove(slot);
            slotsContainer.getChildren().remove(slot);
            slot.dispose();
            if (position < attachedImages.size()) {
                attachedImages.remove(position);
                imagesRemoved();
            }
            updateSlotNumbers();
        }
        updateAddButtonVisibility();
    }

    /**
     * Removes an image at a specific slot index.
     */
    void removeImageAt(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= attachedImages.size()) {
            return;
        }

        attachedImages.set(slotIndex, null);

        if (slotIndex < imageSlots.size()) {
            imageSlots.get(slotIndex).clearAttachment();
        }
        imagesRemoved();
    }

    /*  settles the list after an image went: drops its empty places at the end and tells the callbacks  */
    private void imagesRemoved() {
        // Compact the list (remove trailing nulls)
        while (!attachedImages.isEmpty() && attachedImages.get(attachedImages.size() - 1) == null) {
            attachedImages.remove(attachedImages.size() - 1);
        }

        boolean allRemoved = attachedImages.stream().allMatch(img -> img == null);
        if (allRemoved && onAllImagesRemoved != null) {
            onAllImagesRemoved.run();
        }

        notifyImagesChanged();
    }

    /**
     * Clears all attached images.
     */
    public void clearAllAttachments() {
        dropImports();
        attachedImages.clear();
        for (ImageSlot slot : imageSlots) {
            slot.clearAttachment();
        }

        // Keep only one empty slot
        while (imageSlots.size() > 1) {
            ImageSlot slot = imageSlots.remove(imageSlots.size() - 1);
            slotsContainer.getChildren().remove(slot);
            slot.dispose();
        }

        if (onAllImagesRemoved != null) {
            onAllImagesRemoved.run();
        }

        notifyImagesChanged();
        updateAddButtonVisibility();
    }

    /**
     * Notifies listeners that images have changed.
     */
    private void notifyImagesChanged() {
        List<AttachedImage> validImages = attachedImages.stream()
                .filter(img -> img != null)
                .toList();

        /*  A file MoodFrame wrote for an image (converted or pasted) goes once no slot holds the image any more, also
            not made anew for another limit  */
        for (AttachedImage released : held)
            if (released.isTemporary() && validImages.stream().noneMatch((AttachedImage image) -> image
                    .getSourceFile().equals(released.getSourceFile())))
                DiskWorker.get().execute(() -> attachmentService.discard(released));
        held = validImages;
        if (onImagesChanged != null) {
            onImagesChanged.accept(validImages);
        }
    }

    /**
     * Gets all attached images (non-null entries only).
     */
    public List<AttachedImage> getAttachedImages() {
        return attachedImages.stream()
                .filter(img -> img != null)
                .toList();
    }

    /**
     * Gets the count of attached images.
     */
    public int getAttachmentCount() {
        return (int) attachedImages.stream().filter(img -> img != null).count();
    }

    /**
     * Checks if there are any attachments.
     */
    public boolean hasAttachments() {
        return getAttachmentCount() > 0;
    }

    /**
     * Finds the target slot for a new image based on current state.
     *
     * Behavior:
     * 1) If only one image attached with no empty slot: return slot 0 (replace it)
     * 2) If there's an empty slot: return that slot index
     * 3) If 2+ images and no empty slot: create new slot and return its index
     * 4) If at max capacity: return -1
     *
     * @return the target slot index, or -1 if max capacity reached
     */
    public int findTargetSlotForNewImage() {
        int attachmentCount = getAttachmentCount();
        int slotCount = imageSlots.size();
        int max = maxImages.get();

        // Find first empty slot
        for (int i = 0; i < slotCount; i++) {
            if (!imageSlots.get(i).hasImage()) {
                return i;
            }
        }

        // No empty slot found
        if (attachmentCount == 1 && slotCount == 1) {
            // Case 1: Only one image, no empty slot -> replace it
            return 0;
        }

        // Case 3: Multiple images, no empty slot -> create new slot if under max
        if (slotCount < max) {
            addNewSlot();
            return imageSlots.size() - 1; // Return the new slot index
        }

        // Case 4: At max capacity
        return -1;
    }

    /**
     * Sets the current model to determine max images.
     */
    public void setCurrentModel(GenerationModel model) {
        currentModel.set(model);
    }

    /**
     * Sets the image attachment service.
     */
    public void setAttachmentService(ImageAttachmentService service) {
        this.attachmentService = service;
    }

    /**
     * Sets the callback for when images change.
     */
    public void setOnImagesChanged(Consumer<List<AttachedImage>> callback) {
        this.onImagesChanged = callback;
    }

    /**
     * Sets the callback for when the first image is attached.
     */
    public void setOnFirstImageAttached(Runnable callback) {
        this.onFirstImageAttached = callback;
    }

    /**
     * Sets the callback for when all images are removed.
     */
    public void setOnAllImagesRemoved(Runnable callback) {
        this.onAllImagesRemoved = callback;
    }

    /**
     * Sets the error callback for displaying validation errors in the status bar.
     */
    public void setOnError(Consumer<String> onError) {
        this.onError = onError;
    }

    /**
     * Sets the callback of the bookmark of an attached image, which saves it in the library; without it, the slots
     * show no bookmark.
     *
     * @param onSaveImage takes the attached image
     */
    public void setOnSaveImage(Consumer<AttachedImage> onSaveImage) {
        this.onSaveImage = onSaveImage;
        refreshSavedImages();
    }

    /**
     * Sets where the slots find the name of a saved image.
     *
     * @param savedImageNames the name by the id of a saved image, null for one not in use
     */
    public void setSavedImageNames(Function<String, String> savedImageNames) {
        this.savedImageNames = savedImageNames;
        refreshSavedImages();
    }

    /**
     * Sets the callback of the context menu of an attached image, which opens the dialog "Mood from image" with it.
     */
    public void setOnMoodFromImage(Consumer<File> onMoodFromImage) {
        this.onMoodFromImage = onMoodFromImage;
    }

    /**
     * Gets the current max file size based on the selected model's provider.
     */
    private long getCurrentMaxFileSize() {
        GenerationModel model = currentModel.get();
        if (model != null)
            return GenerationModel.getMaxFileSize(model.getProvider());
        return ImageAttachmentService.DEFAULT_MAX_FILE_SIZE;
    }

    /**
     * Gets the parent window for file chooser dialogs.
     */
    Window getParentWindow() {
        return getScene() != null ? getScene().getWindow() : null;
    }

    @Override
    public void onLanguageChanged() {
        if (isDisposed()) return;
        Platform.runLater(this::updateTexts);
    }

    /**
     * Updates all text labels for i18n.
     */
    private void updateTexts() {
        headerLabel.setText(I18nManager.getText("params.image.attachment"));
        addSlotButton.setText(I18nManager.getText("attachment.add"));
        pasteButton.setTooltip(new Tooltip(I18nManager.getText("attachment.paste.tooltip")));
        maxReachedLabel.setText(I18nManager.getText("attachment.max.reached", maxImages.get()));

        for (ImageSlot slot : imageSlots) {
            slot.updateTexts();
        }
    }

    @Override
    protected void onDispose() {
        if (clipboardPoller != null)
            clipboardPoller.stop();
        for (ImageSlot slot : imageSlots) {
            slot.dispose();
        }
        imageSlots.clear();
        attachedImages.clear();
    }
}
