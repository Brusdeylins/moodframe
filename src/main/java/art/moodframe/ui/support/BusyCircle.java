package art.moodframe.ui.support;

import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

/**
 * The progress circle in the middle of an area while an image is taken in: drawn by the theme in its accent color
 * as everywhere, on a round surface in its background color, so it shows on every image. It appears only once the import
 * takes longer than {@link #SHOW_DELAY_MILLIS} and then stays at least {@link #MIN_SHOW_MILLIS}, so it never flashes.
 * While idle it is not in the scene, as a hidden indeterminate circle can keep animating (JDK-8151166).
 */
public final class BusyCircle {

    /** How long an import runs before the circle appears. */
    static final long SHOW_DELAY_MILLIS = 300;

    /** How long a circle that appeared stays at least. */
    static final long MIN_SHOW_MILLIS = 500;

    /** The size of the circle; its surface is 8 px larger on every side. */
    static final double SIZE = 32.0;

    private final StackPane area;
    private final PauseTransition delay;
    private final PauseTransition minimum;

    /*  the circle in the area, null while none is shown; whether the busy span still runs  */
    private ProgressIndicator circle;
    private boolean running;

    /**
     * Takes the area the circle is centered in.
     *
     * @param area the area, e.g. the square of an attached image
     */
    public BusyCircle(StackPane area) {
        this(area, SHOW_DELAY_MILLIS, MIN_SHOW_MILLIS);
    }

    /**
     * Takes the area and the spans of the circle; for the tests, whose spans must not depend on the speed of the
     * machine.
     *
     * @param area            the area the circle is centered in
     * @param showDelayMillis how long an import runs before the circle appears
     * @param minShowMillis   how long a circle that appeared stays at least
     */
    BusyCircle(StackPane area, long showDelayMillis, long minShowMillis) {
        this.area = area;
        delay = new PauseTransition(Duration.millis(showDelayMillis));
        minimum = new PauseTransition(Duration.millis(minShowMillis));
        delay.setOnFinished((event) -> show());
        minimum.setOnFinished((event) -> {
            if (!running)
                hide();
        });
    }

    /** Starts the busy span; a span already running goes on. */
    public void start() {
        if (running)
            return;
        running = true;
        if (circle == null)
            delay.playFromStart();
    }

    /** Ends the busy span: the circle goes, once it was shown long enough. */
    public void stop() {
        running = false;
        delay.stop();
        if (circle != null && minimum.getStatus() != Animation.Status.RUNNING)
            hide();
    }

    /** Ends the busy span and removes the circle at once, e.g. when the area goes. */
    public void clear() {
        running = false;
        delay.stop();
        minimum.stop();
        hide();
    }

    /** @return whether the circle is shown */
    public boolean isShowing() {
        return circle != null;
    }

    private void show() {
        circle = new ProgressIndicator();
        circle.setMaxSize(SIZE, SIZE);
        circle.setPrefSize(SIZE, SIZE);
        circle.setMinSize(SIZE, SIZE);
        circle.setMouseTransparent(true);
        circle.setStyle("-fx-background-color: -color-bg-default; "
                + "-fx-background-insets: -8px; -fx-background-radius: 24px; -fx-padding: 0;");
        area.getChildren().add(circle);
        minimum.playFromStart();
    }

    private void hide() {
        if (circle == null)
            return;
        area.getChildren().remove(circle);
        circle = null;
    }
}
