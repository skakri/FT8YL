import java.nio.ByteBuffer;
import java.nio.ByteOrder;
public class CodecSmoke {
 public static void main(String[] args) throws Exception {
  System.load("/data/local/tmp/ft8yl-codec-abi-ft8.so");
  int[] hashes=com.bg7yoz.ft8cn.Ft8DecodedMessage.computeHashes("YL3ASK");
  if(hashes==null || hashes.length==0) throw new AssertionError("hashes unavailable");
  byte[] raw=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("/data/local/tmp/ft8yl-codec-abi-clean.pcm"));
  ByteBuffer input=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
  ByteBuffer pcm=ByteBuffer.allocateDirect(raw.length*2).order(ByteOrder.nativeOrder());
  while(input.remaining()>=2) pcm.putFloat(input.getShort()/32768.0f); pcm.rewind();
  radio.yl3ask.ft8yl.Ft8DecodedMessage[] rows=com.bg7yoz.ft8cn.Ft8DecodedMessage.decodeFromVoice(pcm,256,0,false);
  if(rows==null || rows.length==0) throw new AssertionError("no FT8 decodes");
  System.out.println("FT8 ABI OK hashes="+hashes.length+" decodes="+rows.length);
  System.load("/data/local/tmp/ft8yl-codec-abi-js8.so");
  radio.yl3ask.ft8yl.Js8DecodedMessage decoded=com.bg7yoz.ft8cn.Js8DecodedMessage.decodeFromVoice(pcm);
  System.out.println("JS8 ABI OK decoded="+(decoded!=null));
 }
}
