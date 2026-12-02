package art.moodframe.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

/**
 * Finds the programs of the system in the PATH, e.g. {@code ffmpeg} or {@code heif-convert}.
 *
 * @since 2.1.7
 */
public final class Programs {

    private static final Logger logger = LoggerFactory.getLogger(Programs.class);

    private Programs() {
    }

    /**
     * Finds a program in the PATH.
     *
     * @param name the name of the program, without ".exe"
     * @return its executable, or null if it is not in the PATH
     */
    public static Path find(String name) {
        return find(name, System.getenv("PATH"));
    }

    /**
     * Finds a program in a search path like PATH, under Windows with ".exe".
     *
     * @param name       the name of the program, without ".exe"
     * @param searchPath the folders, separated like PATH; null for none
     * @return its executable, or null if it is in none of the folders
     */
    public static Path find(String name, String searchPath) {
        if (searchPath == null)
            return null;
        for (String directory : searchPath.split(File.pathSeparator)) {
            if (directory.isEmpty())
                continue;
            for (String file : List.of(name, name + ".exe")) {
                try {
                    Path candidate = Path.of(directory, file);
                    if (Files.isRegularFile(candidate) && Files.isExecutable(candidate))
                        return candidate;
                }
                catch (InvalidPathException e) {
                    logger.debug("Skipping the PATH entry {}: {}", directory, e.getMessage());
                }
            }
        }
        return null;
    }
}
