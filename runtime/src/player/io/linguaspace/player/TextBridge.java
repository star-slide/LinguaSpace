package io.linguaspace.player;

/** Loaded in the container's player class loader. No dependencies on app classes. */
public final class TextBridge {
    private TextBridge() {}
    public static void initialize(String path) {
        System.load(path);
    }
    public static native int tick(String library, Object frame);
}
