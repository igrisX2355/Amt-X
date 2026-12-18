package android.content;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
public class ContentResolver {
 public String selectedFile;
 public ParcelFileDescriptor openFileDescriptor(Uri uri,String mode)throws IOException{return new ParcelFileDescriptor(selectedFile);}
}
