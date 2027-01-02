package art.moodframe.ui.brainstorm;

import art.moodframe.config.ApplicationConfig;
import art.moodframe.model.BrainstormDraft;
import art.moodframe.model.BrainstormMessage;
import art.moodframe.model.BrainstormSession;
import art.moodframe.model.Frame;
import art.moodframe.model.ModelFamilies;
import art.moodframe.model.Mood;
import art.moodframe.model.SavedImage;
import art.moodframe.service.brainstorm.BrainstormContext;
import art.moodframe.service.brainstorm.BrainstormReply;
import art.moodframe.service.brainstorm.BrainstormService;
import art.moodframe.ui.component.DialogButtons;
import art.moodframe.ui.panel.MoodFramePanelController;
import art.moodframe.ui.support.FxI18n;
import art.moodframe.util.I18nManager;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.SplitPane;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Popup of the brainstorm assistant: a guided AI chat that develops a prompt together with the suggested settings.
 * The window composes three parts: the history of the sessions on the left ({@link BrainstormHistory}), the chat in
 * the middle ({@link BrainstormChatView}) and the result on the right ({@link BrainstormResultForm}), which shows the
 * groups Mood and Frame of the main window. It keeps the
 * chats, sends the requests of the shown chat and hands every answer to the chat that asked. The main window stays
 * usable meanwhile; what it had chosen when the window opened is what the chat and the result start from.
 *
 * <p>Every chat has its own {@link BrainstormChat}: several chats can wait for the AI at the same time, the answer
 * lands in the chat that asked, and the history list marks chats that are running or have an unread answer.</p>
 *
 * <p>Threads: the window reads and writes the stored sessions on its {@link BrainstormWorker}, never on the JavaFX
 * thread; the requests to the AI only queue there, the service runs them. Every result comes back to the JavaFX
 * thread.</p>
 *
 * @since 1.7.0
 */
public class BrainstormDialog extends Stage {

    private static final Logger logger = LoggerFactory.getLogger(BrainstormDialog.class);

    private static final double DIALOG_WIDTH = 1280;
    private static final double DIALOG_HEIGHT = 820;

    /**
     * The values adopted into the main window. A {@code null} value is not adopted.
     *
     * @param prompt the prompt for the input field
     * @param targetModel localized display name of the target model (always adopted)
     * @param moodId the id of the mood, which sets its blocks before the adopted blocks
     * @param blocks the adopted building blocks by field: an entry of the lists with its id, or a new block for the
     *               list of the user; a field that is not adopted is missing
     * @param frameId the id of the frame, which sets aspect ratio and resolution before the adopted ones
     * @param aspectRatio the target aspect ratio
     * @param durationSeconds the video duration in seconds
     * @param resolution the target resolution (1K, 2K, 4K), which the model takes its variant by
     * @param savedImageIds the ids of the saved images to attach, empty for none
     * @param saveMood whether the fields are saved as a new mood afterwards
     */
    public record Result(String prompt, String targetModel, String moodId,
                         Map<Mood.Field, BrainstormDraft.Block> blocks, String frameId, String aspectRatio,
                         Integer durationSeconds, String resolution, List<String> savedImageIds, boolean saveMood) {
    }

    /**
     * The groups Mood and Frame of the main window, which the result shows as well.
     *
     * @param services  the services of the groups; without the configuration, so nothing chosen in the brainstorm is
     *                  remembered, and without trash and analysis of an image, which the brainstorm does not offer
     * @param selection what the main window has chosen, which the groups start from
     */
    public record Groups(MoodFramePanelController.Services services, MoodFramePanelController.Selection selection) {
    }

    /** Generates a draft in the background while the brainstorm stays open; called on the JavaFX thread. */
    @FunctionalInterface
    public interface Generator {

        /**
         * Generates a draft.
         *
         * @param result   the values of the draft
         * @param images   the number of images
         * @param progress told on the JavaFX thread what becomes of it
         */
        void generate(Result result, int images, Progress progress);
    }

