package com.example.aetherx.gesturecantrol;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {
    private TextView cameraStatus,accessibilityStatus,detailText,sensitivityValue;
    private Button trackingButton;
    private SeekBar sensitivity;
    private Switch invertX,invertY,pinchClick;
    private android.content.SharedPreferences prefs;
    private final ActivityResultLauncher<String> cameraPermission=
        registerForActivityResult(new ActivityResultContracts.RequestPermission(),granted->{
            if(granted)startTracking();
            else detailText.setText("Camera permission is required for 2D hand tracking.");
        });

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        prefs=getSharedPreferences("cursor_settings",MODE_PRIVATE);
        // One-time migration: make vertical movement natural for existing installs too.
        if(!prefs.getBoolean("vertical_direction_v2",false)){
            prefs.edit().putBoolean("invert_y",false).putBoolean("vertical_direction_v2",true).apply();
        }
        cameraStatus=findViewById(R.id.cameraStatus);
        accessibilityStatus=findViewById(R.id.accessibilityStatus);
        detailText=findViewById(R.id.detailText);
        sensitivityValue=findViewById(R.id.sensitivityValue);
        trackingButton=findViewById(R.id.trackingButton);
        sensitivity=findViewById(R.id.sensitivity);
        invertX=findViewById(R.id.invertX); invertY=findViewById(R.id.invertY);
        pinchClick=findViewById(R.id.pinchClick);
        invertX.setChecked(prefs.getBoolean("invert_x",true));
        invertY.setChecked(prefs.getBoolean("invert_y",true));
        pinchClick.setChecked(prefs.getBoolean("pinch_click",true));
        sensitivity.setProgress(prefs.getInt("sensitivity",100)-30);
        updateSensitivityLabel();
        invertX.setOnCheckedChangeListener((b,v)->prefs.edit().putBoolean("invert_x",v).apply());
        invertY.setOnCheckedChangeListener((b,v)->prefs.edit().putBoolean("invert_y",v).apply());
        pinchClick.setOnCheckedChangeListener((b,v)->prefs.edit().putBoolean("pinch_click",v).apply());
        sensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean user){
                int value=p+30; prefs.edit().putInt("sensitivity",value).apply(); updateSensitivityLabel();
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
        findViewById(R.id.accessibilityButton).setOnClickListener(v->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        trackingButton.setOnClickListener(v->{
            if(CameraGestureService.running)stopTracking();
            else if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)startTracking();
            else cameraPermission.launch(Manifest.permission.CAMERA);
        });
        refreshStatus();
    }
    private void updateSensitivityLabel(){sensitivityValue.setText((sensitivity.getProgress()+30)+"%");}
    private void startTracking(){
        ContextCompat.startForegroundService(this,new Intent(this,CameraGestureService.class));
        detailText.setText("8+4 touch: move cursor smoothly; release after movement only locks it (no click). Stationary single 8+4 pinch = single click; two stationary pinches = double click. 12+4 = drag only; cursor stays locked. Scroll UP: 4+16; Scroll DOWN: 4+20. Short touch-release scrolls once; hold over 2 seconds scrolls continuously. Keep the other fingers extended. Scrolling never triggers click or cursor movement.");
        refreshStatus();
    }
    private void stopTracking(){
        stopService(new Intent(this,CameraGestureService.class));
        detailText.setText("Camera tracking stopped."); refreshStatus();
    }
    private void refreshStatus(){
        boolean active=CameraGestureService.running;
        cameraStatus.setText(active?"CAMERA · PINCH CURSOR ACTIVE":"CAMERA · STOPPED");
        trackingButton.setText(active?"STOP AIR CURSOR":"START AIR CURSOR");
        accessibilityStatus.setText(AetherAccessibilityService.isConnected()?"ACCESSIBILITY · CONNECTED":"ACCESSIBILITY · NOT ENABLED");
    }
    @Override protected void onResume(){super.onResume();refreshStatus();}
}