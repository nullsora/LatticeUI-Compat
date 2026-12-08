package com.nullsora.latticeui_compat.integration.jei.binding;

import com.nullsora.latticeui.api.ModuleRegistry;
import com.nullsora.latticeui.api.client.ClientModuleRegistry;
import com.nullsora.latticeui.api.client.PageOpenResult;
import com.nullsora.latticeui.client.interaction.ClientModuleHostContent;
import com.nullsora.latticeui.client.extensions.ClientModuleInputRetirement;
import com.nullsora.latticeui.shared.geometry.UiSurface;
import com.nullsora.latticeui.api.LayoutKind;
import com.nullsora.latticeui.layout.LayoutSession;
import com.nullsora.latticeui.client.storage.layout.LayoutStore;
import kotlin.Unit;

/** Test-only Java access to Kotlin-internal, JVM-public shared production host composition.
 * No dispatcher, focus acceptance, capture or cancellation logic is reproduced here.
 * Not an author SDK: production compat must continue to use only the public core API.
 */
public final class RealClientHost implements AutoCloseable {
    private final ClientModuleHostContent content;
    private UiSurface owner = UiSurface.MODULE;
    private boolean keepContentInEdit;

    public RealClientHost(LayoutSession session, LayoutKind kind, ModuleRegistry definitions,
                          ClientModuleRegistry clients, LayoutStore store) {
        content = new ClientModuleHostContent(session, kind, definitions, clients, store,
            (type, live) -> { throw new AssertionError("Editor/navigation must not acquire inventory commands"); },
            () -> true, () -> true, () -> true, () -> false, (x, y) -> owner,
            action -> { action.run(); return PageOpenResult.NotOpened.INSTANCE; }, () -> 0, null, () -> false, () -> null,
            () -> keepContentInEdit);
    }

    public void tick(long token) { content.getRuntime().tick(token); }
    public boolean press(double x, double y, int button) { return content.press(x, y, button, () -> false); }
    public boolean release(double x, double y, int button) { return content.release(x, y, button, false, false, () -> false); }
    public boolean drag(double x, double y, int button, double dx, double dy) { return content.drag(x, y, button, dx, dy, () -> false); }
    public boolean scroll(double x, double y, double sy) { return content.scroll(x, y, 0.0, sy, () -> false); }
    public boolean key(int code, int scan, int mods, double x, double y) {
        return content.key(code, scan, mods, x, y, false, () -> Unit.INSTANCE, false, false, () -> false);
    }
    public boolean keyRelease(int code, int scan, int mods) { return content.keyRelease(code, scan, mods, false); }
    public boolean character(char character) { return content.character(character, 0, false, () -> false); }
    public void moduleOwner() { owner = UiSurface.MODULE; }
    public void controlsOwner() { owner = UiSurface.CONTROLS; }
    public void managementOwner() { owner = UiSurface.MANAGEMENT; }
    public void keepContentInEdit(boolean keep) { keepContentInEdit = keep; }
    public void geometryChanged() { content.geometryChanged(); }
    @Override public void close() {
        try { content.close(); }
        finally { ClientModuleInputRetirement.clear(); } // End-of-fixture cleanup, never tick/gesture synthesis.
    }
}
