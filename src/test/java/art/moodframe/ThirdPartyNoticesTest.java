package art.moodframe;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The notices of the bundled libraries, which their licenses ask to reproduce in binary distributions, go into every
 * package: the apps Conveyor builds for macOS, Windows and Linux, and the AUR package.
 */
class ThirdPartyNoticesTest {

    private static final String NOTICES = "THIRD-PARTY-NOTICES.md";

    @Test
    void everyPackageShipsTheNotices() throws Exception {
        assertTrue(Files.isRegularFile(Path.of(NOTICES)));
        assertTrue(Files.readString(Path.of("conveyor.conf")).contains("inputs += \"" + NOTICES + "\""),
                "an input of the apps in conveyor.conf");
        String pkgbuild = Files.readString(Path.of("packaging/aur/moodframe-bin/PKGBUILD"));
        assertTrue(pkgbuild.contains("'" + NOTICES + "'"), "a source of the PKGBUILD");
        assertTrue(pkgbuild.contains("install -Dm644 \"${srcdir}/" + NOTICES
                + "\" \"${pkgdir}/usr/share/licenses/${pkgname}/" + NOTICES + "\""), "installed by the PKGBUILD");
    }
}
