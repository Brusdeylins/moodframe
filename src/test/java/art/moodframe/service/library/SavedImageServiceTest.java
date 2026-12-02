package art.moodframe.service.library;

import art.moodframe.database.TestDatabase;
import art.moodframe.model.SavedImage;
import art.moodframe.repository.SavedImageRepository;
import art.moodframe.service.trash.TrashCenter;
import art.moodframe.service.trash.TrashEntry;
import art.moodframe.service.trash.TrashGroup;
import art.moodframe.util.ImageImport;
import art.moodframe.util.ImageImportException;
import art.moodframe.util.ImageImportException.Reason;
import art.moodframe.util.TestImages;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The saved images in a fresh SQLite database: saving keeps one copy of a file, the same file is found again instead of
 * a second copy, a name is taken only once, and the trash takes an image and gives it back.
 */
class SavedImageServiceTest {

    @TempDir
    static Path tempDir;

    /*  a lossy 1×1 WebP of the Google WebP FAQ (https://developers.google.com/speed/webp/faq), taken in as JPEG  */
    private static final String WEBP_LOSSY = "UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA";

    private static Path folder;
    private static SavedImageService savedImages;
    private static final List<String> reported = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void createDatabase() {
        TestDatabase.open(tempDir.resolve("db").resolve("saved.db").toString());
        LibraryEvents events = new LibraryEvents();
        events.addListener((LibraryEvents.Kind kind, String id) -> reported.add(kind + ":" + id), Runnable::run);
        folder = tempDir.resolve("library-images");
        savedImages = TestLibraryServices.savedImages(folder, events);
    }

