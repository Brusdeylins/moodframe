package art.moodframe.ui.entry;

import art.moodframe.model.ChatEntry;
import art.moodframe.model.EntryFrame;
import art.moodframe.model.EntryMood;
import art.moodframe.model.GeneratedImage;
import art.moodframe.model.GenerationModel;
import art.moodframe.service.chat.ThumbnailManager;
import art.moodframe.ui.support.BoxInset;
import art.moodframe.util.I18nManager;
import art.moodframe.util.SyntheticPng;
import javafx.application.Platform;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.binding.NumberBinding;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.kordamp.ikonli.javafx.FontIcon;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The columns of the images view and their largest sizes on screens of different scale, the images it shows in their
 * order, the action bar of an image and the line of an image in its full view.
 */
class ImageGridTest {

    /*  The grid is a control, which needs the toolkit before its class is loaded  */
    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        started.await(10, TimeUnit.SECONDS);
    }

    private static <T> T onFxThread(Supplier<T> step) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            result.set(step.get());
            done.countDown();
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        return result.get();
    }

    /*  An entry with one finished image, whose file the grid does not look for  */
    private static ChatEntry entry(String prompt) {
        ChatEntry entry = new ChatEntry.Builder().userPrompt(prompt).model("Nano Banana Pro").build();
        entry.addImage(new GeneratedImage.Builder().downloadStatus(GeneratedImage.DownloadStatus.CACHED).build());
        return entry;
    }

    /*  The tiles in the rows the grid shows, once laid out  */
    private static int tiles(ImageGrid grid) {
        grid.getParent().applyCss();
        grid.getParent().layout();
        return grid.lookupAll(".list-cell").stream().map((cell) -> ((ListCell<?>) cell).getGraphic())
                .mapToInt((row) -> row instanceof HBox tiles ? tiles.getChildren().size() : 0).sum();
    }

    /*  Whether the last row of the grid is in view, once laid out  */
    private static boolean showsLastRow(ImageGrid grid) {
        grid.getParent().applyCss();
        grid.getParent().layout();
        VirtualFlow<?> flow = (VirtualFlow<?>) grid.lookup(".virtual-flow");
        IndexedCell<?> last = flow.getLastVisibleCell();
        return last != null && last.getIndex() == flow.getCellCount() - 1
                && last.getLayoutY() + last.getHeight() <= flow.getHeight() + 1.0;
    }

    /*  A turn of the mouse wheel over the grid, upwards  */
    private static void scrollUp(ImageGrid grid) {
        Event.fireEvent(grid.lookup(".virtual-flow"), new ScrollEvent(ScrollEvent.SCROLL, 100, 100, 100, 100,
                false, false, false, false, false, false, 0, 400, 0, 400,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
    }

    @Test
    void tilesAtLeastAsWideAsTheChosenSizeFillTheWidth() {
        assertEquals(5, ImageGrid.columns(1000, 180, 400));
        assertEquals(8, ImageGrid.columns(1600, 180, 400));
        assertEquals(9, ImageGrid.columns(1000, 100, 400));
    }

    @Test
    void thereAreAlwaysTwoColumnsAtLeast() {
        assertEquals(2, ImageGrid.columns(300, 180, 400));
        assertEquals(2, ImageGrid.columns(0, 180, 400));
    }

    @Test
    void tilesNeverGetWiderThanTheThumbnailsAllow() {
        int columns = ImageGrid.columns(1000, 200, 200);
        assertEquals(5, columns);
        assertTrue((1000 - 10.0 * (columns - 1)) / columns <= 200);
    }

    @Test
    void theLargestSizesFollowTheScaleOfTheScreen() {
        DoubleProperty scale = new SimpleDoubleProperty(1.0);
        DoubleBinding sharp = ImageGrid.sharpSize(scale);
        NumberBinding choice = ImageGrid.largestChoice(scale);
        assertEquals(800.0, sharp.get());
        assertEquals(480.0, choice.doubleValue());

        /*  The window moves to a Retina screen and back  */
        scale.set(2.0);
        assertEquals(400.0, sharp.get());
        assertEquals(400.0, choice.doubleValue());
        scale.set(1.5);
        assertEquals(800.0 / 1.5, sharp.get(), 0.001);
        assertEquals(480.0, choice.doubleValue());
    }

    @Test
    void theTilesShrinkToTheSharpSizeOnceTheWindowMovesToARetinaScreen() throws Exception {
        ObservableList<ChatEntry> chat = FXCollections.observableArrayList();
        for (int i = 0; i < 12; i++)
            chat.add(entry("a lighthouse, take " + i));
        DoubleProperty scale = new SimpleDoubleProperty(1.0);
        ImageGrid grid = onFxThread(() -> {
            ImageGrid shown = new ImageGrid((image) -> null);
            shown.tileSizeProperty().set(400);
            shown.maxTileSizeProperty().bind(ImageGrid.sharpSize(scale));
            new Scene(new StackPane(shown), 1100, 600);
            shown.entriesProperty().set(chat);
            tiles(shown);
            return shown;
        });
        double[] cells = onFxThread(() -> {
            double before = grid.getFixedCellSize() - 10.0;
            scale.set(2.0);
            tiles(grid);
            return new double[] { before, grid.getFixedCellSize() - 10.0 };
        });
        assertTrue(cells[0] > 400.0);
        assertTrue(cells[1] <= 400.0);
    }

    @Test
    void theColumnsFillTheWidthUpToTheRightEdgeOfTheViewSwitch() throws Exception {
        ObservableList<ChatEntry> chat = FXCollections.observableArrayList();
        for (int i = 0; i < 60; i++)
            chat.add(entry("a lighthouse, take " + i));

        /*  Per width, size and largest size, with and without the scroll bar: the left edge of the first column, the
            right edge of the last one, the width of a cell, the edges expected and whether the scroll bar shows  */
        List<double[]> measured = onFxThread(() -> {
            List<double[]> rows = new ArrayList<>();
            for (double width : new double[] { 500, 913, 1234, 1777 })
                for (double[] size : new double[][] { { 100, 200 }, { 180, 200 }, { 200, 200 }, { 180, 400 },
                        { 400, 400 } })
                    for (double height : new double[] { 600, 20000 }) {
                        ImageGrid grid = new ImageGrid((image) -> null);
                        grid.tileSizeProperty().set(size[0]);
                        grid.maxTileSizeProperty().set(size[1]);
                        new Scene(new StackPane(grid), width, height);
                        grid.entriesProperty().set(chat);
                        tiles(grid);
                        HBox row = grid.lookupAll(".list-cell").stream()
                                .map((cell) -> ((ListCell<?>) cell).getGraphic())
                                .filter((graphic) -> graphic instanceof HBox).map(HBox.class::cast)
                                .max(Comparator.comparingInt((tiles) -> tiles.getChildren().size())).orElseThrow();
                        Bounds first = row.getChildren().get(0).localToScene(
                                row.getChildren().get(0).getLayoutBounds());
                        Node lastCell = row.getChildren().get(row.getChildren().size() - 1);
                        Bounds last = lastCell.localToScene(lastCell.getLayoutBounds());
                        boolean scrollBar = grid.lookupAll(".scroll-bar").stream()
                                .anyMatch((bar) -> ((ScrollBar) bar).getOrientation() == Orientation.VERTICAL
                                        && bar.isVisible());
                        rows.add(new double[] { first.getMinX(), last.getMaxX(), first.getWidth(), size[1],
                                grid.snappedLeftInset() + BoxInset.LEFT - 1.0,
                                width - grid.snappedRightInset() - (BoxInset.RIGHT - 1.0), scrollBar ? 1 : 0 });
                    }
            return rows;
        });
        for (double[] row : measured) {
            assertEquals(row[4], row[0], 1.0);
            assertEquals(row[5], row[1], 1.0);
            assertTrue(row[2] <= row[3]);
        }
        assertTrue(measured.stream().anyMatch((row) -> row[6] == 1));
        assertTrue(measured.stream().anyMatch((row) -> row[6] == 0));
    }

    @Test
    void theImagesOfANewChatShowAfterAnotherChatWithoutEntries() throws Exception {
        int tiles = onFxThread(() -> {
            ListView<ChatEntry> chat = new ListView<>();
            ImageGrid grid = new ImageGrid((image) -> null);
            grid.entriesProperty().bind(chat.itemsProperty());
            new Scene(new StackPane(chat, grid), 900, 600);

            /*  Both chats are without entries, so their lists are equal; then the new one gets two images  */
            chat.setItems(FXCollections.observableArrayList());
            chat.setItems(FXCollections.observableArrayList());
            chat.getItems().add(entry("a lighthouse at dusk"));
            chat.getItems().add(entry("a lighthouse in fog"));
            return tiles(grid);
        });
        assertEquals(2, tiles);
    }

    @Test
    void aFailedImageShowsAsErrorTileInThePlaceOfItsPlaceholder() throws Exception {
        ChatEntry entry = new ChatEntry.Builder().userPrompt("a lighthouse at dusk").model("Nano Banana Pro").build();
        GeneratedImage failing = new GeneratedImage.Builder().downloadStatus(GeneratedImage.DownloadStatus.PENDING)
                .build();
        entry.addImage(failing);
        entry.addImage(new GeneratedImage.Builder().downloadStatus(GeneratedImage.DownloadStatus.PENDING).build());
        ImageGrid grid = onFxThread(() -> {
            ImageGrid shown = new ImageGrid((image) -> null);
            new Scene(new StackPane(shown), 900, 600);
            shown.entriesProperty().set(FXCollections.observableArrayList(entry));
            return shown;
        });
        int generating = onFxThread(() -> tiles(grid));

        onFxThread(() -> {
            failing.setErrorMessage("Blocked by the safety filter");
            failing.setDownloadStatus(GeneratedImage.DownloadStatus.FAILED);
            return null;
        });
        int[] failed = onFxThread(() -> new int[] { tiles(grid), grid.lookupAll(".image-grid-failed").size() });
        assertEquals(2, generating);
        assertEquals(2, failed[0]);
        assertEquals(1, failed[1]);
    }

    @Test
    void anImageOf8KIsDecodedAtTheSizeOfAThumbnail() throws Exception {
        Path file = SyntheticPng.gray(Files.createTempFile("grid-8k-", ".png"), 8192, 8192);
        try {
            ChatEntry entry = entry("an 8K image");
            ImageGrid grid = onFxThread(() -> {
                ImageGrid shown = new ImageGrid((image) -> file.toString());
                new Scene(new StackPane(shown), 900, 600);
                shown.entriesProperty().set(FXCollections.observableArrayList(entry));
                tiles(shown);
                return shown;
            });
            Image loaded = null;
            for (int i = 0; i < 200 && loaded == null; i++) {
                Thread.sleep(50);
                loaded = onFxThread(() -> grid.lookupAll(".image-view").stream()
                        .map((node) -> ((ImageView) node).getImage())
                        .filter((image) -> image != null && image.getProgress() >= 1.0 && !image.isError())
                        .findFirst().orElse(null));
            }
            assertTrue(loaded != null, "the image is decoded");
            assertEquals(ThumbnailManager.MAX_THUMBNAIL_SIZE, loaded.getWidth());
            assertEquals(ThumbnailManager.MAX_THUMBNAIL_SIZE, loaded.getHeight());
        }
        finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void theTilesFollowTheOrderOfTheChatAndANewImageShowsAtTheEnd() throws Exception {
        ChatEntry first = entry("a lighthouse at dusk");
        first.addImage(new GeneratedImage.Builder().downloadStatus(GeneratedImage.DownloadStatus.CACHED).build());
        ChatEntry second = entry("a lighthouse in fog");
        ChatEntry third = entry("a lighthouse in a storm");
        ObservableList<ChatEntry> chat = FXCollections.observableArrayList(first, second);
        List<List<GeneratedImage>> shown = onFxThread(() -> {
            ImageGrid grid = new ImageGrid((image) -> null);
            new Scene(new StackPane(grid), 900, 600);
            grid.entriesProperty().set(chat);
            chat.add(third);
            return List.of(grid.getItems().stream().flatMap(List::stream).map(ImageGrid.Item::image).toList(),
                    grid.getImages().stream().map(ImageGrid.Item::image).toList());
        });
        List<GeneratedImage> expected = List.of(first.getImages().get(0), first.getImages().get(1),
                second.getImages().get(0), third.getImages().get(0));
        for (List<GeneratedImage> images : shown) {
            assertEquals(expected.size(), images.size());
            for (int i = 0; i < expected.size(); i++)
                assertSame(expected.get(i), images.get(i));
        }
    }

    @Test
    void theGridOpensAtItsEndAndStaysThereUnlessScrolledAway() throws Exception {
        ObservableList<ChatEntry> chat = FXCollections.observableArrayList();
        for (int i = 0; i < 40; i++)
            chat.add(entry("a lighthouse, take " + i));
        ImageGrid grid = onFxThread(() -> {
            ImageGrid shown = new ImageGrid((image) -> null);
            new Scene(new StackPane(shown), 900, 600);
            shown.entriesProperty().set(chat);
            return shown;
        });
        boolean opened = onFxThread(() -> showsLastRow(grid));
        int first = onFxThread(() -> ((VirtualFlow<?>) grid.lookup(".virtual-flow")).getFirstVisibleCell()
                .getIndex());
        boolean followed = onFxThread(() -> {
            for (int i = 0; i < 10; i++)
                chat.add(entry("a lighthouse, take " + (40 + i)));
            return showsLastRow(grid);
        });
        onFxThread(() -> {
            scrollUp(grid);
            return null;
        });
        boolean left = onFxThread(() -> {
            chat.add(entry("a lighthouse, take 50"));
            return showsLastRow(grid);
        });
        assertTrue(first > 0);
        assertTrue(opened);
        assertTrue(followed);
        assertFalse(left);
    }

    @Test
    void theActionBarOfAnImageLeadsWithUseAllOfItsEntry() throws Exception {
        ChatEntry first = entry("a lighthouse at dusk");
        ChatEntry second = entry("a lighthouse in fog");
        List<ChatEntry> reused = new ArrayList<>();
        List<String> leading = onFxThread(() -> {
            /*  A path keeps the tiles; without one, loading puts a placeholder in their place  */
            ImageGrid grid = new ImageGrid((image) -> "lighthouse.png");
            grid.setOnAction((item, action) -> {
                if (action == ImageActionBar.Action.REUSE)
                    reused.add(item.entry());
            });
            new Scene(new StackPane(grid), 900, 600);
            grid.entriesProperty().set(FXCollections.observableArrayList(first, second));
            tiles(grid);
            List<String> shown = new ArrayList<>();
            for (Node bar : grid.lookupAll(".image-action-bar")) {
                Button reuse = (Button) ((HBox) bar).getChildren().get(0);
                shown.add(((FontIcon) reuse.getGraphic()).getIconLiteral() + " " + reuse.getTooltip().getText()
                        + " " + ((HBox) bar).getChildren().size() + " " + reuse.isDisabled());
                reuse.fire();
            }
            return shown;
        });
        String expected = "mdi2c-content-copy " + I18nManager.getText("entry.reuse.all") + " 6 false";
        assertEquals(List.of(expected, expected), leading);
        assertEquals(List.of(first, second), reused.stream().sorted(Comparator.comparing(ChatEntry::getUserPrompt))
                .toList());
    }

    @Test
    void theActionBarOfTheChatLeavesOutUseAll() throws Exception {
        String leading = onFxThread(() -> {
            ImageActionBar bar = new ImageActionBar((action) -> {
            });
            Button view = (Button) bar.getChildren().get(0);
            return ((FontIcon) view.getGraphic()).getIconLiteral() + " " + bar.getChildren().size();
        });
        assertEquals("mdi2e-eye 5", leading);
    }

    @Test
    void theActionBarShrinksToFitANarrowImage() throws Exception {
        Bounds[] shown = onFxThread(() -> {
            Bounds[] bars = new Bounds[2];
            double[] widths = { 400, 100 };
            for (int i = 0; i < widths.length; i++) {
                Pane tile = new Pane();
                tile.setMinSize(widths[i], 150);
                tile.setMaxSize(widths[i], 150);
                new Scene(new StackPane(tile), 600, 300);
                ImageActionBar bar = new ImageActionBar((action) -> {
                }, true);
                bar.attachTo(tile);
                tile.getScene().getRoot().applyCss();
                tile.getScene().getRoot().layout();
                try {
                    Method setHover = Node.class.getDeclaredMethod("setHover", boolean.class);
                    setHover.setAccessible(true);
                    setHover.invoke(tile, true);
                }
                catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                bars[i] = bar.localToParent(bar.getLayoutBounds());
            }
            return bars;
        });

        /*  On a wide image the bar keeps its size, on a narrow one it fits within the margins at the same top  */
        assertTrue(shown[0].getWidth() > 84.0);
        assertEquals(400.0 - shown[0].getMaxX(), shown[0].getMinX(), 1.0);
        assertEquals(8.0, shown[0].getMinY(), 0.5);
        assertEquals(8.0, shown[1].getMinX(), 0.5);
        assertEquals(92.0, shown[1].getMaxX(), 0.5);
        assertEquals(8.0, shown[1].getMinY(), 0.5);
    }

    @Test
    void theLineOfAnImageNamesMoodFrameAndModel() {
        GenerationModel model = GenerationModel.getDefault();
        ChatEntry entry = new ChatEntry.Builder().userPrompt("a harbor at dawn")
                .mood(new EntryMood("std:mood:golden-coast", "Golden Coast", Map.of()))
                .frame(new EntryFrame("std:frame:landscape-print", "Landscape print", "3:2", "2K"))
                .model(model.getDisplayName()).build();
        assertEquals("Golden Coast · Landscape print · " + model.getFamilyName() + " · " + model.getResolutionLabel(),
                ImageGrid.caption(entry));
    }

    @Test
    void theLineLeavesOutWhatTheEntryLacks() {
        ChatEntry entry = new ChatEntry.Builder().userPrompt("a wide street").size("16:9").model("gpt-image-1")
                .build();
        assertEquals("16:9 · gpt-image-1", ImageGrid.caption(entry));
    }
}
