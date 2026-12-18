package android.content;
public class ScriptContext extends ContextWrapper {
 public ContentResolver resolver;
 public ScriptContext(){super(null);}
 @Override public ContentResolver getContentResolver(){return resolver;}
}