    /*  an image file of a color, so each color is a file of its own content  */
    private static Path image(String name, Color color, int width, int height) throws IOException {
        Path file = tempDir.resolve(name);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++)
            for (int y = 0; y < height; y++)
                image.setRGB(x, y, color.getRGB());
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    private static long filesInFolder() throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.count();
        }
    }

    /*  a saved image of a file stored as an earlier version left it, before the import took it in  */
    private static SavedImage stored(SavedImageRepository repository, Path file, String name) throws Exception {
        SavedImage image = new SavedImage(UUID.randomUUID().toString(), name, file.getFileName().toString(), 1, 1,
                SavedImageService.sha256(file), null, null, false, LocalDateTime.now(), null);
        assertTrue(repository.insert(image));
        return image;
    }

    @Test
    void savesAFileOnceAndFindsItAgain() throws IOException {
        Path logo = image("acme-red.png", Color.RED, 64, 32);
        SavedImageService.Saved saved = savedImages.save(logo, "  ACME Logo (red) ", "red logo, lower right",
                "  Show the lettering\n in white  ");
        assertEquals(SavedImageService.Outcome.SAVED, saved.outcome());
        SavedImage image = saved.image();
        assertEquals("ACME Logo (red)", image.name());
        assertEquals(64, image.width());
        assertEquals(32, image.height());
        assertEquals("PNG", image.format());
        assertEquals("red logo, lower right", image.description());
        assertEquals("Show the lettering\n in white", image.instruction(), "trimmed, its line breaks kept");
        assertEquals("Show the lettering\n in white", savedImages.find(image.id()).instruction());
        assertTrue(Files.isRegularFile(savedImages.fileOf(image)), "the library keeps a copy");
        assertTrue(reported.contains("SAVED_IMAGE:" + image.id()), "the main window learns of it");

        /*  The same content under another file name is no second copy; the image saved is answered  */
        Path again = Files.copy(logo, tempDir.resolve("copy-of-logo.png"));
        long files = filesInFolder();
        SavedImageService.Saved same = savedImages.save(again, "Another Name", null, null);
        assertEquals(SavedImageService.Outcome.EXISTS, same.outcome());
        assertEquals(image.id(), same.image().id());
        assertEquals(files, filesInFolder());
        assertEquals(image.id(), savedImages.sameFile(again).id());
        assertTrue(savedImages.rename(image.id(), "ACME Logo"), "an image saved already is renamed");

        /*  Found by id and by name; the copy stays when the file it came from is gone  */
        Files.delete(logo);
        assertEquals("ACME Logo", savedImages.find(image.id()).name());
        assertEquals(image.id(), savedImages.find("ACME Logo").id());
        assertTrue(Files.isRegularFile(savedImages.fileOf(savedImages.find("ACME Logo"))));
    }

    @Test
    void refusesANameTakenTwice() throws IOException {
        SavedImage word = savedImages.save(image("word-mark.png", Color.GREEN, 120, 40), "Word Mark", null, null)
                .image();
        assertNotNull(word);
        assertEquals(SavedImageService.Outcome.NAME_TAKEN,
                savedImages.save(image("other.png", Color.BLUE, 20, 20), "Word Mark", null, null).outcome());
        assertNull(savedImages.sameFile(tempDir.resolve("other.png")), "nothing was saved");
        assertEquals(SavedImageService.Outcome.FAILED,
                savedImages.save(tempDir.resolve("other.png"), "  ", null, null).outcome(), "a name is required");

        SavedImage photo = savedImages.save(tempDir.resolve("other.png"), "Product Photo", null, null).image();
        assertFalse(savedImages.rename(photo.id(), "Word Mark"), "the name of another image is refused");
        assertTrue(savedImages.rename(photo.id(), "Product Photo"), "its own name is free");
        assertTrue(savedImages.describe(photo.id(), "  a bottle  "));
        assertEquals("a bottle", savedImages.find(photo.id()).description());
        assertNull(photo.instruction());
        assertTrue(savedImages.instruct(photo.id(), "  keep the cap  "));
        assertEquals("keep the cap", savedImages.find(photo.id()).instruction());
        assertEquals("a bottle", savedImages.find(photo.id()).description(), "the description stays");
        assertTrue(savedImages.instruct(photo.id(), "  "));
        assertNull(savedImages.find(photo.id()).instruction(), "blank is none");
    }

    @Test
    void theTrashTakesAnImageAndGivesItBack() throws IOException {
        TrashCenter trash = new TrashCenter();
        trash.register(new SavedImageTrashGroup(savedImages));
        SavedImage bottle = savedImages.save(image("bottle.png", Color.ORANGE, 30, 60), "Bottle", "a bottle",
                "keep the label").image();
        Path file = savedImages.fileOf(bottle);

        assertTrue(savedImages.moveToTrash(bottle.id()));
        assertNull(savedImages.find(bottle.id()), "an image in the trash is not in use");
        assertFalse(savedImages.exists("Bottle"));
        List<TrashEntry> listed = trash.list(TrashGroup.Kind.SAVED_IMAGES);
        assertEquals(List.of("Bottle"), listed.stream().map(TrashEntry::name).toList());
        assertEquals("30 × 60 · PNG · a bottle", listed.get(0).context());
        assertTrue(Files.isRegularFile(file), "its file waits in the library");

        /*  Its name is free meanwhile; restored, it takes the next free one  */
        SavedImage taker = savedImages.save(image("taker.png", Color.CYAN, 10, 10), "Bottle", null, null).image();
        assertTrue(trash.restore(TrashGroup.Kind.SAVED_IMAGES, bottle.id()));
        assertEquals("Bottle (1)", savedImages.find(bottle.id()).name());
        assertEquals("keep the label", savedImages.find(bottle.id()).instruction(), "restored with its instruction");

        /*  Saving its file again while it is in the trash brings it back under the new name  */
        assertTrue(savedImages.moveToTrash(bottle.id()));
        SavedImageService.Saved again = savedImages.save(tempDir.resolve("bottle.png"), "Bottle Again", null, null);
        assertEquals(SavedImageService.Outcome.SAVED, again.outcome());
        assertEquals(bottle.id(), again.image().id());
        assertEquals("Bottle Again", again.image().name());

        /*  Removed for good with its file; an image in use stays  */
        assertFalse(savedImages.deletePermanently(taker.id()), "an image in use is not removed");
        assertTrue(savedImages.moveToTrash(bottle.id()));
        assertEquals(List.of(bottle.id()), trash.deletePermanently(TrashGroup.Kind.SAVED_IMAGES,
                List.of(bottle.id())));
        assertFalse(Files.exists(file), "its file is gone");
        assertTrue(trash.list(TrashGroup.Kind.SAVED_IMAGES).isEmpty());
    }

    @Test
    void savesEveryFormatAsTakenInAndTheSameImageOnlyOnce() throws IOException {
        Path gif = tempDir.resolve("badge.gif");
        BufferedImage pixels = new BufferedImage(24, 12, BufferedImage.TYPE_BYTE_INDEXED);
        pixels.setRGB(3, 3, Color.MAGENTA.getRGB());
        ImageIO.write(pixels, "gif", gif.toFile());

        SavedImage badge = savedImages.save(gif, "Badge", null, null).image();
        assertEquals("PNG", badge.format());
        assertTrue(badge.file().endsWith(".png"));
        assertEquals(SavedImageService.sha256(savedImages.fileOf(badge)), badge.sha256(), "the file as taken in");
        assertEquals(SavedImageService.Outcome.EXISTS, savedImages.save(gif, "Badge again", null, null).outcome());
        assertEquals(badge.id(), savedImages.sameFile(gif).id());

        SavedImage print = savedImages.save(TestImages.cmykJpeg(tempDir.resolve("print.jpg")), "Print Logo", null,
                null).image();
        assertEquals("JPEG", print.format());
        assertEquals(3, ImageIO.read(savedImages.fileOf(print).toFile()).getColorModel().getNumComponents(), "RGB");
        assertEquals(SavedImageService.Outcome.FAILED, savedImages.save(Files.writeString(tempDir.resolve("note.png"),
                "no image"), "Note", null, null).outcome());
    }

    @Test
    void normalizesTheStoredImagesThatTheImportChangesOnce() throws Exception {
        SavedImageRepository repository = new SavedImageRepository(TestLibraryServices.database());
        Files.createDirectories(folder);
        byte[] webp = Base64.getDecoder().decode(TestImages.WEBP_LOSSLESS);
        Path webpFile = Files.write(folder.resolve("old.webp"), webp);
        SavedImage stored = new SavedImage(UUID.randomUUID().toString(), "Old WebP", "old.webp", 1, 1,
                SavedImageService.sha256(webpFile), null, null, false, LocalDateTime.now(), null);
        assertTrue(repository.insert(stored));
        Path photoFile = TestImages.rotatedJpeg(folder.resolve("rotated.jpg"), 40, 20);
        SavedImage photo = new SavedImage(UUID.randomUUID().toString(), "Rotated Photo", "rotated.jpg", 40, 20,
                SavedImageService.sha256(photoFile), null, null, false, LocalDateTime.now(), null);
        assertTrue(repository.insert(photo));
        assertTrue(savedImages.moveToTrash(photo.id()), "an image in the trash is taken in, too");

        assertTrue(savedImages.normalizeStored() >= 2);

        SavedImage png = savedImages.find(stored.id());
        assertTrue(png.file().endsWith(".png"));
        assertEquals(SavedImageService.sha256(savedImages.fileOf(png)), png.sha256());
        assertFalse(Files.exists(webpFile), "the old file is gone");
        SavedImage upright = savedImages.getDeleted().stream().filter((SavedImage image) -> image.id().equals(
                photo.id())).findFirst().orElseThrow();
        assertEquals(20, upright.width());
        assertEquals(40, upright.height());
        assertTrue(upright.file().endsWith(".jpg"));
        assertFalse(upright.sha256().equals(photo.sha256()), "a new hash");
        assertEquals(0, savedImages.normalizeStored(), "a second run changes nothing");
        assertTrue(savedImages.deletePermanently(photo.id()), "the trash stays as the other tests expect it");
    }

    @Test
    void theStartLooksOnlyAtTheHeadersOfImagesTakenInAndTriesAFailedOneOnce() throws Exception {
        SavedImageRepository repository = new SavedImageRepository(TestLibraryServices.database());
        Path own = tempDir.resolve("start-images");
        List<Path> imports = new CopyOnWriteArrayList<>();
        SavedImageService service = new SavedImageService(repository, own, new LibraryEvents()) {
            @Override
            ImageImport.Imported takeIn(Path stored) throws IOException {
                imports.add(stored);
                return super.takeIn(stored);
            }
        };
        Path rotated = TestImages.rotatedJpeg(tempDir.resolve("start-rotated.jpg"), 30, 10);
        SavedImage logo = service.save(image("start-logo.png", Color.PINK, 16, 16), "Start Logo", null, null)
                .image();
        SavedImage photo = service.save(rotated, "Start Photo", null, null).image();

        service.start();
        assertEquals(List.of(), imports, "images taken in already: only their headers are read");

        /*  A stored WebP is taken in once  */
        Path webpFile = Files.write(own.resolve("start.webp"), Base64.getDecoder().decode(WEBP_LOSSY));
        SavedImage webp = new SavedImage(UUID.randomUUID().toString(), "Start WebP", "start.webp", 1, 1,
                SavedImageService.sha256(webpFile), null, null, false, LocalDateTime.now(), null);
        assertTrue(repository.insert(webp));
        assertEquals(1, service.normalizeStored());
        assertTrue(service.find(webp.id()).file().endsWith(".jpg"));
        service.start();
        assertEquals(1, imports.size(), "taken in once");

        /*  A rotated copy of the photo becomes the file of the photo: tried once, then listed and passed over  */
        Path copy = Files.copy(rotated, own.resolve("rotated-copy.jpg"));
        SavedImage twin = new SavedImage(UUID.randomUUID().toString(), "Start Twin", "rotated-copy.jpg", 30, 10,
                SavedImageService.sha256(copy), null, null, false, LocalDateTime.now(), null);
        assertTrue(repository.insert(twin));
        assertEquals(0, service.normalizeStored());
        assertEquals(2, imports.size());
        Path list = own.resolve(SavedImageService.SKIPPED);
        assertEquals(List.of(twin.sha256()), Files.readAllLines(list));
        service.start();
        assertEquals(2, imports.size(), "not tried again");
        assertEquals("rotated-copy.jpg", service.find(twin.id()).file(), "it stays as it is");

        /*  A hash without saved image leaves the list, and the list goes with its last hash  */
        Files.write(list, List.of(twin.sha256(), "0".repeat(64)));
        service.start();
        assertEquals(List.of(twin.sha256()), Files.readAllLines(list));
        for (SavedImage image : List.of(logo, photo, webp, twin)) {
            assertTrue(service.moveToTrash(image.id()));
            assertTrue(service.deletePermanently(image.id()), "the trash stays as the other tests expect it");
        }
        service.start();
        assertFalse(Files.exists(list));
        assertEquals(2, imports.size());
    }

    @Test
    void theStartListsWhatTheImportRefusesForGood() throws Exception {
        SavedImageRepository repository = new SavedImageRepository(TestLibraryServices.database());
        Path own = Files.createDirectories(tempDir.resolve("refused-images"));
        List<Path> imports = new CopyOnWriteArrayList<>();
        SavedImageService service = new SavedImageService(repository, own, new LibraryEvents()) {
            @Override
            ImageImport.Imported takeIn(Path stored) throws IOException {
                imports.add(stored);
                return super.takeIn(stored);
            }
        };
        SavedImage note = stored(repository, Files.writeString(own.resolve("refused-note.png"), "no saved image"),
                "Refused Note");
        SavedImage damaged = stored(repository, TestImages.damagedWebp(own.resolve("refused-damaged.webp")),
                "Refused WebP");

        service.start();
        assertEquals(2, imports.size());
        assertEquals(List.of(note.sha256()), Files.readAllLines(own.resolve(SavedImageService.SKIPPED)),
                "no image format; a damaged image may be a locked one");
        service.start();
        assertEquals(3, imports.size(), "only the damaged image is tried again");
        for (SavedImage image : List.of(note, damaged)) {
            assertTrue(service.moveToTrash(image.id()));
            assertTrue(service.deletePermanently(image.id()), "the trash stays as the other tests expect it");
        }
    }

    @Test
    void theStartTriesAgainWhatFailedByTheSystemOrForAMissingCodec() throws Exception {
        SavedImageRepository repository = new SavedImageRepository(TestLibraryServices.database());
        Path own = Files.createDirectories(tempDir.resolve("retry-images"));
        Map<String, ImageImportException> failing = new ConcurrentHashMap<>();
        SavedImageService service = new SavedImageService(repository, own, new LibraryEvents()) {
            @Override
            ImageImport.Imported takeIn(Path stored) throws IOException {
                ImageImportException failure = failing.remove(stored.getFileName().toString());
                if (failure != null)
                    throw failure;
                return super.takeIn(stored);
            }
        };
        SavedImage slow = stored(repository, TestImages.rotatedJpeg(own.resolve("retry-slow.jpg"), 36, 12),
                "Retry Slow");
        SavedImage codec = stored(repository, TestImages.rotatedJpeg(own.resolve("retry-codec.jpg"), 44, 14),
                "Retry Codec");
        failing.put("retry-slow.jpg", new ImageImportException(Reason.UNREADABLE, "retry-slow.jpg",
                new IOException("The converter took longer than 30 s"), false));
        failing.put("retry-codec.jpg", new ImageImportException(Reason.CODEC_MISSING, "retry-codec.jpg", null));

        service.start();
        Path list = own.resolve(SavedImageService.SKIPPED);
        assertFalse(Files.exists(list), "neither is listed");
        assertEquals("retry-slow.jpg", service.find(slow.id()).file());
        assertEquals("retry-codec.jpg", service.find(codec.id()).file());

        service.start();
        for (SavedImage image : List.of(slow, codec)) {
            SavedImage upright = service.find(image.id());
            assertFalse(upright.file().equals(image.file()), "taken in at the next start");
            assertEquals(SavedImageService.sha256(service.fileOf(upright)), upright.sha256());
            assertTrue(service.moveToTrash(image.id()));
            assertTrue(service.deletePermanently(image.id()), "the trash stays as the other tests expect it");
        }
        assertFalse(Files.exists(list));
    }
}
