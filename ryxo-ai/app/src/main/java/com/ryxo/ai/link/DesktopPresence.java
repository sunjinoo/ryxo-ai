package com.ryxo.ai.link;

import com.ryxo.ai.core.Log;

/**
 * Whether something that looks like RYXO Desktop is running on this machine.
 *
 * <p>This is a weak check and it is written down as one. RYXO Desktop starts as {@code javaw.exe} from its own
 * {@code ryxo.bat}, so its process is the platform's Java launcher with the desktop's jar or folder in its command line;
 * the only thing that separates it from this app is the jar it was given. So the rule is: any process whose command
 * line mentions ryxo, that is not this process and not this app's own jar. It stops a stray program on a machine where
 * the desktop is closed. It stops nothing while the desktop is open, and it is not authentication.
 */
public final class DesktopPresence {

    /** This app's own jar, so a second copy of the assistant is never mistaken for the desktop. */
    private static final String OWN_JAR = "ryxo-ai.jar";

    private DesktopPresence() { }

    public static boolean looksRunning() {
        long self = ProcessHandle.current().pid();
        try {
            for (ProcessHandle p : ProcessHandle.allProcesses().toList()) {
                if (p.pid() == self) continue;
                String line = p.info().commandLine().orElse("");
                if (line.isEmpty()) line = p.info().command().orElse("");
                if (line.isEmpty()) continue;
                String lower = line.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains(OWN_JAR)) continue;
                if (lower.contains("ryxo")) return true;
            }
        } catch (RuntimeException e) {
            // A machine that will not tell us what is running is not a machine to refuse a working link on.
            Log.warn("link", "cannot read the process list: " + e.getClass().getSimpleName());
            return true;
        }
        return false;
    }
}
