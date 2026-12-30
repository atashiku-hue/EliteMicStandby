package tw.vic.elitemic;

import android.Manifest;
import android.app.Activity;
import android.provider.Settings;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.widget.*;

public class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private TextView status, sentences;
    private CheckBox riding;
    private Button enable, disable, prepare;
    private SharedPreferences prefs;
    private int dp(int x) { return Math.round(getResources().getDisplayMetrics().density*x); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Prefs.of(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24),dp(32),dp(24),dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
        TextView title = new TextView(this);
        title.setTextSize(26); title.setText("耳機聽寫待命"); box.addView(title);
        status = new TextView(this);
        status.setPadding(0,dp(20),0,dp(20)); status.setTextSize(18); box.addView(status);
        riding=new CheckBox(this);
        riding.setText("騎車模式"); riding.setTextSize(20); box.addView(riding);
        riding.setOnCheckedChangeListener((button,checked) -> {
            if (checked == Prefs.riding(this)) return; // Changed from the notification.
            prefs.edit().putBoolean(Prefs.RIDING,checked).apply();
            if (prefs.getBoolean("enabled",false) && Prefs.permitted(this))
                startForegroundService(new Intent(this,StandbyService.class));
        });
        TextView ridingHelp=new TextView(this);
        ridingHelp.setPadding(0,0,0,dp(20));
        ridingHelp.setText("1. 音樂放著，按耳機一下暫停。\n2. 聽到「嗶嗶」再點 Typeless 懸浮球講話。\n3. 講完 12 秒沒有下一句，音樂自己接回去。\n\n聽到一聲低音，代表這句是手機在收：停掉，再點一次。\n嗶嗶之後不要再按耳機，會變成靜音。\n點懸浮球要碰手機，請停好車再點。收音那段時間耳機通透可能會關掉，車聲會變小。");
        box.addView(ridingHelp);
        TextView sentencesTitle=new TextView(this);
        sentencesTitle.setTextSize(18); sentencesTitle.setText("最近聽寫是誰在收"); box.addView(sentencesTitle);
        sentences=new TextView(this);
        sentences.setPadding(0,dp(4),0,dp(20)); box.addView(sentences);
        prepare=new Button(this); prepare.setText("準備本次聽寫"); box.addView(prepare);
        prepare.setOnClickListener(v -> startForegroundService(new Intent(this,StandbyService.class).setAction(StandbyService.PREPARE)));
        Button trace = new Button(this);
        trace.setText("查看系統收音紀錄");
        box.addView(trace);
        trace.setOnClickListener(v -> {
            String report = SystemAudioTrace.report(prefs);
            new AlertDialog.Builder(this).setTitle("系統收音紀錄")
                .setMessage(report).setNegativeButton("關閉",null)
                .setNeutralButton("藍牙設定",(dialog,which) -> {
                    Intent settings = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
                    try { startActivity(settings); }
                    catch (android.content.ActivityNotFoundException unavailable) { notice("系統未提供此設定頁面"); }
                })
                .setPositiveButton("複製紀錄",(dialog,which) -> {
                    android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("系統收音紀錄",report));
                }).show();
        });
        Button meter=new Button(this);
        meter.setText("量目前輸入的音量（六秒）"); box.addView(meter);
        meter.setOnClickListener(v->startActivity(new Intent(this,LevelActivity.class)));
        TextView description = new TextView(this);
        description.setText("沒開騎車模式時：從通知或上面按「準備本次聽寫」，音樂會先暫停，聽到「嗶嗶」再點懸浮球。每句講完留 12 秒接下一句，時間到就回到一般耳機。直接點懸浮球也可以，但那一句的開頭多半是手機在收。\n\n耳機剛連上時會自動準備一次。來電、接上有線或 USB 麥克風時會讓路。只記錄是哪支麥克風、幾點、幾秒，不錄音，也不連網路。");
        box.addView(description);
        enable=new Button(this); enable.setText("啟用自動待命"); box.addView(enable);
        enable.setOnClickListener(v -> {
            begin();
        });
        CheckBox keepVoiceReady = new CheckBox(this);
        keepVoiceReady.setText("持續開啟耳麥（選用，可能影響耳機通透）");
        keepVoiceReady.setChecked(Prefs.keepVoiceReady(this));
        box.addView(keepVoiceReady);
        keepVoiceReady.setOnCheckedChangeListener((button,checked) -> {
            prefs.edit().putBoolean(Prefs.KEEP_VOICE_READY,checked).apply();
            if (prefs.getBoolean("enabled",false) && Prefs.permitted(this))
                startForegroundService(new Intent(this,StandbyService.class));
        });
        disable=new Button(this); disable.setText("停止待命"); box.addView(disable);
        disable.setOnClickListener(v -> {
            prefs.edit().putBoolean("enabled",false).putString("status","已停止").apply();
            stopService(new Intent(this,StandbyService.class));
        });
        if(state==null && !prefs.contains("enabled") && !prefs.getBoolean("introduced",false)){
            prefs.edit().putBoolean("introduced",true).apply();
            begin();
        }
    }
    private void begin(){
        if(!Prefs.permitted(this)){requestPermissions(Prefs.REQUIRED,1);return;}
        prefs.edit().putBoolean("enabled",true).putString("status","正在尋找已連線的耳機").apply();
        startForegroundService(new Intent(this,StandbyService.class));
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);
    }
    private void notice(String s){new AlertDialog.Builder(this).setMessage(s).setPositiveButton("確定",null).show();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] results){
        super.onRequestPermissionsResult(code,p,results);
        if(code==1){if(Prefs.permitted(this)) begin(); else notice("附近裝置用於辨識耳機；電話狀態用於來電讓路。兩項權限均需要，無需麥克風或通話紀錄權限。");}
    }
    private void render() {
        boolean on=prefs.getBoolean("enabled",false);
        status.setText(getString(R.string.standby_status, on ? "自動待命已開啟" : "自動待命已關閉", prefs.getString("status",on ? "啟動中" : "已停止")));
        if(on) status.append("\n\n目前系統公開的錄音輸入（無法辨認是否屬於 Typeless）\n"+
            prefs.getString("observed","目前沒有可見的錄音"));
        riding.setChecked(Prefs.riding(this));
        sentences.setText(SentenceLog.report(prefs));
        prepare.setEnabled(on);
        enable.setVisibility(on ? android.view.View.GONE : android.view.View.VISIBLE);
        disable.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE);
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key){render();}
    @Override protected void onStart(){super.onStart();prefs.registerOnSharedPreferenceChangeListener(this);render();
        if(prefs.getBoolean("enabled",false) && Prefs.permitted(this)) startForegroundService(new Intent(this,StandbyService.class));
    }
    @Override protected void onResume(){super.onResume();render();}
    @Override protected void onStop(){prefs.unregisterOnSharedPreferenceChangeListener(this);super.onStop();}
}
