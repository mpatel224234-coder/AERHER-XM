package com.example.aetherx.gesturecantrol;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {
    private TextView cameraStatus,accessibilityStatus,detailText;
    private Button trackingButton;
    private final ActivityResultLauncher<String> cameraPermission=
        registerForActivityResult(new ActivityResultContracts.RequestPermission(),granted->{
            if(granted)startTracking();
            else detailText.setText("Camera permission is required for hand tracking.");
        });

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        cameraStatus=findViewById(R.id.cameraStatus);
        accessibilityStatus=findViewById(R.id.accessibilityStatus);
        detailText=findViewById(R.id.detailText);
        trackingButton=findViewById(R.id.trackingButton);
        Button enable=findViewById(R.id.accessibilityButton);
        enable.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        trackingButton.setOnClickListener(v->{
            if(CameraGestureService.running)stopTracking();
            else if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)
                startTracking();
            else cameraPermission.launch(Manifest.permission.CAMERA);
        });
        refreshStatus();
    }

    private void startTracking(){
        Intent i=new Intent(this,CameraGestureService.class);
        ContextCompat.startForegroundService(this,i);
        detailText.setText("Air Cursor is starting. You can switch to another app after the active notification appears.");
        refreshStatus();
    }

    private void stopTracking(){
        stopService(new Intent(this,CameraGestureService.class));
        detailText.setText("Camera tracking stopped.");
        refreshStatus();
    }

    private void refreshStatus(){
        boolean active=CameraGestureService.running;
        cameraStatus.setText(active?"CAMERA: BACKGROUND TRACKING ACTIVE":"CAMERA: STOPPED");
        trackingButton.setText(active?"STOP AIR CURSOR":"START AIR CURSOR");
        accessibilityStatus.setText(AetherAccessibilityService.isConnected()
            ?"ACCESSIBILITY: CONNECTED":"ACCESSIBILITY: NOT ENABLED");
    }

    @Override protected void onResume(){super.onResume();refreshStatus();}
}
