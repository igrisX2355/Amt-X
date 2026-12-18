import dev.amtx.platform.NativeBindings;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/** Runtime JNI check for the library extracted from the produced Android APK. */
public final class NativeSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Pass the absolute shared library path");
        System.load(args[0]);
        var engine = new NativeBindings();
        if (engine.apiVersion() != 1) throw new AssertionError("JNI API mismatch");
        String input = "- partition_index: SYS0\n partition_name: boot_a\n file_name: boot.img\n is_download: true\n";
        String expected = "AMTXSCATTER\t1\nboot_a\tboot.img\n";
        if (!expected.equals(new String(engine.parseScatter(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8))) throw new AssertionError("Native parse differs");
        int rejected = 0;
        for (byte[] invalid : new byte[][] {new byte[] {(byte)0xff}, new byte[4 * 1024 * 1024 + 1], null}) {
            try { engine.parseScatter(invalid); }
            catch (IllegalArgumentException e) { rejected++; }
        }
        if (rejected != 3) throw new AssertionError("JNI did not reject invalid inputs");
        var pool = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<Callable<Boolean>>();
            for (int i = 0; i < 128; i++) tasks.add(() -> expected.equals(new String(engine.parseScatter(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)));
            for (var result : pool.invokeAll(tasks, 20, TimeUnit.SECONDS)) if (!result.get()) throw new AssertionError("Concurrent JNI parse differs");
        } finally { pool.shutdownNow(); }
        System.out.println("APK JNI smoke passed: API version, scatter output, invalid UTF-8, oversize, null, 128 concurrent calls; -Xcheck:jni enabled.");
    }
}

