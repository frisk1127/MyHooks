package moe.frisk.myhooks.hook;

public final class HostPackage {
    public final String packageName;
    public final String processName;
    public final ClassLoader classLoader;

    public HostPackage(String packageName, String processName, ClassLoader classLoader) {
        this.packageName = packageName;
        this.processName = processName;
        this.classLoader = classLoader;
    }
}
