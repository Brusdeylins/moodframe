/**
 * Helpers of the user interface that need JavaFX or the desktop: themes, videos, opening files and web pages,
 * listener cleanup, loading on a worker, the decoded images, the progress circle, the reordering of list items and the
 * common inset. The texts shared by several views ({@link SafetyTolerance}) need no JavaFX; they live here as this is
 * the lowest part of {@code ui}, which every view and controller may use, and they are texts of the user interface
 * only.
 *
 * <p>Main classes:</p>
 * <ul>
 * <li>{@link ThemeManager}: the AtlantaFX themes, with {@link SystemThemeDetector}</li>
 * <li>{@link VideoPoster}: poster images of videos, with {@link MediaSupport} and {@link VideoRemedy}</li>
 * <li>{@link SystemOpen}: opens files and web pages in the default application</li>
 * <li>{@link Subscription}: removable listeners, collected in {@link CompositeDisposable}</li>
 * <li>{@link CoalescedLoad}: loads data for the JavaFX thread on a worker, one query per burst of requests</li>
 * <li>{@link ImageCache}: the decoded JavaFX images of the thumbnails, loaded once per file without a global lock</li>
 * <li>{@link DiskWorker}: the bounded pool of the blocking disk and process work of the views</li>
 * <li>{@link ImageInput}: the file chooser, the drop and the clipboard of an image, the same in every view</li>
 * <li>{@link BusyCircle}: the progress circle of an area while an image is taken in, in the attachment slots and
 *     "Mood from image"</li>
 * <li>{@link FxI18n}: registers views for the change of the language, a dialog or window until it closes</li>
 * <li>{@link ListReorder}: reorders the items of a list by dragging, in the main window and the brainstorm</li>
 * <li>{@link BoxInset}: the common inset of the boxes of the main window and the brainstorm dialog</li>
 * <li>{@link SafetyTolerance}: the text of a BFL safety tolerance, in the generation panel and on an entry</li>
 * <li>{@link StatusSink}: where a part of the main window reports a status message or an error</li>
 * </ul>
 */
package art.moodframe.ui.support;
