package art.moodframe.service.chat;

import art.moodframe.config.LibraryPaths;
import art.moodframe.database.DatabaseManager;
import art.moodframe.model.Chat;
import art.moodframe.model.ChatEntry;
import art.moodframe.model.GeneratedImage;
import art.moodframe.repository.ChatGroupQueries;
import art.moodframe.repository.ChatRepository;
import art.moodframe.repository.ChatTrashRepository;
import art.moodframe.service.trash.TrashEntry;
import art.moodframe.service.trash.TrashManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The thumbnail of a transparent image (PNG) and of an opaque one (JPEG) go to the trash with their images, come back
 * and are deleted for good; the trash shows them, though the images are no longer where they were. Against a fresh
 * SQLite database and the files of a library in a throwaway home directory.
 */
class ThumbnailTrashTest {

    @TempDir
    static Path tempDir;

    private static LibraryPaths paths;
    private static ChatRepository repository;
    private static TrashManager trashManager;
    private static ThumbnailManager thumbnails;
    private static ChatFileService files;
    private static ChatHistoryService history;
    private static ImageTrashGroup group;

    @BeforeAll
    static void createLibrary() throws Exception {
        DatabaseManager databaseManager = new DatabaseManager(tempDir.resolve("db").resolve("test.db"));
        databaseManager.initialize();
        paths = LibraryPaths.under(tempDir);
        trashManager = new TrashManager(paths, 60);
        thumbnails = new ThumbnailManager(paths);
        files = new ChatFileService(trashManager, thumbnails, new FileManagerService(paths.images(), thumbnails));
        repository = new ChatRepository(databaseManager);
        ChatTrashRepository trash = new ChatTrashRepository(databaseManager, files);
        history = new ChatHistoryService(repository, trash, new ChatGroupQueries(databaseManager), trashManager);
        group = new ImageTrashGroup(repository, trash, trashManager, thumbnails);
    }

    @AfterAll
    static void shutdown() {
        thumbnails.shutdown();
    }

    @Test
    void bothThumbnailFormatsGoToTheTrashComeBackAndAreDeletedForGood() throws Exception {
        ChatEntry entry = entry("a cut out and a photo");
        List<GeneratedImage> images = repository.findGeneratedImagesByEntry(entry.getId());
        Path cutOut = thumbnail(images.get(0));
        Path photo = thumbnail(images.get(1));
        assertTrue(cutOut.toString().endsWith("_thumb.png"), cutOut.toString());
        assertTrue(photo.toString().endsWith("_thumb.jpg"), photo.toString());

        history.deleteEntry(entry.getId());
        Path cutOutTrashed = Path.of(trashManager.getTrashPath(cutOut.toString(), true));
        Path photoTrashed = Path.of(trashManager.getTrashPath(photo.toString(), true));
        assertFalse(Files.exists(cutOut) || Files.exists(photo));
        assertTrue(Files.exists(cutOutTrashed) && Files.exists(photoTrashed));

        /*  the trash finds each thumbnail by its name alone, while the images lie in the trash  */
        TrashEntry row = group.list().stream().filter((TrashEntry trashed) -> trashed.id().equals(entry.getId()))
                .findFirst().orElseThrow();
        assertEquals(List.of(cutOutTrashed.toString(), photoTrashed.toString()),
                row.parts().stream().map(TrashEntry.Part::preview).toList());

        assertTrue(group.restore(entry.getId()));
        assertTrue(Files.exists(cutOut) && Files.exists(photo));
        assertFalse(Files.exists(cutOutTrashed) || Files.exists(photoTrashed));

        history.deleteEntry(entry.getId());
        assertTrue(files.deletePermanently(null, images));
        assertFalse(Files.exists(cutOutTrashed) || Files.exists(photoTrashed));
        assertFalse(Files.exists(cutOut) || Files.exists(photo));
    }

    @Test
    void withoutTheTrashBothThumbnailFormatsAreDeletedWithTheirImages() throws Exception {
        ChatEntry entry = entry("deleted at once");
        List<GeneratedImage> images = repository.findGeneratedImagesByEntry(entry.getId());
        Path cutOut = thumbnail(images.get(0));
        Path photo = thumbnail(images.get(1));

        assertEquals(2, new FileManagerService(paths.images(), thumbnails).deleteImageFiles(images));
        assertFalse(Files.exists(cutOut) || Files.exists(photo));
    }

    @Test
    void thePathOfAThumbnailNeedsNoImage() throws Exception {
        ChatEntry entry = entry("an image that is gone");
        GeneratedImage cutOut = repository.findGeneratedImagesByEntry(entry.getId()).get(0);
        Path thumbnail = thumbnail(cutOut);

        Files.delete(Path.of(cutOut.getLocalFilePath()));
        assertEquals(thumbnail.toString(), thumbnails.getThumbnailPath(cutOut.getLocalFilePath()));
    }

    /** Stores an entry with a transparent PNG and an opaque PNG with an alpha channel, each with its file. */
    private static ChatEntry entry(String prompt) throws Exception {
        Chat chat = new Chat.Builder().name(prompt).build();
        repository.saveChat(chat);
        ChatEntry entry = new ChatEntry.Builder().chatId(chat.getId()).userPrompt(prompt).cost(0.08)
                .status(ChatEntry.Status.COMPLETED).build();
        repository.saveChatEntry(entry);
        Path directory = Files.createDirectories(paths.images().resolve(chat.getId()));
        for (int i = 0; i < 2; i++) {
            BufferedImage image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++)
                    image.setRGB(x, y, i == 0 && x < 8 ? 0x00000000 : 0xFF884422);
            }
            Path file = directory.resolve(entry.getId() + "-" + i + ".png");
            ImageIO.write(image, "png", file.toFile());
            repository.saveGeneratedImage(new GeneratedImage.Builder().chatEntryId(entry.getId())
                    .model("NANO_BANANA3_1K").localFilePath(file.toString()).sortOrder(i)
                    .downloadStatus(GeneratedImage.DownloadStatus.CACHED).build());
        }
        return entry;
    }

    private static Path thumbnail(GeneratedImage image) throws Exception {
        return thumbnails.getThumbnail(image.getLocalFilePath()).get(30, TimeUnit.SECONDS).toPath();
    }
}
