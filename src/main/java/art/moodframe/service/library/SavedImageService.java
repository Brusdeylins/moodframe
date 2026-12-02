package art.moodframe.service.library;

import art.moodframe.model.SavedImage;
import art.moodframe.repository.SavedImageRepository;
import art.moodframe.util.ImageImport;
import art.moodframe.util.ImageImportException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The saved images of the library, e.g. logos, word marks or product photos, which the user attaches to an order again
 * and again: saved once with a name, a description and a prompt instruction, chosen later in the main window, by an AI
 * agent over MCP and by the brainstorm, without the user interface.
 *
 * <p>A saved image keeps a copy of its file in the folder of the saved images, named by its SHA-256, so the same file
 * is stored only once and stays when the file it came from is gone. Stored and hashed is the image as taken in by
 * {@link ImageImport}, a PNG or JPEG standing upright, so the same image of any format is stored only once, too. An
 * image in the trash keeps its file until it is removed for good; saving its file again brings it back.</p>
 *
 * <p>Every successful write is reported as {@link LibraryEvents.Kind#SAVED_IMAGE}. The writes are serialized, so
 * parallel callers cannot take the same name or store the same file twice.</p>
 *
 * @since 2.1.4
 */
public class SavedImageService {

    private static final Logger logger = LoggerFactory.getLogger(SavedImageService.class);

    /*  The list in the folder of the saved images of the stored files the import refuses for good, by their SHA-256,
        one per line, so the start does not try them again  */
    static final String SKIPPED = ".import-skipped";

    /** What {@link #save} did. */
    public enum Outcome {
        /** The image is saved, or came back from the trash. */
        SAVED,
        /** An image in use has the same file already; nothing changed. */
        EXISTS,
        /** Another image in use has the name; nothing changed. */
        NAME_TAKEN,
        /** The file is no image or the library could not be written. */
        FAILED
    }

    /**
     * The outcome of {@link #save} with the image it concerns.
     *
     * @param outcome what happened
     * @param image   the saved image, for {@link Outcome#EXISTS} the one with the same file; null otherwise
     */
    public record Saved(Outcome outcome, SavedImage image) {
    }

    private final SavedImageRepository repository;
    private final Path folder;
    private final LibraryEvents events;
    private final RepositoryAccess access = new RepositoryAccess(logger);

    /**
     * Creates the service.
     *
     * @param repository the saved images
     * @param folder     the folder of their files, created by the first image saved
     * @param events     where the writes are reported
     */
    public SavedImageService(SavedImageRepository repository, Path folder, LibraryEvents events) {
        this.repository = repository;
        this.folder = folder;
        this.events = events;
    }

    /*  reports a successful write  */
    private boolean changed(boolean success, String id) {
        if (success)
            events.changed(LibraryEvents.Kind.SAVED_IMAGE, id);
        return success;
    }

    /**
     * Returns the saved images in use: the favorites first, then by name.
     *
     * @return the images
     */
    public List<SavedImage> getAll() {
        return access.call(repository::findAll, List.of(), "Failed to load the saved images");
    }

    /**
     * Returns the saved images in the trash.
     *
     * @return the images, the latest deletion first
     */
    public List<SavedImage> getDeleted() {
        return access.call(repository::findDeleted, List.of(), "Failed to load the saved images");
    }

    /**
     * Finds a saved image in use by its id or, failing that, by its name.
     *
     * @param reference the id or the name
     * @return the image, null if none in use has it
     */
    public SavedImage find(String reference) {
        if (reference == null || reference.isBlank())
            return null;
        return access.call(() -> repository.findById(reference).or(() -> byName(reference)).orElse(null), null,
                "Failed to load the saved image " + reference);
    }

    /*  the image of a name, empty if none or on a database error, which is logged  */
    private Optional<SavedImage> byName(String name) {
        return Optional.ofNullable(access.call(() -> repository.findByName(name).orElse(null), null,
                "Failed to load the saved image " + name));
    }

    /**
     * Checks if a saved image in use has this name.
     *
     * @param name the name
     * @return true if the name is taken
     */
    public boolean exists(String name) {
        return byName(name).isPresent();
    }

    /**
     * Gets the file of a saved image, which an order attaches.
     *
     * @param image the image
     * @return its file in the folder of the saved images
     */
    public Path fileOf(SavedImage image) {
        return folder.resolve(image.file());
    }

    /**
     * Finds the saved image in use with the same content as a file, read off the JavaFX thread.
     *
     * @param file the file
     * @return the image, null if none in use has this content or the file cannot be read
     */
    public SavedImage sameFile(Path file) {
        ImageImport.Imported imported = null;
        try {
            imported = ImageImport.normalize(file);
            String hash = sha256(imported.file());
            return access.call(() -> repository.findBySha256(hash).filter((SavedImage image) -> image.deletedAt()
                    == null).orElse(null), null, "Failed to look up the saved image of " + file);
        }
        catch (IOException e) {
            logger.warn("Failed to read {} for its saved image: {}", file, e.getMessage());
            return null;
        }
        finally {
            if (imported != null)
                imported.discard();
        }
    }

    /**
     * Saves an image file under a name: takes it in, copies it into the folder of the saved images and stores it. The
     * same image is stored only once: an image in use with it is answered as {@link Outcome#EXISTS}, one in the trash
     * comes back under the name. Reads and writes files, so it runs off the JavaFX thread.
     *
     * @param source      the image file, of any format {@link ImageImport} reads
     * @param name        the name, which no other image in use may have
     * @param description what it shows and when it fits, null or blank for none
     * @param instruction what the image model does with it, null or blank for none
     * @return what happened, with the image
     */
    public synchronized Saved save(Path source, String name, String description, String instruction) {
        String trimmed = name != null ? name.trim() : "";
        if (trimmed.isEmpty()) {
            logger.warn("Cannot save {}: no name", source);
            return new Saved(Outcome.FAILED, null);
        }
        ImageImport.Imported imported;
        try {
            imported = ImageImport.normalize(source);
        }
        catch (IOException e) {
            logger.warn("Cannot save {} as '{}': {}", source, trimmed, e.getMessage());
            return new Saved(Outcome.FAILED, null);
        }
        try {
            return store(imported, trimmed, description, instruction);
        }
        finally {
            imported.discard();
        }
    }

    /*  stores an image taken in, see save  */
    private Saved store(ImageImport.Imported imported, String trimmed, String description, String instruction) {
        Path source = imported.file();
        String hash;
        try {
            hash = sha256(source);
        }
        catch (IOException e) {
            logger.error("Failed to read {}", source, e);
            return new Saved(Outcome.FAILED, null);
        }

        SavedImage same = access.call(() -> repository.findBySha256(hash).orElse(null), null,
                "Failed to look up the saved image of " + source);
        if (same != null && same.deletedAt() == null)
            return new Saved(Outcome.EXISTS, same);
        if (exists(trimmed))
            return new Saved(Outcome.NAME_TAKEN, null);

        String text = textOrNull(description);
        String order = textOrNull(instruction);
        String file = hash + "." + typeOf(source);
        if (!copy(source, file))
            return new Saved(Outcome.FAILED, null);

        /*  The file of an image in the trash brings it back under the new name  */
        if (same != null) {
            boolean restored = access.call(() -> repository.restore(same.id(), trimmed, text, order), false,
                    "Failed to restore the saved image " + same.id());
            return changed(restored, same.id()) ? new Saved(Outcome.SAVED, find(same.id()))
                    : new Saved(Outcome.FAILED, null);
        }
        SavedImage image = new SavedImage(UUID.randomUUID().toString(), trimmed, file, imported.width(),
                imported.height(), hash, text, order, false, LocalDateTime.now(), null);
        if (!changed(access.call(() -> repository.insert(image), false, "Failed to save the image " + trimmed),
                image.id())) {
            deleteFile(file);
            return new Saved(Outcome.FAILED, null);
        }
        return new Saved(Outcome.SAVED, image);
    }

    /**
     * Starts the saved images once, at the start of the application, before anything uses them: takes in again the
     * stored files that normalization changes, at the cost of a look at the header of the others, see
     * {@link #normalizeStored()}.
     *
     * @since 2.1.7
     */
    public void start() {
        int changed = normalizeStored();
        if (changed > 0)
            logger.info("Took in {} stored saved images again", changed);
    }

    /**
     * Takes in again the files of the saved images, in use and in the trash, that normalization changes: a WebP, a
     * photo with an Exif orientation other than 1, a CMYK JPEG. Each gets its new file, size and SHA-256, its old file
     * goes; a file taken in already costs only a look at its header ({@link ImageImport#isTakenIn}), so a second run
     * changes nothing. A file the import refuses for good ({@link ImageImportException#permanent()}), or whose new file
     * another image has already, stays as it is and is listed by its SHA-256 in {@value #SKIPPED}, so it is not tried
     * again; a hash no saved image has any longer leaves that list. Reads and writes files, so it runs off the JavaFX
     * thread.
     *
     * @return the number of images that got a new file
     * @since 2.1.7
     */
    public synchronized int normalizeStored() {
        List<SavedImage> images = new ArrayList<>(getAll());
        images.addAll(getDeleted());
        Path list = folder.resolve(SKIPPED);
        Set<String> skipped = new TreeSet<>();
        try {
            if (Files.isRegularFile(list))
                Files.readAllLines(list).stream().map(String::strip).filter((String line) -> !line.isEmpty())
                        .forEach(skipped::add);
        }
        catch (IOException e) {
            logger.warn("Failed to read {}: {}", list, e.getMessage());
        }

        Set<String> skip = new TreeSet<>();
        int changed = 0;
        for (SavedImage image : images) {
            if (skipped.contains(image.sha256())) {
                skip.add(image.sha256());
                continue;
            }
            Path stored = fileOf(image);
            ImageImport.Imported imported;
            try {
                if (!Files.isRegularFile(stored) || ImageImport.isTakenIn(stored))
                    continue;
                imported = takeIn(stored);
            }
            catch (IOException e) {
                /*  Only content refused for good is listed; a failure of the system is tried at the next start  */
                if (e instanceof ImageImportException refused && refused.permanent()) {
                    logger.warn("Cannot take in the saved image {} again; it stays as it is: {}", image.name(),
                            e.getMessage());
                    skip.add(image.sha256());
                }
                else
                    logger.warn("Failed to take in the saved image {} again: {}", image.name(), e.getMessage());
                continue;
            }
            try {
                if (imported.converted() && replaceFile(image, imported, skip))
                    changed++;
            }
            catch (IOException e) {
                logger.warn("Failed to take in the saved image {} again: {}", image.name(), e.getMessage());
            }
            finally {
                imported.discard();
            }
        }

        /*  the list keeps the hashes of the saved images still there, and is gone once empty  */
        if (!skip.equals(skipped)) {
            try {
                if (skip.isEmpty())
                    Files.deleteIfExists(list);
                else {
                    Files.createDirectories(folder);
                    Files.write(list, skip);
                }
            }
            catch (IOException e) {
                logger.warn("Failed to write {}: {}", list, e.getMessage());
            }
        }
        return changed;
    }

    /*  takes in a stored file that the import changes; the tests count the calls  */
    ImageImport.Imported takeIn(Path stored) throws IOException {
        return ImageImport.normalize(stored);
    }

    /*  gives a saved image the file it was taken in as, unless another image has this file already: then its hash
        goes into skip  */
    private boolean replaceFile(SavedImage image, ImageImport.Imported imported, Set<String> skip)
            throws IOException {
        String hash = sha256(imported.file());
        SavedImage same = access.call(() -> repository.findBySha256(hash).orElse(null), null,
                "Failed to look up the saved image of " + image.file());
        if (same != null && !same.id().equals(image.id())) {
            logger.warn("The saved image {} taken in again equals the saved image {}; it stays as it is",
                    image.name(), same.name());
            skip.add(image.sha256());
            return false;
        }
        String file = hash + "." + typeOf(imported.file());
        if (!copy(imported.file(), file))
            return false;
        if (!changed(access.call(() -> repository.replaceFile(image.id(), file, imported.width(), imported.height(),
                hash), false, "Failed to change the file of the saved image " + image.id()), image.id())) {
            if (!file.equals(image.file()))
                deleteFile(file);
            return false;
        }
        if (!file.equals(image.file()))
            deleteFile(image.file());
        logger.info("Saved image {} taken in again: {} -> {}", image.name(), image.file(), file);
        return true;
    }

    /*  copies a file into the folder of the saved images under a name, unless it is there already  */
    private boolean copy(Path source, String file) {
        try {
            Path target = folder.resolve(file);
            if (!Files.isRegularFile(target)) {
                Files.createDirectories(folder);
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        }
        catch (IOException e) {
            logger.error("Failed to copy {} into {}", source, folder, e);
            return false;
        }
    }

    /**
     * Gives a saved image in use a new name.
     *
     * @param id   the id
     * @param name the new name, which no other image in use may have
     * @return true if it was renamed, false for a blank or taken name or an image not in use
     */
    public synchronized boolean rename(String id, String name) {
        String trimmed = name != null ? name.trim() : "";
        SavedImage owner = byName(trimmed).orElse(null);
        if (trimmed.isEmpty() || owner != null && !owner.id().equals(id))
            return false;
        return changed(access.call(() -> repository.rename(id, trimmed), false, "Failed to rename the saved image "
                + id), id);
    }

    /**
     * Gives a saved image in use a new description.
     *
     * @param id          the id
     * @param description what it shows and when it fits, null or blank for none
     * @return true if it was changed
     */
    public synchronized boolean describe(String id, String description) {
        String text = textOrNull(description);
        return changed(access.call(() -> repository.describe(id, text), false,
                "Failed to describe the saved image " + id), id);
    }

    /**
     * Gives a saved image in use a new prompt instruction.
     *
     * @param id          the id
     * @param instruction what the image model does with it, null or blank for none
     * @return true if it was changed
     */
    public synchronized boolean instruct(String id, String instruction) {
        String text = textOrNull(instruction);
        return changed(access.call(() -> repository.instruct(id, text), false,
                "Failed to change the instruction of the saved image " + id), id);
    }

    /**
     * Marks a saved image in use as favorite, shown first in the choice, or not.
     *
     * @param id       the id
     * @param favorite whether it is a favorite
     * @return true if it was changed
     */
    public synchronized boolean setFavorite(String id, boolean favorite) {
        return changed(access.call(() -> repository.setFavorite(id, favorite), false,
                "Failed to change the favorite of the saved image " + id), id);
    }

    /**
     * Moves a saved image to the trash; its file stays until it is removed for good.
     *
     * @param id the id
     * @return true if it is in the trash now
     */
    public synchronized boolean moveToTrash(String id) {
        return changed(access.call(() -> repository.moveToTrash(id), false,
                "Failed to move the saved image to the trash: " + id), id);
    }

    /**
     * Takes a saved image out of the trash. If another image took its name meanwhile, it gets the next free one.
     *
     * @param id the id
     * @return true if it is in use again
     */
    public synchronized boolean restore(String id) {
        SavedImage image = access.call(() -> repository.findInTrash(id).orElse(null), null,
                "Failed to load the saved image " + id);
        if (image == null)
            return false;
        String name = freeName(image.name());
        return changed(access.call(() -> repository.restore(id, name, image.description(), image.instruction()),
                false, "Failed to restore the saved image " + id), id);
    }

    /**
     * Removes a saved image in the trash for good, with its file; an image in use stays.
     *
     * @param id the id
     * @return true if it was in the trash and is gone
     */
    public synchronized boolean deletePermanently(String id) {
        SavedImage image = access.call(() -> repository.findInTrash(id).orElse(null), null,
                "Failed to load the saved image " + id);
        if (image == null || !access.call(() -> repository.delete(id), false,
                "Failed to remove the saved image " + id))
            return false;
        deleteFile(image.file());
        return changed(true, id);
    }

    /**
     * Exports the saved images in use as plain data for the backup of the settings: name, description, instruction,
     * favorite, the name of the file and the file itself in Base64, so the backup stays one file. An image in the trash or one whose
     * file is gone is passed over. Reads files, so it runs off the JavaFX thread.
     *
     * @return one map per image
     */
    public List<Map<String, Object>> exportCustom() {
        List<Map<String, Object>> entries = new ArrayList<>();
        for (SavedImage image : getAll()) {
            byte[] data;
            try {
                data = Files.readAllBytes(fileOf(image));
            }
            catch (IOException e) {
                logger.warn("Failed to read the file of the saved image {} for the export", image.name(), e);
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", image.name());
            entry.put("description", image.description());
            entry.put("instruction", image.instruction());
            entry.put("favorite", image.favorite());
            entry.put("file", image.file());
            entry.put("data", Base64.getEncoder().encodeToString(data));
            entries.add(entry);
        }
        return entries;
    }

    /**
     * Adds saved images from plain data (see {@link #exportCustom()}) next to the saved images in use, each saved like
     * by {@link #save}: the same file is not stored twice, and a name that is taken gets the next free one. An export
     * without instruction imports without one. Reads and writes files, so it runs off the JavaFX thread.
     *
     * @param entries the images as maps
     * @return the number of imported images
     */
    public synchronized int importCustom(List<Map<String, Object>> entries) {
        int imported = 0;
        for (Map<String, Object> entry : entries) {
            String name = entry.get("name") instanceof String text ? text.trim() : "";
            String file = entry.get("file") instanceof String text ? text : "";
            String description = entry.get("description") instanceof String text ? text : null;
            String instruction = entry.get("instruction") instanceof String text ? text : null;
            if (name.isEmpty() || !(entry.get("data") instanceof String data))
                continue;
            Path source = null;
            try {
                source = Files.createTempFile("saved-image-", "." + extensionOf(Path.of(file)));
                Files.write(source, Base64.getDecoder().decode(data));
                Saved saved = save(source, freeName(name), description, instruction);
                if (saved.outcome() != Outcome.SAVED)
                    continue;
                boolean favorite = Boolean.TRUE.equals(entry.get("favorite"));
                if (favorite != saved.image().favorite())
                    setFavorite(saved.image().id(), favorite);
                imported++;
            }
            catch (IOException | IllegalArgumentException e) {
                logger.warn("Failed to import the saved image {}", name, e);
            }
            finally {
                if (source != null)
                    source.toFile().delete();
            }
        }
        return imported;
    }

    /**
     * Returns the name unchanged if no saved image in use has it yet, else the name with the next free counter, e.g.
     * {@code "Logo (1)"}.
     *
     * @param name the wanted name
     * @return a name no saved image in use has
     */
    public String freeName(String name) {
        if (!exists(name))
            return name;
        int counter = 1;
        while (exists(name + " (" + counter + ")"))
            counter++;
        return name + " (" + counter + ")";
    }

    /*  the text trimmed, null if it is null or blank  */
    private static String textOrNull(String text) {
        return text != null && !text.isBlank() ? text.trim() : null;
    }

    private void deleteFile(String file) {
        try {
            Files.deleteIfExists(folder.resolve(file));
        }
        catch (IOException e) {
            logger.warn("Failed to remove the file {} of a saved image", file, e);
        }
    }

    /*  the extension of an image taken in, "png" or "jpg"  */
    private static String typeOf(Path file) {
        String extension = extensionOf(file);
        return extension.equals("jpeg") ? "jpg" : extension;
    }

    /*  the extension of a file in lowercase, empty without one  */
    private static String extensionOf(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    /**
     * Computes the SHA-256 of a file, which tells the same file again.
     *
     * @param file the file
     * @return the digest in lowercase hexadecimal
     * @throws IOException if the file cannot be read
     */
    static String sha256(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            for (int read = input.read(buffer); read >= 0; read = input.read(buffer))
                digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing in this Java runtime", e);
        }
    }
}
