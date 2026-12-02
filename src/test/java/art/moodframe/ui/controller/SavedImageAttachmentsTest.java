package art.moodframe.ui.controller;

import art.moodframe.database.TestDatabase;
import art.moodframe.model.GenerationModel;
import art.moodframe.model.SavedImage;
import art.moodframe.service.chat.ImageAttachmentService;
import art.moodframe.service.library.LibraryEvents;
import art.moodframe.service.library.SavedImageService;
import art.moodframe.service.library.TestLibraryServices;
import art.moodframe.ui.component.SavedImageChoice;
import art.moodframe.ui.dialog.SavedImageManageDialog;
import art.moodframe.ui.dialog.SavedImageSaveDialog;
import art.moodframe.ui.support.StatusSink;
import art.moodframe.util.I18nManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kordamp.ikonli.javafx.FontIcon;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The saved images at the attached images, off-screen: the bookmark of an attached image saves it in the dialog with
 * its instruction for the prompt, the choice "Saved" attaches a saved image into the next free square within the limit
 * of the model, marks it and removes it again, and "Reuse" attaches the saved images of an entry again although the
 * file first attached is gone; the window of the saved images edits the instruction and shows it in its tooltips.
 */
class SavedImageAttachmentsTest {

    @TempDir
    static Path tempDir;