    /** What becomes of a generation in the background. */
    public interface Progress {

        /** The order is placed. */
        void ordered();

        /** The images are in the chat of the main window. */
        void finished();

        /**
         * The order was refused, or failed after it was placed.
         *
         * @param reason the reason for the user
         */
        void failed(String reason);
    }

    private final BrainstormService service;
    private final ApplicationConfig config;
    private final BrainstormContext context;
    private final Consumer<Result> onAdopt;
    private final BrainstormWorker worker;

    /*  true while "Adopt" does nothing, e.g. while an attached image of the main window is taken in  */
    private BooleanSupplier adoptBlocked = () -> false;

    /*  generates a draft in the background, null while nobody does  */
    private Generator generator;

    /** The state of every chat of the history that was touched, by session id. */
    private final Map<String, BrainstormChat> chats = new HashMap<>();
    /** The chat that is shown. */
    private BrainstormChat chat = new BrainstormChat(null);
    /** The session the user opened last, shown once its messages are read; null for a new chat. */
    private BrainstormSession opening;

    private final BrainstormHistory history;
    private final BrainstormChatView chatView;
    private final BrainstormResultForm resultForm;

    /**
     * Creates the dialog.
     *
     * @param main the main window, which the dialog opens centered over (may be null)
     * @param config the accounts with the engine of the brainstorm (may be null: none)
     * @param service the brainstorm service
     * @param context the selectable values and the current main window state
     * @param currentModel localized display name of the model currently selected in the main window
     * @param groups the groups Mood and Frame as the main window has them
     * @param onAdopt called with the adopted values when the user clicks "Adopt"
     */
    public BrainstormDialog(Stage main, ApplicationConfig config, BrainstormService service,
                            BrainstormContext context, String currentModel, Groups groups, Consumer<Result> onAdopt) {
        this(main, config, service, context, currentModel, groups, onAdopt, BrainstormWorker.create());
    }

    /**
     * Creates the dialog with the worker of its blocking work.
     *
     * @param main the main window, which the dialog opens centered over (may be null)
     * @param config the accounts with the engine of the brainstorm (may be null: none)
     * @param service the brainstorm service
     * @param context the selectable values and the current main window state
     * @param currentModel localized display name of the model currently selected in the main window
     * @param groups the groups Mood and Frame as the main window has them
     * @param onAdopt called with the adopted values when the user clicks "Adopt"
     * @param worker reads and writes the stored sessions off the JavaFX thread, and the library for the groups
     */
    BrainstormDialog(Stage main, ApplicationConfig config, BrainstormService service, BrainstormContext context,
            String currentModel, Groups groups, Consumer<Result> onAdopt, BrainstormWorker worker) {
        this.worker = worker;
        this.config = config;
        this.service = service;
        this.context = context;
        this.onAdopt = onAdopt;

        /*  Neither modal nor owned: both windows stay usable and either one can lie in front, which the owner of a
            window never can  */
        setTitle(I18nManager.getText("brainstorm.title"));

        history = new BrainstormHistory(service, worker,
                (BrainstormSession listed) -> chatOf(listed).markerProperty(), new HistoryListener());
        chatView = new BrainstormChatView(config, service, context.moods(), new ChatListener());
        resultForm = new BrainstormResultForm(context, currentModel, groups, worker.executor(), new ResultListener());
        SplitPane root = new SplitPane(history, chatView, resultForm);
        root.getStyleClass().add("grip-split-pane");
        root.setDividerPositions(0.19, 0.70);
        SplitPane.setResizableWithParent(history, false);
        SplitPane.setResizableWithParent(resultForm, false);
        setScene(new Scene(root, DIALOG_WIDTH, DIALOG_HEIGHT));
        /*  The groups Mood and Frame look as in the main window, with its styles  */
        getScene().getStylesheets().addAll(
                BrainstormDialog.class.getResource("/css/logo-colors.css").toExternalForm(),
                BrainstormDialog.class.getResource("/css/main-window.css").toExternalForm(),
                BrainstormDialog.class.getResource("/css/split-pane-grips.css").toExternalForm());
        setMinWidth(800);
        setMinHeight(520);

        if (main != null) {
            setX(main.getX() + (main.getWidth() - DIALOG_WIDTH) / 2);
            setY(main.getY() + (main.getHeight() - DIALOG_HEIGHT) / 2);
            getIcons().setAll(main.getIcons());
        }

        service.setOnTitleChanged((BrainstormSession named) -> Platform.runLater(history::refresh));
        service.setOnToolStatus((String sessionId, String status) -> Platform.runLater(() -> {
            BrainstormChat researching = chats.get(sessionId);
            if (researching != null && researching.busy) {
                researching.statusText = I18nManager.getText("brainstorm.research.status",
                        BrainstormChatView.shorten(status, 90));
                if (researching == chat)
                    chatView.applyBusy(researching);
            }
        }));

        /*  The window hears the events of every session until it closes  */
        addEventHandler(WindowEvent.WINDOW_HIDDEN, (WindowEvent event) -> service.close());

        showNewSession();

        // The chat that was worked on last opens, wherever the user put it in the history
        history.refreshAndSelectLast();

        /*  The window follows the language until it closes: the settings can change it while the window is open  */
        FxI18n.addChangeListener(this::relabel, root);
    }

