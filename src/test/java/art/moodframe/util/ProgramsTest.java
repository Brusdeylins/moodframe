package art.moodframe.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Finding a program like ffmpeg or xdg-open in the PATH.
 */
class ProgramsTest {

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void findsAnExecutableProgramInThePath(@TempDir Path dir) throws Exception {
        Path empty = Files.createDirectory(dir.resolve("empty"));
        Path bin = Files.createDirectory(dir.resolve("bin"));
        Path ffmpeg = Files.writeString(bin.resolve("ffmpeg"), "#!/bin/sh\n");
        Path plain = Files.writeString(bin.resolve("xdg-open"), "not executable");
        ffmpeg.toFile().setExecutable(true);
        plain.toFile().setExecutable(false);

        String path = empty + File.pathSeparator + File.pathSeparator + bin;
        assertEquals(ffmpeg, Programs.find("ffmpeg", path));
        assertNull(Programs.find("xdg-open", path));
        assertNull(Programs.find("ffmpeg", empty.toString()));
        assertNull(Programs.find("ffmpeg", null));
    }
}
