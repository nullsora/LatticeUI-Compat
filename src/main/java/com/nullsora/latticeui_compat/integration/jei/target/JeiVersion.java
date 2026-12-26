package com.nullsora.latticeui_compat.integration.jei.target;

/** Shared by the early loader and the independent client probes. No SDK or loader linkage. */
public enum JeiVersion {
    V456("19.69.0.456"), V484("19.76.1.484");

    public final String version;
    JeiVersion(String version) { this.version = version; }

    public static JeiVersion select(String installed) {
        for (var candidate : values()) if (candidate.version.equals(installed)) return candidate;
        return null;
    }
}
