package art.moodframe.ui.support;

import javafx.application.Platform;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The progress circle never flashes: a fast import shows none, a slow one shows it after the show delay, and once shown
 * it stays the minimum time; while idle it is not in the scene.
 */
class BusyCircleTest {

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
    void aFastImportShowsNoCircle() throws Exception {
        StackPane area = new StackPane();
        BusyCircle circle = onFx(() -> new BusyCircle(area));
        onFx(() -> {
            circle.start();
            return null;
        });
        Thread.sleep(BusyCircle.SHOW_DELAY_MILLIS / 3);
        onFx(() -> {
            circle.stop();
            return null;
        });
        Thread.sleep(BusyCircle.SHOW_DELAY_MILLIS * 2);
        assertFalse(onFx(circle::isShowing));
        assertEquals(0, (int) onFx(() -> area.getChildren().size()), "nothing in the scene while idle");
    }

    @Test
    void aSlowImportShowsTheCircleAtLeastTheMinimumTime() throws Exception {
        StackPane area = new StackPane();
        BusyCircle circle = onFx(() -> new BusyCircle(area));
        onFx(() -> {
            circle.start();
            return null;
        });
        Thread.sleep(BusyCircle.SHOW_DELAY_MILLIS + 200);
        assertTrue(onFx(circle::isShowing));
        ProgressIndicator shown = onFx(() -> (ProgressIndicator) area.getChildren().get(0));
        assertTrue(onFx(shown::isIndeterminate));
        assertEquals(16.0, onFx(shown::getMaxWidth));

        /*  ended right after it appeared: it stays the minimum time, then goes  */
        onFx(() -> {
            circle.stop();
            return null;
        });
        assertTrue(onFx(circle::isShowing), "no flash");
        Thread.sleep(BusyCircle.MIN_SHOW_MILLIS + 300);
        assertFalse(onFx(circle::isShowing));
        assertEquals(0, (int) onFx(() -> area.getChildren().size()), "removed from the scene");
    }

    private static <T> T onFx(Callable<T> step) throws Exception {
        FutureTask<T> task = new FutureTask<>(step);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