    private static SavedImageService savedImages;
    private static final List<String> failures = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void startJavaFx() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        }
        catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
        TestDatabase.open(tempDir.resolve("db").resolve("attachments.db").toString());
        savedImages = TestLibraryServices.savedImages(tempDir.resolve("library-images"), new LibraryEvents());
    }

    @AfterAll
    static void closeWindows() throws Exception {
        onFx(() -> {
            for (Window window : List.copyOf(Window.getWindows()))
                window.hide();
            return null;
        });
    }

    @Test
    void savesChoosesAndReattachesSavedImages() throws Exception {
        GenerationAttachments attachments = onFx(() -> {
            GenerationAttachments part = new GenerationAttachments(new VBox(), () -> GenerationModel.FLUX2_PRO);
            part.setUp(new ImageAttachmentService(), new StatusSink() {
                @Override
                public void status(String message) {
                }

                @Override
                public void error(String message) {
                    failures.add(message);
                }
            }, new Host());
            part.useSavedImages(savedImages, Runnable::run, null);
            return part;
        });

        /*  The bookmark of an attached image opens the dialog; saved, the image shows its name  */
        File logo = image("acme-logo.png", Color.RED);
        onFx(() -> attachments.attach(logo));
        waitFor(() -> onFxQuietly(() -> attachments.panel().getAttachmentCount() == 1));
        Thread answer = answerDialog((DialogPane dialog) -> {
            ((TextField) dialog.lookup(".text-field")).setText("ACME Logo");
            instructionArea(dialog).setText("Show the lettering\nin white");
        });
        onFx(() -> {
            bookmark(attachments).fire();
            return null;
        });
        answer.join(15_000);
        waitFor(() -> onFxQuietly(() -> !attachments.savedImageIds().isEmpty()));
        SavedImage acme = savedImages.find("ACME Logo");
        assertNotNull(acme, "the dialog saved the image");
        assertEquals("Show the lettering\nin white", acme.instruction(), "the dialog saved the instruction");
        assertEquals(I18nManager.getText("saved.images.tooltip.instruction", acme.instruction()),
                onFx(() -> SavedImageChoice.tooltip(acme).getText()), "the tooltip of the choice shows it");
        assertEquals(List.of(acme.id()), onFx(attachments::savedImageIds));
        Label chip = onFx(() -> (Label) attachments.panel().lookup(".saved-image-chip"));
        assertTrue(onFx(chip::isVisible));
        assertEquals("ACME Logo", onFx(chip::getText));

        /*  "Saved" attaches another one into the next free square, checks the attached ones and removes them again  */
        SavedImage word = savedImages.save(image("word-mark.png", Color.BLUE).toPath(), "Word Mark", null, null)
                .image();
        SavedImageChoice choice = onFx(attachments::savedImageChoice);
        onFx(() -> {
            choice.load();
            return null;
        });
        assertEquals(List.of("ACME Logo", "Word Mark"), onFx(() -> shown(choice).stream().map(SavedImage::name)
                .toList()));
        choose(choice, word);
        waitFor(() -> onFxQuietly(() -> attachments.savedImageIds().size() == 2));
        assertEquals(List.of(acme.id(), word.id()), onFx(attachments::savedImageIds));
        assertEquals(Set.of(acme.id(), word.id()), checked(choice), "both are checked");
        choose(choice, acme);
        waitFor(() -> onFxQuietly(() -> attachments.savedImageIds().size() == 1));
        assertEquals(List.of(word.id()), onFx(attachments::savedImageIds));
        assertEquals(1, (int) onFx(() -> attachments.panel().getAttachmentCount()), "its square went with it");
        assertEquals(Set.of(word.id()), checked(choice));

        /*  A model that takes one image takes one saved image; another one is refused  */
        onFx(() -> {
            attachments.clearAll();
            attachments.setModel(GenerationModel.OMNI_720P);
            return null;
        });
        onFx(() -> null);
        choose(choice, word);
        waitFor(() -> onFxQuietly(() -> attachments.savedImageIds().size() == 1));
        choose(choice, acme);
        onFx(() -> null);
        assertEquals(List.of(word.id()), onFx(attachments::savedImageIds));
        assertTrue(failures.stream().anyMatch((String failure) -> failure.contains("(1 ")), failures::toString);

        /*  "Reuse" attaches the saved images of the entry again, from the library: the first file is gone  */
        onFx(() -> {
            attachments.setModel(GenerationModel.FLUX2_PRO);
            attachments.clearAll();
            return null;
        });
        Files.delete(logo.toPath());
        int missing = onFx(() -> attachments.reattach(List.of(acme.id(), word.id(), "gone")));
        assertEquals(1, missing, "an image no longer in use is counted");
        waitFor(() -> onFxQuietly(() -> attachments.savedImageIds().size() == 2));
        assertEquals(List.of(acme.id(), word.id()), onFx(attachments::savedImageIds));

        /*  Sent, each saved image stands at the position of its image, with its instruction  */
        waitFor(() -> onFxQuietly(() -> attachments.sent().base64().size() == 2));
        GenerationAttachments.Sent sent = onFx(attachments::sent);
        assertEquals(List.of(acme.id(), word.id()), sent.saved().stream().map(SavedImage::id).toList());
        assertEquals("Show the lettering\nin white", sent.saved().get(0).instruction());
        onFx(() -> {
            attachments.dispose();
            return null;
        });
    }

    /** The file an inspection converted goes once the library holds its copy; a file of the user stays. */
    @Test
    void theStoreDiscardsOnlyTheFileAnInspectionConverted() throws Exception {
        SavedImageStore store = new SavedImageStore(savedImages, Runnable::run);
        Path webp = Files.write(tempDir.resolve("harbor.webp"), java.util.Base64.getDecoder().decode(
                art.moodframe.util.TestImages.WEBP_LOSSLESS));
        SavedImageSaveDialog.Inspection converted = store.inspect(webp).get(20, TimeUnit.SECONDS);
        assertTrue(converted.converted());
        assertTrue(art.moodframe.util.TestImages.importedFiles().contains(converted.file()));
        SavedImage harbor = store.save(converted.file(), "Harbor", "", "").get(20, TimeUnit.SECONDS).image();
        store.discard(converted);
        assertFalse(Files.exists(converted.file()), "the converted file goes");
        assertTrue(Files.isRegularFile(savedImages.fileOf(harbor)), "the library keeps its copy");
        assertTrue(savedImages.moveToTrash(harbor.id()), "out of the way of the other tests");

        File png = image("pier.png", Color.CYAN);
        SavedImageSaveDialog.Inspection own = store.inspect(png.toPath()).get(20, TimeUnit.SECONDS);
        assertFalse(own.converted());
        store.discard(own);
        assertTrue(png.isFile() && Files.isRegularFile(webp), "the files of the user stay");
    }

    @Test
    void theWindowOfTheSavedImagesEditsTheInstructionAndShowsIt() throws Exception {
        SavedImage bottle = savedImages.save(image("bottle.png", Color.GREEN).toPath(), "Bottle", "a green bottle",
                "Keep the label").image();
        SavedImageManageDialog window = onFx(() -> new SavedImageManageDialog(null,
                new SavedImageStore(savedImages, Runnable::run), (SavedImage image) -> { }, null));

        /*  The tooltip of its tile shows the description, then the instruction; the search finds the instruction  */
        assertEquals("a green bottle\n\n" + I18nManager.getText("saved.images.tooltip.instruction", "Keep the label"),
                onFx(() -> tooltip(tile(window, "Bottle")).getText()));
        assertEquals(List.of("Bottle"), onFx(() -> {
            search(window, "the label");
            return tiles(window);
        }));
        onFx(() -> {
            search(window, "");
            return null;
        });

        /*  The edit shows the instruction and stores the changed one  */
        List<String> shown = new CopyOnWriteArrayList<>();
        Thread answer = answerDialog((DialogPane dialog) -> {
            TextArea area = instructionArea(dialog);
            shown.add(area.getText() + "|" + area.isVisible());
            area.setText("Keep the label readable");
        });
        Method edit = SavedImageManageDialog.class.getDeclaredMethod("edit", SavedImage.class);
        edit.setAccessible(true);
        onFx(() -> edit.invoke(window, bottle));
        answer.join(15_000);
        assertEquals(List.of("Keep the label|true"), shown);
        waitFor(() -> "Keep the label readable".equals(savedImages.find(bottle.id()).instruction()));
        assertEquals("a green bottle", savedImages.find(bottle.id()).description());

        /*  Its file added again only renames it: no instruction field, the instruction stays  */
        shown.clear();
        answer = answerDialog((DialogPane dialog) -> {
            shown.add(String.valueOf(instructionArea(dialog).isVisible()));
            ((TextField) dialog.lookup(".text-field")).setText("Green Bottle");
        });
        Method add = SavedImageManageDialog.class.getDeclaredMethod("add", Path.class);
        add.setAccessible(true);
        onFx(() -> add.invoke(window, tempDir.resolve("bottle.png")));
        answer.join(15_000);
        assertEquals(List.of("false"), shown);
        waitFor(() -> "Green Bottle".equals(savedImages.find(bottle.id()).name()));
        assertEquals("Keep the label readable", savedImages.find(bottle.id()).instruction());
        onFx(() -> {
            window.close();
            return null;
        });

        /*  gone again, as the other test lists all saved images  */
        assertTrue(savedImages.moveToTrash(bottle.id()));
        assertTrue(savedImages.deletePermanently(bottle.id()));
    }

    /*  the tile of a saved image in the window, by its name  */
    private static VBox tile(SavedImageManageDialog window, String name) throws Exception {
        for (VBox tile : imageTiles(window))
            if (name.equals(((Label) tile.getChildren().get(1)).getText()))
                return tile;
        throw new AssertionError("no tile " + name);
    }

    /*  the names of the tiles the window shows  */
    private static List<String> tiles(SavedImageManageDialog window) throws Exception {
        return imageTiles(window).stream().map((VBox tile) -> ((Label) tile.getChildren().get(1)).getText()).toList();
    }

    /*  the tiles of the images: a picture, then the name; without the tile that adds one  */
    private static List<VBox> imageTiles(SavedImageManageDialog window) throws Exception {
        return tilePane(window).getChildren().stream().filter((Node node) -> node instanceof VBox tile
                && tile.getChildren().get(0) instanceof StackPane).map((Node node) -> (VBox) node).toList();
    }

    private static FlowPane tilePane(SavedImageManageDialog window) throws Exception {
        Field tiles = SavedImageManageDialog.class.getDeclaredField("tiles");
        tiles.setAccessible(true);
        return (FlowPane) tiles.get(window);
    }

    private static void search(SavedImageManageDialog window, String text) throws Exception {
        Field search = SavedImageManageDialog.class.getDeclaredField("searchField");
        search.setAccessible(true);
        ((TextField) search.get(window)).setText(text);
    }

    private static Tooltip tooltip(Node node) {
        return (Tooltip) node.getProperties().get("javafx.scene.control.Tooltip");
    }

    /*  the field of the instruction for the prompt in the dialog that saves an image  */
    private static TextArea instructionArea(DialogPane dialog) {
        for (Node node : dialog.lookupAll(".text-area"))
            if (node instanceof TextArea area && I18nManager.getText("saved.image.dialog.instruction.placeholder")
                    .equals(area.getPromptText()))
                return area;
        throw new AssertionError("no instruction field");
    }

    /*  the bookmark of the first square that holds an image not saved yet  */
    private static Button bookmark(GenerationAttachments attachments) {
        for (Node node : attachments.panel().lookupAll(".icon-button"))
            if (node instanceof Button button && button.getGraphic() instanceof FontIcon icon
                    && icon.getIconLiteral().equals("mdi2b-bookmark-plus-outline") && button.isVisible())
                return button;
        throw new AssertionError("no bookmark");
    }

    /*  answers the dialog that saves an image once it is up: fills it in and saves  */
    private static Thread answerDialog(Consumer<DialogPane> fill) {
        Thread answer = new Thread(() -> {
            long until = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < until) {
                boolean done = onFxQuietly(() -> {
                    for (Window window : List.copyOf(Window.getWindows())) {
                        Node pane = window.isShowing() && window.getScene() != null
                                ? window.getScene().getRoot().lookup(".dialog-pane") : null;
                        if (pane instanceof DialogPane dialog) {
                            fill.accept(dialog);
                            ((Button) dialog.lookupButton(dialog.getButtonTypes().get(0))).fire();
                            return true;
                        }
                    }
                    return false;
                });
                if (done)
                    return;
                sleep(50);
            }
        });
        answer.setDaemon(true);
        answer.start();
        return answer;
    }

    @SuppressWarnings("unchecked")
    private static List<SavedImage> shown(SavedImageChoice choice) throws Exception {
        Method shown = SavedImageChoice.class.getDeclaredMethod("shown");
        shown.setAccessible(true);
        return (List<SavedImage>) shown.invoke(choice);
    }

    /*  the saved images the choice checks once opened again  */
    @SuppressWarnings("unchecked")
    private static Set<String> checked(SavedImageChoice choice) throws Exception {
        Field attached = SavedImageChoice.class.getDeclaredField("attached");
        attached.setAccessible(true);
        return onFx(() -> {
            choice.load();
            return (Set<String>) attached.get(choice);
        });
    }

    /*  a click on an image of the choice  */
    private static void choose(SavedImageChoice choice, SavedImage image) throws Exception {
        Method choose = SavedImageChoice.class.getDeclaredMethod("choose", SavedImage.class);
        choose.setAccessible(true);
        onFx(() -> choose.invoke(choice, image));
    }

    private static File image(String name, Color color) throws Exception {
        File file = tempDir.resolve(name).toFile();
        BufferedImage image = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 40; x++)
            for (int y = 0; y < 20; y++)
                image.setRGB(x, y, color.getRGB());
        ImageIO.write(image, "png", file);
        return file;
    }

    private static void waitFor(BooleanSupplier condition) {
        long until = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < until)
            sleep(20);
        assertTrue(condition.getAsBoolean(), "within 10 seconds");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean onFxQuietly(Callable<Boolean> step) {
        try {
            return Boolean.TRUE.equals(onFx(step));
        }
        catch (Exception e) {
            return false;
        }
    }

    private static <T> T onFx(Callable<T> step) throws Exception {
        FutureTask<T> task = new FutureTask<>(step);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    /*  the generation panel, which the test does not watch  */
    private static class Host implements GenerationAttachments.Host {

        @Override
        public void imageAttached() {
        }

        @Override
        public void attachmentChanged(boolean hasAttachment, File firstImage) {
        }

        @Override
        public void imagesChanged(int imageCount) {
        }

        @Override
        public void moodFromImage(File image) {
        }
    }
}
