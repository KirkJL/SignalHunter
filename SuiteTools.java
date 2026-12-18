package com.signalhunt.locator;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;

/** Local-only defensive analysis. No sockets, packet injection, or credentials. */
public final class SuiteTools {
    private SuiteTools(){}
    public static final long MAX_FILE=128L*1024*1024;
    public static final class Stats {
        public final int packets,timed;
        public final long bytes,tcpReset;
        public final double duration;
        public final SortedMap<String,Integer> protocols;
        Stats(int p,int t,long b,long r,double d,SortedMap<String,Integer> pro){packets=p;timed=t;bytes=b;tcpReset=r;duration=d;protocols=Collections.unmodifiableSortedMap(pro);}
        public String display(){
            StringBuilder s=new StringBuilder("TRAFFIC SUMMARY\nRecords: "+packets+"\nReported frame bytes: "+bytes+"\n");
            s.append("Timestamp coverage: ").append(timed).append("/").append(packets).append("\n");
            if(timed>1&&duration>0)s.append(String.format(Locale.US,"Observed time span: %.3f s\n",duration));
            s.append("TCP RST flags: ").append(tcpReset).append("\n\nProtocol distribution:\n");
            for(Map.Entry<String,Integer> e:protocols.entrySet()){
                int bars=(int)Math.round(20.0*e.getValue()/Math.max(1,packets));
                s.append(e.getKey()).append("  ").append(e.getValue()).append("  ");
                for(int i=0;i<bars;i++)s.append('█');s.append('\n');
            }
            s.append("\nCounts are observations, not proof of a vulnerability. Capture may be truncated or sampled. No payload data is analysed.");
            return s.toString();
        }
    }
    private static String protocol(String p){
        if(p==null)return "Other";
        if(p.matches("TCP|UDP|ICMP|ICMPv6|ARP|ESP|IPv4 fragment|IPv6 fragment|HCI|HCI command|HCI ACL|HCI SCO|HCI event|HCI ISO|IP [0-9]{1,3}"))return p;
        return "Other";
    }
    public static Stats stats(List<PacketReader.Packet> rows){
        TreeMap<String,Integer> pro=new TreeMap<>();long bytes=0,rst=0;int timed=0,n=0;double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        for(PacketReader.Packet p:rows){
            if(n>=PacketReader.MAX_RECORDS)break;if(p==null)continue;n++;
            String name=protocol(p.protocol);pro.put(name,(pro.containsKey(name)?pro.get(name):0)+1);
            bytes+=Math.min(0xffffffffL,Math.max(0,p.length));
            if("TCP".equals(name)&&p.flags!=null&&Arrays.asList(p.flags.split("\\s+")).contains("RST"))rst++;
            if(!Double.isNaN(p.time)&&!Double.isInfinite(p.time)&&p.time>=0&&p.time<=4102444800.0){timed++;min=Math.min(min,p.time);max=Math.max(max,p.time);}
        }
        return new Stats(n,timed,bytes,rst,timed>=2?max-min:0,pro);
    }
    public static String compare(Stats before,Stats after){
        TreeSet<String> names=new TreeSet<>(before.protocols.keySet());names.addAll(after.protocols.keySet());
        StringBuilder b=new StringBuilder("BASELINE COMPARISON\nBaseline records: "+before.packets+"\nCurrent records: "+after.packets+"\n\nProtocol share changes:\n");
        for(String n:names){double a=100.0*(before.protocols.containsKey(n)?before.protocols.get(n):0)/Math.max(1,before.packets),c=100.0*(after.protocols.containsKey(n)?after.protocols.get(n):0)/Math.max(1,after.packets);b.append(String.format(Locale.US,"%s: %.1f%% → %.1f%% (%+.1f pp)\n",n,a,c,c-a));}
        return b.append("\nDifferent capture durations, workloads and filters can explain changes. This is not an intrusion verdict.").toString();
    }
    public static String hex(byte[] bytes){StringBuilder s=new StringBuilder(bytes.length*2);for(byte b:bytes)s.append(String.format(Locale.US,"%02x",b&255));return s.toString();}
    public static String utf8(byte[] b)throws CharacterCodingException{return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();}
    public static String hexEncode(String s){if(s.length()>4096)throw new IllegalArgumentException("Input too long");return hex(s.getBytes(StandardCharsets.UTF_8));}
    public static String hexDecode(String s)throws CharacterCodingException {
        if(s.length()>32768||!s.matches("(?:[0-9a-fA-F]{2})*"))throw new IllegalArgumentException("Use even-length hexadecimal without spaces");
        byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return utf8(b);
    }
    public static String sha256(InputStream in)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[32768];long length=0;int n;
        while((n=in.read(b))!=-1){length+=n;if(length>MAX_FILE)throw new IOException("File exceeds 128 MiB");md.update(b,0,n);}return hex(md.digest());
    }
    public static String verify(String actual,String expected){
        String e=expected.trim();if(!e.matches("[a-fA-F0-9]{64}"))return "SHA-256: "+actual+"\nNo valid reference digest supplied. No integrity verdict.";
        return "SHA-256: "+actual+"\n"+(actual.equalsIgnoreCase(e)?"MATCH — bytes match supplied reference digest.":"MISMATCH — bytes differ from supplied reference digest.")+"\nA matching digest does not establish authenticity unless the reference is trusted.";
    }
    public static String certificate(InputStream input)throws Exception{
        X509Certificate x=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(input);
        String status;try{x.checkValidity();status="Within validity period";}catch(CertificateExpiredException e){status="Expired";}catch(CertificateNotYetValidException e){status="Not yet valid";}
        return "LOCAL CERTIFICATE REVIEW\nSubject: "+x.getSubjectX500Principal().getName()+"\nIssuer: "+x.getIssuerX500Principal().getName()+"\nValid from: "+x.getNotBefore()+"\nValid until: "+x.getNotAfter()+"\nDate status: "+status+"\nSignature algorithm: "+x.getSigAlgName()+"\nPublic key: "+x.getPublicKey().getAlgorithm()+"\nSHA-256 fingerprint: "+hex(MessageDigest.getInstance("SHA-256").digest(x.getEncoded()))+"\n\nOnly the first supplied certificate is inspected. No trust chain, hostname or revocation verification was performed.";
    }
}
