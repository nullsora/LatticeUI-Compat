package com.nullsora.latticeui_compat.integration.jei.visibility;

/** Runtime witnesses are per native runtime and become effective only at the next frame boundary. */
public final class JeiVisibilityEvidence {
    public static final int RIGHT_GETTER = 1, LEFT_GETTER = 2, FRAME_PROPERTIES = 4,
        FRAME_END = 8, BIND = 16, NATIVE_CHANGE = 32;
    private static final int ALL = 63;
    private int observed;
    private boolean ready;
    public void observe(int witness) { observed |= witness; }
    public boolean beginFrame() { ready = observed == ALL; return ready; }
    public boolean ready() { return ready; }
}
