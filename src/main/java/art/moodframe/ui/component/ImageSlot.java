package art.moodframe.ui.component;

import art.moodframe.model.AttachedImage;
import art.moodframe.ui.support.BusyCircle;
import art.moodframe.ui.support.ImageInput;
import art.moodframe.util.I18nManager;
import art.moodframe.util.ImageFormat;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.File;

/**
 * Represents a single image slot of the {@link MultiImageAttachmentPanel}.
 *
 * <p>Compact layout design:</p>
 * <ul>
 *   <li>Header: Left="Bild 1", Right="1024x1024 (2,4 MB)" when image present</li>
 *   <li>Square preview area (height = width), clickable for upload</li>
 *   <li>Remove button as overlay, only visible on hover when image present, beside the bookmark that saves the
 *       image in the library</li>
 *   <li>A saved image shows its name as a chip</li>
 *   <li>While an image is taken in, the progress circle over the placeholder or the dimmed old image</li>
 *   <li>No separate upload button or info label</li>
 * </ul>
 */
class ImageSlot extends VBox {

    private static final Logger logger = LoggerFactory.getLogger(ImageSlot.class);

    private final MultiImageAttachmentPanel panel;

    private AttachedImage attachment;

    // UI components
    private HBox headerRow;
    private Label slotLabel;
    private Label dimensionsLabel;
    private StackPane previewContainer;
    private VBox placeholder;
    private ImageView imageView;
    private Button removeButton;
    private Button saveButton;
    private FontIcon saveIcon;
    private Label savedChip;
    private BusyCircle busyCircle;

    /*  whether an image is taken in for the slot  */
    private boolean loading;

    /*  the image the preview shows, as imported, and whether the preview is still read  */
    private File previewSource;
    private boolean previewLoading;

    ImageSlot(MultiImageAttachmentPanel panel) {
        this.panel = panel;
        initSlotUI();
    }

