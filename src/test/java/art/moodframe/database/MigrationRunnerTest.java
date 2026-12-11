package art.moodframe.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The migration files are split into statements without their comments, the text of strings stays; a migration and
 * its record are one transaction, and all libraries end with the same triggers.
 */
class MigrationRunnerTest {

    /*  the triggers every library has after all migrations: the favorites cleanup of V027  */
    private static final List<String> TRIGGERS = List.of("delete_favorite_after_block_delete",
            "delete_favorite_after_color_delete", "delete_favorite_after_frame_delete",
            "delete_favorite_after_mood_delete");

    @TempDir
    Path tempDir;

    @Test
    void keepsTwoDashesInsideAStringOrQuotedName() {
        String sql = """
                -- Migration: a comment with an apostrophe, it's ignored
                UPDATE moods SET name = 'Before -- after' WHERE id = 'a--b'; -- the rest goes
                UPDATE frames SET name = "x--y";
                """;

        assertEquals(List.of("UPDATE moods SET name = 'Before -- after' WHERE id = 'a--b';",
                "UPDATE frames SET name = \"x--y\";"), MigrationRunner.parseSqlStatements(sql));
    }

    @Test
    void keepsADoubledQuoteInsideAString() {
        assertEquals("SELECT 'it''s -- here' AS a \nSELECT 2",
                MigrationRunner.stripComments("SELECT 'it''s -- here' AS a -- x\nSELECT 2"));
    }

    @Test
    void joinsTheLinesOfAStatementAndDropsCommentLinesAndInlineComments() {
        String sql = """
                CREATE TABLE IF NOT EXISTS color_styles (
                    id TEXT PRIMARY KEY,
                    color1 TEXT,           -- Hex color code (e.g., "#48BDFF")
                    name TEXT NOT NULL
                );

                -- Index
                CREATE INDEX idx ON color_styles(name);
                """;

        assertEquals(List.of("CREATE TABLE IF NOT EXISTS color_styles ( id TEXT PRIMARY KEY, color1 TEXT, "
                + "name TEXT NOT NULL );", "CREATE INDEX idx ON color_styles(name);"),
                MigrationRunner.parseSqlStatements(sql));
    }

    @Test
    void endsATriggerOnABareEndLine() {
        String sql = """
                CREATE TRIGGER IF NOT EXISTS delete_favorite_after_mood_delete
                AFTER DELETE ON moods
                BEGIN
                    DELETE FROM favorites WHERE kind = 'MOOD' AND entry_id = OLD.id;
                END

                CREATE INDEX idx ON favorites(kind);
                """;

        assertEquals(List.of("""
                CREATE TRIGGER IF NOT EXISTS delete_favorite_after_mood_delete
                AFTER DELETE ON moods
                BEGIN
                DELETE FROM favorites WHERE kind = 'MOOD' AND entry_id = OLD.id;
                END;""", "CREATE INDEX idx ON favorites(kind);"), MigrationRunner.parseSqlStatements(sql));
    }

    @Test
    void endsATriggerOnAnEndLineWithSemicolonInAnyCase() {
        String sql = """
                CREATE TRIGGER first
                AFTER INSERT ON chat_entries
                BEGIN
                    UPDATE chats SET updated_at = CURRENT_TIMESTAMP WHERE id = NEW.chat_id;
                END;

                CREATE TRIGGER second
                AFTER DELETE ON chat_entries
                begin
                    UPDATE chats SET updated_at = CURRENT_TIMESTAMP WHERE id = OLD.chat_id;
                end ;\t

                CREATE INDEX idx ON chats(name);
                """;

        assertEquals(List.of("""
                CREATE TRIGGER first
                AFTER INSERT ON chat_entries
                BEGIN
                UPDATE chats SET updated_at = CURRENT_TIMESTAMP WHERE id = NEW.chat_id;
                END;""", """
                CREATE TRIGGER second
                AFTER DELETE ON chat_entries
                begin
                UPDATE chats SET updated_at = CURRENT_TIMESTAMP WHERE id = OLD.chat_id;
                END;""", "CREATE INDEX idx ON chats(name);"), MigrationRunner.parseSqlStatements(sql));
    }

