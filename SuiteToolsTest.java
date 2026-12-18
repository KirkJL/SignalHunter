import com.signalhunt.locator.SuiteTools;
import com.signalhunt.locator.PacketReader;
import java.io.*;
import java.util.*;
public class SuiteToolsTest {
    static void check(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        PacketReader.Packet p=new PacketReader.Packet();p.protocol="TCP";p.length=64;p.flags="RST ACK";p.time=10;
        PacketReader.Packet q=new PacketReader.Packet();q.protocol="UDP";q.length=12;q.time=12;
        SuiteTools.Stats s=SuiteTools.stats(Arrays.asList(p,q));check(s.packets==2&&s.bytes==76&&s.tcpReset==1&&s.duration==2);
        check(SuiteTools.compare(s,SuiteTools.stats(Arrays.asList(q))).contains("+50.0 pp"));
        check(SuiteTools.stats(Collections.emptyList()).packets==0);
        check(SuiteTools.hexDecode(SuiteTools.hexEncode("Signal✓")).equals("Signal✓"));
        check(SuiteTools.sha256(new ByteArrayInputStream("abc".getBytes("UTF-8"))).equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        check(SuiteTools.verify("a".repeat(64),"A".repeat(64)).contains("MATCH —"));
        try{SuiteTools.hexDecode("f");throw new AssertionError();}catch(IllegalArgumentException expected){}
        System.out.println("SuiteToolsTest passed");
    }
}
