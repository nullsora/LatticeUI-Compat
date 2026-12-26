package com.nullsora.latticeui_compat.integration.curios.binding;

import com.nullsora.latticeui_compat.integration.InventorySelection;

public final class CuriosVersions {
    public static final InventorySelection<String> SELECTION = new InventorySelection<>(CuriosVersions::supports);

    private CuriosVersions() {}

    public static boolean supports(String version) {
        return switch (version) {
            case "9.5.1+1.21.1", "9.6.0+1.21.1", "9.6.1+1.21.1" -> true;
            case null, default -> false;
        };
    }
}
