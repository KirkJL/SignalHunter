package com.signalhunt.locator;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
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
    private static final int BG=0xff050b08, PANEL=0xff101d15, TEXT=0xffd4f5df, MUTED=0xff87aa95, GREEN=0xff49ff91, AMBER=0xfff8c879;
    private static final int PERMISSIONS=11, ENABLE_BT=12;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Device> devices=new LinkedHashMap<>();
    private final List<Device> visible=new ArrayList<>();
    private final Set<String> ignored=new HashSet<>();
    private final Set<String> watch=new HashSet<>(), watchPresent=new HashSet<>(), known=new HashSet<>();
    private final List<String> marks=new ArrayList<>();
    private final Map<String,String> labels=new HashMap<>();
    private LinearLayout btPane,hunterPane,networkPane,lanRows,labPane,packetPane,assessmentPane,dashboardPane,toolsPane;
    private TextView dashboardStats,toolsOutput;
    private EditText toolsInput;
    private SuiteTools.Stats baseline;
    private boolean fileBusy=false; private String expectedFileHash="";
    private static final int HASH_FILE=51,CERT_FILE=52;
    private TextView assessmentOutput; private boolean assessmentBusy=false;
    private static final int IMPORT_MANIFEST=41, IMPORT_APK=42;
    private final List<PacketReader.Packet> packets=new ArrayList<>();
    private final ArrayList<String> packetLines=new ArrayList<>();
    private final Map<String,String> aliases=new HashMap<>();
    private ArrayAdapter<String> packetAdapter;private TextView packetSummary;
    private String packetFilter="";private boolean redact=true,importing=false;
    private GattExplorer explorer;
    private AlertDialog connectionDialog;
    private static final int IMPORT_CAPTURE=31,WIFI_PERMISSION=32;
    private EditText labInput; private TextView labOutput;
    private TextView hunterEmpty, hunterStats, markerText, lanStatus, lanSummary;
    private Button[] tabButtons;
    private Button networkScan,networkStop;
    private LanDiscovery lan;
    private BleReader reader;
    private int activeTab=0;
    private boolean targetWasFresh=false;
    private String previousTarget=null, exportData=null;
    private double ref=-59, exponent=2.5;
    private static final int EXPORT_REQUEST=21;
    private final ArrayList<String> capturedHistory=new ArrayList<>();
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
        String adDecoded="", solicitation="", fingerprint="Unknown type";
        String name="", nickname="", company="", advertising="Not advertised", deviceType="Unknown", manufacturer="", service="", raw="";
        boolean paired, ble, classic, lastBle, isNew;
        Integer battery; String batterySource="Not read";
        int min=127; double sum=0, sumSq=0, intervalMs=Double.NaN; long lastBleTimestamp=0;
        long firstSeen, lastSeen, samples, lastDetected;
        int rssi, peak=-128, tx=Integer.MIN_VALUE;
        double smooth=Double.NaN;
        final ArrayList<Double> history=new ArrayList<>();
        Device(String address){this.address=address;}
        String label(){return !nickname.isEmpty()?nickname:name.isEmpty()?("Unknown type".equals(fingerprint)?"Unnamed device":fingerprint):name;}
        String protocol(){return ble&&classic?"BLE + Classic":ble?"BLE":classic?"Classic":"Known only";}
        boolean fresh(long now){return SignalMath.fresh(lastSeen,now,lastBle);}
        void sample(int value,boolean viaBle,long now){
            lastDetected=now;if(!SignalMath.valid(value))return;
            if(firstSeen==0)firstSeen=now;
            if(lastSeen==0||!fresh(now)||viaBle!=lastBle)smooth=Double.NaN;
            lastSeen=now;lastBle=viaBle;rssi=value;peak=Math.max(peak,value);min=Math.min(min,value);sum+=value;sumSq+=(double)value*value;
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
        watch.addAll(getPreferences(MODE_PRIVATE).getStringSet("watch",Collections.emptySet()));
        known.addAll(getPreferences(MODE_PRIVATE).getStringSet("known",Collections.emptySet()));
        ref=getPreferences(MODE_PRIVATE).getFloat("ref",-59);exponent=getPreferences(MODE_PRIVATE).getFloat("exponent",2.5f);
        try{JSONArray a=new JSONArray(getPreferences(MODE_PRIVATE).getString("history","[]"));for(int i=0;i<a.length();i++)capturedHistory.add(a.getString(i));}catch(JSONException ignored){}
        reader=new BleReader(main);explorer=new GattExplorer(main);
        lan=new LanDiscovery(this,main,()->{if(lanRows!=null)renderNetwork();});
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
    private TextView text(String value,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.MONOSPACE,bold?Typeface.BOLD:Typeface.NORMAL);return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private Button button(String label,boolean primary){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setTextSize(13);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(5),dp(6),dp(5),dp(6));b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?GREEN:PANEL));return b;}
    private void weight(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private void gap(LinearLayout l,int d){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(d)));}
    private void buildUi(){
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root=column();root.setBackgroundColor(BG);root.setPadding(dp(16),dp(10),dp(16),dp(8));setContentView(root);
        LinearLayout header=row();LinearLayout title=column();title.addView(text("SignalHunt",27,GREEN,true));title.addView(text("SECURITY WORKSTATION  /  V5",12,MUTED,true));weight(header,title);
        countdown=text("",17,AMBER,true);countdown.setTypeface(Typeface.MONOSPACE);header.addView(countdown);countdown.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Restart 17-hour search timer?").setPositiveButton("Reset",(d,w)->{deadline=System.currentTimeMillis()+17*3600000L;getPreferences(MODE_PRIVATE).edit().putLong("deadline",deadline).apply();}).setNegativeButton("Cancel",null).show());root.addView(header);
        gap(root,8);
        LinearLayout nav=row();tabButtons=new Button[]{button("BLE",true),button("Network",false),button("Hunter",false),button("Lab",false),button("Packets",false),button("Audit",false),button("Home",false),button("Tools",false)};
        for(int i:new int[]{6,0,1,2,4,5,3,7}){final int t=i;nav.addView(tabButtons[i],new LinearLayout.LayoutParams(dp(90),-2));tabButtons[i].setOnClickListener(v->switchTab(t));}HorizontalScrollView navScroll=new HorizontalScrollView(this);navScroll.setHorizontalScrollBarEnabled(true);navScroll.addView(nav);root.addView(navScroll);gap(root,8);
        btPane=column();root.addView(btPane,new LinearLayout.LayoutParams(-1,0,1));
        networkPane=column();root.addView(networkPane,new LinearLayout.LayoutParams(-1,0,1));
        hunterPane=column();root.addView(hunterPane,new LinearLayout.LayoutParams(-1,0,1));
        labPane=column();root.addView(labPane,new LinearLayout.LayoutParams(-1,0,1));
        packetPane=column();root.addView(packetPane,new LinearLayout.LayoutParams(-1,0,1));
        assessmentPane=column();root.addView(assessmentPane,new LinearLayout.LayoutParams(-1,0,1));
        dashboardPane=column();root.addView(dashboardPane,new LinearLayout.LayoutParams(-1,0,1));
        toolsPane=column();root.addView(toolsPane,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=row();scanBtn=button("Start scan",true);stopBtn=button("Stop",false);weight(actions,scanBtn);weight(actions,stopBtn);btPane.addView(actions);
        scanBtn.setOnClickListener(v->begin());stopBtn.setOnClickListener(v->stop());
        status=text("Ready · scan for BLE advertisements and Classic discoverable devices.",13,MUTED,false);btPane.addView(status);gap(btPane,8);
        targetPanel=column();targetPanel.setPadding(dp(16),dp(16),dp(16),dp(12));targetPanel.setBackground(bg(PANEL,12));
        targetName=text("Target",18,TEXT,true);targetSignal=text("—",32,GREEN,true);targetSignal.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);targetMeta=text("",13,MUTED,false);targetTrend=text("",14,AMBER,true);
        targetPanel.addView(targetName);targetPanel.addView(targetSignal);targetPanel.addView(targetMeta);targetPanel.addView(targetTrend);
        graph=new SignalGraph(this);targetPanel.addView(graph,new LinearLayout.LayoutParams(-1,dp(150)));
        hunterStats=text("",14,MUTED,false);targetPanel.addView(hunterStats);gap(targetPanel,8);
        LinearLayout targetButtons=row();soundBtn=button("Sound off",false);ignoreBtn=button("Ignore",false);Button details=button("Info",false);Button unlock=button("Unlock",false);
        weight(targetButtons,soundBtn);weight(targetButtons,ignoreBtn);targetPanel.addView(targetButtons);LinearLayout targetMore=row();weight(targetMore,details);weight(targetMore,unlock);targetPanel.addView(targetMore);
        soundBtn.setOnClickListener(v->{audio=!audio;if(audio&&tones==null){try{tones=new ToneGenerator(AudioManager.STREAM_MUSIC,35);}catch(RuntimeException e){audio=false;}}updateTarget();});
        ignoreBtn.setOnClickListener(v->{Device d=devices.get(target);if(d!=null){toggleIgnore(d);if(ignored.contains(d.address)&&!showIgnored){target=null;audio=false;}update();}});
        details.setOnClickListener(v->{Device d=devices.get(target);if(d!=null)showDetails(d);});unlock.setOnClickListener(v->{target=null;audio=false;update();});LinearLayout tools=row();Button mark=button("Mark spot",false),cal=button("Calibrate",false);weight(tools,mark);weight(tools,cal);targetPanel.addView(tools);
        mark.setOnClickListener(v->markSpot());cal.setOnClickListener(v->calibrate());
        markerText=text("",14,MUTED,false);targetPanel.addView(markerText);
        hunterEmpty=text("Select a detected device in Bluetooth to begin tracking.",18,MUTED,true);hunterPane.addView(hunterEmpty);
        ScrollView hunterScroll=new ScrollView(this);hunterScroll.setFillViewport(false);hunterScroll.addView(targetPanel);hunterPane.addView(hunterScroll,new LinearLayout.LayoutParams(-1,0,1));targetPanel.setVisibility(View.GONE);
        TextView htip=text("Move slowly. Signal is proximity, never direction or a measured distance.",13,MUTED,false);hunterPane.addView(htip);
        gap(btPane,7);
        filter=new EditText(this);filter.setSingleLine(true);filter.setHint("Filter name, address, type");filter.setTextSize(15);filter.setTextColor(TEXT);filter.setHintTextColor(MUTED);filter.setPadding(dp(12),dp(8),dp(12),dp(8));filter.setBackground(bg(PANEL,9));btPane.addView(filter,new LinearLayout.LayoutParams(-1,dp(44)));filter.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){updateList();}public void afterTextChanged(Editable e){}});
        LinearLayout filters=row();CheckBox paired=new CheckBox(this);paired.setText("Hide paired");paired.setTextColor(TEXT);CheckBox hidden=new CheckBox(this);hidden.setText("Show ignored");hidden.setTextColor(TEXT);weight(filters,paired);weight(filters,hidden);btPane.addView(filters);
        paired.setOnCheckedChangeListener((b,c)->{hidePaired=c;updateList();});hidden.setOnCheckedChangeListener((b,c)->{showIgnored=c;updateList();});
        total=text("No devices yet",14,MUTED,true);btPane.addView(total);
        ListView list=new ListView(this);list.setDivider(new android.graphics.drawable.ColorDrawable(BG));list.setDividerHeight(dp(6));list.setCacheColorHint(Color.TRANSPARENT);listAdapter=new DeviceAdapter();list.setAdapter(listAdapter);btPane.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener((p,v,pos,id)->{if(pos<visible.size()){target=visible.get(pos).address;switchTab(2);update();}});
        list.setOnItemLongClickListener((p,v,pos,id)->{if(pos<visible.size())showDetails(visible.get(pos));return true;});
        TextView footer=text("Distances are estimates · tap to lock · hold for details",12,MUTED,false);btPane.addView(footer);
        LinearLayout toolsBar=row();Button export=button("Export",false),history=button("History",false),watchBtn=button("Watchlist",false);
        weight(toolsBar,export);weight(toolsBar,history);weight(toolsBar,watchBtn);Button privacy=button("Redact ON",false);weight(toolsBar,privacy);root.addView(toolsBar);
        privacy.setOnClickListener(v->{redact=!redact;privacy.setText(redact?"Redact ON":"Redact OFF");Toast.makeText(this,redact?"Export identifiers masked; local device, network and packet details remain visible":"Reports may contain device identifiers",Toast.LENGTH_LONG).show();renderPackets();renderNetwork();});
        export.setOnClickListener(v->exportDialog());history.setOnClickListener(v->historyDialog());watchBtn.setOnClickListener(v->watchDialog());
        buildNetwork();buildLab();buildPacketPane();buildAssessment();buildDashboard();buildTools();switchTab(6);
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
            if(!locationOn){new AlertDialog.Builder(this).setTitle("Turn on Location").setMessage("Android may require Location services for proximity scanning. SignalHunt does not read GPS. Network discovery runs only after you request it on Wi-Fi.").setPositiveButton("Settings",(d,w)->startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))).setNegativeButton("Scan anyway",(d,w)->startScanning()).show();return;}
            startScanning();
        }catch(SecurityException e){setIdle("Bluetooth permission denied. Allow Nearby devices and precise Location.");}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==WIFI_PERMISSION){if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)showWifi();return;}if(request==PERMISSIONS){if(permitted())begin();else setIdle("Allow Nearby devices and precise Location in Settings > Apps > SignalHunt > Permissions, then scan.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==ENABLE_BT){if(result==RESULT_OK)begin();else setIdle("Bluetooth was not enabled.");}else if(request==EXPORT_REQUEST)writeExport(result,data);else if(request==IMPORT_CAPTURE&&result==RESULT_OK)importCapture(data);else if((request==IMPORT_MANIFEST||request==IMPORT_APK)&&result==RESULT_OK)runAssessment(data,request==IMPORT_APK);else if((request==HASH_FILE||request==CERT_FILE)&&result==RESULT_OK)inspectSelectedFile(data,request==CERT_FILE);}
    private void startScanning(){
        if(running)return;if(reader!=null)reader.cancel();if(explorer!=null)explorer.cancel();running=true;generation++;int session=generation;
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
        String address=b.getAddress();Device d=devices.get(address);if(d==null){d=new Device(address);d.nickname=getPreferences(MODE_PRIVATE).getString("label:"+address,"");d.isNew=!known.contains(address);devices.put(address,d);}
        try{String name=b.getName();if(name!=null&&!name.trim().isEmpty()&&d.name.isEmpty())d.name=sanitize(name);d.paired=b.getBondState()==BluetoothDevice.BOND_BONDED;BluetoothClass c=b.getBluetoothClass();if(c!=null)d.deviceType=type(c.getMajorDeviceClass(),c.getDeviceClass());}catch(RuntimeException ignored){}
        return d;
    }
    private static String sanitize(String name){String clean=name.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();return clean.length()>160?clean.substring(0,160):clean;}
    private static String type(int major,int minor){
        switch(major){case 0x100:return "Computer / tablet";case 0x200:return "Phone";case 0x300:return "Network";case 0x400:return "Audio / video";case 0x500:return (minor&0x3c)==0x08?"Gamepad":(minor&0x3c)==0x04?"Joystick":"Peripheral";case 0x600:return "Imaging";case 0x700:return "Wearable";case 0x800:return "Toy";case 0x900:return "Health device";default:return "Unknown";}
    }
    private void receiveBle(ScanResult r){
        if(r==null||r.getDevice()==null)return;
        Device d=fromBluetooth(r.getDevice());d.ble=true;ScanRecord rec=r.getScanRecord();
        long received=r.getTimestampNanos();
        if(d.lastBleTimestamp>0&&received>d.lastBleTimestamp){double delta=(received-d.lastBleTimestamp)/1e6;d.intervalMs=Double.isNaN(d.intervalMs)?delta:d.intervalMs*.8+delta*.2;}
        if(received>d.lastBleTimestamp)d.lastBleTimestamp=received;
        if(Build.VERSION.SDK_INT>=26){
            d.advertising=(r.isConnectable()?"Connectable":"Non-connectable")+" · "+(r.isLegacy()?"Legacy":"Extended")+" · PHY "+phy(r.getPrimaryPhy())+" / "+phy(r.getSecondaryPhy());
            if(r.getAdvertisingSid()!=ScanResult.SID_NOT_PRESENT)d.advertising+=" · SID "+r.getAdvertisingSid();
            if(r.getPeriodicAdvertisingInterval()>0)d.advertising+=" · periodic "+(r.getPeriodicAdvertisingInterval()*1.25)+" ms";
            if(r.getTxPower()!=ScanResult.TX_POWER_NOT_PRESENT)d.tx=r.getTxPower();
        }
        if(rec!=null){
            String name=rec.getDeviceName();if(name!=null&&!name.trim().isEmpty())d.name=sanitize(name);
            if(rec.getTxPowerLevel()!=Integer.MIN_VALUE)d.tx=rec.getTxPowerLevel();
            android.util.SparseArray<byte[]> m=rec.getManufacturerSpecificData();StringBuilder companies=new StringBuilder();
            if(m!=null){for(int i=0;i<m.size();i++){if(i>0)companies.append("\n");companies.append(String.format(Locale.US,"Company 0x%04X",m.keyAt(i))).append(" · ").append(hex(m.valueAt(i)));}}
            if(companies.length()>0){d.manufacturer=companies.toString();d.company=companyName(m.keyAt(0));}
            // Do not guess battery level from arbitrary service data; standard GATT read is explicit.
            d.service=rec.getServiceUuids()==null?"":rec.getServiceUuids().toString();
            if(rec.getServiceData()!=null&&!rec.getServiceData().isEmpty()){StringBuilder data=new StringBuilder(d.service);for(Map.Entry<ParcelUuid,byte[]> e:rec.getServiceData().entrySet())data.append("\n").append(e.getKey()).append(" · ").append(hex(e.getValue()));d.service=data.toString();}
            if(rec.getBytes()!=null){d.raw=hex(rec.getBytes());d.adDecoded=decodeAD(rec.getBytes());}if(Build.VERSION.SDK_INT>=29&&rec.getServiceSolicitationUuids()!=null)d.solicitation=rec.getServiceSolicitationUuids().toString();
        }
        d.fingerprint=Assessment.fingerprint(rec==null?null:rec.getBytes(),d.service,d.deviceType,d.company);
        d.sample(r.getRssi(),true,SystemClock.elapsedRealtime());remember(d);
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
            if(!d.lastBle||!d.fresh(SystemClock.elapsedRealtime()))d.sample(i.getShortExtra(BluetoothDevice.EXTRA_RSSI,Short.MIN_VALUE),false,SystemClock.elapsedRealtime());remember(d);
        }else if(BluetoothDevice.ACTION_NAME_CHANGED.equals(a)||BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a)){
            Device d=devices.get(b.getAddress());if(d!=null){fromBluetooth(b);String name=i.getStringExtra(BluetoothDevice.EXTRA_NAME);if(name!=null&&!name.trim().isEmpty())d.name=sanitize(name);}
        }
    }};
    private void toggleIgnore(Device d){if(!ignored.add(d.address))ignored.remove(d.address);getPreferences(MODE_PRIVATE).edit().putStringSet("ignored",new HashSet<>(ignored)).apply();}
    private String distance(Device d){if(!d.fresh(SystemClock.elapsedRealtime()))return "—";double meters=SignalMath.distance(d.smooth,ref,exponent);return meters<.1?"<0.1 m":String.format(Locale.UK,"~%.1f m",meters);}
    private String age(long time){if(time==0)return "Never detected";long s=Math.max(0,(SystemClock.elapsedRealtime()-time)/1000);return s<60?s+"s ago":(s/60)+"m "+s%60+"s ago";}
    private void update(){
        if(status==null)return;
        status.setText(running?"BLE: "+bleState+"  ·  Classic: "+classicState:idleStatus);
        if(!running&&bluetooth==null)status.setText("No Bluetooth adapter available.");
        scanBtn.setEnabled(!running);stopBtn.setEnabled(running);scanBtn.setText(running?"Scanning…":"Start scan");
        long sec=Math.max(0,(deadline-System.currentTimeMillis()+999)/1000);
        countdown.setText(String.format(Locale.UK,"%02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60));updateList();updateTarget();checkWatch();if(lan!=null)lan.check();if(activeTab==6)renderDashboard();
    }
    private void updateList(){
        if(listAdapter==null)return;
        String q=filter.getText().toString().toLowerCase(Locale.ROOT);long now=SystemClock.elapsedRealtime();
        visible.clear();int active=0,hidden=0;
        for(Device d:devices.values()){if(d.fresh(now))active++;if(ignored.contains(d.address))hidden++;if(!showIgnored&&ignored.contains(d.address)||hidePaired&&d.paired)continue;if(!(d.label()+" "+d.name+" "+d.address+" "+d.deviceType+" "+d.company+" "+d.manufacturer+" "+d.fingerprint).toLowerCase(Locale.ROOT).contains(q))continue;visible.add(d);}
        Collections.sort(visible,(a,b)->{int f=Boolean.compare(b.fresh(now),a.fresh(now));if(f!=0)return f;double ar=Double.isNaN(a.smooth)?-999:a.smooth,br=Double.isNaN(b.smooth)?-999:b.smooth;int s=Double.compare(br,ar);return s!=0?s:a.address.compareTo(b.address);});
        total.setText(active+" live signals · "+visible.size()+" shown · "+hidden+" ignored");
        listAdapter.notifyDataSetChanged();
    }
    private void updateTarget(){
        Device d=devices.get(target);if(d==null){targetPanel.setVisibility(View.GONE);hunterEmpty.setVisibility(View.VISIBLE);targetWasFresh=false;previousTarget=null;return;}
        hunterEmpty.setVisibility(View.GONE);
        targetPanel.setVisibility(View.VISIBLE);targetName.setText(d.label()+" · "+d.protocol());
        long now=SystemClock.elapsedRealtime();boolean fresh=d.fresh(now);
        targetSignal.setText(fresh?Math.round(d.smooth)+" dBm  "+distance(d):"—  No current RSSI");
        targetMeta.setText(d.address+" · Peak "+(d.peak==-128?"—":d.peak+" dBm")+" · "+age(d.lastSeen));
        double previous=d.history.size()<2?d.smooth:d.history.get(Math.max(0,d.history.size()-5));double change=d.smooth-previous;
        targetTrend.setText(fresh?SignalMath.proximity(d.smooth)+(change>3?" · Getting stronger":change< -3?" · Getting weaker":" · Steady"):d.lastSeen>0?"Signal stale — move slowly or wait for next inquiry":"Known device — not detected live");
        if(!Objects.equals(previousTarget,target)){targetWasFresh=false;previousTarget=target;}
        if(running&&targetWasFresh&&!fresh){Toast.makeText(this,"Target signal lost",Toast.LENGTH_SHORT).show();if(audio&&tones!=null)tones.startTone(ToneGenerator.TONE_PROP_NACK,160);}
        targetWasFresh=fresh;
        hunterStats.setText(stats(d)+"\nCalibration "+ref+" dBm @ 1 m · n="+exponent);
        markerText.setText(marks.isEmpty()?"No search spots marked.":TextUtils.join("\n",marks));
        soundBtn.setText(audio?"Sound on":"Sound off");ignoreBtn.setText(ignored.contains(d.address)?"Unignore":"Ignore");graph.invalidate();
    }
    private void showDetails(Device d){
        String info="Advertised name: "+(d.name.isEmpty()?"Unknown":d.name)+"\nAddress: "+d.address+"\nProtocol: "+d.protocol()+"\nType: "+d.deviceType+"\nPaired: "+d.paired+"\nIP: Not observed via Bluetooth; may not have an IP.\nManufacturer: "+(d.company.isEmpty()?"Unknown":d.company)+"\nLast seen: "+age(d.lastDetected)+"\nFirst seen: "+age(d.firstSeen)+"\n"+stats(d)+"\nDistance: "+distance(d)+"\nTX power: "+(d.tx==Integer.MIN_VALUE?"—":d.tx+" dBm")+"\nAdvertising: "+d.advertising+"\nObserved packet gap: "+(Double.isNaN(d.intervalMs)?"—":String.format(Locale.UK,"%.0f ms",d.intervalMs))+"\nBattery: "+(d.battery==null?"Unknown":d.battery+"% ("+d.batterySource+")")+"\n\nManufacturer data:\n"+(d.manufacturer.isEmpty()?"Not advertised":d.manufacturer)+"\n\nService UUIDs / data:\n"+(d.service.isEmpty()?"Not advertised":d.service)+"\n\nRaw advertising packet:\n"+(d.raw.isEmpty()?"Not available":d.raw)+"\n\nAddresses may rotate. Observed packet gap is not the transmitter's guaranteed interval.";
        info+="\n\nIdentification clue: "+d.fingerprint+"\nAdvertised metadata is self-reported; exact model, apps and owner cannot be verified by this scan.\n\nSolicitation UUIDs:\n"+d.solicitation+"\n\nDecoded AD structures:\n"+d.adDecoded;
        LinearLayout box=column();box.setPadding(dp(18),dp(8),dp(18),dp(8));
        ScrollView scroll=new ScrollView(this);TextView display=text(info,14,TEXT,false);display.setTextIsSelectable(true);scroll.addView(display);box.addView(scroll,new LinearLayout.LayoutParams(-1,dp(280)));
        LinearLayout actions=row();Button lock=button("Track",true),rename=button("Label",false),ignore=button(ignored.contains(d.address)?"Restore":"Ignore",false);weight(actions,lock);weight(actions,rename);weight(actions,ignore);box.addView(actions);
        LinearLayout more=row();Button w=button(watch.contains(d.address)?"Unwatch":"Watch",false),battery=button("Read battery",false);weight(more,w);weight(more,battery);box.addView(more);
        Button gatt=button("GATT explorer",false);box.addView(gatt);box.addView(text("Battery and GATT require a paired BLE device that exposes the relevant services.",12,MUTED,false));
        Button assess=button("Assess device",false);box.addView(assess);
        ScrollView allDetails=new ScrollView(this);allDetails.addView(box);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(d.label()).setView(allDetails).setNegativeButton("Close",null).create();
        assess.setOnClickListener(v->{dlg.dismiss();assessDevice(d);});
        lock.setOnClickListener(v->{dlg.dismiss();target=d.address;switchTab(2);update();});
        rename.setOnClickListener(v->{dlg.dismiss();rename(d);});
        ignore.setOnClickListener(v->{toggleIgnore(d);if(d.address.equals(target)&&ignored.contains(d.address)&&!showIgnored){target=null;audio=false;}dlg.dismiss();update();});
        w.setOnClickListener(v->{if(!watch.add(d.address))watch.remove(d.address);persistSet("watch",watch);dlg.dismiss();update();});
        battery.setOnClickListener(v->{dlg.dismiss();readBattery(d);});gatt.setOnClickListener(v->{dlg.dismiss();inspectGatt(d);});dlg.show();
    }
    private void assessDevice(Device d){
        String report="IDENTIFICATION EVIDENCE\n"+d.fingerprint+"\nTransport: "+d.protocol()+"\nPaired: "+d.paired+"\nAdvertising: "+d.advertising+"\n\nAn advertised service or a pairing does not prove a vulnerability. IP, owner, installed apps and screen contents are not established by Bluetooth advertisements.\n\nAvailable assessment actions:";
        new AlertDialog.Builder(this).setTitle("Device assessment").setMessage(report).setPositiveButton("GATT inventory",(x,w)->inspectGatt(d)).setNeutralButton("Battery read",(x,w)->readBattery(d)).setNegativeButton("Close",null).show();
    }
    private void switchTab(int i){
        if(activeTab==3&&i!=3&&labInput!=null){labInput.setText("");labOutput.setText("");}if(activeTab==7&&i!=7&&!fileBusy&&toolsInput!=null){toolsInput.setText("");toolsOutput.setText("");}activeTab=i;dashboardPane.setVisibility(i==6?View.VISIBLE:View.GONE);toolsPane.setVisibility(i==7?View.VISIBLE:View.GONE);assessmentPane.setVisibility(i==5?View.VISIBLE:View.GONE);packetPane.setVisibility(i==4?View.VISIBLE:View.GONE);labPane.setVisibility(i==3?View.VISIBLE:View.GONE);btPane.setVisibility(i==0?View.VISIBLE:View.GONE);networkPane.setVisibility(i==1?View.VISIBLE:View.GONE);hunterPane.setVisibility(i==2?View.VISIBLE:View.GONE);
        for(int j=0;j<tabButtons.length;j++){tabButtons[j].setBackgroundTintList(android.content.res.ColorStateList.valueOf(j==i?GREEN:PANEL));tabButtons[j].setTextColor(j==i?BG:TEXT);}
        if(i==1)renderNetwork();if(i==2)updateTarget();if(i==4)renderPackets();if(i==6)renderDashboard();
    }
    private void buildDashboard(){
        ScrollView scroll=new ScrollView(this);LinearLayout box=column();scroll.addView(box);dashboardPane.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        box.addView(text("COMMAND CENTRE",23,GREEN,true));
        box.addView(text("Local observations • authorized diagnostics • offline analysis",13,MUTED,false));gap(box,12);
        dashboardStats=text("",17,TEXT,true);dashboardStats.setBackground(bg(PANEL,12));dashboardStats.setPadding(dp(14),dp(14),dp(14),dp(14));box.addView(dashboardStats);gap(box,12);
        String[] names={"Find Bluetooth devices","Inspect known network services","Review packet captures","Audit an APK or manifest","File integrity & certificate tools","Offline networking & hash lab"};
        int[] tabs={0,1,4,5,7,3};
        for(int j=0;j<names.length;j++){final int t=tabs[j];Button b=button(names[j],j==0);box.addView(b);b.setOnClickListener(v->switchTab(t));}
        gap(box,10);box.addView(text("Reports are redacted by default. Bluetooth-only devices may not have an IP; observed IPs do not identify a person's apps or accounts.",13,MUTED,false));
    }
    private void renderDashboard(){
        if(dashboardStats==null)return;int live=0;long now=SystemClock.elapsedRealtime();for(Device d:devices.values())if(d.fresh(now))live++;
        dashboardStats.setText("BLUETOOTH   "+live+" live / "+devices.size()+" seen\nNETWORK     "+lan.entries().size()+" advertised services\nPACKETS     "+packets.size()+" imported records\nSTATUS      "+(running?"Bluetooth scan active":"Ready")+"\nEXPORT      "+(redact?"Identifiers redacted":"Identifiers visible"));
    }
    private void buildTools(){
        ScrollView scroll=new ScrollView(this);LinearLayout box=column();scroll.addView(box);toolsPane.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        box.addView(text("ANALYSIS TOOLS",22,GREEN,true));box.addView(text("Analyse local files, packet statistics and non-sensitive lab data. Nothing is uploaded.",13,MUTED,false));gap(box,8);
        toolsInput=new EditText(this);toolsInput.setHint("Sample text or expected SHA-256");toolsInput.setTextColor(TEXT);toolsInput.setHintTextColor(MUTED);toolsInput.setSingleLine(true);toolsInput.setSaveEnabled(false);toolsInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);if(Build.VERSION.SDK_INT>=26)toolsInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);toolsInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});box.addView(toolsInput);
        Button enc=button("Text conversion",false),digest=button("SHA-256 file / verify",false),cert=button("Inspect X.509 certificate file",false),summary=button("Traffic statistics",true),save=button("Set packet baseline",false),compare=button("Compare with baseline",false),sample=button("Defensive scenario lab",false),clear=button("Clear tools",false);
        for(Button b:new Button[]{enc,digest,cert,summary,save,compare,sample,clear})box.addView(b);
        toolsOutput=text("",14,TEXT,false);toolsOutput.setTextIsSelectable(true);box.addView(toolsOutput);
        enc.setOnClickListener(v->{if(fileBusy)return;String[] options={"Hex encode","Hex decode","Base64 encode","Base64 decode","URL encode","URL decode"};new AlertDialog.Builder(this).setTitle("Convert sample text").setItems(options,(d,i)->{try{String t=toolsInput.getText().toString(),out;switch(i){case 0:out=SuiteTools.hexEncode(t);break;case 1:out=SuiteTools.hexDecode(t);break;case 2:out=android.util.Base64.encodeToString(t.getBytes(StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);break;case 3:out=SuiteTools.utf8(android.util.Base64.decode(t,android.util.Base64.DEFAULT));break;case 4:out=java.net.URLEncoder.encode(t,"UTF-8");break;default:out=java.net.URLDecoder.decode(t,"UTF-8");}toolsOutput.setText(out);}catch(Exception e){toolsOutput.setText("Invalid input: "+Assessment.clean(e.getMessage()));}}).show();});
        digest.setOnClickListener(v->{if(!fileBusy){expectedFileHash=toolsInput.getText().toString().trim();openAssessment(HASH_FILE);}});
        cert.setOnClickListener(v->{if(!fileBusy)openAssessment(CERT_FILE);});
        summary.setOnClickListener(v->{if(!fileBusy)toolsOutput.setText(packets.isEmpty()?"Import an authorized packet capture in Packets first.":SuiteTools.stats(packets).display());});
        save.setOnClickListener(v->{if(!fileBusy){if(packets.isEmpty())toolsOutput.setText("Import a baseline capture first.");else{baseline=SuiteTools.stats(packets);toolsOutput.setText("Baseline saved in memory: "+baseline.packets+" records. Import another capture to compare.");}}});
        compare.setOnClickListener(v->{if(!fileBusy)toolsOutput.setText(baseline==null||packets.isEmpty()?"Set a baseline and import another capture first.":SuiteTools.compare(baseline,SuiteTools.stats(packets)));});
        sample.setOnClickListener(v->{if(fileBusy)return;String[] scenarios={"Unexpected ARP changes","Certificate expiry","Exposed Android component"};String[] answers={"Check trusted router and DHCP logs, expected asset changes and switch security alerts. A change may be legitimate; confirm before isolating a host.","Review the certificate dates and renewal process. Check the actual service with an approved management tool and renew the certificate through its owner.","Inspect the supplied manifest for exported components, permission enforcement and intended public access. An exported component alone is not a vulnerability."};new AlertDialog.Builder(this).setTitle("Synthetic incident triage").setItems(scenarios,(d,i)->toolsOutput.setText("FICTIONAL LAB SCENARIO\n"+scenarios[i]+"\n\n"+answers[i]+"\n\nNo network traffic sent.")).show();});
        clear.setOnClickListener(v->{if(!fileBusy){toolsInput.setText("");toolsOutput.setText("");baseline=null;expectedFileHash="";}});
    }
    private void inspectSelectedFile(Intent data,boolean certificate){
        if(data==null||data.getData()==null||fileBusy)return;fileBusy=true;String expected=expectedFileHash;expectedFileHash="";toolsOutput.setText("Reading selected file locally…");android.net.Uri uri=data.getData();
        new Thread(()->{String result;try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Cannot open selected file");result=certificate?SuiteTools.certificate(new ByteArrayInputStream(Assessment.readBounded(in,1024*1024))):SuiteTools.verify(SuiteTools.sha256(in),expected);}catch(Exception e){result="File review failed: "+Assessment.clean(e.getMessage());}final String report=result;main.post(()->{if(isFinishing()||isDestroyed())return;fileBusy=false;toolsOutput.setText(report);});},"signalhunt-file-review").start();
    }
    private void buildAssessment(){
        ScrollView scroll=new ScrollView(this);LinearLayout box=column();scroll.addView(box);assessmentPane.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        box.addView(text("SECURITY ASSESSMENT",22,GREEN,true));
        box.addView(text("Review your own device and supplied lab applications without installing or executing them. Findings explain what to verify next.",14,MUTED,false));gap(box,10);
        Button local=button("Inspect this phone",true),apk=button("Audit APK file",false),xml=button("Audit decoded manifest (XML)",false),demo=button("Run example lab",false),help=button("How to use SignalHunt",false),simulation=button("Permission lab simulation",false),clear=button("Clear assessment",false);
        for(Button b:new Button[]{local,apk,xml,demo,simulation,help,clear})box.addView(b);
        assessmentOutput=text("Choose an assessment above.",14,TEXT,false);assessmentOutput.setTextIsSelectable(true);box.addView(assessmentOutput);gap(box,12);
        local.setOnClickListener(v->{if(!assessmentBusy)assessmentOutput.setText(Assessment.ownDevice(this));});
        apk.setOnClickListener(v->openAssessment(IMPORT_APK));xml.setOnClickListener(v->openAssessment(IMPORT_MANIFEST));
        demo.setOnClickListener(v->{if(!assessmentBusy)try{assessmentOutput.setText(Assessment.xml(Assessment.DEMO.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){assessmentOutput.setText("Example error: "+Assessment.clean(e.getMessage()));}});
        simulation.setOnClickListener(v->{if(!assessmentBusy)new AlertDialog.Builder(this).setTitle("Simulated lab device").setMessage("This fictional device has a protected lamp command. Try a request without a grant, then try a request with a local simulated grant. No Bluetooth or network traffic is sent.").setNegativeButton("No grant",(x,w)->assessmentOutput.setText("SIMULATION • no remote target\nRequest: lamp on\nPermission: not granted\nResult: denied; lamp remains off.")).setPositiveButton("Simulated grant",(x,w)->assessmentOutput.setText("SIMULATION • no remote target\nRequest: lamp on\nPermission: granted by lab owner\nResult: allowed; fictional lamp on.")).show();});
        clear.setOnClickListener(v->{if(!assessmentBusy)assessmentOutput.setText("Choose an assessment above.");});
        help.setOnClickListener(v->{if(!assessmentBusy)assessmentOutput.setText("1. BLE: Start scan, then tap a device to track it; hold to inspect evidence.\n2. Network: discover advertised services on your authorized Wi-Fi.\n3. Packets: import a lab PCAP or Bluetooth HCI log.\n4. Audit: select your lab APK or decoded AndroidManifest.xml. Review declared permissions, exported components and configuration.\n5. Lab: calculate hashes, subnet ranges and DNS.\n\nReview items require manual confirmation. Bluetooth clues are not verified model names. Redaction masks reports, not your network identity. Audit reports stay on screen and can be cleared.");});
    }
    private void openAssessment(int request){
        if(assessmentBusy)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,request);
    }
    private void runAssessment(Intent data,boolean apk){
        if(data==null||data.getData()==null||assessmentBusy)return;
        assessmentBusy=true;assessmentOutput.setText("Reading selected file locally…");android.net.Uri uri=data.getData();
        new Thread(()->{
            String report;
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("Cannot open selected file");
                report=apk?Assessment.apk(this,in):Assessment.xml(Assessment.readBounded(in,Assessment.MAX_XML));
            }catch(Exception e){report="Assessment failed: "+Assessment.clean(e.getMessage());}
            final String result=report;main.post(()->{if(isDestroyed()||isFinishing())return;assessmentBusy=false;assessmentOutput.setText(result);});
        },"signalhunt-assessment").start();
    }
    private void buildLab(){
        ScrollView scroll=new ScrollView(this);LinearLayout box=column();scroll.addView(box);labPane.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        box.addView(text("Offline lab",22,TEXT,true));box.addView(text("Generate hashes from sample data and assess test passwords. Nothing is saved, sent or tested against real accounts.",14,MUTED,false));gap(box,12);
        labInput=new EditText(this);labInput.setTextColor(TEXT);labInput.setHintTextColor(MUTED);labInput.setBackground(bg(PANEL,10));labInput.setPadding(dp(12),dp(12),dp(12),dp(12));labInput.setHint("Enter non-sensitive lab sample");labInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);labInput.setSingleLine(true);labInput.setSaveEnabled(false);labInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4096)});if(Build.VERSION.SDK_INT>=26)labInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);box.addView(labInput);
        LinearLayout buttons=row();Button hash=button("Hash sample",true),check=button("Assess strength",false);weight(buttons,hash);weight(buttons,check);box.addView(buttons);
        labOutput=text("",15,GREEN,false);labOutput.setTextIsSelectable(true);labOutput.setTypeface(Typeface.MONOSPACE);box.addView(labOutput);gap(box,8);
        Button clear=button("Clear lab input",false);box.addView(clear);clear.setOnClickListener(v->{labInput.setText("");labOutput.setText("");});
        hash.setOnClickListener(v->{String input=labInput.getText().toString();if(input.length()>100000){labOutput.setText("Sample too large");return;}labOutput.setText("SHA-256\n"+LabTools.digest("SHA-256",input)+"\n\nSHA-512\n"+LabTools.digest("SHA-512",input)+"\n\nHashes illustrate integrity; do not use unsalted general hashes for password storage.");});
        check.setOnClickListener(v->{labOutput.setText(LabTools.assess(labInput.getText().toString()));});
        LinearLayout netTools=row();Button subnet=button("IPv4 subnet",false),dns=button("DNS lookup",false);weight(netTools,subnet);weight(netTools,dns);box.addView(netTools);
        subnet.setOnClickListener(v->{try{labOutput.setText(subnetCalc(labInput.getText().toString()));}catch(RuntimeException e){labOutput.setText("Use IPv4 CIDR, e.g. 192.168.1.10/24");}});
        dns.setOnClickListener(v->{String host=labInput.getText().toString().trim();if(host.isEmpty()||host.length()>253)return;new AlertDialog.Builder(this).setTitle("DNS lookup").setMessage("Send this hostname to your configured DNS resolver?").setPositiveButton("Resolve",(d,w)->new Thread(()->{try{java.net.InetAddress[] answers=java.net.InetAddress.getAllByName(host);main.post(()->{if(activeTab!=3)return;StringBuilder b=new StringBuilder();for(java.net.InetAddress a:answers)b.append(a.getHostAddress()).append("\n");labOutput.setText(b.toString());});}catch(Exception e){main.post(()->{if(activeTab==3)labOutput.setText("DNS lookup failed");});}}).start()).setNegativeButton("Cancel",null).show();});
        gap(box,16);box.addView(text("Assessment notes",17,TEXT,true));box.addView(text("This is a simple length/pattern heuristic, not a measured cracking time or guarantee. Use a deliberately invented test password, not a real credential. Lab input clears on tab change and app backgrounding.",14,MUTED,false));
    }
    private void buildNetwork(){
        networkPane.addView(text("Network inventory",22,TEXT,true));
        lanSummary=text("",14,MUTED,false);networkPane.addView(lanSummary);gap(networkPane,10);
        LinearLayout actions=row();networkScan=button("Discover services",true);networkStop=button("Stop",false);weight(actions,networkScan);weight(actions,networkStop);networkPane.addView(actions);
        networkScan.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Discover local Wi-Fi services?").setMessage("Only use on a network you own or have permission to assess. This queries DNS-SD advertisements; it does not scan ports, inspect traffic or connect to services.").setPositiveButton("Authorized · discover",(d,w)->lan.start()).setNegativeButton("Cancel",null).show());
        networkStop.setOnClickListener(v->lan.stop());Button wifi=button("Wi-Fi survey",false);networkPane.addView(wifi);wifi.setOnClickListener(v->showWifi());
        lanStatus=text("",14,AMBER,true);networkPane.addView(lanStatus);gap(networkPane,8);
        ScrollView scroll=new ScrollView(this);lanRows=column();scroll.addView(lanRows);networkPane.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        networkPane.addView(text("Live IPs visible; report exports are redacted by default. Only advertised services are shown, not every host.",13,MUTED,false));renderNetwork();
    }
    private void renderNetwork(){
        if(lanRows==null)return;lanSummary.setText(lan.summary());lanStatus.setText(lan.status());networkScan.setEnabled(!lan.running());networkStop.setEnabled(lan.running());lanRows.removeAllViews();
        List<LanDiscovery.Entry> entries=lan.entries();if(entries.isEmpty()){lanRows.addView(text("No advertised services yet. Start discovery on an authorized Wi-Fi network.",16,MUTED,false));return;}
        Collections.sort(entries,(a,b)->a.address.compareTo(b.address));
        for(LanDiscovery.Entry e:entries){
            LinearLayout card=column();card.setBackground(bg(PANEL,12));card.setPadding(dp(13),dp(12),dp(13),dp(12));
            card.addView(text(sanitize(e.name),17,TEXT,true));card.addView(text(e.address,17,GREEN,true));card.addView(text(sanitize(e.type)+" · advertised port "+e.port+(e.available?"":" · lost during discovery"),13,MUTED,false));
            card.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(sanitize(e.name)).setMessage("IP: "+e.address+"\nAdvertised service: "+e.type+"\nAdvertised port: "+e.port+"\nResolved: "+new java.util.Date(e.seen)+"\n\nThis is advertised DNS-SD data, not proof that a service is open or a device is reachable.").setPositiveButton("Close",null).show());
            lanRows.addView(card);gap(lanRows,7);
        }
    }
    private static String companyName(int id){
        String n;
        switch(id){case 0x0000:n="Ericsson";break;case 0x0001:n="Nokia";break;case 0x0002:n="Intel";break;case 0x0006:n="Microsoft";break;case 0x0008:n="Motorola";break;case 0x000a:n="Qualcomm";break;case 0x000d:n="Texas Instruments";break;case 0x000f:n="Broadcom";break;case 0x004c:n="Apple";break;case 0x0059:n="Nordic Semiconductor";break;case 0x0075:n="Samsung";break;case 0x00e0:n="Google";break;default:n="Unknown company";}
        return n+String.format(Locale.US," (0x%04X)",id);
    }
    private static String phy(int code){switch(code){case 0:return "—";case 1:return "1M";case 2:return "2M";case 3:return "Coded";default:return "Unknown";}}
    private static String stats(Device d){
        if(d.samples==0)return "No RSSI samples";
        double mean=d.sum/d.samples,sd=Math.sqrt(Math.max(0,d.sumSq/d.samples-mean*mean));
        return String.format(Locale.UK,"Raw %d · min %d · peak %d dBm\nAvg %.1f · SD %.1f dB · %d samples",d.rssi,d.min,d.peak,mean,sd,d.samples);
    }
    private void persistSet(String key,Set<String> values){getPreferences(MODE_PRIVATE).edit().putStringSet(key,new HashSet<>(values)).apply();}
    private void remember(Device d){
        if(d.lastDetected>0&&known.size()<5000&&known.add(d.address))persistSet("known",known);
    }
    private void checkWatch(){
        if(!running){watchPresent.clear();return;}
        long now=SystemClock.elapsedRealtime();
        for(String a:watch){Device d=devices.get(a);boolean fresh=d!=null&&d.fresh(now);if(fresh&&watchPresent.add(a))Toast.makeText(this,"Watchlist detected: "+d.label(),Toast.LENGTH_SHORT).show();if(!fresh)watchPresent.remove(a);}
    }
    private void rename(Device d){
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(d.nickname);input.setHint("Local nickname");
        new AlertDialog.Builder(this).setTitle("Label "+d.label()).setView(input).setPositiveButton("Save",(x,w)->{d.nickname=sanitize(input.getText().toString());getPreferences(MODE_PRIVATE).edit().putString("label:"+d.address,d.nickname).apply();update();}).setNegativeButton("Cancel",null).show();
    }
    private void watchDialog(){
        if(watch.isEmpty()){new AlertDialog.Builder(this).setTitle("Watchlist").setMessage("Long-press a Bluetooth device and tap Watch. Alerts appear while scanning in the foreground.").setPositiveButton("Close",null).show();return;}
        ArrayList<String> ids=new ArrayList<>(watch);String[] names=new String[ids.size()];for(int i=0;i<ids.size();i++){Device d=devices.get(ids.get(i));names[i]=(d==null?ids.get(i):d.label()+" · "+d.address);}
        new AlertDialog.Builder(this).setTitle("Watchlist · select to remove").setItems(names,(dlg,i)->{watch.remove(ids.get(i));watchPresent.remove(ids.get(i));persistSet("watch",watch);update();}).setNegativeButton("Close",null).show();
    }
    private void markSpot(){
        Device d=devices.get(target);if(d==null||!d.fresh(SystemClock.elapsedRealtime())){Toast.makeText(this,"A fresh target signal is required",Toast.LENGTH_SHORT).show();return;}
        EditText input=new EditText(this);input.setSingleLine(true);input.setText("Spot "+(marks.size()+1));
        new AlertDialog.Builder(this).setTitle("Mark current position").setView(input).setPositiveButton("Save",(x,w)->{if(d.fresh(SystemClock.elapsedRealtime())){if(marks.size()>=100)marks.remove(0);marks.add(sanitize(input.getText().toString())+" · "+d.label()+" · "+Math.round(d.smooth)+" dBm · "+distance(d));updateTarget();}}).setNegativeButton("Cancel",null).show();
    }
    private void calibrate(){
        LinearLayout box=column();box.setPadding(dp(18),0,dp(18),0);box.addView(text("RSSI measured at 1 metre (dBm)",14,MUTED,false));EditText r=new EditText(this);r.setInputType(8194|4096);r.setText(String.valueOf(ref));box.addView(r);box.addView(text("Path-loss exponent (1–6)",14,MUTED,false));EditText e=new EditText(this);e.setInputType(8194);e.setText(String.valueOf(exponent));box.addView(e);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Distance calibration").setView(box).setPositiveButton("Save",null).setNeutralButton("Defaults",(x,w)->{ref=-59;exponent=2.5;saveCalibration();}).setNegativeButton("Cancel",null).create();
        dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{double rv=Double.parseDouble(r.getText().toString()),ev=Double.parseDouble(e.getText().toString());if(!(rv>=-95&&rv<=-20&&ev>=1&&ev<=6))throw new IllegalArgumentException();ref=rv;exponent=ev;saveCalibration();dialog.dismiss();}catch(RuntimeException ex){r.setError("Use -95 to -20 dBm and exponent 1–6");}}));dialog.show();
    }
    private void saveCalibration(){getPreferences(MODE_PRIVATE).edit().putFloat("ref",(float)ref).putFloat("exponent",(float)exponent).apply();update();}
    private boolean canInspect(Device d){
        if(!permitted()){new AlertDialog.Builder(this).setTitle("Bluetooth permission required").setMessage("Allow Nearby devices and Location for scanning and paired device access in Settings.").setPositiveButton("OK",null).show();return false;}
        if(!d.ble||!d.paired){new AlertDialog.Builder(this).setTitle("Paired BLE device required").setMessage("Use Android Bluetooth settings to pair with your own compatible device first. Classic-only devices and unpaired devices cannot be queried by this tool.").setPositiveButton("OK",null).show();return false;}
        return true;
    }
    private void connectionProgress(String title,Runnable cancel){
        closeConnectionDialog();
        connectionDialog=new AlertDialog.Builder(this).setTitle(title).setMessage("Connecting and discovering services… up to 15 seconds.").setNegativeButton("Cancel",(x,w)->{cancel.run();connectionDialog=null;}).setCancelable(false).create();
        connectionDialog.show();
    }
    private void closeConnectionDialog(){if(connectionDialog!=null){connectionDialog.dismiss();connectionDialog=null;}}
    private void readBattery(Device d){
        if(!canInspect(d))return;
        new AlertDialog.Builder(this).setTitle("Read battery from "+d.label()+"?").setMessage("Confirm this is your device or an authorized paired lab device. Discovery will stop temporarily. Reads the standard Battery Level characteristic only.").setPositiveButton("Read",(x,w)->{
            if(running)stop();explorer.cancel();connectionProgress("Reading battery",()->reader.cancel());
            try{reader.start(this,bluetooth.getRemoteDevice(d.address),(msg,value)->{closeConnectionDialog();if(value!=null){d.battery=value;d.batterySource="Standard GATT read";}update();if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle(d.label()).setMessage(msg+(value==null?"\n\nSome devices do not expose a readable standard battery characteristic.":"\n\nBattery: "+value+"%")).setPositiveButton("OK",null).show();});}catch(RuntimeException ex){closeConnectionDialog();new AlertDialog.Builder(this).setTitle("Battery read failed").setMessage("Bluetooth unavailable: "+ex.getClass().getSimpleName()).setPositiveButton("OK",null).show();}
        }).setNegativeButton("Cancel",null).show();
    }
    private JSONObject snapshot(){
        JSONObject root=new JSONObject();JSONArray bt=new JSONArray(),network=new JSONArray(),spots=new JSONArray();
        try{
            root.put("schema","signalhunt-v3");root.put("redacted",redact);root.put("capturedAt",new java.util.Date().toString());root.put("referenceDbm",ref);root.put("pathLoss",exponent);
            for(Device d:devices.values()){JSONObject o=new JSONObject();o.put("label",mask(d.label()));o.put("advertisedName",mask(d.name));o.put("address",mask(d.address));o.put("protocol",d.protocol());o.put("paired",d.paired);o.put("type",d.deviceType);o.put("identificationClue",d.fingerprint);o.put("company",d.company);o.put("advertising",d.advertising);o.put("txPower",d.tx==Integer.MIN_VALUE?JSONObject.NULL:d.tx);o.put("batteryPercent",d.battery==null?JSONObject.NULL:d.battery);o.put("samples",d.samples);o.put("lastSeen",age(d.lastDetected));o.put("fresh",d.fresh(SystemClock.elapsedRealtime()));o.put("rawRssi",d.samples==0?JSONObject.NULL:d.rssi);o.put("smoothedRssi",d.samples==0?JSONObject.NULL:d.smooth);o.put("minimumRssi",d.samples==0?JSONObject.NULL:d.min);o.put("peakRssi",d.samples==0?JSONObject.NULL:d.peak);o.put("meanRssi",d.samples==0?JSONObject.NULL:d.sum/d.samples);o.put("packetGapMs",Double.isNaN(d.intervalMs)?JSONObject.NULL:d.intervalMs);o.put("estimate",distance(d));if(!redact){o.put("manufacturerData",d.manufacturer);o.put("serviceData",d.service);o.put("rawPacket",d.raw);o.put("adDecoded",d.adDecoded);o.put("solicitation",d.solicitation);}o.put("watched",watch.contains(d.address));o.put("ignored",ignored.contains(d.address));bt.put(o);}
            for(LanDiscovery.Entry e:lan.entries()){JSONObject o=new JSONObject();o.put("name",mask(e.name));o.put("ip",mask(e.address));o.put("service",e.type);o.put("advertisedPort",e.port);o.put("resolvedAt",new java.util.Date(e.seen).toString());network.put(o);}
            if(!redact)for(String m:marks)spots.put(m);root.put("bluetooth",bt);root.put("network",network);root.put("searchSpots",spots);root.put("packets",packetJson());root.put("traffic_summary",trafficSummaryJson());
        }catch(JSONException ignored){}return root;
    }
    private static String csv(String v){
        if(v==null)v="";
        String trimmed=v.trim();
        if(!trimmed.isEmpty()&&"=+@-".indexOf(trimmed.charAt(0))>=0&&!trimmed.matches("-?\\d+(\\.\\d+)?"))v="'"+v;
        if(v.startsWith("\t")||v.startsWith("\r")||v.startsWith("\n"))v="'"+v;
        return "\""+v.replace("\"","\"\"")+"\"";
    }
    private String csvReport(JSONObject root){
        StringBuilder s=new StringBuilder("kind,name,address_or_ip,protocol_or_service,signal_dbm,distance,advertised_port,company\r\n");
        JSONArray bt=root.optJSONArray("bluetooth"),network=root.optJSONArray("network");
        for(int i=0;bt!=null&&i<bt.length();i++){JSONObject o=bt.optJSONObject(i);s.append(TextUtils.join(",",new String[]{csv("Bluetooth"),csv(o.optString("label")),csv(o.optString("address")),csv(o.optString("protocol")),csv(o.optString("smoothedRssi","")),csv(o.optString("estimate")),csv(""),csv(o.optString("company"))})).append("\r\n");}
        for(int i=0;network!=null&&i<network.length();i++){JSONObject o=network.optJSONObject(i);s.append(TextUtils.join(",",new String[]{csv("Network"),csv(o.optString("name")),csv(o.optString("ip")),csv(o.optString("service")),csv(""),csv(""),csv(o.optString("advertisedPort")),csv("")})).append("\r\n");}
        return s.toString();
    }
    private void exportDialog(){
        final JSONObject report=snapshot();new AlertDialog.Builder(this).setTitle("Session report").setItems(new String[]{"Save snapshot to history","Export JSON","Export CSV"},(d,i)->{if(i==0)saveHistory(report);else exportReport(report,i==2);}).setNegativeButton("Cancel",null).show();
    }
    private void saveHistory(JSONObject report){
        String value=report.toString();if(value.length()>1000000){Toast.makeText(this,"Snapshot too large for local history; export JSON instead.",Toast.LENGTH_LONG).show();return;}
        capturedHistory.add(0,value);while(capturedHistory.size()>10)capturedHistory.remove(capturedHistory.size()-1);
        JSONArray a=new JSONArray(capturedHistory);getPreferences(MODE_PRIVATE).edit().putString("history",a.toString()).apply();Toast.makeText(this,"Snapshot saved locally",Toast.LENGTH_SHORT).show();
    }
    private void historyDialog(){
        if(capturedHistory.isEmpty()){new AlertDialog.Builder(this).setTitle("Session history").setMessage("Use Export → Save snapshot to history. Up to ten reports are kept locally.").setPositiveButton("Close",null).show();return;}
        String[] names=new String[capturedHistory.size()];for(int i=0;i<names.length;i++){try{JSONObject o=new JSONObject(capturedHistory.get(i));names[i]=o.optString("capturedAt")+" · "+o.optJSONArray("bluetooth").length()+" BT";}catch(Exception ex){names[i]="Saved report";}}
        new AlertDialog.Builder(this).setTitle("Session history").setItems(names,(d,i)->{try{JSONObject report=new JSONObject(capturedHistory.get(i));if(redact&&!report.optBoolean("redacted",false)){Toast.makeText(this,"Turn redaction off to access this previously unredacted snapshot.",Toast.LENGTH_LONG).show();return;}new AlertDialog.Builder(this).setTitle(names[i]).setItems(new String[]{"Review report","Export JSON","Export CSV","Delete snapshot"},(x,j)->{if(j==0){new AlertDialog.Builder(this).setTitle("Saved inventory").setMessage(report.toString()).setPositiveButton("Close",null).show();}else if(j==1||j==2)exportReport(report,j==2);else{capturedHistory.remove(i);getPreferences(MODE_PRIVATE).edit().putString("history",new JSONArray(capturedHistory).toString()).apply();}}).setNegativeButton("Close",null).show();}catch(Exception ignored){}}).setNegativeButton("Close",null).show();
    }
    private void exportReport(JSONObject report,boolean asCsv){
        exportData=asCsv?csvReport(report):report.toString();Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(asCsv?"text/csv":"application/json");i.putExtra(Intent.EXTRA_TITLE,"signalhunt-"+System.currentTimeMillis()+(asCsv?".csv":".json"));startActivityForResult(i,EXPORT_REQUEST);
    }
    private void writeExport(int result,Intent data){
        String payload=exportData;exportData=null;if(result!=RESULT_OK||data==null||data.getData()==null||payload==null)return;
        try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){if(out==null)throw new IOException("No destination");out.write(payload.getBytes(StandardCharsets.UTF_8));Toast.makeText(this,"Report exported",Toast.LENGTH_SHORT).show();}catch(IOException|SecurityException e){Toast.makeText(this,"Could not save report",Toast.LENGTH_LONG).show();}
    }

    private String alias(String value){if(value==null||value.isEmpty())return "";if(value.equals("Host")||value.equals("Controller"))return value;String key=aliases.get(value);if(key==null){key=String.format(Locale.US,"ID-%04d",aliases.size()+1);aliases.put(value,key);}return key;}
    private String mask(String value){return redact?alias(value):value;}
    private void buildPacketPane(){
        packetPane.addView(text("PACKET ANALYZER",21,GREEN,true));
        packetPane.addView(text("Import a PCAP, PCAPNG or Android HCI snoop file from your authorized lab. This analyzes packet headers offline; live Android network interception is not implemented.",13,MUTED,false));
        LinearLayout buttons=row();Button open=button("Import capture",true),export=button("Export packets",false);weight(buttons,open);weight(buttons,export);packetPane.addView(buttons);Button insights=button("Traffic summary",false);packetPane.addView(insights);insights.setOnClickListener(v->{if(!fileBusy){switchTab(7);toolsOutput.setText(SuiteTools.stats(packets).display());}});
        open.setOnClickListener(v->{if(importing)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,IMPORT_CAPTURE);});
        export.setOnClickListener(v->{if(packets.isEmpty()){Toast.makeText(this,"Import packets first",Toast.LENGTH_SHORT).show();return;}new AlertDialog.Builder(this).setTitle("Packet report").setItems(new String[]{"JSON","CSV"},(d,w)->exportPackets(w==1)).setNegativeButton("Cancel",null).show();});
        packetSummary=text("0 packets",15,GREEN,true);packetPane.addView(packetSummary);EditText search=new EditText(this);search.setSingleLine(true);search.setHint("Filter protocol or displayed identifier");search.setTextSize(14);search.setTextColor(TEXT);search.setHintTextColor(MUTED);packetPane.addView(search);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){packetFilter=s.toString();renderPackets();}public void afterTextChanged(Editable e){}});
        ListView list=new ListView(this);packetAdapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,packetLines);list.setAdapter(packetAdapter);packetPane.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        packetPane.addView(text("Header metadata only · up to 20,000 records per import · latest 2,000 visible",12,MUTED,false));
    }
    private void importCapture(Intent data){
        if(data==null||data.getData()==null||importing)return;importing=true;packetSummary.setText("Reading capture…");android.net.Uri uri=data.getData();
        new Thread(()->{
            try(InputStream raw=getContentResolver().openInputStream(uri)){
                if(raw==null)throw new IOException("No file");BufferedInputStream input=new BufferedInputStream(raw);input.mark(1);int first=input.read();input.reset();List<PacketReader.Packet> parsed=first=='{'?readPacketJson(input):PacketReader.read(input);
                main.post(()->{if(isFinishing()||isDestroyed())return;packets.clear();packets.addAll(parsed);importing=false;renderPackets();});
            }catch(Exception e){main.post(()->{if(isFinishing()||isDestroyed())return;importing=false;packetSummary.setText("Import error: "+e.getMessage());});}
        },"signalhunt-import").start();
    }
    private List<PacketReader.Packet> readPacketJson(InputStream in)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int n;while((n=in.read(chunk))!=-1){if(out.size()+n>8*1024*1024)throw new IOException("Report exceeds 8 MB");out.write(chunk,0,n);}
        JSONObject root=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));JSONArray rows=root.optJSONArray("packets");if(rows==null)throw new IOException("No packet array");List<PacketReader.Packet> result=new ArrayList<>();
        for(int i=0;i<Math.min(rows.length(),PacketReader.MAX_RECORDS);i++){JSONObject r=rows.optJSONObject(i);if(r==null)continue;PacketReader.Packet p=new PacketReader.Packet();p.src=sanitize(r.optString("source"));p.dst=sanitize(r.optString("destination"));p.protocol=sanitize(r.optString("protocol","Other"));p.sport=r.optInt("source_port",-1);p.dport=r.optInt("destination_port",-1);p.length=Math.max(0,r.optLong("bytes"));p.flags=sanitize(r.optString("flags"));p.time=r.optDouble("time",Double.NaN);result.add(p);}return result;
    }
    private void renderPackets(){
        if(packetAdapter==null)return;packetLines.clear();Map<String,Integer> counts=new LinkedHashMap<>();long bytes=0;
        for(PacketReader.Packet p:packets){counts.put(p.protocol,counts.containsKey(p.protocol)?counts.get(p.protocol)+1:1);bytes+=p.length;}
        String q=packetFilter.toLowerCase(Locale.ROOT);for(int i=Math.max(0,packets.size()-2000);i<packets.size();i++){PacketReader.Packet p=packets.get(i);String line=p.protocol+"  ·  "+p.length+" B  "+p.flags+"\n"+p.src+(p.sport>=0?":"+p.sport:"")+"  →  "+p.dst+(p.dport>=0?":"+p.dport:"");if(line.toLowerCase(Locale.ROOT).contains(q))packetLines.add(line);}
        packetSummary.setText(packets.size()+" packets · "+bytes+" bytes · "+counts);packetAdapter.notifyDataSetChanged();
    }
    private JSONObject trafficSummaryJson()throws JSONException{
        SuiteTools.Stats stats=SuiteTools.stats(packets);JSONObject obj=new JSONObject();obj.put("packets",stats.packets);obj.put("bytes",stats.bytes);obj.put("reset",stats.tcpReset);obj.put("timed",stats.timed);obj.put("duration",stats.duration);JSONObject counts=new JSONObject();for(Map.Entry<String,Integer> e:stats.protocols.entrySet())counts.put(e.getKey(),e.getValue());obj.put("protocols",counts);return obj;
    }
    private JSONArray packetJson()throws JSONException{
        JSONArray arr=new JSONArray();for(PacketReader.Packet p:packets){JSONObject r=new JSONObject();r.put("time",(Double.isNaN(p.time)||Double.isInfinite(p.time))?JSONObject.NULL:p.time);r.put("source",mask(p.src));r.put("destination",mask(p.dst));r.put("protocol",p.protocol);r.put("source_port",p.sport<0?JSONObject.NULL:p.sport);r.put("destination_port",p.dport<0?JSONObject.NULL:p.dport);r.put("bytes",p.length);r.put("flags",p.flags);arr.put(r);}return arr;
    }
    private void exportPackets(boolean asCsv){
        try{if(asCsv){StringBuilder b=new StringBuilder("time,source,destination,protocol,source_port,destination_port,bytes,flags\r\n");JSONArray a=packetJson();for(int i=0;i<a.length();i++){JSONObject r=a.getJSONObject(i);String[] keys={"time","source","destination","protocol","source_port","destination_port","bytes","flags"};for(int k=0;k<keys.length;k++){if(k>0)b.append(",");b.append(csv(r.optString(keys[k],"")));}b.append("\r\n");}exportData=b.toString();}else{JSONObject r=new JSONObject();r.put("schema","signalhunt-v3");r.put("redacted",redact);r.put("packets",packetJson());r.put("traffic_summary",trafficSummaryJson());exportData=r.toString();}Intent file=new Intent(Intent.ACTION_CREATE_DOCUMENT);file.addCategory(Intent.CATEGORY_OPENABLE);file.setType(asCsv?"text/csv":"application/json");file.putExtra(Intent.EXTRA_TITLE,"signalhunt-packets-"+System.currentTimeMillis()+(asCsv?".csv":".json"));startActivityForResult(file,EXPORT_REQUEST);}catch(JSONException e){Toast.makeText(this,"Could not create report",Toast.LENGTH_SHORT).show();}
    }
    private static String ipv4(long n){return ((n>>>24)&255)+"."+((n>>>16)&255)+"."+((n>>>8)&255)+"."+(n&255);}
    private static String subnetCalc(String input){String[] a=input.trim().split("/");if(a.length!=2)throw new IllegalArgumentException();String[] parts=a[0].split("\\.");if(parts.length!=4)throw new IllegalArgumentException();long ip=0;for(String x:parts){int n=Integer.parseInt(x);if(n<0||n>255)throw new IllegalArgumentException();ip=(ip<<8)|n;}int prefix=Integer.parseInt(a[1]);if(prefix<0||prefix>32)throw new IllegalArgumentException();long mask=prefix==0?0:(0xffffffffL<<(32-prefix))&0xffffffffL;long network=ip&mask;long last=network|(~mask&0xffffffffL);return "Network: "+ipv4(network)+"/"+prefix+"\nFirst: "+ipv4(network)+"\nLast: "+ipv4(last)+"\nNetmask: "+ipv4(mask)+"\nAddresses: "+(last-network+1);}
    private void showWifi(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},WIFI_PERMISSION);return;}
        android.net.wifi.WifiManager wm=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);if(wm==null)return;
        try{
            List<android.net.wifi.ScanResult> aps=wm.getScanResults();Collections.sort(aps,(a,b)->Integer.compare(b.level,a.level));StringBuilder s=new StringBuilder("OS-cached survey; results may be stale.\n\n");
            long now=SystemClock.elapsedRealtime()*1000;
            for(android.net.wifi.ScanResult a:aps){s.append(mask(sanitize(a.SSID==null?"Hidden":a.SSID))).append("  ").append(mask(a.BSSID==null?"Unknown":a.BSSID)).append("\n").append(a.level).append(" dBm · ").append(a.frequency).append(" MHz · ").append(a.capabilities).append(" · age ").append(Math.max(0,(now-a.timestamp)/1000000)).append(" s\n\n");if(s.length()>18000){s.append("More APs omitted");break;}}
            new AlertDialog.Builder(this).setTitle("Wi-Fi survey").setMessage(s.toString()).setNeutralButton("Request refresh",(d,w)->{try{boolean ok=wm.startScan();Toast.makeText(this,ok?"Scan requested; wait a few seconds and reopen survey":"Scan denied or throttled by Android",Toast.LENGTH_LONG).show();}catch(RuntimeException e){Toast.makeText(this,"Wi-Fi permission unavailable",Toast.LENGTH_SHORT).show();}}).setPositiveButton("Close",null).show();
        }catch(RuntimeException e){Toast.makeText(this,"Enable Wi-Fi, precise Location and Location services.",Toast.LENGTH_LONG).show();}
    }
    private void inspectGatt(Device d){
        if(!canInspect(d))return;
        new AlertDialog.Builder(this).setTitle("Inspect authorized device?").setMessage("Connect only to your own or an authorized paired lab device. Stops discovery, reads service and characteristic metadata, no writes or pairing attempts.").setPositiveButton("Inspect",(x,w)->{
            if(running)stop();reader.cancel();connectionProgress("GATT explorer",()->explorer.cancel());
            try{explorer.start(this,bluetooth.getRemoteDevice(d.address),report->{closeConnectionDialog();if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle("GATT service explorer").setMessage(report).setPositiveButton("Close",null).show();});}catch(RuntimeException e){closeConnectionDialog();new AlertDialog.Builder(this).setTitle("GATT failed").setMessage("Bluetooth unavailable: "+e.getClass().getSimpleName()).setPositiveButton("OK",null).show();}
        }).setNegativeButton("Cancel",null).show();
    }
    private String decodeAD(byte[] raw){
        if(raw==null)return "Not advertised";StringBuilder b=new StringBuilder();int i=0;
        while(i<raw.length){int len=raw[i]&255;if(len==0)break;if(i+len>=raw.length){b.append("Malformed/truncated AD structure\n");break;}int type=raw[i+1]&255;byte[] bytes=Arrays.copyOfRange(raw,i+2,i+len+1);b.append(String.format(Locale.US,"0x%02X",type)).append(" (").append(bytes.length).append(" B) ");
            if(type==1&&bytes.length>0){int f=bytes[0]&255;b.append("Flags: ").append((f&1)!=0?"Limited-discoverable ":"").append((f&2)!=0?"General-discoverable ":"").append((f&4)!=0?"BR/EDR unsupported ":"");}
            else if(type==0x19&&bytes.length>=2)b.append("Appearance code ").append((bytes[0]&255)+((bytes[1]&255)<<8)).append(" ");
            else if(type==8||type==9)b.append("Local name ");
            else if(type==0xff)b.append("Manufacturer data ");
            else if(type==0x16||type==0x20||type==0x21)b.append("Service data ");
            else if(type==2||type==3||type==4||type==5||type==6||type==7)b.append("Service UUID list ");
            b.append(hex(bytes)).append("\n");i+=len+1;
        }return b.toString();
    }

    private class DeviceAdapter extends BaseAdapter {
        @Override public int getCount(){return visible.size();}
        @Override public Object getItem(int p){return visible.get(p);}
        @Override public long getItemId(int p){return p;}
        @Override public View getView(int p,View old,android.view.ViewGroup parent){
            Device d=visible.get(p);LinearLayout card=row();card.setPadding(dp(12),dp(9),dp(12),dp(9));card.setBackground(bg(d.address.equals(target)?0xff1a392c:PANEL,10));
            LinearLayout left=column();TextView name=text(d.label(),16,TEXT,true);name.setMaxLines(2);left.addView(name);
            left.addView(text(("Unknown type".equals(d.fingerprint)?d.deviceType:d.fingerprint)+" · "+d.protocol()+(d.paired?" · Paired":"")+(watch.contains(d.address)?" · WATCH":"")+(d.isNew&&d.lastDetected>0?" · NEW":"")+(ignored.contains(d.address)?" · Ignored":""),12,MUTED,false));
            left.addView(text(d.address+" · "+age(d.lastDetected),12,MUTED,false));if(!d.company.isEmpty())left.addView(text(d.company,12,MUTED,false));weight(card,left);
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
    @Override protected void onStop(){if(running)stop();if(lan!=null&&lan.running())lan.stop();if(reader!=null)reader.cancel();if(explorer!=null)explorer.cancel();closeConnectionDialog();if(labInput!=null){labInput.setText("");labOutput.setText("");}if(toolsInput!=null)toolsInput.setText("");main.removeCallbacks(beep);super.onStop();}
    @Override protected void onDestroy(){if(running)stop();if(lan!=null&&lan.running())lan.stop();if(reader!=null)reader.cancel();if(explorer!=null)explorer.cancel();closeConnectionDialog();main.removeCallbacksAndMessages(null);if(receiverRegistered)unregisterReceiver(receiver);if(tones!=null)tones.release();super.onDestroy();}
}
