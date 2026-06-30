/**
 * Vigil: a tiny, dependency-free, cross-platform network connectivity monitor.
 *
 * <p>The whole public surface lives in {@link com.github.auties00.vigil}; the platform backends are
 * encapsulated in an unexported internal package. The module has no dependencies beyond {@code java.base}.
 *
 * <p>Because the native backends issue restricted Foreign Function and Memory calls, an application that
 * runs Vigil as a named module should grant it native access:
 * {@snippet lang = "shell":
 * java --enable-native-access=com.github.auties00.vigil ...
 * }
 */
module com.github.auties00.vigil {
    exports com.github.auties00.vigil;
}
