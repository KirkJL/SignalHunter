package com.signalhunt.locator;

import android.bluetooth.*;
import android.content.Context;
import android.os.Handler;
import java.util.UUID;

/** Deliberate read of only the standard Battery Level characteristic. No pairing, writes or retries. */
public final class BleReader {
    public interface Callback { void done(String message,Integer percentage); }
    private final Handler main;
    private BluetoothGatt gatt;
    private Callback callback;
    private final Runnable timeout=()->finish("Battery read timed out",null);
    public BleReader(Handler main){this.main=main;}
    public void start(Context context,BluetoothDevice device,Callback c){
        cancel();callback=c;
        try{
            gatt=device.connectGatt(context,false,new BluetoothGattCallback(){
                @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){
                    main.post(()->{if(g!=gatt)return;if(status!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){finish("Connection unavailable (GATT status "+status+")",null);return;}if(state==BluetoothProfile.STATE_CONNECTED){try{if(!g.discoverServices())finish("Service discovery unavailable",null);}catch(RuntimeException ex){finish("Service discovery failed",null);}}});
                }
                @Override public void onServicesDiscovered(BluetoothGatt g,int status){
                    main.post(()->{if(g!=gatt)return;try{
                        BluetoothGattService s=g.getService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"));
                        BluetoothGattCharacteristic ch=s==null?null:s.getCharacteristic(UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"));
                        if(status!=BluetoothGatt.GATT_SUCCESS){finish("Service discovery failed (GATT status "+status+")",null);return;}if(ch==null||(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)==0||!g.readCharacteristic(ch))finish("Readable standard battery service not exposed",null);
                    }catch(RuntimeException ex){finish("Battery read unavailable",null);}});
                }
                @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,int status){byte[] value=ch.getValue();receive(g,status,value);}
                @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value,int status){receive(g,status,value);}
                private void receive(BluetoothGatt g,int status,byte[] value){
                    int v=value==null||value.length<1?-1:value[0]&255;
                    main.post(()->{if(g!=gatt)return;if(status==BluetoothGatt.GATT_SUCCESS&&v>=0&&v<=100)finish("Battery level read",v);else finish("Battery level not available or access denied (GATT status "+status+")",null);});
                }
            },BluetoothDevice.TRANSPORT_LE);
            if(gatt==null){finish("Connection unavailable",null);return;}main.postDelayed(timeout,15000);
        }catch(RuntimeException e){finish("Bluetooth access unavailable",null);}
    }
    public void cancel(){main.removeCallbacks(timeout);BluetoothGatt old=gatt;gatt=null;callback=null;if(old!=null){try{old.disconnect();}catch(RuntimeException ignored){}try{old.close();}catch(RuntimeException ignored){}}}
    private void finish(String message,Integer v){Callback c=callback;cancel();if(c!=null)c.done(message,v);}
}
