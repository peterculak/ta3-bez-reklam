// Replays recorded finger movements on the phone, two fingers included (adb's own `input` can't pinch).
// Track file: one line per moment, "ms id x y [id x y]"; a finger missing from a line has been lifted.
// javac --release 11 -cp <sdk>/platforms/android-36/android.jar Inj.java; d8 --min-api 30 Inj.class; push classes.dex, then
// CLASSPATH=/data/local/tmp/classes.dex app_process / Inj /data/local/tmp/x.trk
import android.os.SystemClock; import android.view.*; import java.nio.file.*; import java.util.*;
public class Inj { 
 static Object im; static java.lang.reflect.Method inj; static long down;
 static void send(int action,List<int[]> p) throws Exception {
  MotionEvent.PointerProperties[] pp=new MotionEvent.PointerProperties[p.size()]; MotionEvent.PointerCoords[] pc=new MotionEvent.PointerCoords[p.size()];
  for(int i=0;i<p.size();i++){pp[i]=new MotionEvent.PointerProperties();pp[i].id=p.get(i)[0];pp[i].toolType=MotionEvent.TOOL_TYPE_FINGER;pc[i]=new MotionEvent.PointerCoords();pc[i].x=p.get(i)[1];pc[i].y=p.get(i)[2];pc[i].pressure=1;pc[i].size=1;}
  MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,p.size(),pp,pc,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
  inj.invoke(im,e,0);
 }
 public static void main(String[] a) throws Exception {
  try{ Class<?> c=Class.forName("android.hardware.input.InputManagerGlobal"); im=c.getMethod("getInstance").invoke(null);}catch(ClassNotFoundException x){Class<?> c=Class.forName("android.hardware.input.InputManager"); im=c.getMethod("getInstance").invoke(null);}
  inj=im.getClass().getMethod("injectInputEvent",InputEvent.class,int.class);
  List<int[]> cur=new ArrayList<>(); long z=SystemClock.uptimeMillis()+50; down=z;
  for(String l:Files.readAllLines(Paths.get(a[0]))){ String[] f=l.trim().split("\\s+"); long t=z+Long.parseLong(f[0]);
   while(SystemClock.uptimeMillis()<t) Thread.sleep(1);
   Map<Integer,int[]> now=new LinkedHashMap<>(); for(int i=1;i+2<f.length;i+=3) now.put(Integer.parseInt(f[i]),new int[]{Integer.parseInt(f[i]),Integer.parseInt(f[i+1]),Integer.parseInt(f[i+2])});
   for(int i=cur.size()-1;i>=0;i--) if(!now.containsKey(cur.get(i)[0])){ send(cur.size()==1?MotionEvent.ACTION_UP:MotionEvent.ACTION_POINTER_UP|(i<<8),cur); cur.remove(i);}
   boolean mv=false; for(int[] q:cur){int[] n=now.get(q[0]); if(n[1]!=q[1]||n[2]!=q[2]){q[1]=n[1];q[2]=n[2];mv=true;}}
   if(mv) send(MotionEvent.ACTION_MOVE,cur);
   for(int[] n:now.values()){boolean has=false;for(int[] q:cur)if(q[0]==n[0])has=true; if(!has){cur.add(n); if(cur.size()==1){down=SystemClock.uptimeMillis();send(MotionEvent.ACTION_DOWN,cur);} else send(MotionEvent.ACTION_POINTER_DOWN|((cur.size()-1)<<8),cur);}}
  } Thread.sleep(100); System.out.println("done"); } }
