import dev.amtx.platform.NativeBindings;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Bounded JNI/parser/session-handle stress against a supplied actual native library.
 * Only scripted Android callbacks are used; this never discovers real USB devices.
 * Run separate JVMs for host and APK libraries, preferably with -Xcheck:jni -Xmx96m.
 */
public final class RuntimeBoundaryStress {
    private static final int MAX_INPUT = 4 * 1024 * 1024;
    private static final byte[] HEADER = "AMTXSCATTER\t1\n".getBytes(StandardCharsets.UTF_8);

    private static void check(boolean condition, String context) {
        if (!condition) throw new AssertionError(context);
    }

    private static void rejected(Runnable action, String context) {
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException expected) { return; }
        throw new AssertionError("Accepted invalid request: " + context);
    }

    private static String record(String partition, String file, boolean enabled) {
        return "- partition_index: SYS0\n partition_name: " + partition
            + "\n file_name: " + file + "\n is_download: " + enabled + "\n";
    }

    private static void fixedBoundaries(NativeBindings engine) {
        check(Arrays.equals(HEADER, engine.parseScatter(new byte[MAX_INPUT])), "NUL metadata is not a record");
        rejected(() -> engine.parseScatter(new byte[MAX_INPUT + 1]), "4 MiB + 1");
        rejected(() -> engine.parseScatter(new byte[] {(byte)0xc0, (byte)0x80}), "overlong UTF-8");
        rejected(() -> engine.parseScatter(new byte[] {(byte)0xed, (byte)0xa0, (byte)0x80}), "UTF-8 surrogate");
        rejected(() -> engine.parseScatter(new byte[] {(byte)0xf4, (byte)0x90, (byte)0x80, (byte)0x80}), "Unicode overflow");
        rejected(() -> engine.parseScatter(null), "null input");
        StringBuilder input = new StringBuilder();
        StringBuilder expected = new StringBuilder(new String(HEADER, StandardCharsets.UTF_8));
        for (int i = 0; i < 4096; i++) {
            String partition = "p" + i + "_" + "x".repeat(120);
            String image = "f".repeat(251) + ".img";
            input.append(record(partition, image, true));
            expected.append(partition).append('\t').append(image).append('\n');
        }
        byte[] output = engine.parseScatter(input.toString().getBytes(StandardCharsets.UTF_8));
        check(Arrays.equals(expected.toString().getBytes(StandardCharsets.UTF_8), output), "4096 maximal records, order and output");
        check(output.length <= 2 * 1024 * 1024, "Kotlin output cap");
        input.append(record("extra", "boot.img", true));
        rejected(() -> engine.parseScatter(input.toString().getBytes(StandardCharsets.UTF_8)), "4097 records, no partial success");
    }

    private static void generatedScatter(NativeBindings engine, Random random) {
        int entries = 1 + random.nextInt(64);
        StringBuilder input = new StringBuilder(random.nextBoolean() ? "\ufeff\n" : "");
        StringBuilder expected = new StringBuilder(new String(HEADER, StandardCharsets.UTF_8));
        for (int i = 0; i < entries; i++) {
            String partition = "p" + random.nextInt(1_000_000) + "_" + i;
            String file = "image-" + random.nextInt(1_000_000) + ".img";
            boolean enabled = random.nextBoolean();
            int fault = random.nextInt(8);
            String partitionField = switch (fault) {
                case 0 -> "../" + partition;
                case 1 -> "'" + partition + "'";
                default -> partition;
            };
            String imageField = switch (fault) {
                case 2 -> "..\\" + file;
                case 3 -> "\"" + file + "\" # source";
                case 4 -> "NONE";
                default -> file;
            };
            input.append(record(partitionField, imageField, enabled));
            if (fault == 5) input.append(" file_name: ../../replaced.img\n");
            if (enabled && fault != 0 && fault != 2 && fault != 4 && fault != 5)
                expected.append(partition).append('\t').append(file).append('\n');
        }
        byte[] actual = engine.parseScatter(input.toString().getBytes(StandardCharsets.UTF_8));
        check(Arrays.equals(expected.toString().getBytes(StandardCharsets.UTF_8), actual), "generated scatter transcript");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("library-path seconds workers (1..4)");
        int seconds = Integer.parseInt(args[1]);
        int workers = Integer.parseInt(args[2]);
        if (seconds < 1 || seconds > 3600 || workers < 1 || workers > 4)
            throw new IllegalArgumentException("Bounded duration and worker count required");
        System.load(args[0]);
        NativeBindings engine = new NativeBindings();
        check(engine.apiVersion() == 1, "API");
        fixedBoundaries(engine);
        long start = System.nanoTime();
        long deadline = start + TimeUnit.SECONDS.toNanos(seconds);
        var pool = Executors.newFixedThreadPool(workers);
        List<Callable<long[]>> tasks = new ArrayList<>();
        for (int id = 0; id < workers; id++) {
            final int worker = id;
            tasks.add(() -> {
                long seed = 0x2026121651a7L + worker;
                Random random = new Random(seed);
                long iterations = 0;
                long scriptedProbes = 0;
                long nextLog = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
                while (System.nanoTime() < deadline) {
                    generatedScatter(engine, random);
                    long handle = random.nextBoolean() ? -1 - random.nextInt(1_000_000) : Long.MAX_VALUE - random.nextInt(1_000_000);
                    check(!engine.isMtkSessionOpen(handle), "Invalid session handle");
                    rejected(() -> engine.listMtkSessionPartitions(handle), "missing session");
                    engine.closeMtkSession(handle);
                    engine.closeMtkSession(handle);
                    if ((iterations & 63) == 0) {
                        int packet = new int[] {8, 16, 32, 64, 512, 1024}[random.nextInt(6)];
                        AndroidMtkPacketSmoke.Peer peer = new AndroidMtkPacketSmoke.Peer(packet, 1 + random.nextInt(64));
                        String result = new String(engine.probeMtkUsb(peer, 0), StandardCharsets.UTF_8);
                        check(result.contains("hw_code\t1234") && peer.pending.isEmpty(), "scripted Identify transcript");
                        scriptedProbes++;
                    }
                    iterations++;
                    if (System.nanoTime() >= nextLog) {
                        System.out.println(Instant.now() + " worker=" + worker + " seed=" + seed + " iterations=" + iterations + " scriptedProbes=" + scriptedProbes);
                        nextLog += TimeUnit.SECONDS.toNanos(60);
                    }
                }
                return new long[] {iterations, scriptedProbes};
            });
        }
        long iterations = 0, probes = 0;
        try {
            for (var future : pool.invokeAll(tasks, seconds + 30L, TimeUnit.SECONDS)) {
                long[] result = future.get();
                iterations += result[0];
                probes += result[1];
            }
        } finally {
            pool.shutdownNow();
            check(pool.awaitTermination(5, TimeUnit.SECONDS), "Stress worker shutdown");
        }
        System.out.println("PASS RuntimeBoundaryStress seconds=" + ((System.nanoTime() - start) / 1_000_000_000.0)
            + " workers=" + workers + " generatedScatterCases=" + iterations + " scriptedIdentifyProbes=" + probes
            + " invalidHandleChecks=" + iterations + " seedBase=0x2026121651a7");
        System.out.println("Scope: JNI, generated metadata and scripted callbacks only; no physical USB, ART or Windows-host execution.");
    }
}
