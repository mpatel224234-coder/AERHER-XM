package com.example.aetherx.gesturecantrol;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "AERHER_XM";
    private PreviewView cameraPreview;
    private TextView cameraStatus, gestureText, detailText, accessibilityStatus;
    private ExecutorService cameraExecutor;
    private GestureRecognizer recognizer;
    private long fpsStart;
    private int frameCount;

    private final ActivityResultLauncher<String> cameraPermission =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) startCamera();
            else detailText.setText("Camera permission is required for hand tracking.");
        });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        cameraPreview=findViewById(R.id.cameraPreview);
        cameraStatus=findViewById(R.id.cameraStatus);
        gestureText=findViewById(R.id.gestureText);
        detailText=findViewById(R.id.detailText);
        accessibilityStatus=findViewById(R.id.accessibilityStatus);
        Button enable=findViewById(R.id.accessibilityButton);
        enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        cameraExecutor=Executors.newSingleThreadExecutor();
        try { setupRecognizer(); }
        catch(Exception e) {
            Log.e(TAG,"Model setup failed",e);
            cameraStatus.setText("MODEL: ERROR");
            detailText.setText("Offline gesture model failed to load: "+e.getMessage());
        }
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) startCamera();
        else cameraPermission.launch(Manifest.permission.CAMERA);
    }

    private void setupRecognizer() throws Exception {
        BaseOptions base=BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build();
        GestureRecognizer.GestureRecognizerOptions options=GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.LIVE_STREAM).setNumHands(1)
            .setMinHandDetectionConfidence(0.55f).setMinHandPresenceConfidence(0.55f)
            .setMinTrackingConfidence(0.55f).setResultListener(this::onResult)
            .setErrorListener(e -> Log.e(TAG,"MediaPipe: "+e.getMessage())).build();
        recognizer=GestureRecognizer.createFromOptions(this,options);
    }

    private void onResult(GestureRecognizerResult result, MPImage input) {
        long now=SystemClock.elapsedRealtime();
        frameCount++;
        if(fpsStart==0) fpsStart=now;
        if(now-fpsStart>=1000) {
            int fps=frameCount; frameCount=0; fpsStart=now;
            runOnUiThread(() -> cameraStatus.setText("CAMERA ACTIVE · "+fps+" FPS"));
        }
        if(result==null || result.landmarks().isEmpty() || result.landmarks().get(0).size()<9) {
            runOnUiThread(() -> gestureText.setText("HAND: NOT DETECTED"));
            return;
        }
        var hand=result.landmarks().get(0);
        var tip=hand.get(8); var thumb=hand.get(4);
        float dx=tip.x()-thumb.x(), dy=tip.y()-thumb.y();
        boolean pinch=Math.sqrt(dx*dx+dy*dy)<0.055f;
        String gesture="HAND";
        if(!result.gestures().isEmpty() && !result.gestures().get(0).isEmpty())
            gesture=result.gestures().get(0).get(0).categoryName();
        AetherAccessibilityService.updateFromGesture(
            Math.max(0,Math.min(1,1-tip.x())),Math.max(0,Math.min(1,tip.y())),gesture,pinch);
        String shown=pinch?"PINCH · CLICK":gesture;
        runOnUiThread(() -> {
            gestureText.setText("GESTURE: "+shown);
            accessibilityStatus.setText(AetherAccessibilityService.isConnected()
                ?"ACCESSIBILITY: CONNECTED":"ACCESSIBILITY: NOT ENABLED");
            detailText.setText("Point with index finger · pinch to tap · enable Accessibility below.");
        });
    }

    private void startCamera() {
        cameraStatus.setText("CAMERA STARTING");
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider=future.get();
                Preview preview=new Preview.Builder().build();
                preview.setSurfaceProvider(cameraPreview.getSurfaceProvider());
                ImageAnalysis analysis=new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(cameraExecutor,proxy -> {
                    try {
                        if(recognizer!=null) {
                            android.graphics.Bitmap bitmap=proxy.toBitmap();
                            MPImage image=new BitmapImageBuilder(bitmap).build();
                            recognizer.recognizeAsync(image,SystemClock.uptimeMillis());
                        }
                    } catch(Exception e) { Log.e(TAG,"Frame analysis failed",e); }
                    finally { proxy.close(); }
                });
                provider.unbindAll();
                provider.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,preview,analysis);
                cameraStatus.setText("CAMERA ACTIVE");
            } catch(Exception e) {
                Log.e(TAG,"Camera start failed",e);
                cameraStatus.setText("CAMERA ERROR");
                detailText.setText(e.getMessage());
            }
        },ContextCompat.getMainExecutor(this));
    }

    @Override protected void onResume() {
        super.onResume();
        if(accessibilityStatus!=null) accessibilityStatus.setText(AetherAccessibilityService.isConnected()
            ?"ACCESSIBILITY: CONNECTED":"ACCESSIBILITY: NOT ENABLED");
    }
    @Override protected void onDestroy() {
        super.onDestroy();
        if(cameraExecutor!=null) cameraExecutor.shutdown();
        if(recognizer!=null) recognizer.close();
    }
}
