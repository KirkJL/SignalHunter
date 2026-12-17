import com.signalhunt.locator.PacketReader;import java.io.*;import java.nio.*;import java.util.*;
public class PacketReaderTest {
 static void check(boolean v){if(!v)throw new AssertionError();}
 static byte[] frame(){byte[] d=new byte[54];d[12]=8;d[14]=0x45;d[23]=6;d[26]=(byte)192;d[27]=(byte)168;d[28]=1;d[29]=2;d[30]=1;d[31]=1;d[32]=1;d[33]=1;d[34]=0x12;d[35]=0x34;d[36]=1;d[37]=(byte)187;d[47]=2;return d;}
 public static void main(String[] args)throws Exception{byte[] f=frame();var p=PacketReader.decode(f,1,0,54);check(p.src.equals("192.168.1.2"));check(p.dst.equals("1.1.1.1"));check(p.sport==4660&&p.dport==443&&p.protocol.equals("TCP")&&p.flags.equals("SYN"));
 ByteBuffer b=ByteBuffer.allocate(24+16+f.length).order(ByteOrder.LITTLE_ENDIAN);b.putInt(0xa1b2c3d4).putShort((short)2).putShort((short)4).putInt(0).putInt(0).putInt(65535).putInt(1).putInt(123).putInt(0).putInt(f.length).putInt(f.length).put(f);check(PacketReader.read(new ByteArrayInputStream(b.array())).size()==1);try{PacketReader.read(new ByteArrayInputStream(Arrays.copyOf(b.array(),39)));throw new AssertionError("Truncated accepted");}catch(IOException expected){}
 System.out.println("PacketReader tests passed");}
}