    /** Brings the open window to the front, also out of the taskbar or the dock. */
    public void bringToFront() {
        setIconified(false);
        toFront();
        requestFocus();
    }

    /**
     * Sets the texts of the window in the current language. The messages stay as they were written, only a new chat
     * that holds nothing but its greeting greets anew (one whose session could not be stored keeps its messages).
     */
    private void relabel() {
        setTitle(I18nManager.getText("brainstorm.title"));
        history.relabel();
        chatView.relabel();
        resultForm.relabel();
        showChatTitle();
        if (chat.session == null && !chat.busy && chat.messageBox.getChildren().size() == 1) {
            chat.messageBox.getChildren().clear();
            greet(chat);
            chatView.setQuickReplies(chat.quickReplies);
        }
    }

    /*  the greeting of a new chat and its quick replies  */
    private void greet(BrainstormChat fresh) {
        chatView.addBubble(fresh, I18nManager.getText("brainstorm.greeting"), false);
        fresh.quickReplies = List.of(I18nManager.getText("brainstorm.quick.image"),
                I18nManager.getText("brainstorm.quick.video"));
    }

    /** What the history does in the window. */
    private final class HistoryListener implements BrainstormHistory.Listener {

        @Override
        public void open(BrainstormSession session) {
            loadSession(session);
        }

        @Override
        public void startNew() {
            showNewSession();
        }

        @Override
        public void delete(BrainstormSession session) {
            deleteSession(session);
        }

        @Override
        public BrainstormSession shown() {
            return opening != null ? opening : chat.session;
        }

        @Override
        public void listed() {
            showChatTitle();
        }
    }

    /** What the chat does in the window. */
    private final class ChatListener implements BrainstormChatView.Listener {

        @Override
        public void send(String text) {
            BrainstormDialog.this.send(text);
        }

        @Override
        public void sendEvent(JSONObject event) {
            BrainstormDialog.this.sendEvent(event);
        }

        @Override
        public void engineChosen(String engine) {
            chat.engine = engine;
            BrainstormSession session = chat.session;
            if (session != null) {
                session.setEngine(engine);
                worker.run(() -> service.setEngine(session, engine));
            }
            if (config != null)
                config.accounts().setBrainstormEngine(engine);
        }
    }

    /** What the result does in the window. */
    private final class ResultListener implements BrainstormResultForm.Listener {

        @Override
        public void changed(JSONObject event) {
            sendEvent(event);
        }

        @Override
        public void promptEdited(String prompt) {
            if (chat.session == null)
                return;
            chat.draft.setPrompt(prompt);
            sendEvent(new JSONObject().put("event", "prompt_edited").put("prompt", prompt));
        }