    private void initSlotUI() {
        setSpacing(4);
        setAlignment(Pos.TOP_LEFT);
        getStyleClass().add("image-slot");

        // Header row - split layout: left=slot number, right=dimensions
        headerRow = new HBox();
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.setMaxWidth(Double.MAX_VALUE);
        headerRow.setVisible(false);
        headerRow.setManaged(false);

        slotLabel = new Label();
        slotLabel.getStyleClass().addAll("text-small", "text-muted");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        dimensionsLabel = new Label();
        dimensionsLabel.getStyleClass().addAll("text-small", "text-muted");

        headerRow.getChildren().addAll(slotLabel, spacer, dimensionsLabel);

        /*  Preview container, clickable: a square whose height follows the width the layout gives it, so slot,
            panel and group around it grow with it (a height bound to its own width came too late in the layout
            pass and left the group shorter)  */
        previewContainer = new StackPane() {
            @Override
            public Orientation getContentBias() {
                return Orientation.HORIZONTAL;
            }

            @Override
            protected double computePrefHeight(double width) {
                return width >= 0 ? width : super.computePrefHeight(width);
            }
        };
        previewContainer.setMaxWidth(Double.MAX_VALUE);
        previewContainer.setStyle("-fx-background-color: " + emptySlotBackground() + "; " +
                "-fx-background-radius: 4px; " +
                "-fx-border-color: -color-border-muted; " +
                "-fx-border-width: 1px; " +
                "-fx-border-style: dashed; " +
                "-fx-border-radius: 4px; " +
                "-fx-cursor: hand;");

        // Make entire container clickable for upload, unless an image is taken in
        previewContainer.setOnMouseClicked(e -> {
            if (!hasImage() && !panel.isBusy()) {
                openFileChooser();
            }
        });

        /*  An attached image offers "Mood from image" in its context menu  */
        previewContainer.setOnContextMenuRequested((event) -> {
            File imageFile = hasImage() ? attachment.getImageFile() : null;
            if (imageFile == null || panel.onMoodFromImage == null)
                return;
            MenuItem fromImage = new MenuItem(I18nManager.getText("mood.image.menu"));
            fromImage.setOnAction((action) -> panel.onMoodFromImage.accept(imageFile));
            new ContextMenu(fromImage).show(previewContainer, event.getScreenX(), event.getScreenY());
            event.consume();
        });

        // Placeholder content (shown when no image)
        placeholder = new VBox(3);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.setMouseTransparent(true); // Let clicks pass through to container

        FontIcon placeholderIcon = new FontIcon("mdi2i-image-plus");
        placeholderIcon.setIconSize(24);
        placeholderIcon.getStyleClass().addAll("ikonli-font-icon", "text-muted");

        Label placeholderLabel = new Label(I18nManager.getText("attachment.drop.or.click"));
        placeholderLabel.getStyleClass().addAll("text-muted", "text-small");

        placeholder.getChildren().addAll(placeholderIcon, placeholderLabel);

        // Image view (shown when image present)
        imageView = new ImageView();
        imageView.setPreserveRatio(true);
        imageView.setSmooth(true);
        imageView.setVisible(false);
        imageView.setManaged(false);

        // Bind image view size to container (with small margin)
        imageView.fitWidthProperty().bind(previewContainer.widthProperty().subtract(4));
        imageView.fitHeightProperty().bind(previewContainer.heightProperty().subtract(4));

        // Remove button - overlay at top right, only visible on hover
        removeButton = new Button();
        removeButton.getStyleClass().addAll("icon-button", "text-danger-hover");
        removeButton.setVisible(false);
        removeButton.setOnAction(e -> {
            // Hide button immediately before removal
            removeButton.setVisible(false);
            removeImage();
        });

        FontIcon removeIcon = new FontIcon("mdi2d-delete");
        removeIcon.setIconSize(14);
        removeIcon.getStyleClass().addAll("ikonli-font-icon");
        removeButton.setGraphic(removeIcon);
        removeButton.setTooltip(new Tooltip(I18nManager.getText("attachment.remove")));

        /*  The bookmark saves the image in the library, filled for a saved image  */
        saveIcon = new FontIcon("mdi2b-bookmark-plus-outline");
        saveIcon.setIconSize(14);
        saveIcon.getStyleClass().addAll("ikonli-font-icon");
        saveButton = new Button(null, saveIcon);
        saveButton.getStyleClass().add("icon-button");
        saveButton.setOnAction((event) -> {
            if (attachment != null && panel.onSaveImage != null)
                panel.onSaveImage.accept(attachment);
        });

        /*  Over the image the buttons sit on the dark bar of the actions of an image, shown with the remove button  */
        String actionBarCss = MultiImageAttachmentPanel.class.getResource("/css/image-action-bar.css")
                .toExternalForm();
        HBox removeBar = new HBox(saveButton, removeButton);
        removeBar.getStyleClass().add("image-action-bar");
        removeBar.getStylesheets().add(actionBarCss);
        removeBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        removeBar.visibleProperty().bind(removeButton.visibleProperty());

        StackPane.setAlignment(removeBar, Pos.TOP_RIGHT);
        StackPane.setMargin(removeBar, new Insets(4));

        /*  The name of a saved image, always shown  */
        FontIcon chipIcon = new FontIcon("mdi2b-bookmark");
        chipIcon.setIconSize(11);
        chipIcon.getStyleClass().add("ikonli-font-icon");
        savedChip = new Label(null, chipIcon);
        savedChip.getStyleClass().add("saved-image-chip");
        savedChip.getStylesheets().add(actionBarCss);
        savedChip.setMouseTransparent(true);
        savedChip.setMaxWidth(Region.USE_PREF_SIZE);
        savedChip.setVisible(false);
        StackPane.setAlignment(savedChip, Pos.BOTTOM_LEFT);
        StackPane.setMargin(savedChip, new Insets(4));

        previewContainer.getChildren().addAll(placeholder, imageView, savedChip, removeBar);
        busyCircle = new BusyCircle(previewContainer);

        // Hover effect: show remove button only when image present (but not during drag or while it is replaced)
        previewContainer.setOnMouseEntered(e -> {
            if (hasImage() && !isDragging && !loading) {
                removeButton.setVisible(true);
            }
        });
        previewContainer.setOnMouseExited(e -> removeButton.setVisible(false));

        // Drag & drop support
        setupDragAndDrop();

        getChildren().addAll(headerRow, previewContainer);
    }

    private boolean isDragging = false;

    /**
     * Sets up drag & drop handlers for this slot.
     */
    private void setupDragAndDrop() {
        previewContainer.setOnDragOver(this::handleDragOver);
        previewContainer.setOnDragDropped(this::handleDragDropped);
        previewContainer.setOnDragEntered(this::handleDragEntered);
        previewContainer.setOnDragExited(this::handleDragExited);
    }

