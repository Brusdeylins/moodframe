package art.moodframe.service.chat;

import art.moodframe.model.AttachedImage;

import java.io.File;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An attachment service whose imports wait until the test lets them end: as the real service ends them (with the
 * shrink to the limit of the provider), or with a failure.
 */
public class BlockedAttachmentService extends ImageAttachmentService {

    private final List<CompletableFuture<AttachedImage>> imports = new CopyOnWriteArrayList<>();
    private final List<File> files = new CopyOnWriteArrayList<>();
    private final List<Long> limits = new CopyOnWriteArrayList<>();

    @Override
    public CompletableFuture<AttachedImage> createAttachmentAsync(File file, long maxFileSize) {
        CompletableFuture<AttachedImage> pending = new CompletableFuture<>();
        files.add(file);
        limits.add(maxFileSize);
        imports.add(pending);
        return pending;
    }

    /** @return how many imports were started */
    public int started() {
        return imports.size();
    }

    /**
     * Ends an import as the real service ends it.
     *
     * @param index the import, in the order they were started
     */
    public void ready(int index) {
        super.createAttachmentAsync(files.get(index), limits.get(index)).whenComplete(
                (AttachedImage attachment, Throwable failure) -> {
                    if (failure != null)
                        imports.get(index).completeExceptionally(failure);
                    else
                        imports.get(index).complete(attachment);
                });
    }

    /**
     * Lets an import fail.
     *
     * @param index   the import, in the order they were started
     * @param failure the failure
     */
    public void fail(int index, Throwable failure) {
        imports.get(index).completeExceptionally(failure);
    }
}
