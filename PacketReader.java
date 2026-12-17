package com.signalhunt.locator;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.*;

/** Metadata-only decoder for local PCAP, PCAPNG and BTSnoop files. */
public final class PacketReader {
    public static final int MAX_RECORDS=20000,MAX_BLOCK=16*1024*1024;
    public static final class Packet {
        public String src="",dst="",protocol="Other",flags="";
        public int sport=-1,dport=-1;
        public long length;
        public double time=Double.NaN;
    }
    private static byte[] exact(InputStream in,int n)throws IOException{
        byte[] b=new byte[n];int p=0;while(p<n){int read=in.read(b,p,n-p);if(read<0)throw new EOFException("Truncated capture");if(read==0)continue;p+=read;}return b;
    }
    private static byte[] optional(InputStream in,int n)throws IOException{int a=in.read();if(a<0)return null;byte[] b=new byte[n];b[0]=(byte)a;byte[] rest=exact(in,n-1);System.arraycopy(rest,0,b,1,n-1);return b;}
    private static int u(byte[] b,int p){return b[p]&255;}
    private static int be16(byte[] b,int p){return u(b,p)*256+u(b,p+1);}
    private static long ui(ByteBuffer b){return Integer.toUnsignedLong(b.getInt());}
    private static ByteBuffer buf(byte[] b,ByteOrder o){return ByteBuffer.wrap(b).order(o);}
    private static String ip(byte[] b,int start,int end){try{return InetAddress.getByAddress(Arrays.copyOfRange(b,start,end)).getHostAddress();}catch(Exception e){return "";}}
    public static Packet decode(byte[] d,int link,double ts,long length){
        Packet p=new Packet();p.time=ts;p.length=length;int n=d.length,off=0,eth=0,proto;
        if(link==1){if(n<14)return p;off=14;eth=be16(d,12);for(int i=0;i<4&&(eth==0x8100||eth==0x88a8);i++){if(n<off+4)return p;eth=be16(d,off+2);off+=4;}}
        else if(link==113||link==276){off=link==113?16:20;if(n<off)return p;eth=be16(d,link==113?14:0);}
        else if(link==0||link==108){off=4;if(n<5)return p;eth=u(d,off)>>4==4?0x800:u(d,off)>>4==6?0x86dd:0;}
        else if(link==101||link==228||link==229){if(n<1)return p;eth=u(d,0)>>4==4?0x800:u(d,0)>>4==6?0x86dd:0;}
        else return p;
        if(eth==0x806){p.protocol="ARP";return p;}
        if(eth==0x800&&n>=off+20){
            int h=(u(d,off)&15)*4;if(u(d,off)>>4!=4||h<20||n<off+h)return p;
            p.src=ip(d,off+12,off+16);p.dst=ip(d,off+16,off+20);proto=u(d,off+9);
            if((be16(d,off+6)&0x1fff)!=0){p.protocol="IPv4 fragment";return p;}off+=h;
        }else if(eth==0x86dd&&n>=off+40){
            if(u(d,off)>>4!=6)return p;p.src=ip(d,off+8,off+24);p.dst=ip(d,off+24,off+40);proto=u(d,off+6);off+=40;
            for(int i=0;i<8;i++){
                if(proto!=0&&proto!=43&&proto!=44&&proto!=51&&proto!=60)break;
                if(n<off+2)return p;int next=u(d,off),size=proto==44?8:proto==51?(u(d,off+1)+2)*4:(u(d,off+1)+1)*8;
                if(size<8||n<off+size)return p;
                if(proto==44&&(be16(d,off+2)&0xfff8)!=0){p.protocol="IPv6 fragment";return p;}proto=next;off+=size;
            }
        }else return p;
        switch(proto){case 6:p.protocol="TCP";break;case 17:p.protocol="UDP";break;case 1:p.protocol="ICMP";break;case 58:p.protocol="ICMPv6";break;case 50:p.protocol="ESP";break;default:p.protocol="IP "+proto;}
        if((proto==6||proto==17)&&n>=off+4){p.sport=be16(d,off);p.dport=be16(d,off+2);if(proto==6&&n>=off+14){int f=u(d,off+13);StringBuilder sb=new StringBuilder();int[] bits={2,16,1,4,8,32};String[] names={"SYN","ACK","FIN","RST","PSH","URG"};for(int i=0;i<bits.length;i++)if((f&bits[i])!=0)sb.append(names[i]).append(" ");p.flags=sb.toString().trim();}}
        return p;
    }
    public static List<Packet> read(InputStream in)throws IOException{
        ArrayList<Packet> rows=new ArrayList<>();byte[] magic=exact(in,4);int m=buf(magic,ByteOrder.BIG_ENDIAN).getInt();
        if(m==0x6274736e){readSnoop(in,rows);return rows;}
        if(m==0x0a0d0d0a){readNg(in,magic,rows);return rows;}
        ByteOrder order;double factor;
        if(m==0xd4c3b2a1||m==0x4d3cb2a1)order=ByteOrder.LITTLE_ENDIAN;else if(m==0xa1b2c3d4||m==0xa1b23c4d)order=ByteOrder.BIG_ENDIAN;else throw new IOException("Unsupported capture format");
        factor=(m==0x4d3cb2a1||m==0xa1b23c4d)?1e9:1e6;
        ByteBuffer h=buf(exact(in,20),order);if(h.getShort()!=2)throw new IOException("Unsupported PCAP version");h.getShort();h.getInt();h.getInt();long snap=ui(h);int link=h.getInt()&0xffff;
        while(rows.size()<MAX_RECORDS){byte[] b=optional(in,16);if(b==null)break;ByteBuffer r=buf(b,order);long sec=ui(r),frac=ui(r),inc=ui(r),orig=ui(r);if(inc>MAX_BLOCK||inc>orig||(snap!=0&&inc>snap))throw new IOException("Invalid packet length");rows.add(decode(exact(in,(int)inc),link,sec+frac/factor,orig));}
        return rows;
    }
    private static void readSnoop(InputStream in,List<Packet> rows)throws IOException{
        if(!Arrays.equals(exact(in,4),new byte[]{'o','o','p',0}))throw new IOException("Invalid BTSnoop header");ByteBuffer h=buf(exact(in,8),ByteOrder.BIG_ENDIAN);int version=h.getInt(),link=h.getInt();if(version!=1||(link!=1001&&link!=1002))throw new IOException("Unsupported HCI format");
        while(rows.size()<MAX_RECORDS){byte[] b=optional(in,24);if(b==null)break;ByteBuffer r=buf(b,ByteOrder.BIG_ENDIAN);long orig=ui(r),inc=ui(r),f=ui(r);r.getInt();long ts=r.getLong();if(inc>MAX_BLOCK||inc>orig)throw new IOException("Invalid HCI length");byte[] d=exact(in,(int)inc);int kind=d.length==0||link!=1002?0:u(d,0);Packet p=new Packet();p.time=(ts-0x00dcddb30f2f8000L)/1e6;p.length=orig;p.src=(f&1)!=0?"Controller":"Host";p.dst=(f&1)!=0?"Host":"Controller";p.protocol=kind==1?"HCI command":kind==2?"HCI ACL":kind==3?"HCI SCO":kind==4?"HCI event":kind==5?"HCI ISO":"HCI";rows.add(p);}
    }
    private static final class Iface{int link;long snap;double scale=1e6;Iface(int l,long s){link=l;snap=s;}}
    private static void readNg(InputStream in,byte[] kind,List<Packet> rows)throws IOException{
        ByteOrder order=null;ArrayList<Iface> interfaces=new ArrayList<>();int blocks=0;
        while(kind!=null&&rows.size()<MAX_RECORDS){
            if(++blocks>MAX_RECORDS*8+1000)throw new IOException("Capture block limit reached");byte[] size=exact(in,4);
            if(buf(kind,ByteOrder.BIG_ENDIAN).getInt()==0x0a0d0d0a){
                int bom=buf(exact(in,4),ByteOrder.BIG_ENDIAN).getInt();order=bom==0x4d3c2b1a?ByteOrder.LITTLE_ENDIAN:bom==0x1a2b3c4d?ByteOrder.BIG_ENDIAN:null;
                if(order==null)throw new IOException("Invalid section byte order");long length=ui(buf(size,order));if(length<28||length>MAX_BLOCK||length%4!=0)throw new IOException("Invalid section length");byte[] rest=exact(in,(int)length-12);if(ui(buf(Arrays.copyOfRange(rest,rest.length-4,rest.length),order))!=length)throw new IOException("Section length mismatch");interfaces.clear();
            }else{
                if(order==null)throw new IOException("No section");int type=buf(kind,order).getInt();long length=ui(buf(size,order));if(length<12||length>MAX_BLOCK||length%4!=0)throw new IOException("Invalid block size");
                byte[] rest=exact(in,(int)length-8);ByteBuffer b=buf(rest,order);int body=rest.length-4;
                if(Integer.toUnsignedLong(b.getInt(body))!=length)throw new IOException("Block length mismatch");
                if(type==1&&body>=8){
                    Iface face=new Iface(Short.toUnsignedInt(b.getShort()),0);b.getShort();face.snap=ui(b);
                    int pos=8;while(pos+4<=body){int c=Short.toUnsignedInt(b.getShort(pos)),len=Short.toUnsignedInt(b.getShort(pos+2));pos+=4;if(c==0||pos+len>body)break;if(c==9&&len==1){int v=u(rest,pos);face.scale=Math.pow((v&128)!=0?2:10,v&127);}pos+=(len+3)&~3;}interfaces.add(face);
                }else if(type==6&&body>=20){
                    long idx=ui(b),hi=ui(b),lo=ui(b),inc=ui(b),orig=ui(b);if(idx>=interfaces.size()||inc>body-20||inc>orig)throw new IOException("Invalid enhanced packet");Iface face=interfaces.get((int)idx);if(face.snap!=0&&inc>face.snap)throw new IOException("Invalid snap length");rows.add(decode(Arrays.copyOfRange(rest,20,20+(int)inc),face.link,(hi*4294967296d+lo)/face.scale,orig));
                }else if(type==3&&body>=4&&!interfaces.isEmpty()){long orig=ui(b);Iface face=interfaces.get(0);int inc=(int)Math.min(Math.min(orig,face.snap==0?orig:face.snap),body-4);rows.add(decode(Arrays.copyOfRange(rest,4,4+inc),face.link,Double.NaN,orig));}
            }kind=optional(in,4);
        }
    }
}
