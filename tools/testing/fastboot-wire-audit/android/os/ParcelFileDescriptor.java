package android.os;
import java.io.*;
public final class ParcelFileDescriptor implements Closeable {
 private final RandomAccessFile file;
 public static long reportedSize=Long.MIN_VALUE;
 public ParcelFileDescriptor(String path)throws IOException{file=new RandomAccessFile(path,"r");}
 public long getStatSize(){try{return reportedSize==Long.MIN_VALUE?file.length():reportedSize;}catch(IOException e){throw new RuntimeException(e);}}
 public FileDescriptor getFileDescriptor(){try{return file.getFD();}catch(IOException e){throw new RuntimeException(e);}}
 public void close()throws IOException{file.close();}
}