    /*  while an image is taken in, the slots take no further image  */
    private void handleDragOver(DragEvent event) {
        if (!panel.isBusy() && ImageInput.dropped(event.getDragboard()) != null)
            event.acceptTransferModes(TransferMode.COPY);
        event.consume();
    }

    private void handleDragEntered(DragEvent event) {
        isDragging = true;
        removeButton.setVisible(false);

        if (event.getDragboard().hasFiles() && !panel.isBusy()) {
            if (ImageInput.dropped(event.getDragboard()) != null)
                previewContainer.getStyleClass().add("drag-over-valid");
            else
                previewContainer.getStyleClass().add("drag-over-invalid");
        }
        event.consume();
    }

    private void handleDragExited(DragEvent event) {
        isDragging = false;
        previewContainer.getStyleClass().removeAll("drag-over-valid", "drag-over-invalid", "drop-success");
        event.consume();
    }

    private void handleDragDropped(DragEvent event) {
        Dragboard db = event.getDragboard();
        boolean success = false;

        if (db.hasFiles() && !panel.isBusy()) {

            /*  only the name is checked here; the content decides when the image is taken in  */
            File imageFile = ImageInput.dropped(db);
            if (imageFile != null) {
                previewContainer.getStyleClass().removeAll("drag-over-valid", "drag-over-invalid");
                previewContainer.getStyleClass().add("drop-success");
                panel.attachImageToSlot(panel.imageSlots.indexOf(this), imageFile);
                success = true;
            }
            else if (panel.onError != null) {
                String errorMsg = I18nManager.getText("error.unsupported.format") + " (" + ImageFormat.NAMES + ")";
                Platform.runLater(() -> panel.onError.accept(errorMsg));
            }
        }

        event.setDropCompleted(success);
        event.consume();
        isDragging = false;
    }

    void updateSlotNumber(int number, boolean show) {
        updateHeaderLabel(number, show);
    }

    /**
     * Updates the header with slot number (left) and dimensions (right).
     */
    private void updateHeaderLabel(int number, boolean show) {
        // Left: "Bild 1"
        slotLabel.setText(I18nManager.getText("attachment.slot", number));

        // Right: "1024x1024 (2,4 MB)" or empty
        if (attachment != null) {
            dimensionsLabel.setText(String.format("%s (%s)",
                    attachment.getFormattedDimensions(),
                    attachment.getFormattedFileSize()));
        } else {
            dimensionsLabel.setText("");
        }

        headerRow.setVisible(show);
        headerRow.setManaged(show);
    }

    void setAttachment(AttachedImage attachment) {
        this.attachment = attachment;
        updateUI();
    }

    void clearAttachment() {
        this.attachment = null;
        updateUI();
    }

    boolean hasImage() {
        return attachment != null;
    }

    /**
     * Shows that an image is taken in for the slot: the progress circle instead of the placeholder, or over the old
     * image, dimmed, which it replaces.
     *
     * @param loading whether an image is taken in
     */
    void setLoading(boolean loading) {
        setLoading(loading, true);
    }

    /**
     * Shows that the slot is busy.
     *
     * @param loading whether an image is taken in or made anew
     * @param replace whether the image shown is replaced by another one, so it is dimmed
     */
    void setLoading(boolean loading, boolean replace) {
        this.loading = loading;
        imageView.setOpacity(loading && replace ? 0.4 : 1.0);
        if (loading)
            removeButton.setVisible(false);
        updateBusy();
    }

    /*  The circle shows until the image is taken in and its preview is read, without a gap between both  */
    private void updateBusy() {
        placeholder.setOpacity(loading ? 0.0 : 1.0);
        if (loading || previewLoading)
            busyCircle.start();
        else
            Platform.runLater(() -> {
                if (!loading && !previewLoading)
                    busyCircle.stop();
            });
    }

    /** @return whether an image is taken in for the slot */
    boolean isLoading() {
        return loading;
    }

    /** @return whether the progress circle shows; for the tests */
    boolean showsBusyCircle() {
        return busyCircle.isShowing();
    }

    /** @return the attached image, null for an empty slot */
    AttachedImage attachment() {
        return attachment;
    }

