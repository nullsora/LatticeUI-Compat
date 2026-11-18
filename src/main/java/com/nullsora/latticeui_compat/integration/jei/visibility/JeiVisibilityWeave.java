package com.nullsora.latticeui_compat.integration.jei.visibility;

import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;

/** Early/common-safe shared latch. A selected original jar is NOT evidence of a successful weave. */
public final class JeiVisibilityWeave {
    private static boolean selected;
    private static boolean failed;
    private static final Set<String> checked = new HashSet<>();
    private static final System.Logger LOG = System.getLogger("LatticeUI Compat JEI visibility");
    private JeiVisibilityWeave() {}
    public static synchronized void select(boolean applicable) { selected = applicable; }
    public static synchronized void check(ClassNode node) {
        if (!JeiVisibilityContract.validWoven(node)) fail("Missing or altered woven call edges in " + node.name);
        else checked.add(node.name);
    }
    public static synchronized boolean healthy() {
        return selected && !failed && checked.containsAll(JeiVisibilityContract.TARGETS);
    }
    public static synchronized void fail(String reason) {
        if (!failed) LOG.log(System.Logger.Level.WARNING, "JEI host visibility disabled (native behavior retained): " + reason);
        failed = true;
    }
}
