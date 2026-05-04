package pl.prototype.daydreambridge;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.View;
import android.view.WindowManager;
import android.webkit.*;
import org.json.JSONObject;
import java.util.List;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final int REQ_PERMISSIONS = 101;
    private final UUID SERVICE_UUID = UUID.fromString("0000fe55-0000-1000-8000-00805f9b34fb");
    private final UUID REPORT_UUID  = UUID.fromString("00000001-1000-1000-8000-00805f9b34fb");
    private final UUID WRITE_UUID   = UUID.fromString("00000002-1000-1000-8000-00805f9b34fb");
    private final UUID CCCD_UUID    = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private WebView webView;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic reportChar, writeChar;
    private boolean pendingConnect = false;
    private int packetCount = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        BluetoothManager manager = (BluetoothManager)getSystemService(Context.BLUETOOTH_SERVICE);
        if (manager != null) { adapter = manager.getAdapter(); if (adapter != null) scanner = adapter.getBluetoothLeScanner(); }
        setupWebView(); setContentView(webView); webView.loadUrl("file:///android_asset/index.html");
    }
    @Override protected void onDestroy(){ super.onDestroy(); stopScan(); closeGatt(); }

    @SuppressLint("SetJavaScriptEnabled") private void setupWebView(){
        webView = new WebView(this); WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setAllowFileAccess(true); s.setAllowContentAccess(true); s.setCacheMode(WebSettings.LOAD_NO_CACHE); s.setMediaPlaybackRequiresUserGesture(false);
        webView.setWebViewClient(new WebViewClient()); webView.addJavascriptInterface(new Bridge(), "AndroidDaydream");
    }
    public class Bridge {
        @JavascriptInterface public void ping(){ runOnUiThread(() -> logToJs("Most Android ↔ JS działa.")); }
        @JavascriptInterface public void connectDaydream(){ runOnUiThread(() -> connectDaydreamInternal()); }
        @JavascriptInterface public void disconnectDaydream(){ runOnUiThread(() -> { logToJs("Rozłączam kontroler."); stopScan(); closeGatt(); }); }
        @JavascriptInterface public void writeWakeup(){ runOnUiThread(() -> writeWakeupInternal()); }
    }
    private boolean hasPermission(String p){ return Build.VERSION.SDK_INT < 23 || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }
    private boolean hasNeededPermissions(){ if(Build.VERSION.SDK_INT >= 31) return hasPermission(Manifest.permission.BLUETOOTH_SCAN) && hasPermission(Manifest.permission.BLUETOOTH_CONNECT); return hasPermission(Manifest.permission.ACCESS_FINE_LOCATION); }
    private void requestNeededPermissions(){ if(Build.VERSION.SDK_INT < 23) return; if(Build.VERSION.SDK_INT >= 31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}, REQ_PERMISSIONS); else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_PERMISSIONS); }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults){ super.onRequestPermissionsResult(requestCode, permissions, grantResults); if(requestCode == REQ_PERMISSIONS && pendingConnect){ pendingConnect=false; connectDaydreamInternal(); } }

    @SuppressLint("MissingPermission") private void connectDaydreamInternal(){
        packetCount=0; if(adapter==null){logToJs("Brak adaptera Bluetooth.");return;} if(!adapter.isEnabled()){logToJs("Bluetooth jest wyłączony.");return;}
        if(!hasNeededPermissions()){ pendingConnect=true; logToJs("Proszę o uprawnienia Bluetooth/lokalizacji."); requestNeededPermissions(); return; }
        scanner = adapter.getBluetoothLeScanner(); if(scanner==null){logToJs("Brak BluetoothLeScanner.");return;}
        closeGatt(); logToJs("Skanuję BLE: szukam Daydream controller…");
        scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
        handler.postDelayed(() -> { if(gatt==null){ stopScan(); logToJs("Nie znaleziono kontrolera po 12 s. Wybudź kontroler i spróbuj ponownie."); } }, 12000);
    }
    private final ScanCallback scanCallback = new ScanCallback(){
        @Override public void onScanResult(int callbackType, ScanResult result){ BluetoothDevice device=result.getDevice(); if(device==null) return; String name=getDeviceNameSafe(device); boolean nameMatches=name!=null && name.toLowerCase().contains("daydream"); boolean serviceMatches=false; if(result.getScanRecord()!=null && result.getScanRecord().getServiceUuids()!=null) serviceMatches=result.getScanRecord().getServiceUuids().toString().toLowerCase().contains("fe55"); if(nameMatches || serviceMatches){ stopScan(); logToJs("Znaleziono: "+(name!=null?name:device.getAddress())+". Łączę GATT…"); connectGatt(device); } }
        @Override public void onScanFailed(int errorCode){ logToJs("Błąd skanowania BLE: "+errorCode); }
    };
    @SuppressLint("MissingPermission") private String getDeviceNameSafe(BluetoothDevice d){ try{return d.getName();}catch(Throwable t){return null;} }
    @SuppressLint("MissingPermission") private void stopScan(){ try{ if(scanner!=null) scanner.stopScan(scanCallback); }catch(Throwable ignored){} }
    @SuppressLint("MissingPermission") private void connectGatt(BluetoothDevice d){ try{ gatt = Build.VERSION.SDK_INT>=23 ? d.connectGatt(this,false,gattCallback,BluetoothDevice.TRANSPORT_LE) : d.connectGatt(this,false,gattCallback); }catch(Throwable t){logToJs("connectGatt error: "+t.getMessage());} }
    @SuppressLint("MissingPermission") private void closeGatt(){ try{ if(gatt!=null){gatt.disconnect();gatt.close();} }catch(Throwable ignored){} gatt=null; reportChar=null; writeChar=null; }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback(){
        @SuppressLint("MissingPermission") @Override public void onConnectionStateChange(BluetoothGatt g,int status,int newState){ if(newState==BluetoothProfile.STATE_CONNECTED){ logToJs("GATT połączony. Odkrywam usługi… status="+status); handler.postDelayed(() -> { try{g.discoverServices();}catch(Throwable t){logToJs("discoverServices error: "+t.getMessage());} },350); } else if(newState==BluetoothProfile.STATE_DISCONNECTED) logToJs("GATT rozłączony. status="+status); }
        @SuppressLint("MissingPermission") @Override public void onServicesDiscovered(BluetoothGatt g,int status){
            logToJs("Usługi odkryte. status="+status); BluetoothGattService service=g.getService(SERVICE_UUID); if(service==null){ logToJs("Nie ma usługi FE55."); dumpServices(g); return; }
            reportChar=service.getCharacteristic(REPORT_UUID); writeChar=service.getCharacteristic(WRITE_UUID);
            List<BluetoothGattCharacteristic> chars=service.getCharacteristics(); StringBuilder sb=new StringBuilder("FE55 charakterystyki:"); for(BluetoothGattCharacteristic c: chars) sb.append("\n- ").append(c.getUuid()).append(" props=").append(c.getProperties()); logToJs(sb.toString());
            if(reportChar==null){logToJs("Brak charakterystyki raportów 00000001…");return;}
            boolean localOk=g.setCharacteristicNotification(reportChar,true); logToJs("setCharacteristicNotification(report,true) = "+localOk);
            BluetoothGattDescriptor cccd=reportChar.getDescriptor(CCCD_UUID); if(cccd==null){logToJs("Brak deskryptora CCCD 0x2902.");return;}
            cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); boolean writeOk=g.writeDescriptor(cccd); logToJs("writeDescriptor(CCCD ENABLE_NOTIFICATION_VALUE) = "+writeOk);
        }
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){ logToJs("onDescriptorWrite "+d.getUuid()+" status="+status+". Czekam na pakiety…"); handler.postDelayed(() -> { if(packetCount==0) logToJs("CCCD zapisane, ale nadal 0 pakietów. Spróbuj nacisnąć/poruszyć kontroler albo testuj drugi egzemplarz."); },2200); }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){ handleReport(c.getValue(),"old-callback"); }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){ handleReport(value,"new-callback"); }
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){ logToJs("onCharacteristicWrite "+c.getUuid()+" status="+status); }
    };
    private void dumpServices(BluetoothGatt g){ StringBuilder sb=new StringBuilder("Widziane usługi:"); for(BluetoothGattService s:g.getServices()) sb.append("\n").append(s.getUuid()); logToJs(sb.toString()); }
    private int signed13(int n){ return (n<<19)>>19; }
    private double r3(double v){ return Math.round(v*1000.0)/1000.0; }
    private void handleReport(byte[] b,String mode){
        if(b==null||b.length<19){logToJs("Pakiet za krótki: "+(b==null?0:b.length));return;}
        try{ packetCount++; JSONObject o=new JSONObject(); int b18=b[18]&255; o.put("packet",packetCount); o.put("mode",mode); o.put("click",(b18&1)!=0); o.put("home",(b18&2)!=0); o.put("app",(b18&4)!=0); o.put("volMinus",(b18&8)!=0); o.put("volPlus",(b18&16)!=0);
            int xOri=((b[1]&3)<<11)|((b[2]&255)<<3)|((b[3]&128)>>5), yOri=((b[3]&31)<<8)|(b[4]&255), zOri=((b[5]&255)<<5)|((b[6]&248)>>3);
            int xAcc=((b[6]&7)<<10)|((b[7]&255)<<2)|((b[8]&192)>>6), yAcc=((b[8]&63)<<7)|((b[9]&254)>>1), zAcc=((b[9]&1)<<12)|((b[10]&255)<<4)|((b[11]&240)>>4);
            int xGyro=((b[11]&15)<<9)|((b[12]&255)<<1)|((b[13]&128)>>7), yGyro=((b[13]&127)<<6)|((b[14]&252)>>2), zGyro=((b[14]&3)<<11)|((b[15]&255)<<3)|((b[16]&224)>>5);
            double tau=Math.PI*2.0, gyroScale=2048.0/180.0*Math.PI/4095.0; o.put("xOri",r3(signed13(xOri)*(tau/4095.0))); o.put("yOri",r3(signed13(yOri)*(tau/4095.0))); o.put("zOri",r3(signed13(zOri)*(tau/4095.0))); o.put("xAcc",r3(signed13(xAcc)*(8.0*9.8/4095.0))); o.put("yAcc",r3(signed13(yAcc)*(8.0*9.8/4095.0))); o.put("zAcc",r3(signed13(zAcc)*(8.0*9.8/4095.0))); o.put("xGyro",r3(signed13(xGyro)*gyroScale)); o.put("yGyro",r3(signed13(yGyro)*gyroScale)); o.put("zGyro",r3(signed13(zGyro)*gyroScale));
            double xTouch=((((b[16]&31)<<3)|((b[17]&224)>>5))/255.0), yTouch=((((b[17]&31)<<3)|((b[18]&224)>>5))/255.0); o.put("xTouch",r3(xTouch)); o.put("yTouch",r3(yTouch)); o.put("raw",bytesToHex(b)); sendStateToJs(o);
        }catch(Throwable t){logToJs("Błąd parsowania pakietu: "+t.getMessage());}
    }
    private String bytesToHex(byte[] bytes){ StringBuilder sb=new StringBuilder(); for(byte value: bytes) sb.append(String.format("%02x ",value&255)); return sb.toString().trim(); }
    @SuppressLint("MissingPermission") private void writeWakeupInternal(){ if(gatt==null||writeChar==null){logToJs("Brak write characteristic 00000002…");return;} try{ writeChar.setValue(new byte[]{0x01}); boolean ok=gatt.writeCharacteristic(writeChar); logToJs("writeWakeup 0x01 do 00000002… = "+ok+" — eksperymentalne."); }catch(Throwable t){logToJs("writeWakeup error: "+t.getMessage());} }
    private void logToJs(String m){ try{ JSONObject o=new JSONObject(); o.put("message",m); String js="window.onNativeLog && window.onNativeLog("+o.toString()+");"; runOnUiThread(() -> webView.evaluateJavascript(js,null)); }catch(Throwable ignored){} }
    private void sendStateToJs(JSONObject state){ String js="window.onNativeDaydreamState && window.onNativeDaydreamState("+state.toString()+");"; runOnUiThread(() -> webView.evaluateJavascript(js,null)); }
}
