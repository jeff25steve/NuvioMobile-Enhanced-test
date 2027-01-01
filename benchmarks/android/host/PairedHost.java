import com.sun.management.ThreadMXBean;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

// Exploratory work counters. No Android clocks or device readiness claims.
public final class PairedHost {
    private static final ThreadMXBean BEAN = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final boolean JOURNEYS = Boolean.getBoolean("nuvio.journeys");
    private static final List<String> CASES = JOURNEYS ? List.of(
        "mix", "same", "rollback", "local", "few", "oneTitle", "noMapping", "publish", "empty",
        "home", "picker", "ready", "rebuilt"
    ) : List.of(
        "mix", "same", "rollback", "save", "restore", "legacy", "continue", "posters",
        "streams", "cached", "calendar", "allChanged", "resume", "ingest"
    );

    @SuppressWarnings("unchecked")
    private static ToIntFunction<String> load(String jar) throws Exception {
        var urls = new ArrayList<URL>();
        urls.add(new File(jar).toURI().toURL());
        for (String file : System.getProperty("java.class.path").split(File.pathSeparator)) {
            urls.add(new File(file).toURI().toURL());
        }
        // Keep Kotlin, application classes and mutable caches separate in each arm.
        var loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
        return (ToIntFunction<String>) loader.loadClass("com.nuvio.bench.Workloads").getConstructor().newInstance();
    }

    private record Sample(long cpu, long bytes, int checksum) {}

    private static Sample measure(ToIntFunction<String> arm, String name) {
        int reps = switch (name) {
            case "resume", "continue", "posters", "cached", "ingest" -> 12;
            default -> 1;
        };
        int checksum = 1;
        long before = BEAN.getCurrentThreadAllocatedBytes();
        long start = BEAN.getCurrentThreadCpuTime();
        for (int i = 0; i < reps; i++) checksum = checksum * 31 + arm.applyAsInt(name);
        long cpu = BEAN.getCurrentThreadCpuTime() - start;
        long bytes = BEAN.getCurrentThreadAllocatedBytes() - before;
        return new Sample(cpu / reps, bytes / reps, checksum);
    }

    public static void main(String[] args) throws Exception {
        if (!BEAN.isThreadAllocatedMemoryEnabled() || !BEAN.isThreadCpuTimeEnabled()) {
            throw new IllegalStateException("Thread CPU and allocation counters required");
        }
        var a = load(args[0]);
        var b = load(args[1]);
        var control = load(args[0]);
        var expected = ((Supplier<?>) a).get();
        if (!expected.equals(((Supplier<?>) b).get()) || !expected.equals(((Supplier<?>) control).get())) {
            throw new AssertionError("Differential fixture mismatch");
        }
        var random = new Random(819963);
        var cases = new ArrayList<>(CASES);
        System.out.println("case,pair,order,aCpuNs,bCpuNs,aBytes,bBytes,checksum");
        for (int pair = -5; pair <= 24; pair++) {
            Collections.shuffle(cases, random);
            for (String name : cases) {
                String work = switch (name) {
                    case "same", "rollback" -> "mix";
                    default -> name;
                };
                var left = name.equals("rollback") ? b : a;
                var right = switch (name) {
                    case "same" -> control;
                    case "rollback" -> a;
                    default -> b;
                };
                boolean ab = random.nextBoolean();
                var first = measure(ab ? left : right, work);
                var second = measure(ab ? right : left, work);
                var x = ab ? first : second;
                var y = ab ? second : first;
                if (x.checksum != y.checksum) throw new AssertionError(name + " " + x + " vs " + y);
                // Keep all three isolated loaders equally exercised. A control
                // receiving only "same" can remain colder than identical code.
                var third = name.equals("same") ? b : control;
                if (measure(third, work).checksum != x.checksum) {
                    throw new AssertionError("Control mismatch in " + name);
                }
                if (pair > 0) System.out.printf("%s,%d,%s,%d,%d,%d,%d,%d%n",
                    name, pair, ab ? "AB" : "BA", x.cpu, y.cpu, x.bytes, y.bytes, x.checksum);
            }
        }
    }
}
