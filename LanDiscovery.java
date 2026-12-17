package com.signalhunt.locator;

import android.content.Context;
import android.net.*;
import android.net.nsd.*;
import android.net.wifi.WifiManager;
import android.os.*;
import java.net.*;
import java.util.*;

/** Local DNS-SD inventory only: no port scanning, connections to services or external requests. */
public final class LanDiscovery {
    public static final class Entry {
        public String name="", type="", address="";
        public int port;
        public boolean available=true;
        public long seen;
        public String id(){return name+"|"+type;}
    }
    private final NsdManager nsd;
    private final ConnectivityManager cm;
    private final WifiManager wm;
    private final Handler main;
    private final Runnable changed;
    private final Map<String,Entry> entries=new LinkedHashMap<>();
    private final ArrayDeque<NsdServiceInfo> pending=new ArrayDeque<>();
    private final Set<String> queued=new HashSet<>();
    private final Set<String> lost=new HashSet<>();
    private final String[] types={"_http._tcp.","_https._tcp.","_ipp._tcp.","_airplay._tcp.","_googlecast._tcp.","_adb-tls-connect._tcp.","_workstation._tcp.","_smb._tcp.","_ssh._tcp.","_raop._tcp."};
    private NsdManager.DiscoveryListener discovery;
    private WifiManager.MulticastLock lock;
    private Network network;
    private int generation=0, index=0, resolveToken=0;
    private boolean active=false,resolving=false;
    private String message="Ready · discover advertised local services.";
    public LanDiscovery(Context c,Handler h,Runnable callback){
        nsd=(NsdManager)c.getSystemService(Context.NSD_SERVICE);
        cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
        wm=(WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        main=h;changed=callback;
    }
    public List<Entry> entries(){return new ArrayList<>(entries.values());}
    public boolean running(){return active;}
    public String status(){return message;}
    private Network wifi(){if(cm==null)return null;Network n=cm.getActiveNetwork();NetworkCapabilities cap=n==null?null:cm.getNetworkCapabilities(n);return cap!=null&&cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?n:null;}
    public String summary(){
        Network n=wifi();if(n==null)return "Connect to Wi-Fi to discover services.";
        LinkProperties p=cm.getLinkProperties(n);if(p==null)return "Wi-Fi connected";
        StringBuilder s=new StringBuilder("Local IP: ");
        for(LinkAddress a:p.getLinkAddresses())s.append(a.getAddress().getHostAddress()).append("/").append(a.getPrefixLength()).append("  ");
        s.append("\nGateway: ");for(RouteInfo r:p.getRoutes())if(r.isDefaultRoute()&&r.getGateway()!=null)s.append(r.getGateway().getHostAddress()).append("  ");
        s.append("\nDNS: ");for(InetAddress a:p.getDnsServers())s.append(a.getHostAddress()).append("  ");return s.toString();
    }
    public void start(){
        if(active)return;network=wifi();if(network==null||nsd==null){message="Wi-Fi or network discovery unavailable.";changed.run();return;}
        entries.clear();pending.clear();queued.clear();lost.clear();index=0;active=true;generation++;
        try{if(wm!=null){lock=wm.createMulticastLock("SignalHunt-NSD");lock.setReferenceCounted(false);lock.acquire();}}catch(RuntimeException ignored){}
        next(generation);
    }
    private static String key(NsdServiceInfo i){return i.getServiceName()+"|"+i.getServiceType();}
    private void next(int g){
        if(!active||g!=generation)return;
        if(!Objects.equals(network,wifi())){stop("Wi-Fi changed · restart discovery.");return;}
        if(index>=types.length&&(resolving||!pending.isEmpty())){main.postDelayed(()->next(g),750);return;}
        if(index>=types.length){message="Discovery complete · "+entries.size()+" advertised services.";active=false;release();changed.run();return;}
        String type=types[index++];message="Discovering "+type+" ("+index+"/"+types.length+")";changed.run();
        NsdManager.DiscoveryListener listener=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String s){}
            public void onStartDiscoveryFailed(String s,int error){main.post(()->{if(active&&g==generation&&discovery==this){discovery=null;message="Discovery failed ("+error+")";changed.run();main.postDelayed(()->next(g),500);}});}
            public void onStopDiscoveryFailed(String s,int error){main.post(()->{if(active&&g==generation&&discovery==this)stop("Discovery stop failed ("+error+")");});}
            public void onDiscoveryStopped(String s){main.post(()->{if(active&&g==generation&&discovery==this){discovery=null;next(g);}});}
            public void onServiceFound(NsdServiceInfo info){main.post(()->{if(!active||g!=generation||discovery!=this)return;String k=key(info);lost.remove(k);if(queued.size()<300&&queued.add(k)){pending.add(info);resolveNext(g);}});}
            public void onServiceLost(NsdServiceInfo info){main.post(()->{if(!active||g!=generation||discovery!=this)return;String k=key(info);lost.add(k);Entry e=entries.get(k);if(e!=null)e.available=false;changed.run();});}
        };
        discovery=listener;
        try{
            if(Build.VERSION.SDK_INT>=34||(Build.VERSION.SDK_INT==33&&android.os.ext.SdkExtensions.getExtensionVersion(33)>=3)) nsd.discoverServices(type,NsdManager.PROTOCOL_DNS_SD,network,main::post,listener);
            else nsd.discoverServices(type,NsdManager.PROTOCOL_DNS_SD,listener);
            main.postDelayed(()->{if(active&&g==generation&&discovery==listener){try{nsd.stopServiceDiscovery(listener);}catch(RuntimeException e){stop("Discovery interrupted");}}},5500);
        }catch(RuntimeException e){discovery=null;stop("Discovery unavailable: "+e.getClass().getSimpleName());}
    }
    private void resolveNext(int g){
        if(g!=generation||resolving||pending.isEmpty())return;NsdServiceInfo info=pending.removeFirst();resolving=true;int token=++resolveToken;
        main.postDelayed(()->{if(g==generation&&resolving&&active&&resolveToken==token)stop("Service resolution timed out; retained results.");},15000);
        try{nsd.resolveService(info,new NsdManager.ResolveListener(){
            public void onResolveFailed(NsdServiceInfo s,int err){main.post(()->{if(g!=generation)return;resolving=false;resolveNext(g);});}
            public void onServiceResolved(NsdServiceInfo s){main.post(()->{
                if(g!=generation)return;resolving=false;
                if(!Objects.equals(network,wifi())){stop("Wi-Fi changed · restart discovery.");return;}
                Entry e=new Entry();e.name=s.getServiceName();e.type=s.getServiceType();e.port=s.getPort();e.seen=System.currentTimeMillis();e.available=!lost.contains(key(info));
                List<InetAddress> addresses=new ArrayList<>();
                if(Build.VERSION.SDK_INT>=34)addresses.addAll(s.getHostAddresses());else if(s.getHost()!=null)addresses.add(s.getHost());
                for(InetAddress a:addresses){if(a.isAnyLocalAddress()||a.isLoopbackAddress()||a.isMulticastAddress())continue;if(!e.address.isEmpty())e.address+=", ";e.address+=a.getHostAddress();}
                if(!e.address.isEmpty())entries.put(key(info),e);changed.run();resolveNext(g);
            });}
        });}catch(RuntimeException e){resolving=false;resolveNext(g);}
    }
    public void check(){if(active&&!Objects.equals(network,wifi()))stop("Wi-Fi changed · restart discovery.");}
    public void stop(){stop("Discovery stopped.");}
    private void stop(String reason){
        active=false;generation++;pending.clear();queued.clear();lost.clear();resolving=false;
        if(discovery!=null){try{nsd.stopServiceDiscovery(discovery);}catch(RuntimeException ignored){}discovery=null;}
        release();message=reason;changed.run();
    }
    private void release(){if(lock!=null){try{if(lock.isHeld())lock.release();}catch(RuntimeException ignored){}lock=null;}}
}