    /**
     * Shows whether the image is saved in the library: its name as a chip and a filled bookmark; the bookmark only
     * while the panel saves images.
     */
    void updateSaved() {
        String id = attachment != null ? attachment.getSavedImageId() : null;
        String name = id != null ? panel.savedImageNames.apply(id) : null;
        savedChip.setText(name);
        savedChip.setVisible(name != null);
        saveIcon.setIconLiteral(name != null ? "mdi2b-bookmark" : "mdi2b-bookmark-plus-outline");
        saveButton.setTooltip(new Tooltip(name != null ? I18nManager.getText("attachment.saved.tooltip", name)
                : I18nManager.getText("attachment.save.tooltip")));
        saveButton.setVisible(panel.onSaveImage != null);
        saveButton.setManaged(panel.onSaveImage != null);
    }

    private void updateUI() {
        boolean hasImage = attachment != null;

        placeholder.setVisible(!hasImage);
        placeholder.setManaged(!hasImage);

        imageView.setVisible(hasImage);
        imageView.setManaged(hasImage);

        // Update cursor based on state
        if (hasImage) {
            previewContainer.setStyle("-fx-background-color: -color-bg-inset; " +
                    "-fx-background-radius: 4px; " +
                    "-fx-border-color: -color-border-muted; " +
                    "-fx-border-width: 1px; " +
                    "-fx-border-style: solid; " +
                    "-fx-border-radius: 4px;");
        } else {
            previewContainer.setStyle("-fx-background-color: " + emptySlotBackground() + "; " +
                    "-fx-background-radius: 4px; " +
                    "-fx-border-color: -color-border-muted; " +
                    "-fx-border-width: 1px; " +
                    "-fx-border-style: dashed; " +
                    "-fx-border-radius: 4px; " +
                    "-fx-cursor: hand;");
        }

        if (hasImage) {
            loadPreviewImage();
        } else {
            imageView.setImage(null);
            previewSource = null;
            previewLoading = false;
            updateBusy();
        }

        // Update header with dimensions if image present
        int slotNumber = panel.imageSlots.indexOf(this) + 1;
        boolean showHeader = panel.maxImages.get() > 1;
        updateHeaderLabel(slotNumber, showHeader);
        updateSaved();
    }

    private void loadPreviewImage() {
        if (attachment == null || attachment.getImageFile() == null) return;

        /*  The same image made anew for another provider keeps its preview  */
        if (attachment.getSourceFile().equals(previewSource) && imageView.getImage() != null)
            return;
        previewSource = attachment.getSourceFile();

        /*  Decoded in the background with reasonable size, preserving aspect ratio; the view shows it when done  */
        Image image = new Image(attachment.getImageFile().toURI().toString(), 400, 400, true, true, true);
        image.errorProperty().addListener((obs, wasError, error) -> {
            if (error) {
                logger.warn("Failed to load preview image: {}", image.getException() != null
                        ? image.getException().getMessage() : attachment);
                previewDone(image);
            }
        });
        image.progressProperty().addListener((obs, before, progress) -> {
            if (progress.doubleValue() >= 1.0)
                previewDone(image);
        });
        imageView.setImage(image);
        previewLoading = image.getProgress() < 1.0 && !image.isError();
        updateBusy();
    }

    /*  the preview is read, or cannot be; one replaced meanwhile does not count  */
    private void previewDone(Image image) {
        if (imageView.getImage() != image)
            return;
        previewLoading = false;
        updateBusy();
    }

    private void openFileChooser() {
        FileChooser fileChooser = ImageInput.chooser();

        Window window = panel.getParentWindow();
        File selectedFile = fileChooser.showOpenDialog(window);

        if (selectedFile != null) {
            panel.attachImageToSlot(panel.imageSlots.indexOf(this), selectedFile);
        }
    }

    /*  removes the image; the slot goes with it unless it is the last slot left, which stays empty  */
    private void removeImage() {
        panel.removeSlot(this);
    }

    void updateTexts() {
        removeButton.setTooltip(new Tooltip(I18nManager.getText("attachment.remove")));
        updateSaved();
        // Update header label
        int slotNumber = panel.imageSlots.indexOf(this) + 1;
        boolean showHeader = panel.maxImages.get() > 1;
        updateHeaderLabel(slotNumber, showHeader);
    }

    void dispose() {
        loading = false;
        previewLoading = false;
        busyCircle.clear();
        imageView.setImage(null);
        attachment = null;
    }

    /*  an empty slot uses the field color of its panel, which is translucent over the window cloud  */
    private static String emptySlotBackground() {
        return "-color-bg-default";
    }
}
