package android.hardware.usb;
import java.util.*;
import java.io.*;
public class FullWireFixtures {
 public static class Manager extends UsbManager {
  public Device device;public Connection connection;
  @Override public HashMap<String,UsbDevice> getDeviceList(){HashMap<String,UsbDevice> r=new HashMap<>();r.put("audit-device",device);return r;}
  @Override public boolean hasPermission(UsbDevice d){return true;}
  @Override public UsbDeviceConnection openDevice(UsbDevice d){return connection;}
 }
 public static class Device extends UsbDevice {
  public Interface iface;
  @Override public int getInterfaceCount(){return 1;}
  @Override public UsbInterface getInterface(int index){return iface;}
 }
 public static class Interface extends UsbInterface {
  public Endpoint input,output;
  @Override public int getInterfaceClass(){return 255;}
  @Override public int getInterfaceSubclass(){return 66;}
  @Override public int getInterfaceProtocol(){return 3;}
  @Override public int getEndpointCount(){return 2;}
  @Override public UsbEndpoint getEndpoint(int index){return index==0?input:output;}
 }
 public static class Endpoint extends UsbEndpoint {
  public int direction;
  @Override public int getType(){return 2;}
  @Override public int getDirection(){return direction;}
 }
 public static class Connection extends UsbDeviceConnection {
  public ArrayDeque<byte[]> replies;public List<String> commands;public long sent;public int reads,writes,closes,releases;public int failWriteAt,failReadAt;public boolean downloading;public Runnable firstDataAction;public boolean firstDataSeen;
  public void reset(){replies=new ArrayDeque<>();commands=new ArrayList<>();sent=0;reads=writes=closes=releases=0;failWriteAt=failReadAt=-1;downloading=false;firstDataAction=null;firstDataSeen=false;}
  @Override public boolean claimInterface(UsbInterface i,boolean force){return true;}
  @Override public boolean releaseInterface(UsbInterface i){releases++;return true;}
  @Override public void close(){closes++;}
  @Override public int bulkTransfer(UsbEndpoint ep,byte[] bytes,int length,int timeout){reads++;if(reads==failReadAt)return -1;byte[] p=replies.poll();if(p==null)return -1;System.arraycopy(p,0,bytes,0,p.length);if(new String(p).startsWith("OKAY"))downloading=false;return p.length;}
  @Override public int bulkTransfer(UsbEndpoint ep,byte[] bytes,int offset,int length,int timeout){writes++;if(writes==failWriteAt)return -1;if(!downloading){String cmd=new String(bytes,offset,length,java.nio.charset.StandardCharsets.UTF_8);commands.add(cmd);if(cmd.startsWith("download:"))downloading=true;}else {sent+=length;if(!firstDataSeen){firstDataSeen=true;if(firstDataAction!=null)firstDataAction.run();}}return length;}
 }
}
