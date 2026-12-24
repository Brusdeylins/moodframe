package art.moodframe.ui.component;

import art.moodframe.model.GenerationModel;
import art.moodframe.util.I18nManager;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.geometry.Insets;

/**
 * UI component for Gemini Phase 2 Advanced Features.
 * Provides the switches of Google Search grounding and, for Nano Banana 3, of the image search grounding (only while
 * the Google Search is on) and of the transparent background.
 *
 * NOTE: Reasoning Quality has been moved to general parameters (always visible).
 * Only visible when a Gemini model is selected.
 *
 * @author Matthias Brusdeylins
 * @since 1.6.0
 */
public class GeminiAdvancedFeaturesSection extends VBox {

    private final CheckBox enableSearchGrounding;
    private final CheckBox enableImageSearch;
    private final CheckBox transparentBackground;

    /*  whether the transparent background was switched on for an attached image, not by the user  */
    private boolean transparentForImage;

    public GeminiAdvancedFeaturesSection() {
        super(15); // 15px spacing between sections, like other parameters
        getStyleClass().add("gemini-advanced-section");
        setPadding(new Insets(0)); // No padding, integrated like other parameters

        // Google Search Grounding - styled like other parameters, explained in its tooltip
        enableSearchGrounding = new CheckBox();
        enableSearchGrounding.setTooltip(new Tooltip());

        /*  The image search grounds in addition to the Google Search, so it is only enabled while that is on  */
        enableImageSearch = new CheckBox();
        enableImageSearch.setTooltip(new Tooltip());
        enableImageSearch.disableProperty().bind(enableSearchGrounding.selectedProperty().not());
        transparentBackground = new CheckBox();
        transparentBackground.setTooltip(new Tooltip());
        transparentBackground.setOnAction((event) -> transparentForImage = false);
        updateTexts();
        showModel(null);

        // Add sections without title and separators (like other parameters)
        // Note: Text Rendering Info removed as it's now shown in the prompt input field
        getChildren().addAll(
            enableSearchGrounding,
            enableImageSearch,
            transparentBackground
        );
    }

    /** Shows the texts of the switches and their tooltips in the current language. */
    public void updateTexts() {
        enableSearchGrounding.setText(I18nManager.getText("input.gemini.search"));
        enableSearchGrounding.getTooltip().setText(I18nManager.getText("input.gemini.search.hint"));
        enableImageSearch.setText(I18nManager.getText("input.gemini.image.search"));
        enableImageSearch.getTooltip().setText(I18nManager.getText("input.gemini.image.search.hint"));
        transparentBackground.setText(I18nManager.getText("input.gemini.transparent"));
        transparentBackground.getTooltip().setText(I18nManager.getText("input.gemini.transparent.hint"));
    }

    /**
     * Shows the switches the model takes: the image search and the transparent background only for Nano Banana 3.
     *
     * @param model the selected model, null for an unknown item
     */
    public void showModel(GenerationModel model) {
        boolean imageSearch = model != null && model.supportsImageSearch();
        boolean transparent = model != null && model.supportsTransparentBackground();
        enableImageSearch.setVisible(imageSearch);
        enableImageSearch.setManaged(imageSearch);
        transparentBackground.setVisible(transparent);
        transparentBackground.setManaged(transparent);
    }

    /**
     * Gets whether Google Search grounding is enabled.
     *
     * @return true if enabled
     */
    public boolean isSearchGroundingEnabled() {
        return enableSearchGrounding.isSelected();
    }

    /**
     * Sets whether Google Search grounding is enabled.
     *
     * @param enabled true to enable
     */
    public void setSearchGroundingEnabled(boolean enabled) {
        enableSearchGrounding.setSelected(enabled);
    }

    /**
     * Gets whether the image search grounding is switched on; it counts only while the Google Search is on.
     *
     * @return true if both are on
     */
    public boolean isImageSearchEnabled() {
        return enableImageSearch.isSelected() && enableSearchGrounding.isSelected();
    }

    /**
     * Sets whether the image search grounding is switched on.
     *
     * @param enabled true to switch it on
     */
    public void setImageSearchEnabled(boolean enabled) {
        enableImageSearch.setSelected(enabled);
    }

    /**
     * Gets whether the image is made with a transparent background.
     *
     * @return true if switched on
     */
    public boolean isTransparentBackground() {
        return transparentBackground.isSelected();
    }

    /**
     * Sets whether the image is made with a transparent background.
     *
     * @param enabled true to switch it on
     */
    public void setTransparentBackground(boolean enabled) {
        transparentBackground.setSelected(enabled);
    }

    /**
     * Follows the attached image: a transparent one switches the transparent background on, and once it is gone, off
     * again; a choice of the user stays.
     *
     * @param transparent whether the image attached as the only one is transparent
     */
    public void followImage(boolean transparent) {
        if (transparent && !transparentBackground.isSelected()) {
            transparentBackground.setSelected(true);
            transparentForImage = true;
        }
        else if (!transparent && transparentForImage) {
            transparentBackground.setSelected(false);
            transparentForImage = false;
        }
    }

    /**
     * Resets all controls to default values.
     */
    public void reset() {
        enableSearchGrounding.setSelected(false);
        enableImageSearch.setSelected(false);
        transparentBackground.setSelected(false);
        transparentForImage = false;
    }

    /**
     * Gets the search grounding checkbox for persistence listeners.
     *
     * @return the CheckBox control
     */
    public CheckBox getSearchGroundingCheckBox() {
        return enableSearchGrounding;
    }

    /**
     * Gets the image search checkbox for persistence listeners.
     *
     * @return the CheckBox control
     */
    public CheckBox getImageSearchCheckBox() {
        return enableImageSearch;
    }

}
