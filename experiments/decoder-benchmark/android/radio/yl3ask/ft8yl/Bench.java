package radio.yl3ask.ft8yl;
import java.io.*;
import java.nio.*;
import java.util.*;
public class Bench {
 public static void main(String[] args) throws Exception {
  System.load("/data/local/tmp/ft8yl-libft8tw.so");
  byte[] bytes = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0]));
  ByteBuffer raw = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
  float[] audio = new float[bytes.length/2]; for(int i=0;i<audio.length;i++)audio[i]=raw.getShort()/32768f;
  for(int mode=0;mode<=2;mode++) for(int iter=0;iter<3;iter++){
   ByteBuffer input=ByteBuffer.allocateDirect(audio.length*4).order(ByteOrder.nativeOrder());input.asFloatBuffer().put(audio);
   long start=System.nanoTime();Ft8DecodedMessage[] rows=Ft8DecodedMessage.decodeFromVoice(input,256,mode,args.length > 1 && args[1].equals("ft4"));
   Set<String> seen=new HashSet<>(); for(Ft8DecodedMessage d:rows)seen.add(d.callsignTo+" "+d.callsignFrom+" "+d.maidenGrid);
   System.out.println("mode="+mode+" iter="+iter+" ms="+(System.nanoTime()-start)/1000000+" raw="+rows.length+" unique="+seen.size());
   if(iter==0) for(String s:seen) System.out.println("  "+s);
  }
 }
}
