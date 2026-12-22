package android.content;
public class Context {
    public static class Metrics { public float density = 3.75f; }
    public static class Res { public final Metrics m = new Metrics(); public Metrics getDisplayMetrics() { return m; } }
    public final Res res = new Res();
    public Res getResources() { return res; }
}
