package art.moodframe.ui.component;

import art.moodframe.model.AttachedImage;
import art.moodframe.model.GenerationModel;
import art.moodframe.service.chat.BlockedAttachmentService;
import art.moodframe.service.chat.ImageAttachmentService;
import art.moodframe.ui.support.ImageInput;
import art.moodframe.util.I18nManager;
import art.moodframe.util.TestImages;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kordamp.ikonli.javafx.FontIcon;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The attached images move up when one goes, off-screen: removing the first image leaves no empty slot before the
 * others, a smaller limit drops only the images behind it, and a saved image keeps its name and bookmark as it moves.
 * While an image is taken in, its slot shows the progress circle and the panel takes no further image.
 */
class MultiImageAttachmentPanelTest {

    @TempDir
    static Path tempDir;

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
    }

    @Test
    void removingTheFirstImageMovesTheOthersUp() throws Exception {
        MultiImageAttachmentPanel panel = onFx(() -> {
            MultiImageAttachmentPanel created = new MultiImageAttachmentPanel();
            created.setAttachmentService(new ImageAttachmentService());
            created.setOnSaveImage((AttachedImage attachment) -> { });
            created.setSavedImageNames((String id) -> id.equals("logo-id") ? "ACME Logo" : null);
            created.setCurrentModel(GenerationModel.FLUX2_PRO);
            return created;
        });
        File one = image("one.png", Color.RED);
        File two = image("two.png", Color.GREEN);
        File three = image("three.png", Color.BLUE);
        attach(panel, one, null);
        attach(panel, two, "logo-id");
        attach(panel, three, null);
        assertEquals(List.of(one, two, three), onFx(() -> files(panel)));

        /*  Image 1 goes with its slot: the others sit on slot 1 and 2, no empty slot before them  */
        onFx(() -> {
            panel.removeSlot(panel.imageSlots.get(0));
            return null;
        });
        assertEquals(List.of(two, three), onFx(() -> files(panel)));
        assertEquals(2, (int) onFx(() -> panel.imageSlots.size()));
        assertTrue(onFx(() -> panel.imageSlots.stream().allMatch(ImageSlot::hasImage)), "no empty slot before them");
        assertEquals("logo-id", onFx(() -> panel.imageSlots.get(0).attachment().getSavedImageId()));
        assertEquals("ACME Logo", onFx(() -> chip(panel.imageSlots.get(0)).getText()));
        assertTrue(onFx(() -> chip(panel.imageSlots.get(0)).isVisible()), "the saved image keeps its chip");
        assertFalse(onFx(() -> chip(panel.imageSlots.get(1)).isVisible()));

        /*  A limit of 2 keeps both, a model of one image keeps the first one with its chip  */
        onFx(() -> {
            panel.setMaxImages(2);
            return null;
        });
        assertEquals(List.of(two, three), onFx(() -> files(panel)));
        onFx(() -> {
            panel.setCurrentModel(GenerationModel.OMNI_720P);
            return null;
        });
        onFx(() -> null);
        assertEquals(List.of(two), onFx(() -> files(panel)));
        assertEquals("ACME Logo", onFx(() -> chip(panel.imageSlots.get(0)).getText()));

        /*  The last image gone, one empty slot stays  */
        onFx(() -> {
            panel.removeSlot(panel.imageSlots.get(0));
            return null;
        });
        assertEquals(List.of(), onFx(() -> files(panel)));
        assertEquals(1, (int) onFx(() -> panel.imageSlots.size()));
        assertFalse(onFx(() -> panel.imageSlots.get(0).hasImage()));
        onFx(() -> {
            panel.dispose();
            return null;
        });
    }

    /**
     * Pasting deletes only the files MoodFrame wrote for it: a copied file of the user stays, also already attached or
     * with the only slot full and named like a pasted one; pasted pixels go as a duplicate, at the limit, and once let
     * go.
     */
    @Test
    void pasteDeletesOnlyTheFilesMoodFrameWroteForIt() throws Exception {
        MultiImageAttachmentPanel panel = onFx(() -> {
            MultiImageAttachmentPanel created = new MultiImageAttachmentPanel();
            created.setAttachmentService(new ImageAttachmentService());
            created.setCurrentModel(GenerationModel.OMNI_720P);
            return created;
        });
        List<String> messages = new CopyOnWriteArrayList<>();
        onFx(() -> {
            panel.onError = messages::add;
            return null;
        });
        String full = I18nManager.getText("attachment.max.reached", 1);
        String duplicate = I18nManager.getText("attachment.paste.duplicate");

        /*  Copied files of the user: one attached already, one with the only slot full  */
        File own = image("clipboard-own.png", Color.RED);
        File other = image("clipboard-other.png", Color.GREEN);
        assertTrue(onFx(() -> panel.attachImageToSlot(0, own)).get(20, TimeUnit.SECONDS));
        assertEquals(duplicate, paste(panel, messages, (ClipboardContent content) -> content.putFiles(List.of(own))));
        assertEquals(full, paste(panel, messages, (ClipboardContent content) -> content.putFiles(List.of(other))));
        onFx(() -> {
            panel.clearAllAttachments();
            return null;
        });

        /*  Pixels: attached as a file of MoodFrame, which alone goes as a duplicate, at the limit and once let go  */
        Image blue = new Image(image("blue.png", Color.BLUE).toURI().toString());
        Image yellow = new Image(image("yellow.png", Color.YELLOW).toURI().toString());
        onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putImage(blue);
            Clipboard.getSystemClipboard().setContent(content);
            panel.pasteFromClipboard();
            return null;
        });
        waitUntil(() -> onFx(panel::getAttachmentCount) == 1);
        Path pasted = onFx(() -> panel.getAttachedImages().get(0).getSourceFile().toPath());
        Set<Path> kept = TestImages.importedFiles();
        assertTrue(kept.contains(pasted), "the pasted pixels are a converted file: " + pasted);
        assertEquals(duplicate, paste(panel, messages, (ClipboardContent content) -> content.putImage(blue)));
        assertEquals(kept, TestImages.importedFiles(), "the duplicate is gone");
        assertEquals(full, paste(panel, messages, (ClipboardContent content) -> content.putImage(yellow)));
        waitUntil(() -> TestImages.importedFiles().equals(kept));
        onFx(() -> {
            panel.clearAllAttachments();
            return null;
        });
        waitUntil(() -> !Files.exists(pasted));
        assertTrue(own.isFile() && other.isFile(), "the files of the user stay");
        onFx(() -> {
            Clipboard.getSystemClipboard().clear();
            panel.dispose();
            return null;
        });
    }

    /** A transparent PNG above 10 MB stays a PNG and lands in its slot with Gemini, which takes 20 MB. */
    @Test
    void aLargeTransparentPngIsAttachedForGemini() throws Exception {
        BufferedImage cutOut = new BufferedImage(1800, 1800, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int y = 0; y < cutOut.getHeight(); y++)
            for (int x = 0; x < cutOut.getWidth(); x++)
                cutOut.setRGB(x, y, random.nextInt());
        File file = tempDir.resolve("large-cut-out.png").toFile();
        ImageIO.write(cutOut, "png", file);
        assertTrue(file.length() > ImageAttachmentService.DEFAULT_MAX_FILE_SIZE, "size " + file.length());
        MultiImageAttachmentPanel panel = onFx(() -> {
            MultiImageAttachmentPanel created = new MultiImageAttachmentPanel();
            created.setAttachmentService(new ImageAttachmentService());
            created.setCurrentModel(GenerationModel.NANO_BANANA3_1K);
            return created;
        });

        assertTrue(onFx(() -> panel.attachImageToSlot(0, file)).get(20, TimeUnit.SECONDS));
        assertEquals(List.of(file), onFx(() -> files(panel)));
        assertEquals("image/png", onFx(() -> panel.getAttachedImages().get(0).getMimeType()));

        /*  FLUX takes 10 MB: a smaller copy, still transparent; back at Gemini the original is sent again  */
        switchModel(panel, GenerationModel.FLUX2_PRO);
        AttachedImage small = onFx(() -> panel.getAttachedImages().get(0));
        assertEquals(file, small.getSourceFile());
        assertTrue(small.getImageFile().length() <= ImageAttachmentService.DEFAULT_MAX_FILE_SIZE,
                "size " + small.getImageFile().length());
        assertEquals("image/png", small.getMimeType());
        assertTrue(small.isReadyForTransmission());
        switchModel(panel, GenerationModel.NANO_BANANA3_1K);
        assertEquals(List.of(file), onFx(() -> files(panel)));
        onFx(() -> {
            panel.dispose();
            return null;
        });
    }

    /*  chooses a model and waits until the images fit it  */
    private static void switchModel(MultiImageAttachmentPanel panel, GenerationModel model) throws Exception {
        onFx(() -> {
            panel.setCurrentModel(model);
            return null;
        });
        onFx(() -> null);
        waitUntil(() -> onFx(() -> !panel.isBusy()));
    }

    /**
     * An SVG copied as text enables the paste button once the mouse comes to the panel, other text does not; pasted,
     * it is attached as a PNG with its long edge at 2048 px.
     */
    @Test
    void anSvgCopiedAsTextIsPastedAsPng() throws Exception {
        MultiImageAttachmentPanel panel = onFx(() -> {
            MultiImageAttachmentPanel created = new MultiImageAttachmentPanel();
            created.setAttachmentService(new ImageAttachmentService());
            created.setCurrentModel(GenerationModel.FLUX2_PRO);
            return created;
        });
        Button paste = onFx(() -> panel.lookupAll(".button").stream()
                .filter((Node node) -> node instanceof Button button && button.getGraphic() instanceof FontIcon icon
                        && icon.getIconLiteral().equals("mdi2c-clipboard-arrow-down-outline"))
                .map(Button.class::cast).findFirst().orElseThrow());

        copyText(panel, "just a note");
        assertTrue(onFx(paste::isDisabled), "plain text is no image");
        copyText(panel, "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"20\" height=\"10\">"
                + "<rect width=\"20\" height=\"10\" fill=\"#c00\"/></svg>");
        assertFalse(onFx(paste::isDisabled), "an SVG as text is an image");

        onFx(() -> {
            paste.fire();
            return null;
        });
        waitUntil(() -> onFx(panel::getAttachmentCount) == 1);
        AttachedImage attached = onFx(() -> panel.getAttachedImages().get(0));
        assertEquals("image/png", attached.getMimeType());
        assertEquals(2048, attached.getWidth());
        assertEquals(1024, attached.getHeight());
        onFx(() -> {
            Clipboard.getSystemClipboard().clear();
            panel.clearAllAttachments();
            panel.dispose();
            return null;
        });
    }

    /**
     * While an image is taken in, the panel is busy at once and its slot shows the progress circle after the show
     * delay; a paste meanwhile starts no import. Once the image is ready it shows and the panel is idle; a failing
     * replacement leaves the old image, takes the circle away and shows the message.
     */
    @Test
    void aRunningImportShowsTheCircleAndTakesNoFurtherImage() throws Exception {
        BlockedAttachmentService service = new BlockedAttachmentService();
        List<String> messages = new CopyOnWriteArrayList<>();
        MultiImageAttachmentPanel panel = blockedPanel(service, messages);
        File one = image("busy-one.png", Color.RED);
        File two = image("busy-two.png", Color.GREEN);

        onFx(() -> panel.attachImageToSlot(0, one));
        assertTrue(onFx(panel::isBusy), "busy at once, also before the circle shows");
        waitUntil(() -> onFx(() -> panel.imageSlots.get(0).showsBusyCircle()));
        assertTrue(onFx(() -> pasteButton(panel).isDisabled()), "the paste button waits");

        /*  a paste meanwhile starts no import  */
        onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putFiles(List.of(two));
            Clipboard.getSystemClipboard().setContent(content);
            panel.pasteFromClipboard();
            return null;
        });

        /*  a click (the file chooser) and a drop on a slot do nothing, the drag over is not accepted  */
        Dragboard board = mock(Dragboard.class);
        when(board.hasFiles()).thenReturn(true);
        when(board.getFiles()).thenReturn(List.of(two));
        when(board.getTransferModes()).thenReturn(Set.of(TransferMode.COPY));
        Node area = onFx(() -> panel.imageSlots.get(0).getChildren().get(1));
        DragEvent over = new DragEvent(DragEvent.DRAG_OVER, board, 0, 0, 0, 0, TransferMode.COPY, null, null, null);
        onFx(() -> {
            Event.fireEvent(area, new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1, false,
                    false, false, false, true, false, false, false, false, true, null));
            Event.fireEvent(area, over);
            Event.fireEvent(area, new DragEvent(DragEvent.DRAG_DROPPED, board, 0, 0, 0, 0, TransferMode.COPY, null,
                    null, null));
            return null;
        });
        assertEquals(null, over.getAcceptedTransferMode(), "the drag over shows no accept");
        Thread.sleep(200);
        assertEquals(1, service.started(), "only the first image is taken in");

        service.ready(0);
        waitUntil(() -> onFx(() -> !panel.isBusy() && panel.getAttachmentCount() == 1));
        assertEquals(List.of(one), onFx(() -> files(panel)));
        waitUntil(() -> onFx(() -> !panel.imageSlots.get(0).showsBusyCircle()));

        /*  a failing replacement: the old image stays, dimmed meanwhile  */
        onFx(() -> panel.attachImageToSlot(0, two));
        assertTrue(onFx(() -> panel.imageSlots.get(0).isLoading()));
        service.fail(1, new IOException("unreadable"));
        waitUntil(() -> onFx(() -> !panel.isBusy()) && messages.size() == 1);
        assertEquals(ImageInput.message(new IOException("unreadable")), messages.get(0));
        assertEquals(List.of(one), onFx(() -> files(panel)), "the slot stays as it was");
        waitUntil(() -> onFx(() -> !panel.imageSlots.get(0).showsBusyCircle()));
        onFx(() -> {
            Clipboard.getSystemClipboard().clear();
            panel.dispose();
            return null;
        });
    }

    /** A model switch drops the running import: busy ends at once and the image does not land, also at a lower limit. */
    @Test
    void aModelSwitchDropsTheRunningImport() throws Exception {
        BlockedAttachmentService service = new BlockedAttachmentService();
        MultiImageAttachmentPanel panel = blockedPanel(service, new CopyOnWriteArrayList<>());
        File one = image("drop-one.png", Color.RED);
        File two = image("drop-two.png", Color.GREEN);

        /*  all attachments cleared, as by a provider that takes no images  */
        CompletableFuture<Boolean> cleared = onFx(() -> panel.attachImageToSlot(0, one));
        onFx(() -> {
            panel.clearAllAttachments();
            return null;
        });
        assertFalse(onFx(panel::isBusy), "busy ends at once");
        assertFalse(onFx(() -> panel.imageSlots.get(0).isLoading()), "the circle goes");
        service.ready(0);
        assertFalse(cleared.get(20, TimeUnit.SECONDS), "the dropped image does not land");
        assertEquals(0, (int) onFx(panel::getAttachmentCount));

        /*  a lower limit, which the image taken in no longer fits  */
        CompletableFuture<Boolean> first = onFx(() -> panel.attachSavedImage(one, null));
        service.ready(1);
        assertTrue(first.get(20, TimeUnit.SECONDS));
        CompletableFuture<Boolean> second = onFx(() -> panel.attachSavedImage(two, null));
        assertTrue(onFx(panel::isBusy));
        onFx(() -> {
            panel.setMaxImages(1);
            return null;
        });
        assertFalse(onFx(panel::isBusy), "busy ends at once");
        service.ready(2);
        assertFalse(second.get(20, TimeUnit.SECONDS), "the image above the limit does not land");
        assertEquals(List.of(one), onFx(() -> files(panel)));
        onFx(() -> {
            panel.dispose();
            return null;
        });
    }

    /** Removing another image meanwhile keeps the import, which lands in its own slot, wherever that is then. */
    @Test
    void anImportLandsInItsOwnSlotWhenAnotherGoes() throws Exception {
        BlockedAttachmentService service = new BlockedAttachmentService();
        MultiImageAttachmentPanel panel = blockedPanel(service, new CopyOnWriteArrayList<>());
        File one = image("own-one.png", Color.RED);
        File two = image("own-two.png", Color.GREEN);
        File three = image("own-three.png", Color.BLUE);
        for (File file : List.of(one, two)) {
            CompletableFuture<Boolean> attached = onFx(() -> panel.attachSavedImage(file, null));
            service.ready(service.started() - 1);
            assertTrue(attached.get(20, TimeUnit.SECONDS));
        }

        CompletableFuture<Boolean> third = onFx(() -> panel.attachSavedImage(three, null));
        onFx(() -> {
            panel.removeSlot(panel.imageSlots.get(0));
            return null;
        });
        assertTrue(onFx(panel::isBusy), "removing another image keeps the import");
        service.ready(2);
        assertTrue(third.get(20, TimeUnit.SECONDS));
        assertEquals(List.of(two, three), onFx(() -> files(panel)));
        assertEquals(2, (int) onFx(() -> panel.imageSlots.size()), "no empty slot is left behind");
        onFx(() -> {
            panel.dispose();
            return null;
        });
    }

    /*  a panel for FLUX.2 (8 images) whose imports wait for the test, with its error messages  */
    private static MultiImageAttachmentPanel blockedPanel(BlockedAttachmentService service, List<String> messages)
            throws Exception {
        MultiImageAttachmentPanel panel = onFx(() -> {
            MultiImageAttachmentPanel created = new MultiImageAttachmentPanel();
            created.setAttachmentService(service);
            created.setOnError(messages::add);
            created.setCurrentModel(GenerationModel.FLUX2_PRO);
            return created;
        });
        waitUntil(() -> onFx(() -> panel.maxImages.get() == GenerationModel.FLUX2_PRO.getMaxInputImages()));
        return panel;
    }

    private static Button pasteButton(MultiImageAttachmentPanel panel) {
        return panel.lookupAll(".button").stream().map(Button.class::cast)
                .filter((Button button) -> button.getGraphic() instanceof FontIcon icon
                        && "mdi2c-clipboard-arrow-down-outline".equals(icon.getIconLiteral()))
                .findFirst().orElseThrow();
    }

    /*  puts text on the clipboard and moves the mouse to the panel, which checks the text  */
    private static void copyText(MultiImageAttachmentPanel panel, String text) throws Exception {
        onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            Clipboard.getSystemClipboard().setContent(content);
            Event.fireEvent(panel, new MouseEvent(MouseEvent.MOUSE_ENTERED, 0, 0, 0, 0, MouseButton.NONE, 0, false,
                    false, false, false, false, false, false, false, false, false, null));
            return null;
        });
    }

    /*  puts content on the clipboard, pastes it and gives the message the paste ends with  */
    private static String paste(MultiImageAttachmentPanel panel, List<String> messages,
            Consumer<ClipboardContent> fill) throws Exception {
        int before = messages.size();
        onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            fill.accept(content);
            Clipboard.getSystemClipboard().setContent(content);
            panel.pasteFromClipboard();
            return null;
        });
        waitUntil(() -> messages.size() > before);
        return messages.get(before);
    }

    /*  waits until a condition holds; a failing check counts as not yet  */
    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        for (int i = 0; i < 400; i++) {
            try {
                if (condition.call())
                    return;
            }
            catch (Exception notYet) {
                /*  e.g. a file that went while the folder was read  */
            }
            Thread.sleep(50);
        }
        fail("the condition did not hold in time");
    }

    /*  attaches an image into the next free slot and waits until it is in  */
    private static void attach(MultiImageAttachmentPanel panel, File file, String savedImageId) throws Exception {
        CompletableFuture<Boolean> attached = onFx(() -> panel.attachSavedImage(file, savedImageId));
        assertTrue(attached.get(20, TimeUnit.SECONDS), "attached: " + file.getName());
    }

    private static List<File> files(MultiImageAttachmentPanel panel) {
        return panel.getAttachedImages().stream().map(AttachedImage::getImageFile).toList();
    }

    private static Label chip(ImageSlot slot) {
        return (Label) slot.lookup(".saved-image-chip");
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

    private static <T> T onFx(Callable<T> step) throws Exception {
        FutureTask<T> task = new FutureTask<>(step);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
