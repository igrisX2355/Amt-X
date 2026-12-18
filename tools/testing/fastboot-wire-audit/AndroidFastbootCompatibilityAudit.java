import java.lang.reflect.*;
import java.util.*;
import android.hardware.usb.*;
import dev.amtx.platform.*;
import kotlin.coroutines.*;
import sun.misc.Unsafe;
public class AndroidFastbootCompatibilityAudit {
 static int checks,scenarios;static Object tools;static ScriptConnection wire;static FastbootUsbLink link;
 static void check(boolean v,String msg){checks++;if(!v)throw new AssertionError(msg);}
 static Object invoke(String name,boolean exchange)throws Throwable {
  Method m;
  try{
   if(exchange){m=tools.getClass().getDeclaredMethod(name,FastbootUsbLink.class,String.class,Continuation.class);m.setAccessible(true);return m.invoke(tools,link,"getvar:all",new Continuation<Object>(){public CoroutineContext getContext(){return EmptyCoroutineContext.INSTANCE;}public void resumeWith(Object x){throw new AssertionError("Unexpected suspension");}});}
   m=tools.getClass().getDeclaredMethod(name,FastbootUsbLink.class);m.setAccessible(true);return m.invoke(tools,link);
  }catch(InvocationTargetException e){throw e.getCause();}
 }
 static void frame(String s){wire.replies.add(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 public static void main(String[]args)throws Throwable {
  Field f=Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);Unsafe u=(Unsafe)f.get(null);tools=u.allocateInstance(AndroidUsbPlatformTools.class);wire=(ScriptConnection)u.allocateInstance(ScriptConnection.class);link=new FastbootUsbLink(wire,(UsbInterface)u.allocateInstance(UsbInterface.class),(UsbEndpoint)u.allocateInstance(UsbEndpoint.class),(UsbEndpoint)u.allocateInstance(UsbEndpoint.class));
  for(int count:new int[]{64,129,4096,16384})for(String mode:new String[]{"INFO","TEXT"})for(String terminal:new String[]{"OKAY","FAIL"})for(String helper:new String[]{"awaitFastbootOkay","awaitFastbootData","exchangeFastboot"}){
   boolean exchange=helper.equals("exchangeFastboot");wire.reset();
   for(int i=0;i<count;i++)frame(mode+"x".repeat(80));
   String end=terminal.equals("FAIL")?"FAILdenied-after-progress":helper.equals("awaitFastbootData")?"DATAffffffff":"OKAYcomplete";
   frame(end);scenarios++;
   try{
    Object result=invoke(helper,exchange);
    if(terminal.equals("FAIL")&&!exchange)throw new AssertionError("accepted FAIL");
    if(helper.equals("awaitFastbootData")&&!terminal.equals("FAIL"))check(result.equals(4294967295L),"unsigned data");
    if(exchange){Method lines=result.getClass().getDeclaredMethod("getLines");lines.setAccessible(true);List<String> captured=(List<String>)lines.invoke(result);int size=String.join("\n",captured).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;check(size<=128*1024,"bounded retained output "+size);check(captured.get(captured.size()-1).startsWith(terminal),"terminal retained");if(count*84>128*1024)check(captured.stream().anyMatch(s->s.contains("truncated")),"explicit truncation");Method success=result.getClass().getDeclaredMethod("getSuccess");success.setAccessible(true);check(success.invoke(result).equals(terminal.equals("OKAY")),"true terminal success");}
   }catch(IllegalStateException e){if(!terminal.equals("FAIL")||exchange||!e.getMessage().contains("denied-after-progress"))throw e;check(true,"FAIL preserved");}
   check(wire.replies.isEmpty(),"drained all INFO/TEXT to terminal "+helper+" count"+count);
  }
  // The public shell joins retained lines with newlines: those bytes count too.
  for(String mode:new String[]{"INFO","TEXT"})for(String terminal:new String[]{"OKAY","FAIL"}){
  wire.reset();for(int i=0;i<40000;i++)frame(mode);frame(terminal);scenarios++;
  Object minimal=invoke("exchangeFastboot",true);Method minimalLinesMethod=minimal.getClass().getDeclaredMethod("getLines");minimalLinesMethod.setAccessible(true);List<String> minimalLines=(List<String>)minimalLinesMethod.invoke(minimal);
  int joinedBytes=String.join("\n",minimalLines).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;check(joinedBytes<=128*1024,"minimal progress joined output exceeded retention bound: "+joinedBytes);
  check(minimalLines.get(minimalLines.size()-1).equals(terminal.equals("FAIL") ? "FAILBootloader rejected the request" : "OKAY"),"minimal progress terminal retained");check(wire.replies.isEmpty(),"minimal progress fully drained");
  }
  // Invalid UTF8 terminal bytes expand into replacement characters; bound decoded output too.
  for(String terminal:new String[]{"OKAY","FAIL"})for(String progress:new String[]{"x".repeat(80),"é".repeat(100)}){
   wire.reset();for(int i=0;i<4096;i++)frame("INFO"+progress);
   byte[] invalidTerminal=new byte[256];Arrays.fill(invalidTerminal,(byte)0xff);System.arraycopy(terminal.getBytes(java.nio.charset.StandardCharsets.UTF_8),0,invalidTerminal,0,4);wire.replies.add(invalidTerminal);scenarios++;
   Object malformed=invoke("exchangeFastboot",true);Method linesMethod=malformed.getClass().getDeclaredMethod("getLines");linesMethod.setAccessible(true);List<String> retained=(List<String>)linesMethod.invoke(malformed);int malformedBytes=String.join("\n",retained).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;check(malformedBytes<=128*1024,"invalid UTF8 terminal exceeded retention bound: "+malformedBytes);
   check(retained.get(retained.size()-1).equals(terminal+"\ufffd".repeat(252)),"malformed terminal preserved");
   Method successMethod=malformed.getClass().getDeclaredMethod("getSuccess");successMethod.setAccessible(true);check(successMethod.invoke(malformed).equals(terminal.equals("OKAY")),"malformed terminal status preserved");check(wire.replies.isEmpty(),"malformed terminal drained");
  }
  for(String invalid:new String[]{"NOPEbad","DATA0000000G","DATA123",""}){
   wire.reset();for(int i=0;i<4096;i++)frame("INFO"+"é".repeat(100));if(!invalid.isEmpty())frame(invalid);scenarios++;
   try{invoke("exchangeFastboot",true);throw new AssertionError("invalid late reply accepted");}catch(IllegalStateException|IllegalArgumentException expected){check(true,"late malformed/timeout rejected after truncated output");}
  }
  System.out.println("Fastboot valid-progress compatibility scenarios="+scenarios+" checks="+checks+" (actual compiled helpers, synthetic AndroidUSB)");
 }
}
