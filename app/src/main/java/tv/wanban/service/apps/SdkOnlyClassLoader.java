package tv.wanban.service.apps;

/**
 * E-07 §4.3: the parent class loader handed to {@code DexClassLoader}.
 *
 * <p>It delegates to the host loader only for the SDK surface ({@code tv.wanban.sdk.*})
 * and lets the system resolve {@code java.*} / {@code android.*}; every other
 * {@code tv.wanban.*} class (hall, services, built-in apps) is refused with
 * {@code ClassNotFoundException}. This is a boundary, not a security sandbox: trust
 * still rests on the source whitelist, sha256, read-only install and entry checks.
 */
final class SdkOnlyClassLoader extends ClassLoader {
    SdkOnlyClassLoader(ClassLoader parent) {
        super(parent);
    }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (name.startsWith("tv.wanban.") && !name.startsWith("tv.wanban.sdk.")) {
            throw new ClassNotFoundException("blocked: " + name);
        }
        return super.loadClass(name, resolve);
    }
}
