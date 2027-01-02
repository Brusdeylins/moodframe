package art.moodframe.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Only Windows is asked for its processor.
 */
class WindowsProcessorTest {

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void noOtherSystemIsAsked() {
        assertFalse(WindowsProcessor.isArm64());
    }
}
