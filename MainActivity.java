package com.signalhunt.locator;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int BG=0xff081011, PANEL=0xff122020, TEXT=0xffe3f0eb, MUTED=0xff9fbab0, GREEN=0xff5ce6a7, AMBER=0xfff8c879;
    private static final int PERMISSIONS=11, ENABLE_BT=12;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Device> devices=new LinkedHashMap<>();
    private final List<Device> visible=new ArrayList<>();
    private final Set<String> ignored=new HashSet<>();
    private BluetoothAdapter bluetooth;
    private BluetoothLeScanner scanner;
    private boolean running=false, bleActive=false, classicActive=false, receiverRegistered=false, hidePaired=false, showIgnored=false, audio=false;
    private String target=null, bleState="Idle", classicState="Idle", idleStatus="Ready · press Scan to discover nearby devices.";
    private TextView status, total, targetName, targetSignal, targetMeta, targetTrend, countdown;
    private Button scanBtn, stopBtn, ignoreBtn, soundBtn;
    private LinearLayout targetPanel;
    private EditText filter;
    private SignalGraph graph;
    private DeviceAdapter listAdapter;
    private ToneGenerator tones;
    private long lastTone=0, deadline;
    private int generation=0;
    private ScanCallback callback;
    private final Runnable refresh=new Runnable(){public void run(){update();main.postDelayed(this,750);}};
    private final Runnable repeatClassic=()->{if(running)startClassic();};

    private static class Device {
        final String address;
        String name="", deviceType="Unknown", manufacturer="", service="", raw="";
        boolean paired, ble, classic, lastBle;
        long firstSeen, lastSeen, samples, lastDetected;
        int rssi, peak=-128, tx=Integer.MIN_VALUE;
        double smooth=Double.NaN;
        final ArrayList<Double> history=new ArrayList<>();
        Device(String address){this.address=address;}
        String label(){return name.isEmpty()?"Unnamed device":name;}
        String protocol(){return ble&&classic?"BLE + Classic":ble?"BLE":classic?"Classic":"Known only";}
        boolean fresh(long now){return SignalMath.fresh(lastSeen,now,lastBle);}
        void sample(int value,boolean viaBle,long now){
            lastDetected=now;if(!SignalMath.valid(value))return;
            if(firstSeen==0)firstSeen=now;
            if(lastSeen==0||!fresh(now)||viaBle!=lastBle)smooth=Double.NaN;
            lastSeen=now;lastBle=viaBle;rssi=value;peak=Math.max(peak,value);
            smooth=SignalMath.smooth(smooth,value);samples++;
            history.add(smooth); if(history.size()>120)history.remove(0);
        }
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
        bluetooth=manager==null?null:manager.getAdapter();
        ignored.addAll(getPreferences(MODE_PRIVATE).getStringSet("ignored",Collections.emptySet()));
        deadline=getPreferences(MODE_PRIVATE).getLong("deadline",System.currentTimeMillis()+17*3600000L);
        getPreferences(MODE_PRIVATE).edit().putLong("deadline",deadline).apply();
        buildUi();
        IntentFilter f=new IntentFilter();f.addAction(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,f);
        receiverRegistered=true;
        main.post(refresh);
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable bg(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    private TextView text(String value,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private Button button(String label,boolean primary){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setTextSize(14);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?GREEN:PANEL));return b;}
    private void weight(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private void gap(LinearLayout l,int d){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(d)));}
    private void buildUi(){
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root=column();root.setBackgroundColor(BG);root.setPadding(dp(16),dp(10),dp(16),dp(8));setContentView(root);
        LinearLayout header=row();LinearLayout title=column();title.addView(text("SignalHunt",27,GREEN,true));title.addView(text("Native Bluetooth locator",13,MUTED,false));weight(header,title);
        countdown=text("",17,AMBER,true);countdown.setTypeface(Typeface.MONOSPACE);header.addView(countdown);countdown.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Restart 17-hour search timer?").setPositiveButton("Reset",(d,w)->{deadline=System.currentTimeMillis()+17*3600000L;getPreferences(MODE_PRIVATE).edit().putLong("deadline",deadline).apply();}).setNegativeButton("Cancel",null).show());root.addView(header);
        gap(root,8);
        LinearLayout actions=row();scanBtn=button("Start scan",true);stopBtn=button("Stop",false);weight(actions,scanBtn);weight(actions,stopBtn);root.addView(actions);
        scanBtn.setOnClickListener(v->begin());stopBtn.setOnClickListener(v->stop());
        status=text("Ready · scan for BLE advertisements and Classic discoverable devices.",13,MUTED,false);root.addView(status);gap(root,8);
        targetPanel=column();targetPanel.setPadding(dp(12),dp(8),dp(12),dp(8));targetPanel.setBackground(bg(PANEL,12));
        targetName=text("Target",18,TEXT,true);targetSignal=text("—",30,GREEN,true);targetSignal.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);targetMeta=text("",13,MUTED,false);targetTrend=text("",14,AMBER,true);
        targetPanel.addView(targetName);targetPanel.addView(targetSignal);targetPanel.addView(targetMeta);targetPanel.addView(targetTrend);
        graph=new SignalGraph(this);targetPanel.addView(graph,new LinearLayout.LayoutParams(-1,dp(60)));
        LinearLayout targetButtons=row();soundBtn=button("Sound off",false);ignoreBtn=button("Ignore",false);Button details=button("Info",false);Button unlock=button("Unlock",false);
        weight(targetButtons,soundBtn);weight(targetButtons,ignoreBtn);weight(targetButtons,details);weight(targetButtons,unlock);targetPanel.addView(targetButtons);
        soundBtn.setOnClickListener(v->{audio=!audio;if(audio&&tones==null){try{tones=new ToneGenerator(AudioManager.STREAM_MUSIC,35);}catch(RuntimeException e){audio=false;}}updateTarget();});
        ignoreBtn.setOnClickListener(v->{Device d=devices.get(target);if(d!=null){toggleIgnore(d);if(ignored.contains(d.address)&&!showIgnored){target=null;audio=false;}update();}});
        details.setOnClickListener(v->{Device d=devices.get(target);if(d!=null)showDetails(d);});unlock.setOnClickListener(v->{target=null;audio=false;update();});root.addView(targetPanel);targetPanel.setVisibility(View.GONE);
        gap(root,7);
        filter=new EditText(this);filter.setSingleLine(true);filter.setHint("Filter name, address, type");filter.setTextSize(15);filter.setTextColor(TEXT);filter.setHintTextColor(MUTED);filter.setPadding(dp(12),dp(8),dp(12),dp(8));filter.setBackground(bg(PANEL,9));root.addView(filter,new LinearLayout.LayoutParams(-1,dp(44)));filter.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){updateList();}public void afterTextChanged(Editable e){}});
        LinearLayout filters=row();CheckBox paired=new CheckBox(this);paired.setText("Hide paired");paired.setTextColor(TEXT);CheckBox hidden=new CheckBox(this);hidden.setText("Show ignored");hidden.setTextColor(TEXT);weight(filters,paired);weight(filters,hidden);root.addView(filters);
        paired.setOnCheckedChangeListener((b,c)->{hidePaired=c;updateList();});hidden.setOnCheckedChangeListener((b,c)->{showIgnored=c;updateList();});
        total=text("No devices yet",14,MUTED,true);root.addView(total);
        ListView list=new ListView(this);list.setDivider(new android.graphics.drawable.ColorDrawable(BG));list.setDividerHeight(dp(6));list.setCacheColorHint(Color.TRANSPARENT);listAdapter=new DeviceAdapter();list.setAdapter(listAdapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener((p,v,pos,id)->{if(pos<visible.size()){target=visible.get(pos).address;update();}});
        list.setOnItemLongClickListener((p,v,pos,id)->{if(pos<visible.size())showDetails(visible.get(pos));return true;});
        TextView footer=text("Distances are estimates · tap to lock · hold for details",12,MUTED,false);root.addView(footer);
    }
    private String[] needed(){return Build.VERSION.SDK_INT>=31?new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION};}
    private boolean permitted(){for(String p:needed())if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)return false;return true;}
    private void setIdle(String message){idleStatus=message;status.setText(message);}
    private void begin(){
        if(bluetooth==null){setIdle("No Bluetooth adapter detected.");return;}
        if(!permitted()){requestPermissions(needed(),PERMISSIONS);return;}
        try{
            if(!bluetooth.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE_BT);return;}
            LocationManager lm=(LocationManager)getSystemService(LOCATION_SERVICE);
            boolean locationOn=lm!=null&&(Build.VERSION.SDK_INT>=28?lm.isLocationEnabled():lm.isProviderEnabled(LocationManager.GPS_PROVIDER)||lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
            if(!locationOn){new AlertDialog.Builder(this).setTitle("Turn on Location").setMessage("Android may require Location services for proximity scanning. SignalHunt does not read GPS or send anything online.").setPositiveButton("Settings",(d,w)->startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))).setNegativeButton("Scan anyway",(d,w)->startScanning()).show();return;}
            startScanning();
        }catch(SecurityException e){setIdle("Bluetooth permission denied. Allow Nearby devices and precise Location.");}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==PERMISSIONS){if(permitted())begin();else setIdle("Allow Nearby devices and precise Location in Settings > Apps > SignalHunt > Permissions, then scan.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==ENABLE_BT){if(result==RESULT_OK)begin();else setIdle("Bluetooth was not enabled.");}}
    private void startScanning(){
        if(running)return;running=true;generation++;int session=generation;
        bleState="Starting";classicState="Starting";addPaired();
        try{
            scanner=bluetooth.getBluetoothLeScanner();
            if(scanner!=null){
                callback=new ScanCallback(){
                    @Override public void onScanResult(int type,ScanResult r){main.post(()->{if(running&&generation==session)receiveBle(r);});}
                    @Override public void onBatchScanResults(List<ScanResult> results){main.post(()->{if(running&&generation==session)for(ScanResult r:results)receiveBle(r);});}
                    @Override public void onScanFailed(int code){main.post(()->{if(running&&generation==session){bleActive=false;bleState="Failed ("+code+")";update();}});}
                };
                scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build(),callback);bleActive=true;bleState="Live";
            }else bleState="Unavailable";
        }catch(RuntimeException e){bleActive=false;bleState="Unavailable ("+e.getClass().getSimpleName()+")";}
        startClassic();update();
    }
    private void startClassic(){
        if(!running||bluetooth==null)return;
        try{if(bluetooth.isDiscovering()){classicActive=true;classicState="Inquiry";return;}
            classicActive=bluetooth.startDiscovery();classicState=classicActive?"Inquiry":"Retrying";
        }catch(RuntimeException e){classicActive=false;classicState="Unavailable";}
        if(!classicActive){main.removeCallbacks(repeatClassic);main.postDelayed(repeatClassic,5000);}
    }
    private void stop(){
        running=false;generation++;main.removeCallbacks(repeatClassic);
        try{if(scanner!=null&&callback!=null)scanner.stopScan(callback);}catch(RuntimeException ignored){}
        try{if(bluetooth!=null&&classicActive)bluetooth.cancelDiscovery();}catch(RuntimeException ignored){}
        scanner=null;callback=null;bleActive=false;classicActive=false;bleState="Stopped";classicState="Stopped";idleStatus="Scan stopped · press Scan to restart.";audio=false;update();
    }
    private void addPaired(){try{for(BluetoothDevice b:bluetooth.getBondedDevices())fromBluetooth(b);}catch(RuntimeException ignored){}}
    private Device fromBluetooth(BluetoothDevice b){
        String address=b.getAddress();Device d=devices.get(address);if(d==null){d=new Device(address);devices.put(address,d);}
        try{String name=b.getName();if(name!=null&&!name.trim().isEmpty()&&d.name.isEmpty())d.name=sanitize(name);d.paired=b.getBondState()==BluetoothDevice.BOND_BONDED;BluetoothClass c=b.getBluetoothClass();if(c!=null)d.deviceType=type(c.getMajorDeviceClass(),c.getDeviceClass());}catch(RuntimeException ignored){}
        return d;
    }
    private static String sanitize(String name){return name.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();}
    private static String type(int major,int minor){
        switch(major){case 0x100:return "Computer / tablet";case 0x200:return "Phone";case 0x300:return "Network";case 0x400:return "Audio / video";case 0x500:return (minor&0x3c)==0x08?"Gamepad":(minor&0x3c)==0x04?"Joystick":"Peripheral";case 0x600:return "Imaging";case 0x700:return "Wearable";case 0x800:return "Toy";case 0x900:return "Health device";default:return "Unknown";}
    }
    private void receiveBle(ScanResult r){
        if(r==null||r.getDevice()==null)return;
        Device d=fromBluetooth(r.getDevice());d.ble=true;ScanRecord rec=r.getScanRecord();
        if(rec!=null){
            String name=rec.getDeviceName();if(name!=null&&!name.trim().isEmpty())d.name=sanitize(name);
            if(rec.getTxPowerLevel()!=Integer.MIN_VALUE)d.tx=rec.getTxPowerLevel();
            android.util.SparseArray<byte[]> m=rec.getManufacturerSpecificData();StringBuilder companies=new StringBuilder();
            if(m!=null){for(int i=0;i<m.size();i++){if(i>0)companies.append("\n");companies.append(String.format(Locale.US,"Company 0x%04X",m.keyAt(i))).append(" · ").append(hex(m.valueAt(i)));}}
            if(companies.length()>0)d.manufacturer=companies.toString();
            if(rec.getServiceUuids()!=null)d.service=rec.getServiceUuids().toString();
            if(rec.getServiceData()!=null&&!rec.getServiceData().isEmpty()){StringBuilder data=new StringBuilder(d.service);for(Map.Entry<ParcelUuid,byte[]> e:rec.getServiceData().entrySet())data.append("\n").append(e.getKey()).append(" · ").append(hex(e.getValue()));d.service=data.toString();}
            if(rec.getBytes()!=null)d.raw=hex(rec.getBytes());
        }
        d.sample(r.getRssi(),true,SystemClock.elapsedRealtime());
    }
    private static String hex(byte[] bytes){if(bytes==null)return "";StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.US,"%02X ",v&255));return b.toString().trim();}
    private BluetoothDevice extract(Intent i){if(Build.VERSION.SDK_INT>=33)return i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice.class);return i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);}
    private final BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
        String a=i.getAction();if(a==null)return;
        if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)){if(i.getIntExtra(BluetoothAdapter.EXTRA_STATE,0)==BluetoothAdapter.STATE_OFF&&running)stop();return;}
        if(!running||!permitted())return;
        if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(a)){classicActive=false;classicState="Restarting";main.removeCallbacks(repeatClassic);main.postDelayed(repeatClassic,1200);return;}
        BluetoothDevice b=extract(i);if(b==null)return;
        if(BluetoothDevice.ACTION_FOUND.equals(a)){
            Device d=fromBluetooth(b);try{int t=b.getType();if(t==BluetoothDevice.DEVICE_TYPE_LE)d.ble=true;else d.classic=true;}catch(RuntimeException e){d.classic=true;}String name=i.getStringExtra(BluetoothDevice.EXTRA_NAME);if(name!=null&&!name.trim().isEmpty())d.name=sanitize(name);
            // Android's inquiry can report BLE too. Do not overwrite a fresh dedicated BLE RSSI with inquiry RSSI.
            if(!d.lastBle||!d.fresh(SystemClock.elapsedRealtime()))d.sample(i.getShortExtra(BluetoothDevice.EXTRA_RSSI,Short.MIN_VALUE),false,SystemClock.elapsedRealtime());
        }else if(BluetoothDevice.ACTION_NAME_CHANGED.equals(a)||BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a)){
            Device d=devices.get(b.getAddress());if(d!=null){fromBluetooth(b);String name=i.getStringExtra(BluetoothDevice.EXTRA_NAME);if(name!=null&&!name.trim().isEmpty())d.name=sanitize(name);}
        }
    }};
    private void toggleIgnore(Device d){if(!ignored.add(d.address))ignored.remove(d.address);getPreferences(MODE_PRIVATE).edit().putStringSet("ignored",new HashSet<>(ignored)).apply();}
    private String distance(Device d){if(!d.fresh(SystemClock.elapsedRealtime()))return "—";double meters=SignalMath.distance(d.smooth,-59,2.5);return meters<.1?"<0.1 m":String.format(Locale.UK,"~%.1f m",meters);}
    private String age(long time){if(time==0)return "Never detected";long s=Math.max(0,(SystemClock.elapsedRealtime()-time)/1000);return s<60?s+"s ago":(s/60)+"m "+s%60+"s ago";}
    private void update(){
        if(status==null)return;
        status.setText(running?"BLE: "+bleState+"  ·  Classic: "+classicState:idleStatus);
        if(!running&&bluetooth==null)status.setText("No Bluetooth adapter available.");
        scanBtn.setEnabled(!running);stopBtn.setEnabled(running);scanBtn.setText(running?"Scanning…":"Start scan");
        long sec=Math.max(0,(deadline-System.currentTimeMillis()+999)/1000);
        countdown.setText(String.format(Locale.UK,"%02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60));updateList();updateTarget();
    }
    private void updateList(){
        if(listAdapter==null)return;
        String q=filter.getText().toString().toLowerCase(Locale.ROOT);long now=SystemClock.elapsedRealtime();
        visible.clear();int active=0,hidden=0;
        for(Device d:devices.values()){if(d.fresh(now))active++;if(ignored.contains(d.address))hidden++;if(!showIgnored&&ignored.contains(d.address)||hidePaired&&d.paired)continue;if(!(d.label()+" "+d.address+" "+d.deviceType+" "+d.manufacturer).toLowerCase(Locale.ROOT).contains(q))continue;visible.add(d);}
        visible.sort((a,b)->{int f=Boolean.compare(b.fresh(now),a.fresh(now));if(f!=0)return f;double ar=Double.isNaN(a.smooth)?-999:a.smooth,br=Double.isNaN(b.smooth)?-999:b.smooth;int s=Double.compare(br,ar);return s!=0?s:a.address.compareTo(b.address);});
        total.setText(active+" live signals · "+visible.size()+" shown · "+hidden+" ignored");
        listAdapter.notifyDataSetChanged();
    }
    private void updateTarget(){
        Device d=devices.get(target);if(d==null){targetPanel.setVisibility(View.GONE);return;}
        targetPanel.setVisibility(View.VISIBLE);targetName.setText(d.label()+" · "+d.protocol());
        long now=SystemClock.elapsedRealtime();boolean fresh=d.fresh(now);
        targetSignal.setText(fresh?Math.round(d.smooth)+" dBm  "+distance(d):"—  No current RSSI");
        targetMeta.setText(d.address+" · Peak "+(d.peak==-128?"—":d.peak+" dBm")+" · "+age(d.lastSeen));
        double previous=d.history.size()<2?d.smooth:d.history.get(Math.max(0,d.history.size()-5));double change=d.smooth-previous;
        targetTrend.setText(fresh?SignalMath.proximity(d.smooth)+(change>3?" · Getting stronger":change< -3?" · Getting weaker":" · Steady"):d.lastSeen>0?"Signal stale — move slowly or wait for next inquiry":"Known device — not detected live");
        soundBtn.setText(audio?"Sound on":"Sound off");ignoreBtn.setText(ignored.contains(d.address)?"Unignore":"Ignore");graph.invalidate();
    }
    private void showDetails(Device d){
        String info="Name: "+d.label()+"\nAddress: "+d.address+"\nProtocol: "+d.protocol()+"\nType: "+d.deviceType+"\nPaired: "+d.paired+"\nLast seen: "+age(d.lastSeen)+"\nFirst seen: "+age(d.firstSeen)+"\nSamples: "+d.samples+"\nRaw RSSI: "+(d.lastSeen==0?"—":d.rssi+" dBm")+"\nPeak: "+(d.peak==-128?"—":d.peak+" dBm")+"\nEstimated distance: "+distance(d)+"\nAdvertised TX power: "+(d.tx==Integer.MIN_VALUE?"—":d.tx+" dBm")+"\n\nManufacturer data:\n"+(d.manufacturer.isEmpty()?"Not advertised":d.manufacturer)+"\n\nService UUIDs / data:\n"+(d.service.isEmpty()?"Not advertised":d.service)+"\n\nRaw advertising packet:\n"+(d.raw.isEmpty()?"Not available":d.raw)+"\n\nBluetooth addresses can be randomized. Type is inferred only from the Bluetooth class. Distance assumes -59 dBm at 1 metre; objects and orientation can distort the estimate.";
        new AlertDialog.Builder(this).setTitle(d.label()).setMessage(info).setPositiveButton("Lock target",(x,w)->{target=d.address;update();}).setNeutralButton(ignored.contains(d.address)?"Unignore":"Ignore",(x,w)->{toggleIgnore(d);if(d.address.equals(target)&&ignored.contains(d.address)&&!showIgnored){target=null;audio=false;}update();}).setNegativeButton("Close",null).show();
    }
    private class DeviceAdapter extends BaseAdapter {
        @Override public int getCount(){return visible.size();}
        @Override public Object getItem(int p){return visible.get(p);}
        @Override public long getItemId(int p){return p;}
        @Override public View getView(int p,View old,android.view.ViewGroup parent){
            Device d=visible.get(p);LinearLayout card=row();card.setPadding(dp(12),dp(9),dp(12),dp(9));card.setBackground(bg(d.address.equals(target)?0xff1a392c:PANEL,10));
            LinearLayout left=column();TextView name=text(d.label(),16,TEXT,true);name.setMaxLines(2);left.addView(name);
            left.addView(text(d.deviceType+" · "+d.protocol()+(d.paired?" · Paired":"")+(ignored.contains(d.address)?" · Ignored":""),12,MUTED,false));
            left.addView(text(d.address+" · "+age(d.lastDetected),12,MUTED,false));weight(card,left);
            LinearLayout right=column();right.setGravity(Gravity.END);boolean f=d.fresh(SystemClock.elapsedRealtime());
            TextView rssi=text(f?Math.round(d.smooth)+" dBm":"—",18,f?GREEN:MUTED,true);rssi.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);right.addView(rssi);
            right.addView(text(f?distance(d):d.lastSeen>0?"Stale":d.lastDetected>0?"No RSSI":"Known only",14,f?TEXT:MUTED,false));card.addView(right);return card;
        }
    }
    private class SignalGraph extends View{
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        SignalGraph(Context c){super(c);setContentDescription("Recent signal strength history");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);Device d=devices.get(target);float w=getWidth(),h=getHeight();paint.setColor(0xff2c4740);paint.setStrokeWidth(dp(1));for(int j=0;j<4;j++)c.drawLine(0,h*j/3,w,h*j/3,paint);
            if(d==null||d.history.isEmpty())return;paint.setColor(GREEN);paint.setStrokeWidth(dp(2));float lastX=0,lastY=0;int n=d.history.size();for(int i=0;i<n;i++){float x=n==1?w/2:(w-2)*i/(n-1)+1,y=(float)(h*Math.max(0,Math.min(1,(-d.history.get(i)-20)/100)));if(i>0)c.drawLine(lastX,lastY,x,y,paint);lastX=x;lastY=y;}c.drawCircle(lastX,lastY,dp(2),paint);}
    }
    private final Runnable beep=new Runnable(){public void run(){Device d=devices.get(target);long now=SystemClock.elapsedRealtime();if(running&&audio&&tones!=null&&d!=null&&d.fresh(now)){long wait=(long)Math.max(150,Math.min(1500,1300-(d.smooth+100)*17));if(now-lastTone>=wait){tones.startTone(ToneGenerator.TONE_PROP_BEEP,70);lastTone=now;}}main.postDelayed(this,100);}};
    @Override protected void onStart(){super.onStart();main.removeCallbacks(beep);main.post(beep);}
    @Override protected void onStop(){if(running)stop();main.removeCallbacks(beep);super.onStop();}
    @Override protected void onDestroy(){if(running)stop();main.removeCallbacksAndMessages(null);if(receiverRegistered)unregisterReceiver(receiver);if(tones!=null)tones.release();super.onDestroy();}
}
