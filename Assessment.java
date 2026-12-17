package com.signalhunt.locator;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

final class Assessment {
    static final String NS="http://schemas.android.com/apk/res/android";
    static final int MAX_XML=1024*1024;
    static final int MAX_APK=128*1024*1024;
    static final String DEMO="<manifest xmlns:android=\""+NS+"\" package=\"example.signalhunt.lab\"><uses-sdk android:targetSdkVersion=\"34\"/><uses-permission android:name=\"android.permission.CAMERA\"/><application android:debuggable=\"true\" android:allowBackup=\"true\" android:usesCleartextTraffic=\"true\"><service android:name=\".ExampleService\" android:exported=\"true\"/><receiver android:name=\".InternalReceiver\" android:exported=\"false\"/></application></manifest>";
    private static String a(XmlPullParser p,String key){String v=p.getAttributeValue(NS,key);return v==null?"":v;}
    static byte[] readBounded(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){if(out.size()+n>max)throw new IOException("File exceeds size limit");out.write(buf,0,n);}return out.toByteArray();
    }
    static String xml(byte[] raw)throws Exception{
        if(raw.length>MAX_XML)throw new IOException("XML exceeds 1 MiB");
        String source=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        if(source.indexOf(0)>=0||source.contains("<!DOCTYPE")||source.contains("<!ENTITY"))throw new IOException("DTD, entities and NUL bytes are not accepted");
        if(source.startsWith("\uFEFF"))source=source.substring(1);
        XmlPullParser p=Xml.newPullParser();p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);p.setInput(new StringReader(source));
        StringBuilder report=new StringBuilder("MANIFEST REVIEW • STATIC EVIDENCE\nReview hints, not confirmed vulnerabilities.\n");String appPermission="";boolean manifest=false;int tags=0,permissions=0,components=0,review=0;
        for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT;event=p.next()){
            if(event!=XmlPullParser.START_TAG)continue;
            if(++tags>10000||p.getDepth()>64)throw new IOException("XML complexity limit exceeded");
            String tag=p.getName();
            if(p.getDepth()==1){if(!"manifest".equals(tag))throw new IOException("Expected AndroidManifest.xml");manifest=true;report.append("\nPackage: ").append(clean(p.getAttributeValue(null,"package"))).append("\n");}
            if(p.getDepth()==2&&tag.equals("uses-sdk"))report.append("Target SDK: ").append(clean(a(p,"targetSdkVersion"))).append("\n");
            if(p.getDepth()==2&&tag.startsWith("uses-permission")){permissions++;report.append("Permission declared: ").append(clean(a(p,"name"))).append("\n");}
            if(p.getDepth()==2&&tag.equals("permission")){String level=a(p,"protectionLevel");report.append("Custom permission: ").append(clean(a(p,"name"))).append(" • protection ").append(level.isEmpty()?"default normal":clean(level)).append("\n");if(level.isEmpty()||level.equals("normal")){review++;report.append("  REVIEW: normal protection is not a strong caller trust boundary.\n");}}
            if(p.getDepth()==2&&tag.equals("application")){
                appPermission=a(p,"permission");
                for(String key:new String[]{"debuggable","allowBackup","usesCleartextTraffic"}){String value=a(p,key);report.append(key).append(": ").append(value.isEmpty()?"not explicit":clean(value)).append("\n");if(value.equals("true")){review++;report.append("  REVIEW: ").append(advice(key)).append("\n");}}
                if(!a(p,"networkSecurityConfig").isEmpty())report.append("Network security config declared; inspect its rules separately.\n");
            }
            if(p.getDepth()==3&&Arrays.asList("activity","activity-alias","service","receiver","provider").contains(tag)){
                components++;String exported=a(p,"exported"),permission=a(p,"permission");if(permission.isEmpty())permission=appPermission;
                String read=a(p,"readPermission"),write=a(p,"writePermission");
                report.append("\n").append(tag).append(" ").append(clean(a(p,"name"))).append("\nExported: ").append(exported.isEmpty()?"not explicit; depends on component/SDK":clean(exported)).append(" • permission: ").append(permission.isEmpty()?"not declared":clean(permission)).append("\n");
                if(tag.equals("provider"))report.append("Provider read/write permissions: ").append(clean(read)).append(" / ").append(clean(write)).append("\n");
                if(exported.equals("true")&&permission.isEmpty()&&(!tag.equals("provider")||read.isEmpty()||write.isEmpty())){review++;report.append("  REVIEW: externally reachable declaration with no general permission or incomplete provider controls. Confirm intended access and runtime checks.\n");}
                else if(exported.isEmpty()){review++;report.append("  REVIEW: resolve effective export behavior; check merged manifest and target SDK.\n");}
            }
            if(report.length()>220000)throw new IOException("Report exceeds output limit");
        }
        if(!manifest)throw new IOException("Empty manifest");
        return "Review items: "+review+" • permissions: "+permissions+" • components: "+components+"\n\n"+report;
    }
    private static String advice(String key){switch(key){case "debuggable":return "Disable debugging in production builds.";case "allowBackup":return "Review backup policy and exclusions for sensitive data.";default:return "Check network security rules and prefer encrypted transport.";}}
    static String clean(String v){if(v==null)return "";v=v.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ");return v.length()>240?v.substring(0,240):v;}
    static String apk(Context context,InputStream in)throws Exception{
        File temp=File.createTempFile("audit-", ".apk", context.getCacheDir());
        try{
            try(OutputStream out=new FileOutputStream(temp)){byte[] buf=new byte[16384];int n;long size=0;while((n=in.read(buf))!=-1){size+=n;if(size>MAX_APK)throw new IOException("APK exceeds 128 MiB");out.write(buf,0,n);}}
            int flags=PackageManager.GET_PERMISSIONS|PackageManager.GET_ACTIVITIES|PackageManager.GET_RECEIVERS|PackageManager.GET_SERVICES|PackageManager.GET_PROVIDERS;
            PackageInfo p=context.getPackageManager().getPackageArchiveInfo(temp.getAbsolutePath(),flags);
            if(p==null||p.applicationInfo==null)throw new IOException("Android could not parse this APK; select a standalone base APK.");
            ApplicationInfo app=p.applicationInfo;
            StringBuilder out=new StringBuilder("APK REVIEW • NO INSTALL / EXECUTION\nPackage: "+clean(p.packageName)+"\nVersion: "+clean(p.versionName)+"\nTarget SDK: "+app.targetSdkVersion+"\nDebuggable: "+((app.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0)+"\nAllow backup: "+((app.flags&ApplicationInfo.FLAG_ALLOW_BACKUP)!=0)+"\nCleartext flag: "+((app.flags&ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)!=0)+"\n\nDeclared permissions (not runtime grants):\n");
            if(p.requestedPermissions!=null)for(String perm:p.requestedPermissions)out.append(clean(perm)).append("\n");
            append(out,p.activities,"Activity");append(out,p.receivers,"Receiver");append(out,p.services,"Service");append(out,p.providers,"Provider");
            out.append("\nThese are parsed declarations, not proof of a vulnerability. Inspect runtime authorization and network security configuration separately. APK authenticity is not verified.");
            return out.toString();
        }finally{if(!temp.delete())temp.deleteOnExit();}
    }
    private static void append(StringBuilder out,ComponentInfo[] list,String kind)throws IOException{
        if(list==null)return;for(ComponentInfo c:list){
            String permission="";
            if(c instanceof ActivityInfo)permission=((ActivityInfo)c).permission;
            else if(c instanceof ServiceInfo)permission=((ServiceInfo)c).permission;
            else if(c instanceof ProviderInfo){ProviderInfo p=(ProviderInfo)c;permission="read="+clean(p.readPermission)+" write="+clean(p.writePermission);}
            out.append("\n").append(kind).append(": ").append(clean(c.name)).append("\nExported: ").append(c.exported).append(" • Permission: ").append(clean(permission)).append("\n");
            if(c.exported)out.append("  REVIEW: confirm caller authorization and intended external access.\n");
            if(out.length()>220000)throw new IOException("Report exceeds output limit");
        }
    }
    static String ownDevice(Context context){
        android.os.BatteryManager bm=(android.os.BatteryManager)context.getSystemService(Context.BATTERY_SERVICE);
        int battery=bm==null?-1:bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
        android.app.ActivityManager am=(android.app.ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo memory=new android.app.ActivityManager.MemoryInfo();if(am!=null)am.getMemoryInfo(memory);
        return "THIS PHONE • LOCAL OS INFORMATION\n\nManufacturer: "+Build.MANUFACTURER+"\nModel: "+Build.MODEL+"\nAndroid: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\nSecurity patch: "+Build.VERSION.SECURITY_PATCH+"\nBattery: "+(battery>=0&&battery<=100?battery+"%":"Unknown")+"\nAvailable RAM: "+(am!=null?memory.availMem/(1024*1024)+" MiB":"Unknown")+"\n\nSignalHunt permissions:\n"+permission(context,"android.permission.BLUETOOTH_SCAN")+"\n"+permission(context,"android.permission.BLUETOOTH_CONNECT")+"\n"+permission(context,"android.permission.ACCESS_FINE_LOCATION")+"\n\nThis data describes your phone only, not scanned devices.";
    }
    private static String permission(Context c,String p){return p.substring(p.lastIndexOf('.')+1)+": "+(c.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED?"Granted":"Not granted / unsupported");}
    static String fingerprint(byte[] bytes,String services,String type,String company){
        if(bytes!=null)for(int i=0;i<bytes.length;){int n=bytes[i]&255;if(n==0||i+n>=bytes.length)break;
            if((bytes[i+1]&255)==0x19&&n>=3){int code=(bytes[i+2]&255)|((bytes[i+3]&255)<<8);String category=appearance(code);if(!category.isEmpty())return category+" (advertised appearance "+code+")";}i+=n+1;}
        String s=services.toLowerCase(Locale.ROOT);
        if(s.contains("00001812-0000-1000-8000-00805f9b34fb"))return "Input peripheral (HID service)";
        if(s.contains("0000180d-0000-1000-8000-00805f9b34fb"))return "Heart-rate device (service)";
        if(!type.equals("Unknown"))return type+" (Classic class)";
        if(!company.isEmpty()&&!company.startsWith("Unknown"))return company+" advertiser";
        return "Unknown type";
    }
    private static String appearance(int v){switch(v>>>6){case 1:return "Phone";case 2:return "Computer";case 3:return "Watch";case 5:return "Display";case 10:return "Media player";case 12:return "Heart-rate sensor";case 15:return "Input peripheral";case 18:return "Cycling sensor";default:return "";}}
}
