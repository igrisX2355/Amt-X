import dev.amtx.platform.NativeBindings;
import dev.amtx.platform.NativeEngine;
import dev.amtx.platform.DesktopToolLocator;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Build-time probe against the final shrunk desktop JAR and its embedded DLL. */
public final class ReleaseNativeSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Supply the release app image directory");
        Path image = Path.of(args[0]).toAbsolutePath();
        System.setProperty("jpackage.app-path", image.resolve("Amt-X.exe").toString());
        for (String tool : new String[] {"adb", "fastboot"}) {
            String resolved = DesktopToolLocator.INSTANCE.locate(tool);
            Path expectedPath = image.resolve("platform-tools").resolve(tool + ".exe");
            if (resolved == null || !Path.of(resolved).equals(expectedPath))
                throw new AssertionError("Shrunk release did not resolve bundled " + tool);
        }
        NativeBindings engine = NativeEngine.INSTANCE.getBindings();
        if (engine.apiVersion() != 1) throw new AssertionError("Release JNI API mismatch");
        byte[] input = ("- partition_index: SYS0\n partition_name: boot_a\n"
                + " file_name: boot.img\n is_download: true\n").getBytes(StandardCharsets.UTF_8);
        String expected = "AMTXSCATTER\t1\nboot_a\tboot.img\n";
        var pool = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<Callable<Boolean>>();
            for (int i = 0; i < 128; i++) tasks.add(() -> expected.equals(
                    new String(engine.parseScatter(input), StandardCharsets.UTF_8)));
            for (var result : pool.invokeAll(tasks, 20, TimeUnit.SECONDS)) {
                if (!result.get()) throw new AssertionError("Release concurrent JNI parse mismatch");
            }
        } finally { pool.shutdownNow(); }
        if (engine.isMtkSessionOpen(0)) throw new AssertionError("Missing session reported active");
        engine.closeMtkSession(0);
        // Resolve both new JNI symbols against the shrunk release, without a device.
        // Empty files must fail before host discovery or a USB callback can execute.
        expectInvalidFiles(() -> engine.connectMtkSessionWithPreloader(new byte[0], null, null));
        expectInvalidFiles(() -> engine.connectMtkSessionWithPreloader(new byte[] {1}, null, new byte[0]));
        NeverUsedUsb usb = new NeverUsedUsb();
        expectInvalidFiles(() -> engine.connectMtkUsbSessionWithPreloader(usb, 0, new byte[0], null, null));
        expectInvalidFiles(() -> engine.connectMtkUsbSessionWithPreloader(usb, 0, new byte[] {1}, null, new byte[0]));
        if (usb.calls != 0 || engine.apiVersion() != 1 || engine.isMtkSessionOpen(0))
            throw new AssertionError("Preloader JNI validation touched USB or failed to recover");
        boolean rejected = false;
        try { engine.parseScatter(new byte[] {(byte) 0xff}); }
        catch (IllegalArgumentException expectedError) { rejected = true; }
        if (!rejected) throw new AssertionError("Release JNI did not reject invalid UTF-8");
        System.out.println("Shrunk release passed: bundled tool lookup, embedded DLL loading, API, parser, 128 concurrent calls, session/preloader boundaries and error recovery.");
    }

    private static void expectInvalidFiles(Runnable action) {
        try { action.run(); }
        catch (IllegalStateException expected) { return; }
        throw new AssertionError("Preloader JNI accepted invalid files");
    }

    public static final class NeverUsedUsb {
        public int calls;
        public int getReadPacketSize() { return 512; }
        public int readBulk(byte[] buffer, int timeout) { calls++; throw new AssertionError("Unexpected USB read"); }
        public int writeBulk(byte[] buffer, int timeout) { calls++; throw new AssertionError("Unexpected USB write"); }
        public int control(int type, int request, int value, int index, byte[] data, int timeout) {
            calls++; throw new AssertionError("Unexpected USB control");
        }
    }
}