    @Test
    void aNewLibraryHasOnlyTheFavoriteTriggersAndAllMigrationsRecorded() throws Exception {
        DatabaseManager database = new DatabaseManager(tempDir.resolve("new.db"));
        database.initialize();

        try (Connection connection = database.getConnection()) {
            assertEquals(TRIGGERS, triggers(connection));
            assertTrue(versions(connection).contains("031"));
        }
    }

    @Test
    void everyMigrationFileIsListedAndApplied() throws Exception {
        List<String> files;
        Path folder = Path.of(MigrationRunnerTest.class.getResource("/db/migration").toURI());
        try (Stream<Path> listed = Files.list(folder)) {
            files = listed.map((Path file) -> file.getFileName().toString()).sorted().toList();
        }
        Pattern name = Pattern.compile("V(\\d{3})__\\w+\\.sql");
        assertTrue(files.size() >= 28, files.toString());
        DatabaseManager database = new DatabaseManager(tempDir.resolve("new.db"));
        database.initialize();

        try (Connection connection = database.getConnection()) {
            List<String> applied = versions(connection);
            for (String file : files) {
                Matcher version = name.matcher(file);
                assertTrue(version.matches(), "named V###__description.sql: " + file);
                assertTrue(applied.contains(version.group(1)), "listed in MigrationRunner.MIGRATIONS: " + file);
            }
        }
    }

