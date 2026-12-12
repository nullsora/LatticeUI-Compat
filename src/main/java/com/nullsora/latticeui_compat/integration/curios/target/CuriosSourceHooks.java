package com.nullsora.latticeui_compat.integration.curios.target;

/** Early, target-free readiness latch: never links Kotlin or optional Curios types. */
public final class CuriosSourceHooks {
    private CuriosSourceHooks() {}

    public static final String SUPPORTED_VERSION = "9.5.1+1.21.1";
    public static final int MUTATIONS = 1;
    public static final int RESIZE = 2;
    public static final int REPLACEMENT = 4;
    public static final int EXTRACTION = 8;
    public static final int ACTIVE = 16;
    private static volatile int applied;

    public static synchronized void applied(int hooks) { applied |= hooks; }
    public static boolean available() {
        int required = MUTATIONS | RESIZE | REPLACEMENT | ACTIVE;
        return (applied & required) == required;
    }
    public static boolean extractionAvailable() { return (applied & EXTRACTION) != 0; }
}
