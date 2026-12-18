import android.hardware.usb.*;
import dev.amtx.platform.*;
import dev.amtx.domain.*;
import java.lang.reflect.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import sun.misc.Unsafe;
public class AndroidFastbootWireAudit {
 static Unsafe unsafe;static Object tools;static ScriptConnection connection;static FastbootUsbLink link;static int checks,scenarios;
 static final Random random=new Random(202612162054L);
 static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static Object call(String name,Class<?>[] types,Object...args)throws Throwable {Method m=tools.getClass().getDeclaredMethod(name,types);m.setAccessible(true);try{return m.invoke(tools,args);}catch(InvocationTargetException e){throw e.getCause();}}
 static Object call(String name)throws Throwable{return call(name,new Class[]{FastbootUsbLink.class},link);}
 static void frame(String s){connection.replies.add(s.getBytes(StandardCharsets.UTF_8));}
 static void fails(String helper,Class<?> type,String contains)throws Throwable{scenarios++;try{call(helper);throw new AssertionError("accepted invalid response");}catch(Throwable e){if(e instanceof AssertionError)throw e;check(type.isInstance(e),"error class "+e);check(e.getMessage().contains(contains),"error message "+e);}}
 public static void main(String[] args)throws Throwable {
  Field f=Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);unsafe=(Unsafe)f.get(null);
  tools=unsafe.allocateInstance(AndroidUsbPlatformTools.class);connection=(ScriptConnection)unsafe.allocateInstance(ScriptConnection.class);
  link=new FastbootUsbLink(connection,(UsbInterface)unsafe.allocateInstance(UsbInterface.class),(UsbEndpoint)unsafe.allocateInstance(UsbEndpoint.class),(UsbEndpoint)unsafe.allocateInstance(UsbEndpoint.class));
  for(int count:new int[]{0,1,2,31,62,63})for(String middle:new String[]{"INFOworking","TEXTlog"}){
   connection.reset();for(int i=0;i<count;i++)frame(middle);frame("OKAYdone");call("awaitFastbootOkay");scenarios++;check(connection.reads==count+1,"OKAY frames");check(connection.replies.isEmpty(),"OKAY consumed");
   connection.reset();for(int i=0;i<count;i++)frame(middle);frame("DATAffffffff");Object n=call("awaitFastbootData");scenarios++;check(n.equals(4294967295L),"unsigned DATA");check(connection.reads==count+1,"DATA frames");
  }
  for(int count:new int[]{64,65,128})for(String helper:new String[]{"awaitFastbootOkay","awaitFastbootData"}){
   connection.reset();for(int i=0;i<count;i++)frame("INFOprogress");frame(helper.endsWith("Okay")?"OKAY":"DATA00000001");call(helper);scenarios++;check(connection.reads==count+1,"valid progress fully drained");
  }
  for(String helper:new String[]{"awaitFastbootOkay","awaitFastbootData"}){
   connection.reset();frame("FAILdenied");fails(helper,IllegalStateException.class,"denied");
   connection.reset();fails(helper,IllegalStateException.class,"Timed out");
   connection.reset();frame("NOPEbad");fails(helper,IllegalArgumentException.class,"Unknown");
   connection.reset();frame("DATA0000000G");fails(helper,IllegalArgumentException.class,"hexadecimal");
   connection.reset();frame("DATA123");fails(helper,IllegalArgumentException.class,"eight");
  }
  connection.reset();frame("DATA00000001");fails("awaitFastbootOkay",IllegalStateException.class,"Unexpected");
  connection.reset();frame("OKAY");fails("awaitFastbootData",IllegalStateException.class,"without accepting");
  // Execute actual write helper under all short-write/error positions; no synthetic copy of algorithm.
  for(int size:new int[]{1,2,63,64,65,511,512,513,16383,16384,16385,32768,32769,131073}){
   byte[] payload=new byte[size];random.nextBytes(payload);connection.reset();for(int left=size;left>0;){int n=1+random.nextInt(Math.min(left,137));connection.writes.add(n);left-=n;}
   call("writeFastboot",new Class[]{FastbootUsbLink.class,byte[].class,int.class},link,payload,size);scenarios++;check(Arrays.equals(payload,connection.captured.toByteArray()),"short writes preserved "+size);check(connection.timeoutMillis==30000,"write timeout");
   for(int invalid:new int[]{0,-1,16385}){connection.reset();connection.writes.add(invalid);try{call("writeFastboot",new Class[]{FastbootUsbLink.class,byte[].class,int.class},link,payload,size);throw new AssertionError("write accepted");}catch(IllegalStateException expected){scenarios++;check(expected.getMessage().contains("write failed"),"failed write diagnostic");check(connection.calls==1,"no retry");}}
  }
  for(String cmd:new String[]{"a".repeat(64),"é".repeat(32),"getvar:all"}){connection.reset();call("sendFastbootCommand",new Class[]{FastbootUsbLink.class,String.class},link,cmd);scenarios++;check(Arrays.equals(cmd.getBytes(StandardCharsets.UTF_8),connection.captured.toByteArray()),"encoded command");}
  for(String cmd:new String[]{"","a".repeat(65),"é".repeat(33)}){connection.reset();try{call("sendFastbootCommand",new Class[]{FastbootUsbLink.class,String.class},link,cmd);throw new AssertionError("command accepted");}catch(IllegalArgumentException expected){scenarios++;check(connection.calls==0,"invalid command before I/O");}}
  // Model each read taking 29.999s without sleeping; real helper has no elapsed deadline.
  connection.reset();connection.readCostMillis=29999;for(int i=0;i<63;i++)frame("INFOslow");frame("OKAY");call("awaitFastbootOkay");scenarios++;check(connection.simulatedElapsedMillis==1919936L,"slow INFO calculation");
  System.out.println("P09 source mechanism exercised actual helper: simulated elapsed="+connection.simulatedElapsedMillis+"ms, reads="+connection.reads+"; NOT real USB or wall-time hang");
  System.out.println("Actual compiled Android private-helper scenarios="+scenarios+" checks="+checks+" seed=202612162054");
 }
}