    @Test
    void twoInstancesStartingOnANewLibraryAtOnceApplyEveryMigrationOnce() throws Exception {
        for (int round = 0; round < 3; round++) {
            DatabaseManager database = new DatabaseManager(tempDir.resolve("twice-" + round + ".db"));
            try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
                stmt.execute("PRAGMA journal_mode = WAL");
            }
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService instances = Executors.newFixedThreadPool(2);
            try {
                List<Future<?>> started = new ArrayList<>();
                for (int i = 0; i < 2; i++)
                    started.add(instances.submit(() -> {
                        try (Connection connection = database.getConnection()) {
                            start.await();
                            MigrationRunner.run(connection);
                        }
                        return null;
                    }));
                start.countDown();
                for (Future<?> instance : started)
                    instance.get(60, TimeUnit.SECONDS);
            }
            finally {
                instances.shutdownNow();
            }

            try (Connection connection = database.getConnection();
                 Statement stmt = connection.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM schema_migrations")) {
                assertTrue(rs.next());
                assertEquals(35 - 1, rs.getInt(1), "V001 to V035 without V012, each once");
            }
        }
    }

    @Test
    void aLibraryOf215GetsTheInstructionOfItsSavedImagesWithoutOne() throws Exception {
        Path path = tempDir.resolve("before-v033.db");
        DatabaseManager database = new DatabaseManager(path);
        database.initialize();

        /*  A library of 2.1.5: the saved images without the column of V033, one image saved  */
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("ALTER TABLE saved_images DROP COLUMN instruction");
            stmt.executeUpdate("DELETE FROM schema_migrations WHERE version = '033'");
            stmt.executeUpdate("INSERT INTO saved_images (id, name, file, width, height, sha256, description, "
                    + "created_at) VALUES ('logo', 'Logo', 'a.png', 8, 8, 'a', 'the logo', CURRENT_TIMESTAMP)");
        }

        new DatabaseManager(path).initialize();

        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT description, instruction FROM saved_images WHERE id = 'logo'")) {
            assertTrue(rs.next());
            assertEquals("the logo", rs.getString(1));
            assertNull(rs.getString(2));
            assertTrue(versions(connection).contains("033"));
        }
    }

    @Test
    void aLibraryOf218GetsTheActionColumnsOfItsEntriesWithoutAction() throws Exception {
        Path path = tempDir.resolve("before-v034.db");
        DatabaseManager database = new DatabaseManager(path);
        database.initialize();

        /*  A library of 2.1.8: the chat entries without the columns of V034, one entry stored  */
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN action");
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN action_target");
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN action_source");
            stmt.executeUpdate("DELETE FROM schema_migrations WHERE version = '034'");
            stmt.executeUpdate("INSERT INTO chats (id, name) VALUES ('c', 'Chat')");
            stmt.executeUpdate("INSERT INTO chat_entries (id, chat_id, user_prompt, status, model) "
                    + "VALUES ('e', 'c', 'a cat', 'COMPLETED', 'NANO_BANANA2_2K')");
        }

        new DatabaseManager(path).initialize();

        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT user_prompt, action, action_target, action_source "
                     + "FROM chat_entries WHERE id = 'e'")) {
            assertTrue(rs.next());
            assertEquals("a cat", rs.getString(1));
            assertNull(rs.getString(2));
            assertNull(rs.getString(3));
            assertNull(rs.getString(4));
            assertTrue(versions(connection).contains("034"));
        }
    }

    @Test
    void aLibraryOf219GetsTheGeminiParameterColumnsOfItsEntriesUnset() throws Exception {
        Path path = tempDir.resolve("before-v035.db");
        DatabaseManager database = new DatabaseManager(path);
        database.initialize();

        /*  A library of 2.1.9: the chat entries without the columns of V035, one entry stored  */
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN google_search");
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN image_search");
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN transparent_background");
            stmt.executeUpdate("ALTER TABLE chat_entries DROP COLUMN thinking_level");
            stmt.executeUpdate("DELETE FROM schema_migrations WHERE version = '035'");
            stmt.executeUpdate("INSERT INTO chats (id, name) VALUES ('c', 'Chat')");
            stmt.executeUpdate("INSERT INTO chat_entries (id, chat_id, user_prompt, status, model, action) "
                    + "VALUES ('e', 'c', 'a cat', 'COMPLETED', 'NANO_BANANA3_2K', NULL)");
        }

        new DatabaseManager(path).initialize();

        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT user_prompt, google_search, image_search, "
                     + "transparent_background, thinking_level FROM chat_entries WHERE id = 'e'")) {
            assertTrue(rs.next());
            assertEquals("a cat", rs.getString(1));
            assertNull(rs.getObject(2));
            assertNull(rs.getObject(3));
            assertNull(rs.getObject(4));
            assertNull(rs.getString(5));
            assertTrue(versions(connection).contains("035"));
        }
    }

    @Test
    void dropsTheTriggerOfALibraryCreatedBeforeAndConvertsTheTimesItWrote() throws Exception {
        Path path = tempDir.resolve("before-v031.db");
        DatabaseManager database = new DatabaseManager(path);
        database.initialize();
        LocalDateTime local = LocalDateTime.now().minusDays(2).truncatedTo(ChronoUnit.SECONDS);
        String utcText = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .format(local.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC));

        /*  A library created by 2.1.2: the first trigger of V001 and the UTC text it wrote; a chat of the code  */
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TRIGGER update_chat_timestamp_after_entry_insert
                    AFTER INSERT ON chat_entries
                    BEGIN
                    UPDATE chats SET updated_at = CURRENT_TIMESTAMP WHERE id = NEW.chat_id;
                    END;""");
            stmt.executeUpdate("INSERT INTO chats (id, name, updated_at) VALUES ('trigger', 'T', '" + utcText + "')");
            stmt.executeUpdate("DELETE FROM schema_migrations WHERE version = '031'");
        }
        try (Connection connection = database.getConnection();
             PreparedStatement stmt = connection.prepareStatement(
                     "INSERT INTO chats (id, name, updated_at) VALUES ('code', 'C', ?)")) {
            stmt.setTimestamp(1, Timestamp.valueOf(local));
            stmt.executeUpdate();
        }

        new DatabaseManager(path).initialize();

        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            assertEquals(TRIGGERS, triggers(connection));
            for (String id : List.of("trigger", "code"))
                try (ResultSet rs = stmt.executeQuery(
                        "SELECT typeof(updated_at), updated_at FROM chats WHERE id = '" + id + "'")) {
                    assertTrue(rs.next());
                    assertEquals("integer", rs.getString(1));
                    assertEquals(local, rs.getTimestamp(2).toLocalDateTime(), id);
                }
        }
    }

    @Test
    void aMigrationWhoseRecordFailsIsRolledBackWithIt() throws Exception {
        Path path = tempDir.resolve("record-fails.db");
        DatabaseManager database = new DatabaseManager(path);
        database.initialize();
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TRIGGER update_chat_timestamp_after_entry_insert
                    AFTER INSERT ON chat_entries
                    BEGIN
                    UPDATE chats SET updated_at = CURRENT_TIMESTAMP WHERE id = NEW.chat_id;
                    END;""");
            stmt.executeUpdate("DELETE FROM schema_migrations WHERE version = '031'");
            stmt.executeUpdate("""
                    CREATE TRIGGER refuse_record
                    BEFORE INSERT ON schema_migrations WHEN NEW.version = '031'
                    BEGIN
                    SELECT RAISE(ABORT, 'record refused');
                    END;""");
        }

        assertThrows(SQLException.class, () -> new DatabaseManager(path).initialize());
        try (Connection connection = database.getConnection()) {
            assertTrue(triggers(connection).contains("update_chat_timestamp_after_entry_insert"),
                    "the migration is not applied without its record");
            assertFalse(versions(connection).contains("031"));
        }

        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("DROP TRIGGER refuse_record");
        }
        new DatabaseManager(path).initialize();
        try (Connection connection = database.getConnection()) {
            assertEquals(TRIGGERS, triggers(connection));
            assertTrue(versions(connection).contains("031"));
        }
    }

    @Test
    void repairsTheMissingVideoColumnsOfARecordedV011AgainAndAgain() throws Exception {
        Path path = tempDir.resolve("v011.db");
        DatabaseManager database = new DatabaseManager(path);
        database.initialize();
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("DROP INDEX idx_generated_images_is_video");
            stmt.executeUpdate("ALTER TABLE generated_images DROP COLUMN video_resolution");
            stmt.executeUpdate("ALTER TABLE generated_images DROP COLUMN negative_prompt");
        }

        new DatabaseManager(path).initialize();
        new DatabaseManager(path).initialize();

        try (Connection connection = database.getConnection()) {
            List<String> columns = names(connection, "SELECT name FROM pragma_table_info('generated_images')");
            assertTrue(columns.containsAll(List.of("is_video", "video_resolution", "negative_prompt")));
            assertEquals(List.of("idx_generated_images_is_video"), names(connection,
                    "SELECT name FROM sqlite_master WHERE name = 'idx_generated_images_is_video'"));
            assertEquals(1, versions(connection).stream().filter("011"::equals).count());
        }
    }

    @Test
    void aFailedRepairSurfacesAndLeavesTheSchemaAsItWas() throws Exception {
        DatabaseManager database = new DatabaseManager(tempDir.resolve("v011-fails.db"));
        database.initialize();
        try (Connection connection = database.getConnection(); Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("ALTER TABLE generated_images DROP COLUMN video_resolution");
            stmt.executeUpdate("ALTER TABLE generated_images DROP COLUMN negative_prompt");

            /*  the disk refuses every write: the repair must not log and go on  */
            stmt.execute("PRAGMA query_only = ON");
            assertThrows(SQLException.class, () -> MigrationRunner.repairIncorrectlySkippedMigrations(connection));
            stmt.execute("PRAGMA query_only = OFF");
            assertFalse(names(connection, "SELECT name FROM pragma_table_info('generated_images')")
                    .contains("video_resolution"));
        }
    }

    @Test
    void aLegacyLibraryWithOnlyTheFirstStatementOfAMigrationGetsTheRestOfIt() throws Exception {
        /*  a library without migration records whose schema has the first table and index of V001 only  */
        Path path = tempDir.resolve("legacy-half.db");
        List<String> v001 = MigrationRunner.parseSqlStatements(migrationSql("V001__Create_chat_tables.sql"));
        try (Connection connection = new DatabaseManager(path).getConnection();
             Statement stmt = connection.createStatement()) {
            stmt.execute(v001.get(0));
            stmt.execute(v001.stream().filter((String sql) -> sql.contains("idx_chats_deleted_at")).findFirst()
                    .orElseThrow());
        }

        new DatabaseManager(path).initialize();

        assertEquals(schemaOfANewLibrary(), schema(path), "the skipped statements only");
        try (Connection connection = new DatabaseManager(path).getConnection()) {
            assertEquals(versionsOfANewLibrary(), versions(connection));
        }
    }

    @Test
    void aLegacyLibraryWithAWholeMigrationEndsWithTheSchemaOfANewOne() throws Exception {
        Path path = tempDir.resolve("legacy-whole.db");
        try (Connection connection = new DatabaseManager(path).getConnection();
             Statement stmt = connection.createStatement()) {
            for (String sql : MigrationRunner.parseSqlStatements(migrationSql("V001__Create_chat_tables.sql")))
                stmt.execute(sql);
        }

        new DatabaseManager(path).initialize();

        assertEquals(schemaOfANewLibrary(), schema(path));
        try (Connection connection = new DatabaseManager(path).getConnection()) {
            assertEquals(versionsOfANewLibrary(), versions(connection));
        }
    }

    @Test
    void aRealFailureOnTheLegacyPathSurfacesAndRecordsNothingOfItsMigration() throws Exception {
        Path path = tempDir.resolve("legacy-fails.db");
        try (Connection connection = new DatabaseManager(path).getConnection();
             Statement stmt = connection.createStatement()) {
            for (String sql : MigrationRunner.parseSqlStatements(migrationSql("V001__Create_chat_tables.sql")))
                stmt.execute(sql);
            stmt.execute("""
                    CREATE TABLE schema_migrations (
                        version TEXT PRIMARY KEY,
                        description TEXT NOT NULL,
                        applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )""");
            stmt.execute("""
                    CREATE TRIGGER refuse_record
                    BEFORE INSERT ON schema_migrations WHEN NEW.version = '002'
                    BEGIN
                    SELECT RAISE(ABORT, 'record refused');
                    END;""");
        }

        assertThrows(SQLException.class, () -> new DatabaseManager(path).initialize());
        try (Connection connection = new DatabaseManager(path).getConnection()) {
            assertEquals(List.of("001"), versions(connection));
            assertEquals(List.of(), names(connection,
                    "SELECT name FROM sqlite_master WHERE name IN ('style_presets', 'configuration')"),
                    "the statements of the failed migration are rolled back");
        }
    }

    @Test
    void theJavaMigrationsUseNoModelOfTheApplication() throws Exception {
        /*  a price or formula of a later version must not change what a migration books  */
        for (String migration : List.of("FluxCostBackfill.java", "DeletedCostCorrection.java")) {
            String code = java.nio.file.Files.readString(Path.of("src/main/java/art/moodframe/database", migration));
            assertFalse(code.contains("art.moodframe.model"), migration);
        }
    }

    private static String migrationSql(String file) throws Exception {
        try (java.io.InputStream in = MigrationRunner.class.getResourceAsStream("/db/migration/" + file)) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private List<String> versionsOfANewLibrary() throws Exception {
        Path path = tempDir.resolve("versions-new.db");
        new DatabaseManager(path).initialize();
        try (Connection connection = new DatabaseManager(path).getConnection()) {
            return versions(connection);
        }
    }

    private java.util.Map<String, java.util.Set<String>> schemaOfANewLibrary() throws Exception {
        Path path = tempDir.resolve("schema-new.db");
        new DatabaseManager(path).initialize();
        return schema(path);
    }

    /*  the tables with their columns, the indexes and the triggers of a library, without the migration records  */
    private static java.util.Map<String, java.util.Set<String>> schema(Path path) throws SQLException {
        java.util.Map<String, java.util.Set<String>> schema = new java.util.TreeMap<>();
        try (Connection connection = new DatabaseManager(path).getConnection()) {
            for (String table : names(connection, "SELECT name FROM sqlite_master WHERE type = 'table'"
                    + " AND name NOT LIKE 'sqlite_%' AND name != 'schema_migrations'"))
                schema.put("table " + table, new java.util.TreeSet<>(
                        names(connection, "SELECT name FROM pragma_table_info('" + table + "')")));
            schema.put("indexes", new java.util.TreeSet<>(names(connection,
                    "SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_%'")));
            schema.put("triggers", new java.util.TreeSet<>(triggers(connection)));
        }
        return schema;
    }

    private static List<String> triggers(Connection connection) throws SQLException {
        return names(connection, "SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name");
    }

    private static List<String> versions(Connection connection) throws SQLException {
        return names(connection, "SELECT version FROM schema_migrations ORDER BY version");
    }

    private static List<String> names(Connection connection, String sql) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next())
                names.add(rs.getString(1));
        }
        return names;
    }
}
