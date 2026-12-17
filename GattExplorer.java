package com.signalhunt.locator;
import android.bluetooth.*;
import android.content.Context;
import android.os.Handler;
import java.util.UUID;
/** User-confirmed service enumeration on a paired BLE device; no writes or forced bonding. */
public final class GattExplorer {
 public interface Result{void done(String report);}
 private final Handler main;private BluetoothGatt gatt;private Result result;
 private final Runnable timeout=()->finish("GATT discovery timed out");
 public GattExplorer(Handler h){main=h;}
 public void start(Context ctx,BluetoothDevice d,Result r){
  cancel();result=r;
  try{
   gatt=d.connectGatt(ctx,false,new BluetoothGattCallback(){
    @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){main.post(()->{if(g!=gatt)return;if(status!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){finish("Connection unavailable (GATT status "+status+")");return;}if(state==BluetoothProfile.STATE_CONNECTED)try{if(!g.discoverServices())finish("Service discovery unavailable");}catch(RuntimeException e){finish("Service discovery denied");}});}
    @Override public void onServicesDiscovered(BluetoothGatt g,int status){main.post(()->{if(g!=gatt)return;if(status!=BluetoothGatt.GATT_SUCCESS){finish("Service discovery unsuccessful (GATT status "+status+")");return;}try{StringBuilder b=new StringBuilder();for(BluetoothGattService s:g.getServices()){b.append("SERVICE ").append(s.getUuid()).append("\n");for(BluetoothGattCharacteristic ch:s.getCharacteristics()){int p=ch.getProperties();b.append("  ").append(ch.getUuid()).append(" [").append((p&2)!=0?"READ ":"").append((p&8)!=0?"WRITE ":"").append((p&4)!=0?"WRITE-NO-RESP ":"").append((p&16)!=0?"NOTIFY ":"").append((p&32)!=0?"INDICATE ":"").append("]\n");for(BluetoothGattDescriptor desc:ch.getDescriptors())b.append("    DESC ").append(desc.getUuid()).append("\n");if(b.length()>20000){finish(b.substring(0,20000)+"\nTruncated");return;}}}finish(b.length()==0?"No exposed services":b.toString());}catch(RuntimeException e){finish("Unable to enumerate GATT");}});}
   },BluetoothDevice.TRANSPORT_LE);
   if(gatt==null){finish("Connection unavailable");return;}main.postDelayed(timeout,15000);
  }catch(RuntimeException e){finish("Bluetooth access denied");}
 }
 public void cancel(){main.removeCallbacks(timeout);BluetoothGatt g=gatt;gatt=null;result=null;if(g!=null){try{g.disconnect();}catch(RuntimeException ignored){}try{g.close();}catch(RuntimeException ignored){}}}
 private void finish(String s){Result r=result;cancel();if(r!=null)r.done(s);}
}
