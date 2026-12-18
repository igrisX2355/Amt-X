import android.hardware.usb.FullWireFixtures.*;
import android.content.*;
import android.os.ParcelFileDescriptor;
import dev.amtx.platform.*;
import kotlinx.coroutines.*;
import kotlinx.coroutines.sync.MutexKt;
import kotlin.coroutines.EmptyCoroutineContext;
import java.lang.reflect.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import sun.misc.Unsafe;
public class AndroidFastbootPublicAudit {
 static Unsafe u;static AndroidUsbPlatformTools tools;static Connection wire;static ContentResolver resolver;static int scenarios,checks;
 static void check(boolean b,String msg){checks++;if(!b)throw new AssertionError(msg);}
 static <T>T alloc(Class<T> c)throws Exception{return (T)u.allocateInstance(c);}
 static void set(Object target,String key,Object value)throws Exception{Field f=target.getClass().getDeclaredField(key);f.setAccessible(true);f.set(target,value);}
 static void frame(String value){wire.replies.add(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 static void reset(){wire.reset();ParcelFileDescriptor.reportedSize=Long.MIN_VALUE;}
 static String flash(String target)throws Throwable{return (String)BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,(scope,cont)->tools.flashFastbootPartition("audit-device",target,"file:///fixture",(kotlin.coroutines.Continuation)cont));}
 static void expectedFailure(String contains,boolean expectFlash)throws Throwable{scenarios++;try{flash("boot_a");throw new AssertionError("Unexpected success");}catch(IllegalStateException|IllegalArgumentException e){check(e.getMessage().contains(contains),"Expected "+contains+" got "+e);check(wire.commands.stream().anyMatch(x->x.startsWith("flash:"))==expectFlash,"write gate "+e);}}
 public static void main(String[]args)throws Throwable {
  Field f=Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);u=(Unsafe)f.get(null);
  tools=alloc(AndroidUsbPlatformTools.class);AndroidUsbHost host=alloc(AndroidUsbHost.class);Manager m=alloc(Manager.class);Device device=alloc(Device.class);Interface iface=alloc(Interface.class);Endpoint input=alloc(Endpoint.class),output=alloc(Endpoint.class);input.direction=128;output.direction=0;iface.input=input;iface.output=output;device.iface=iface;wire=alloc(Connection.class);m.device=device;m.connection=wire;
  ScriptContext context=alloc(ScriptContext.class);resolver=new ContentResolver();context.resolver=resolver;set(tools,"appContext",context);set(tools,"usbHost",host);set(tools,"fastbootMutex",MutexKt.Mutex(false));set(host,"manager",m);
  Path image=Files.createTempFile(Paths.get(args[0]),"fastboot-public-",".img");resolver.selectedFile=image.toString();
  try(RandomAccessFile file=new RandomAccessFile(image.toFile(),"rw")){
   for(long size:new long[]{1,16383,16384,16385,1048577,2147483647L,2147483648L,2147483649L,4294967294L,4294967295L}){
    file.setLength(size);reset();frame(String.format("DATA%08x",size));frame("OKAYdownload");frame("OKAYflash");long start=System.nanoTime();String result=flash("boot_a");scenarios++;check(wire.sent==size,"64bit stream length "+size+" actual "+wire.sent);check(wire.commands.equals(List.of(String.format("download:%08x",size),"flash:boot_a")),"command ordering");check(wire.reads==3&&wire.closes==1&&wire.releases==1,"successful reply+resource lifecycle");check(result.contains(Long.toString(size)),"success bytes");System.out.println("Full Android flash syntheticAPI size="+size+" writes="+wire.writes+" elapsedMs="+(System.nanoTime()-start)/1000000);
   }
   for(long size:new long[]{0,-1,4294967296L,Long.MAX_VALUE}){file.setLength(16);reset();ParcelFileDescriptor.reportedSize=size;expectedFailure("known size",false);check(wire.commands.isEmpty(),"invalid metadata no wire");}
   // Encoded sparse geometry differs from encoded size: characterize current single-download path.
   file.setLength(0);java.nio.ByteBuffer sparse=java.nio.ByteBuffer.allocate(56).order(java.nio.ByteOrder.LITTLE_ENDIAN);
   sparse.putInt(0xed26ff3a).putShort((short)1).putShort((short)0).putShort((short)28).putShort((short)12).putInt(4096).putInt(2097152).putInt(2).putInt(0);
   sparse.putShort((short)0xcac2).putShort((short)0).putInt(1).putInt(16).putInt(0x11223344);
   sparse.putShort((short)0xcac3).putShort((short)0).putInt(2097151).putInt(12);
   file.write(sparse.array());reset();frame("DATA00000038");frame("OKAY");frame("OKAY");flash("boot_a");scenarios++;check(wire.sent==56,"encoded sparse bytes");check(wire.commands.equals(List.of("download:00000038","flash:boot_a")),"no maxdownload or expandedgeometry query in current path");System.out.println("P08 characterized:8GiB-expanded sparse56-byteencoded sends56 withoutgeometry/maxdownloadquery");
   file.setLength(32);
   reset();frame("DATA0000001f");expectedFailure("accepted",false);check(wire.sent==0,"no data on size mismatch");
   reset();frame("FAILlocked");expectedFailure("locked",false);
   reset();frame("OKAY");expectedFailure("without accepting",false);
   reset();frame("DATA00000020");frame("FAILdownload rejected");expectedFailure("download rejected",false);check(wire.sent==32,"data sent but not flashed");
   reset();frame("DATA00000020");frame("OKAY");frame("FAILflash rejected");expectedFailure("flash rejected",true);
   reset();frame("DATA00000020");wire.failWriteAt=2;expectedFailure("write failed",false);check(wire.writes==2,"failed data not retried");
   reset();frame("DATA00000020");wire.failReadAt=2;expectedFailure("Timed out",false);
   reset();frame("DATA00000020");frame("OKAY");wire.failReadAt=3;expectedFailure("Timed out",true);
   reset();ParcelFileDescriptor.reportedSize=33;frame("DATA00000021");expectedFailure("ended before",false);
   reset();ParcelFileDescriptor.reportedSize=31;frame("DATA0000001f");expectedFailure("changed",false);
   file.setLength(32769);reset();frame("DATA00008001");frame("OKAY");frame("OKAY");
   CompletableJob midCancel=JobKt.Job((Job)null);
   wire.firstDataAction=()->midCancel.cancel((java.util.concurrent.CancellationException)null);
   try{BuildersKt.runBlocking(midCancel,(scope,cont)->tools.flashFastbootPartition("audit-device","boot_a","file:///fixture",(kotlin.coroutines.Continuation)cont));throw new AssertionError("cancellation lost");}catch(java.util.concurrent.CancellationException expected){scenarios++;check(wire.sent==32769,"current cancellation semantics sends remaining bytes");check(wire.commands.contains("flash:boot_a"),"current cancellation semantics proceeds to flash");System.out.println("MIDTRANSFER CANCELLATION: caller gets CancellationException after all32769bytes + flash command + finalOKAY; existing semantics, not physical evidence");}
   // Cancelled caller before dispatch must not open storage or USB.
   CompletableJob cancelled=JobKt.Job((Job)null);cancelled.cancel((java.util.concurrent.CancellationException)null);reset();
   try{BuildersKt.runBlocking(cancelled,(scope,cont)->tools.flashFastbootPartition("audit-device","boot_a","file:///fixture",(kotlin.coroutines.Continuation)cont));throw new AssertionError("cancellation lost");}catch(java.util.concurrent.CancellationException expected){scenarios++;check(wire.commands.isEmpty(),"cancel pre-dispatch no wire");}
  }finally{Files.deleteIfExists(image);}
  System.out.println("Actual compiled Android fullpublicflash (mock Android APIs, no ART/physicalUSB): scenarios="+scenarios+" checks="+checks);
 }
}
