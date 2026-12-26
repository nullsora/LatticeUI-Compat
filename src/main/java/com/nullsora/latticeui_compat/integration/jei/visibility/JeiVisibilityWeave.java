package com.nullsora.latticeui_compat.integration.jei.visibility;

import com.nullsora.latticeui_compat.integration.jei.target.JeiVersion;
import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;

/** Early/common-safe shared latch. A selected original jar is NOT evidence of a successful weave. */
public final class JeiVisibilityWeave {
    private static JeiVersion selected;
    private static boolean confirmed;
    private static boolean failed;
    private static final Set<String> checked = new HashSet<>();
    private static final System.Logger LOG = System.getLogger("LatticeUI Compat JEI visibility");
    private JeiVisibilityWeave() {}
    public static synchronized void select(JeiVersion version) {
        selected = version;
        confirmed = false;
        checked.clear();
    }
    public static synchronized boolean confirm(String installed) {
        if (selected == null || selected != JeiVersion.select(installed)) {
            fail("JEI version mismatch: selected=" + selected + ", runtime=" + installed);
        }
        confirmed = !failed;
        if (confirmed) LOG.log(System.Logger.Level.INFO, "JEI visibility runtime version confirmed: " + installed + ", woven=" + checked);
        return confirmed;
    }
    public static synchronized void check(ClassNode node) {
        if (!JeiVisibilityContract.validWoven(node, selected)) fail("Missing or altered woven call edges in " + node.name);
        else checked.add(node.name);
    }
    public static synchronized boolean healthy() {
        return confirmed && !failed && checked.containsAll(JeiVisibilityContract.TARGETS) &&
            (selected != JeiVersion.V484 || checked.contains(JeiVisibilityContract.RECIPES));
    }
    public static synchronized void fail(String reason) {
        if (!failed) LOG.log(System.Logger.Level.WARNING, "JEI host visibility disabled (native behavior retained): " + reason);
        failed = true;
    }
}