        @Override
        public void adopted(Result result) {
            if (adoptBlocked.getAsBoolean())
                return;

            /*  The AI reads it with the next message: another image asked for then starts a new round; it is stored
                on the queue of the session  */
            if (chat.session != null)
                service.noteAdopted(chat.session, valuesOf(result));
            onAdopt.accept(result);
            close();
        }
    }

    /**
     * Lets "Adopt" do nothing while the main window takes no further image, as adopting may attach saved images.
     *
     * @param adoptBlocked true while "Adopt" does nothing
     */
    public void setAdoptBlocked(BooleanSupplier adoptBlocked) {
        this.adoptBlocked = adoptBlocked;
    }

    /**
     * Lets the user generate a draft from the chat in the background.
     *
     * @param generator generates the draft
     */
    public void setGenerator(Generator generator) {
        this.generator = generator;
    }

    /** Shows the title of the shown chat as listed (the AI or the user may have renamed it), for a new chat its own. */
    private void showChatTitle() {
        chatView.showTitle(chat.session == null ? I18nManager.getText("brainstorm.session.new")
                : history.titleOf(chat.session));
    }

    /** Deletes a session, after a question if the AI is still working on it. Its running request is stopped. */
    private void deleteSession(BrainstormSession toDelete) {
        BrainstormChat running = chats.get(toDelete.getId());
        if (running != null && running.busy) {
            ButtonType yes = DialogButtons.yes();
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                    I18nManager.getText("brainstorm.history.delete.running"), yes, DialogButtons.no());
            alert.initOwner(this);
            alert.setHeaderText(null);
            if (alert.showAndWait().orElse(null) != yes)
                return;
        }
        chats.remove(toDelete.getId());
        if (chat.session != null && chat.session.getId().equals(toDelete.getId()))
            showNewSession();
        worker.run(() -> service.deleteSession(toDelete.getId()));
        history.refresh();
    }

    /** The chat of a session of the history, created empty on first use. */
    private BrainstormChat chatOf(BrainstormSession listed) {
        return chats.computeIfAbsent(listed.getId(), (String id) -> new BrainstormChat(listed));
    }

    /** Shows an empty new session. The session is stored with the first message. */
    private void showNewSession() {
        BrainstormChat fresh = new BrainstormChat(null);
        greet(fresh);
        fresh.loaded = true;
        opening = null;
        activate(fresh);
        history.clearSelection();
    }

    /** The stored messages and the latest draft of a session. */
    private record Stored(List<BrainstormMessage> messages, BrainstormDraft draft) {
    }

    /** Shows a session of the history; its stored messages are read on the worker the first time. */
    private void loadSession(BrainstormSession selected) {
        BrainstormChat target = chatOf(selected);
        opening = selected;
        if (target.loaded) {
            activate(target);
            return;
        }
        if (target.loading)
            return;

        target.loading = true;
        String sessionId = selected.getId();
        CompletableFuture<Void> pending = service.pending(sessionId);
        worker.run(() -> read(sessionId), (Stored stored) -> {
            target.loading = false;
            showStored(target, stored.messages());
            target.draft = stored.draft();
            target.scrollPosition = 1.0;
            target.loaded = true;
            if (!pending.isDone())
                awaitPending(target, pending, stored.messages().size());
            if (opening == selected)
                activate(target);
        });
    }

    private Stored read(String sessionId) {
        return new Stored(service.loadMessages(sessionId),
                service.latestDraft(sessionId).orElseGet(BrainstormDraft::new));
    }

    /**
     * Waits for a request that a closed window sent for the session and shows what it stored after the messages
     * shown so far.
     */
    private void awaitPending(BrainstormChat target, CompletableFuture<Void> pending, int shown) {
        target.started();
        target.statusText = I18nManager.getText("brainstorm.status.thinking");
        String sessionId = target.session.getId();
        pending.thenRun(() -> worker.run(() -> read(sessionId), (Stored stored) -> {
            if (chats.get(sessionId) != target)
                return;
            List<BrainstormMessage> messages = stored.messages();
            showStored(target, messages.subList(Math.min(shown, messages.size()), messages.size()));
            target.draft = stored.draft();
            boolean open = target == chat;
            target.answered(open);
            if (open) {
                applyBusy(target);
                resultForm.show(target.draft);
            }
            history.refresh();
        }));
    }

    /** Shows stored messages of a chat. */
    private void showStored(BrainstormChat target, List<BrainstormMessage> messages) {
        for (BrainstormMessage message : messages) {
            switch (message.getRole()) {
                case BrainstormMessage.ROLE_USER -> chatView.addBubble(target, message.getContent(), true);
                case BrainstormMessage.ROLE_EVENT -> chatView.addStoredEvent(target, message.getContent());
                default -> {
                    try {
                        BrainstormReply reply = BrainstormReply.parse(message.getContent());
                        if (target.progress(reply))
                            chatView.addEvent(target, I18nManager.getText("brainstorm.round", reply.getRound()));
                        chatView.addBubble(target, reply.getMessage(), false);
                    }
                    catch (IllegalArgumentException e) {
                        logger.warn("Skipping unreadable stored brainstorm reply", e);
                    }
                }
            }
        }
    }

    /** Shows a chat in the parts: its messages, steps, draft, quick replies and whether it waits for the AI. */
    private void activate(BrainstormChat target) {
        chat = target;
        target.opened();
        showChatTitle();
        chatView.show(target);
        resultForm.show(target.draft);
        resultForm.setBusy(target.busy);
    }

    private void send(String text) {
        BrainstormChat target = chat;
        chatView.addBubble(target, text, true);
        ask(target, () -> sessionOf(target).thenCompose((BrainstormSession session) ->
                service.sendUserMessage(session, text, context)));
    }

    private void sendEvent(JSONObject event) {
        if (chat.session == null || chat.busy)
            return;
        BrainstormChat target = chat;
        chatView.addEvent(target, chatView.describeEvent(event.toString()));
        ask(target, () -> service.sendEvent(target.session, event.toString(), context));
    }

    /** The session of a chat: a new chat is stored with its first message, on the worker, and then listed. */
    private CompletableFuture<BrainstormSession> sessionOf(BrainstormChat target) {
        if (target.session != null)
            return CompletableFuture.completedFuture(target.session);

        String engine = chatView.chosenEngine();
        CompletableFuture<Optional<BrainstormSession>> created = worker.supply(() -> service.startSession(engine));
        return created.thenApplyAsync((Optional<BrainstormSession> stored) -> {
            BrainstormSession session = stored.orElseThrow(() ->
                    new IllegalStateException(I18nManager.getText("brainstorm.error.session")));
            target.session = session;
            chats.put(session.getId(), target);
            history.refresh();
            return session;
        }, worker.fx());
    }

    /**
     * Runs a request of a chat. The chat waits for the AI, the other chats stay usable. The reply or the error goes
     * to this chat, whichever chat is shown when it arrives; the history list marks it if it is not the open one.
     */
    private void ask(BrainstormChat target, Supplier<CompletableFuture<BrainstormReply>> request) {
        target.started();
        target.statusText = I18nManager.getText("brainstorm.status.thinking");
        target.quickReplies = List.of();
        if (target == chat) {
            applyBusy(target);
            chatView.setQuickReplies(List.of());
        }

        request.get().whenCompleteAsync((BrainstormReply reply, Throwable error) -> {
            Throwable cause = error instanceof CompletionException && error.getCause() != null
                    ? error.getCause() : error;

            /*  A new chat whose session could not be stored has none and shows the failure  */
            boolean deleted = target.session != null && chats.get(target.session.getId()) != target;
            if (deleted || cause instanceof CancellationException)
                return;

            boolean open = target == chat;
            if (cause != null) {
                logger.error("Brainstorm request failed", cause);
                target.failed(open);
                chatView.addEvent(target, cause.getMessage());
            }
            else if (reply.isAction())
                target.answered(open);
            else {
                target.answered(open);
                chatView.showReply(target, reply);
                target.draft = reply.getDraft();
                if (open)
                    resultForm.show(target.draft);
            }
            if (open)
                applyBusy(target);
            history.refresh();
            if (cause == null && reply.isAdoption())
                adoptConfirmed(target);
            else if (cause == null && reply.isAction())
                generateConfirmed(target, reply.getImagesToGenerate());
        }, worker.fx());
    }

    /**
     * Adopts the draft of a chat whose user confirmed it in words, as a click on "Adopt" does: what the result shows
     * and ticks is adopted and the window closes. A window closed meanwhile adopts nothing; if it stays open (another
     * chat is shown, an image is being attached, a new block has no free name), the chat asks for the click.
     */
    private void adoptConfirmed(BrainstormChat target) {
        if (!isShowing())
            return;
        if (target == chat)
            resultForm.adopt();
        if (isShowing())
            chatView.addEvent(target, I18nManager.getText("brainstorm.adopt.open"));
    }

    /**
     * Generates the draft of a chat whose user confirmed it in words, in the background: what the result shows and
     * ticks is ordered, the window stays open and the chat tells what becomes of it. A window closed meanwhile orders
     * nothing; while another chat is shown or an image is being attached, the chat asks to confirm again.
     */
    private void generateConfirmed(BrainstormChat target, int images) {
        if (!isShowing())
            return;
        if (generator == null || target != chat || adoptBlocked.getAsBoolean()) {
            chatView.addEvent(target, I18nManager.getText("brainstorm.generate.open"));
            return;
        }
        Result result = resultForm.toGenerate();
        BrainstormDraft ordered = valuesOf(result);
        generator.generate(result, images, new Progress() {
            @Override
            public void ordered() {
                service.noteGenerating(target.session, ordered, images);
                chatView.addEvent(target, chatView.describeEvent(
                        BrainstormService.generationEvent(ordered, images).toString()));
            }

            @Override
            public void finished() {
                chatView.addEvent(target, I18nManager.getText("brainstorm.generate.finished"));
            }

            @Override
            public void failed(String reason) {
                chatView.addEvent(target, I18nManager.getText("brainstorm.generate.failed", reason));
            }
        });
    }

    /*  the adopted values as the session keeps them: with names, as an entry may be gone later, and the model as its
        family, like a draft names it  */
    private BrainstormDraft valuesOf(Result result) {
        BrainstormDraft values = new BrainstormDraft();
        values.setPrompt(result.prompt());
        values.setTargetModel(result.targetModel() != null ? ModelFamilies.familyOf(result.targetModel()) : null);
        context.moods().stream().filter((Mood mood) -> mood.getId().equals(result.moodId())).findFirst()
                .ifPresent((Mood mood) -> values.setMood(reference(mood.getId(), mood.getName())));
        result.blocks().forEach(values::setBlock);
        context.frames().stream().filter((Frame frame) -> frame.getId().equals(result.frameId())).findFirst()
                .ifPresent((Frame frame) -> values.setFrame(reference(frame.getId(), frame.getName())));
        values.setAspectRatio(result.aspectRatio());
        values.setResolution(result.resolution());
        values.setDurationSeconds(result.durationSeconds());
        context.savedImages().stream().filter((SavedImage image) -> result.savedImageIds().contains(image.id()))
                .forEach((SavedImage image) -> values.getSavedImages().add(reference(image.id(), image.name())));
        return values;
    }

    private static BrainstormDraft.Block reference(String id, String name) {
        return new BrainstormDraft.Block(id, name, null, List.of(), false);
    }

    /** Shows whether the shown chat waits for the AI: its input and the result are disabled meanwhile. */
    private void applyBusy(BrainstormChat target) {
        chatView.applyBusy(target);
        resultForm.setBusy(target.busy);
    }
}
