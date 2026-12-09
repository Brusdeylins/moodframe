package art.moodframe.ui.controller;

import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryAction;
import art.moodframe.model.EntryGroup;
import art.moodframe.model.GeneratedImage;
import art.moodframe.ui.entry.ImagePreviewOverlay;
import art.moodframe.ui.support.MediaSupport;
import art.moodframe.util.I18nManager;
import art.moodframe.util.SyntheticPng;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.kordamp.ikonli.javafx.FontIcon;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The full view of the chat view lets go of its video when the window closes: the playback stops, not only the
 * overlay hides. JavaFX Media is taken as unusable, so the video shows its fallback, which the playback owns. Its
 * gallery of the images view offers "Cut out" and "Upscale" into the chat of the entry of the image shown.
 */
class EntryFullViewTest {

    @TempDir
    Path dir;

    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        }
        catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));

        /*  closing the window of a test must not end the toolkit, which the following tests share  */
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    @AfterEach
    void forgetMediaSupport() throws Exception {
        Method reset = MediaSupport.class.getDeclaredMethod("reset");
        reset.setAccessible(true);
        reset.invoke(null);
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.call());
            }
            catch (Exception | AssertionError e) {
                result.completeExceptionally(e);
            }
        });
        return result.get(10, TimeUnit.SECONDS);
    }

    /*  Whether the hint of the video fallback shows within the overlay, which may be hidden itself  */
    private static boolean hintShows(Node node, ImagePreviewOverlay overlay) {
        if (node instanceof Label label && label.getText() != null
                && label.getText().startsWith(I18nManager.getText("video.fallback.hint"))) {
            for (Node current = label; current != overlay; current = current.getParent())
                if (!current.isVisible())
                    return false;
            return true;
        }
        if (node instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable())
                if (hintShows(child, overlay))
                    return true;
        return false;
    }

    private static EntryFullView.Host host() {
        return new EntryFullView.Host() {
            @Override
            public Chat chat() {
                return null;
            }

            @Override
            public EntryGroup group() {
                return null;
            }

            @Override
            public List<ChatEntry> shownEntries() {
                return null;
            }

            @Override
            public String imagePath(GeneratedImage image, boolean isChatDeleted) {
                return null;
            }

            @Override
            public void edit(String path) {
            }

            @Override
            public void download(String path) {
            }

            @Override
            public void status(String message) {
            }
        };
    }

    @Test
    void theClosedWindowStopsTheVideoOfTheFullView() throws Exception {
        Path video = Files.write(dir.resolve("clip.mp4"), new byte[] { 0 });
        MediaSupport.failed(new RuntimeException("com.sun.media.jfxmedia.MediaException: Could not create player!"));
        StackPane pane = new StackPane();
        EntryFullView fullView = onFx(() -> {
            new Scene(pane, 1000, 700);
            EntryFullView created = new EntryFullView(null, pane, host());
            created.showGallery(List.of(video.toString()), List.of("clip"), List.of(new ChatEntry("clip")), 0);
            return created;
        });
        ImagePreviewOverlay overlay = onFx(() -> (ImagePreviewOverlay) pane.getChildren().get(0));
        assertTrue(onFx(() -> fullView.isShowing() && hintShows(overlay, overlay)), "the video shows its fallback");

        onFx(() -> {
            fullView.dispose();
            return null;
        });
        assertFalse(onFx(fullView::isShowing));
        assertFalse(onFx(() -> hintShows(overlay, overlay)), "the playback of the video is stopped");
    }

    /*  A chat view with a chat, a Gemini key as given, recording the orders of "Cut out" and "Upscale"  */
    private static EntryFullView.Host actionHost(Chat chat, boolean[] key, List<String> orders) {
        return new EntryFullView.Host() {
            @Override
            public Chat chat() {
                return chat;
            }

            @Override
            public EntryGroup group() {
                return null;
            }

            @Override
            public List<ChatEntry> shownEntries() {
                return null;
            }

            @Override
            public String imagePath(GeneratedImage image, boolean isChatDeleted) {
                return null;
            }

            @Override
            public void edit(String path) {
            }

            @Override
            public void download(String path) {
            }

            @Override
            public void status(String message) {
            }

            @Override
            public boolean takesImageActions() {
                return key[0];
            }

            @Override
            public void imageAction(ChatEntry entry, EntryAction.Kind kind, String target, String path) {
                orders.add(entry.getId() + " " + kind + " " + target + " " + Path.of(path).getFileName());
            }
        };
    }

    /*  The button of the given icon in the full view  */
    private static Button button(ImagePreviewOverlay overlay, String icon) {
        return overlay.lookupAll(".preview-button").stream().map(Button.class::cast)
                .filter((candidate) -> candidate.getGraphic() instanceof FontIcon graphic
                        && icon.equals(graphic.getIconLiteral()))
                .findFirst().orElseThrow(() -> new AssertionError("no button " + icon));
    }

    /*  Waits until "Cut out" is enabled, which it is only once the check of the image shown answered  */
    private static void awaitCutOut(ImagePreviewOverlay overlay) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (onFx(() -> button(overlay, "mdi2c-content-cut").isDisabled())) {
            assertTrue(System.nanoTime() < end, "Timed out waiting until cut out is enabled");
            Thread.sleep(20);
        }
    }

    /*  Shown on the screen: the node and all its parents up to the overlay are visible  */
    private static boolean shows(Node node, ImagePreviewOverlay overlay) {
        for (Node current = node; current != overlay; current = current.getParent())
            if (!current.isVisible())
                return false;
        return overlay.isVisible();
    }

    @Test
    void theGalleryOrdersCutOutAndUpscaleForTheEntryOfTheImageShown() throws Exception {
        Path first = SyntheticPng.gray(dir.resolve("first.png"), 1024, 1024);
        Path second = SyntheticPng.gray(dir.resolve("second.png"), 1024, 1024);
        Path clip = Files.write(dir.resolve("clip.mp4"), new byte[] { 0 });
        MediaSupport.failed(new RuntimeException("com.sun.media.jfxmedia.MediaException: Could not create player!"));
        List<String> paths = List.of(first.toString(), second.toString(), clip.toString());
        List<String> captions = List.of("Mood · Frame · Nano Banana 3", "Mood", "Frame");
        List<ChatEntry> entries = List.of(new ChatEntry("one"), new ChatEntry("two"), new ChatEntry("three"));
        Chat chat = new Chat("chat");
        boolean[] key = { true };
        List<String> orders = new ArrayList<>();
        StackPane pane = new StackPane();
        EntryFullView fullView = onFx(() -> {
            Stage stage = new Stage();
            stage.setScene(new Scene(pane, 1000, 700));
            stage.show();
            return new EntryFullView(null, pane, actionHost(chat, key, orders));
        });
        ImagePreviewOverlay overlay = onFx(() -> (ImagePreviewOverlay) pane.getChildren().get(0));
        try {

            /*  Shown and enabled with a key, "Cut out" once its check answered; paging to the second image orders
                for its entry  */
            onFx(() -> {
                fullView.showGallery(paths, captions, entries, 0);
                return null;
            });
            awaitCutOut(overlay);
            ContextMenu menu = onFx(() -> {
                for (String icon : List.of("mdi2c-content-cut", "mdi2a-arrow-expand-all")) {
                    assertTrue(shows(button(overlay, icon), overlay), icon);
                    assertFalse(button(overlay, icon).isDisabled(), icon);
                }
                overlay.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT, false, false, false,
                        false));
                button(overlay, "mdi2a-arrow-expand-all").fire();
                return Window.getWindows().stream()
                        .filter((window) -> window instanceof ContextMenu shown && shown.isShowing())
                        .map(ContextMenu.class::cast).findFirst().orElseThrow();
            });
            try {
                onFx(() -> {

                    /*  1024 px: 2K and 4K, but no 8K, which needs a source of the 2K tier  */
                    List<MenuItem> targets = menu.getItems();
                    assertEquals(List.of(false, false, true), targets.stream().map(MenuItem::isDisable).toList());
                    targets.get(1).fire();
                    return null;
                });
            }
            finally {
                onFx(() -> {
                    menu.hide();
                    return null;
                });
            }
            assertFalse(onFx(fullView::isShowing), "the order closes the full view");
            onFx(() -> {
                fullView.showGallery(paths, captions, entries, 1);
                return null;
            });
            awaitCutOut(overlay);
            onFx(() -> {
                button(overlay, "mdi2c-content-cut").fire();
                return null;
            });
            assertEquals(List.of("two UPSCALE 4K second.png", "two CUT_OUT null second.png"), orders);

            /*  Without a key disabled, for a video and for a chat in the trash hidden  */
            key[0] = false;
            onFx(() -> {
                fullView.showGallery(paths, captions, entries, 0);
                for (String icon : List.of("mdi2c-content-cut", "mdi2a-arrow-expand-all")) {
                    assertTrue(shows(button(overlay, icon), overlay), icon);
                    assertTrue(button(overlay, icon).isDisabled(), icon);
                }
                fullView.showGallery(paths, captions, entries, 2);
                assertFalse(shows(button(overlay, "mdi2c-content-cut"), overlay), "a video");
                chat.setDeletedAt(LocalDateTime.now());
                fullView.showGallery(paths, captions, entries, 0);
                assertFalse(shows(button(overlay, "mdi2c-content-cut"), overlay), "a chat in the trash");
                return null;
            });
        }
        finally {
            onFx(() -> {
                fullView.dispose();
                ((Stage) pane.getScene().getWindow()).close();
                return null;
            });
        }
    }
}
