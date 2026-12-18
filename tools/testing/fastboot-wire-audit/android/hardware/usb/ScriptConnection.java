package android.hardware.usb;
import java.util.*;
import java.io.*;
public class ScriptConnection extends UsbDeviceConnection {
 public ArrayDeque<byte[]> replies;
 public ArrayDeque<Integer> writes;
 public ByteArrayOutputStream captured;
 public int reads,calls,timeoutMillis,lastLength;
 public long simulatedElapsedMillis;
 public long readCostMillis;
 public void reset(){replies=new ArrayDeque<>();writes=new ArrayDeque<>();captured=new ByteArrayOutputStream();reads=0;calls=0;timeoutMillis=0;simulatedElapsedMillis=0;readCostMillis=0;}
 @Override public int bulkTransfer(UsbEndpoint ep,byte[] bytes,int length,int timeout){reads++;timeoutMillis=timeout;lastLength=length;simulatedElapsedMillis+=readCostMillis;byte[] p=replies.poll();if(p==null)return -1;System.arraycopy(p,0,bytes,0,Math.min(length,p.length));return p.length;}
 @Override public int bulkTransfer(UsbEndpoint ep,byte[] bytes,int offset,int length,int timeout){calls++;timeoutMillis=timeout;lastLength=length;int n=writes.isEmpty()?length:writes.remove();if(n>0&&n<=length)captured.write(bytes,offset,n);return n;}
}
