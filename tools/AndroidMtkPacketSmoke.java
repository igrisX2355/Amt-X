import dev.amtx.platform.NativeBindings;
import java.util.ArrayDeque;

/** Exercises real Android callback framing without Android hardware or Compose. */
public final class AndroidMtkPacketSmoke {
    public static final class Peer {
        final ArrayDeque<Byte> pending = new ArrayDeque<>();
        final int packetSize, fragmentSize;
        int writes, command;
        int slowReadMillis;
        Peer(int packetSize, int fragmentSize) { this.packetSize = packetSize; this.fragmentSize = fragmentSize; }
        public int getReadPacketSize() { return packetSize; }
        public int writeBulk(byte[] data, int timeout) {
            writes++;
            if (data.length != 1) throw new IllegalStateException("Unexpected command length");
            command = data[0] & 255;
            byte[] reply = switch (command) {
                case 0xa0, 0x0a, 0x50, 0x05 -> new byte[] {(byte)(command ^ 255)};
                case 0xd8 -> new byte[] {(byte)command, 0,0,0,0,0,0};
                case 0xfd -> new byte[] {(byte)command, 0x12,0x34,0,0};
                case 0xfc -> new byte[] {(byte)command, 0,1,0,2,0,3,0,0};
                case 0xe7 -> new byte[39];
                case 0xe1 -> new byte[23];
                default -> throw new IllegalStateException("Unexpected command " + command);
            };
            if (command == 0xe7 || command == 0xe1) { reply[0] = (byte)command; reply[4] = (byte)(command == 0xe7 ? 32 : 16); }
            for (byte value : reply) pending.addLast(value);
            return data.length;
        }
        public int readBulk(byte[] data, int timeout) {
            if (timeout < 1 || timeout > 10000) throw new IllegalStateException("Unbounded timeout");
            if (pending.isEmpty()) return -1;
            int limit = ((pending.size() + packetSize - 1) / packetSize) * packetSize;
            if (data.length % packetSize != 0 || data.length > limit) {
                System.err.println("USB request exceeds response packet boundary: " + data.length + " > " + limit);
                throw new IllegalStateException("Oversized USB receive");
            }
            if (command == 0xe7 && slowReadMillis > 0) {
                try { Thread.sleep(slowReadMillis); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
            }
            int count = Math.min(Math.min(data.length, fragmentSize), pending.size());
            for (int i = 0; i < count; i++) data[i] = pending.removeFirst();
            return count;
        }
        public int control(int type, int request, int value, int index, byte[] data, int timeout) {
            throw new IllegalStateException("Unexpected control");
        }
    }
    public static void main(String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("Supply native library path");
        System.load(args[0]);
        NativeBindings nativeEngine = new NativeBindings();
        for (int packet : new int[] {8,64,512,1024}) {
            for (int fragment : new int[] {1,3,16384}) {
                Peer peer = new Peer(packet, fragment);
                String result = new String(nativeEngine.probeMtkUsb(peer, 0), java.nio.charset.StandardCharsets.UTF_8);
                if (!result.contains("hw_code\t1234") || !peer.pending.isEmpty()) throw new AssertionError(result);
            }
        }
        Peer slowPeer = new Peer(64, 3);
        slowPeer.slowReadMillis = 120;
        long start = System.nanoTime();
        nativeEngine.probeMtkUsb(slowPeer, 0);
        if (System.nanoTime() - start < 1_000_000_000L || !slowPeer.pending.isEmpty())
            throw new AssertionError("Slow advancing frame not exercised");
        for (int packet : new int[] {0, -1, 128, 2048}) {
            Peer peer = new Peer(packet, 16384);
            try { nativeEngine.probeMtkUsb(peer, 0); throw new AssertionError("Accepted invalid endpoint packet size"); }
            catch (IllegalStateException expected) {
                if (!expected.getMessage().contains("packet size") || peer.writes != 0) throw new AssertionError(expected);
            }
        }
        System.out.println("PASS: 12 JNI endpoint-packet/fragment/coalescing combinations 4 invalid endpoint sizes and slow progressing frame");
    }
}
