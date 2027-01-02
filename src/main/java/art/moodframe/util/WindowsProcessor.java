package art.moodframe.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/**
 * The processor of a Windows computer. Java only knows the one it was built for ({@code os.arch}): on ARM, Windows
 * emulates an Intel processor for the Intel version of the app, so Windows itself is asked.
 *
 * @since 2.1.18
 */
public final class WindowsProcessor {

    private static final Logger logger = LoggerFactory.getLogger(WindowsProcessor.class);

    /*  IMAGE_FILE_MACHINE_ARM64 of the Windows SDK  */
    private static final short ARM64 = (short) 0xAA64;

    /*  The pseudo handle GetCurrentProcess() returns  */
    private static final MemorySegment CURRENT_PROCESS = MemorySegment.ofAddress(-1);

    private WindowsProcessor() {
    }

    /**
     * Asks Windows if the computer has an ARM processor, also for an emulated process.
     *
     * @return true on Windows on ARM; false on any other system, or if Windows does not tell
     */
    public static boolean isArm64() {
        if (!System.getProperty("os.name", "").startsWith("Windows"))
            return false;
        try (Arena arena = Arena.ofConfined()) {

            /*  BOOL IsWow64Process2(HANDLE hProcess, USHORT *pProcessMachine, USHORT *pNativeMachine)  */
            MethodHandle isWow64Process2 = Linker.nativeLinker().downcallHandle(
                    SymbolLookup.libraryLookup("kernel32", arena).findOrThrow("IsWow64Process2"),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS));
            MemorySegment process = arena.allocate(ValueLayout.JAVA_SHORT);
            MemorySegment machine = arena.allocate(ValueLayout.JAVA_SHORT);
            int success = (int) isWow64Process2.invokeExact(CURRENT_PROCESS, process, machine);
            return success != 0 && machine.get(ValueLayout.JAVA_SHORT, 0) == ARM64;
        }
        catch (Throwable e) {
            logger.warn("Windows does not tell its processor: {}", e.toString());
            return false;
        }
    }
}
