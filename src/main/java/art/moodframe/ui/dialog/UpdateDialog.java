package art.moodframe.ui.dialog;

import art.moodframe.service.UpdateCheckService;
import art.moodframe.ui.component.DialogButtons;
import art.moodframe.util.I18nManager;
import art.moodframe.ui.support.DiskWorker;
import art.moodframe.ui.support.SystemOpen;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.concurrent.CompletableFuture;

/**
 * Dialog with the installed and the available version of MoodFrame. A newer version comes with the steps for the
 * package -- on macOS and Windows, where Conveyor's update at the start failed, the download page; on Linux apt for
 * the .deb, the Arch package anew from the repository or, once it is in the AUR, yay or paru, the new archive for the
 * .tar.gz -- and a button to hide the hint for this version. A second dialog tells how to get from the emulated Intel
 * version to the one for ARM.
 *
 * @since 2.1.0
 */
public final class UpdateDialog {

    private static final double WIDTH = 480;

    private UpdateDialog() {
    }

    /**
     * Shows the dialog and fills in the available version as soon as the check is done.
     *
     * @param owner the window the dialog belongs to
     * @param updates the update check
     * @param check the running or finished check
     * @return true if the user hid the hint for the available version
     */
    public static boolean showAndWait(Window owner, UpdateCheckService updates,
            CompletableFuture<UpdateCheckService.Result> check) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle(I18nManager.getText("update.title"));
        alert.setHeaderText(I18nManager.getText("update.checking"));
        alert.getDialogPane().setPrefWidth(WIDTH);

        Label available = new Label("…");
        GridPane versions = new GridPane();
        versions.setHgap(12);
        versions.setVgap(4);
        versions.addRow(0, new Label(I18nManager.getText("update.installed")), new Label(updates.installedVersion()));
        versions.addRow(1, new Label(I18nManager.getText("update.available")), available);
        VBox content = new VBox(12, versions);
        alert.getDialogPane().setContent(content);

        ButtonType close = DialogButtons.close();
        ButtonType dismiss = new ButtonType(I18nManager.getText("update.dismiss"), ButtonBar.ButtonData.OTHER);
        alert.getButtonTypes().setAll(close);

        /*  The package is told off the UI thread, as it asks pacman  */
        CompletableFuture<UpdateCheckService.Package> packageKind =
                CompletableFuture.supplyAsync(() -> updates.isLinux() ? updates.packageKind() : null,
                        DiskWorker.get());
        check.thenAcceptBoth(packageKind,
                (UpdateCheckService.Result result, UpdateCheckService.Package kind) -> Platform.runLater(() -> {
            if (result.available() == null) {
                alert.setHeaderText(I18nManager.getText("update.failed"));
                available.setText("–");
                return;
            }
            available.setText(result.available());
            if (!result.isNewer()) {
                alert.setHeaderText(I18nManager.getText("update.current"));
                return;
            }
            alert.setHeaderText(I18nManager.getText("update.newer", result.available()));
            content.getChildren().add(steps(kind));
            alert.getButtonTypes().setAll(dismiss, close);

            /*  The long label keeps its width instead of being cut to the size of "Close"  */
            ButtonBar.setButtonUniformSize(alert.getDialogPane().lookupButton(dismiss), false);
            if (alert.getDialogPane().getScene().getWindow() != null)
                alert.getDialogPane().getScene().getWindow().sizeToScene();
        }));

        if (alert.showAndWait().orElse(close) != dismiss)
            return false;
        updates.dismiss(check.join().available());
        return true;
    }

    /**
     * Shows how to replace the Intel version, which Windows emulates on ARM, by the version for ARM.
     *
     * @param owner the window the dialog belongs to
     * @param updates the update check
     * @return true if the user hid the hint
     */
    public static boolean showArmAndWait(Window owner, UpdateCheckService updates) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle(I18nManager.getText("update.title"));
        alert.setHeaderText(I18nManager.getText("update.arm.header"));
        alert.getDialogPane().setPrefWidth(WIDTH);
        alert.getDialogPane().setContent(armSteps());

        ButtonType close = DialogButtons.close();
        ButtonType dismiss = new ButtonType(I18nManager.getText("update.arm.dismiss"), ButtonBar.ButtonData.OTHER);
        alert.getButtonTypes().setAll(dismiss, close);
        ButtonBar.setButtonUniformSize(alert.getDialogPane().lookupButton(dismiss), false);
        if (alert.showAndWait().orElse(close) != dismiss)
            return false;
        updates.dismissArmHint();
        return true;
    }

    /*  The steps to the version for ARM: uninstall, then the download page; what stays and what differs  */
    static VBox armSteps() {
        return new VBox(6, wrapped(I18nManager.getText("update.arm.steps")), installLink(),
                wrapped(I18nManager.getText("update.arm.notes")));
    }

    private static Hyperlink installLink() {
        Hyperlink link = new Hyperlink(UpdateCheckService.INSTALL_URL);
        link.setOnAction((event) -> SystemOpen.browse(UpdateCheckService.INSTALL_URL));
        return link;
    }

    /*  The steps of the update: the download page for macOS and Windows (no package), the apt, makepkg or yay command
        to copy, or the new archive with the link to the download  */
    static VBox steps(UpdateCheckService.Package kind) {
        if (kind == null)
            return new VBox(6, wrapped(I18nManager.getText("update.conveyor")), installLink());
        else if (kind == UpdateCheckService.Package.DEB) {
            TextField command = new TextField(UpdateCheckService.APT_COMMAND);
            command.setEditable(false);
            return new VBox(6, wrapped(I18nManager.getText("update.deb")), command);
        }
        else if (kind == UpdateCheckService.Package.AUR) {
            TextField command = new TextField(UpdateCheckService.AUR_PUBLISHED
                    ? UpdateCheckService.AUR_COMMAND : UpdateCheckService.MAKEPKG_COMMAND);
            command.setEditable(false);
            return new VBox(6, wrapped(I18nManager.getText(UpdateCheckService.AUR_PUBLISHED
                    ? "update.aur" : "update.arch")), command);
        }
        else
            return new VBox(6, wrapped(I18nManager.getText("update.tarball")), installLink());
    }

    private static Label wrapped(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(WIDTH - 40);
        return label;
    }
}
