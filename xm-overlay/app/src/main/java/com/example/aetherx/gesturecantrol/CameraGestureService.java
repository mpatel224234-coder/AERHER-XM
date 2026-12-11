package com.example.aetherx.gesturecantrol;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleService;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.lifecycle.ProcessCameraProvider;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CameraGestureService extends LifecycleService {
    private static final String TAG="AERHER_CAMERA",CHANNEL="aerher_air_cursor";
    private static final int NOTIFICATION_ID=42;
    public static volatile boolean running=false;
    private ExecutorService cameraExecutor;
    private GestureRecognizer recognizer;
    private ProcessCameraProvider provider;
    private boolean pinchActive=false;

    @Override public void onCreate(){
        super.onCreate();createChannel();Notification n=buildNotification();
        if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        else startForeground(NOTIFICATION_ID,n);
        cameraExecutor=Executors.newSingleThreadExecutor();
        try{
            BaseOptions base=BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build();
            GestureRecognizer.GestureRecognizerOptions options=GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(base).setRunningMode(RunningMode.LIVE_STREAM).setNumHands(1)
                .setMinHandDetectionConfidence(0.60f).setMinHandPresenceConfidence(0.60f)
                .setMinTrackingConfidence(0.60f).setResultListener(this::onResult)
                .setErrorListener(e->Log.e(TAG,"MediaPipe: "+e.getMessage())).build();
            recognizer=GestureRecognizer.createFromOptions(this,options);startCameraAnalysis();
        }catch(Exception e){Log.e(TAG,"Could not start gesture engine",e);stopSelf();}
    }
    private void createChannel(){
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel c=new NotificationChannel(CHANNEL,"AERHER-XM Air Cursor",NotificationManager.IMPORTANCE_LOW);
            c.setDescription("Visible notification while the front camera tracks hand gestures.");
            NotificationManager nm=getSystemService(NotificationManager.class);if(nm!=null)nm.createNotificationChannel(c);
        }
    }
    private Notification buildNotification(){
        Intent open=new Intent(this,MainActivity.class);
        PendingIntent pi=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AERHER-XM Air Cursor is active").setContentText("Front camera is tracking hand gestures.")
            .setContentIntent(pi).setOngoing(true).setCategory(NotificationCompat.CATEGORY_SERVICE).build();
    }
    private void startCameraAnalysis(){
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){stopSelf();return;}
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            try{
                provider=future.get();
                ImageAnalysis analysis=new ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(cameraExecutor,proxy->{
                    try{if(recognizer!=null){Bitmap bitmap=proxy.toBitmap();MPImage image=new BitmapImageBuilder(bitmap).build();recognizer.recognizeAsync(image,SystemClock.uptimeMillis());}}
                    catch(Exception e){Log.e(TAG,"Frame analysis failed",e);}finally{proxy.close();}
                });
                provider.unbindAll();provider.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,analysis);running=true;
            }catch(Exception e){Log.e(TAG,"Camera binding failed",e);stopSelf();}
        },ContextCompat.getMainExecutor(this));
    }
    private void onResult(GestureRecognizerResult result,MPImage input){
        if(result==null||result.landmarks().isEmpty()||result.landmarks().get(0).size()<21){
            pinchActive=false;AetherAccessibilityService.markHandLost();return;
        }
        var hand=result.landmarks().get(0);
        var indexTip=hand.get(8);var thumbTip=hand.get(4);var wrist=hand.get(0);
        float dx=indexTip.x()-thumbTip.x(),dy=indexTip.y()-thumbTip.y();
        float pinchDistance=(float)Math.sqrt(dx*dx+dy*dy);
        if(!pinchActive&&pinchDistance<=0.030f)pinchActive=true;
        else if(pinchActive&&pinchDistance>=0.052f)pinchActive=false;
        String gesture="HAND";
        if(!result.gestures().isEmpty()&&!result.gestures().get(0).isEmpty())
            gesture=result.gestures().get(0).get(0).categoryName();
        var indexMcp=hand.get(5);var middleMcp=hand.get(9);
        var ringMcp=hand.get(13);var pinkyMcp=hand.get(17);
        float palmX=(wrist.x()+indexMcp.x()+middleMcp.x()+ringMcp.x()+pinkyMcp.x())/5f;
        float palmY=(wrist.y()+indexMcp.y()+middleMcp.y()+ringMcp.y()+pinkyMcp.y())/5f;
        boolean indexUp=indexTip.y()<hand.get(6).y()&&hand.get(6).y()<indexMcp.y();
        var middleTip=hand.get(12);
        boolean middleUp=middleTip.y()<hand.get(10).y()&&hand.get(10).y()<middleMcp.y();
        boolean ringFolded=hand.get(16).y()>hand.get(14).y();
        boolean pinkyFolded=hand.get(20).y()>hand.get(18).y();
        boolean twoFingerScroll=indexUp&&middleUp&&ringFolded&&pinkyFolded;
        float pinchX=(indexTip.x()+thumbTip.x())*.5f;
        float pinchY=(indexTip.y()+thumbTip.y())*.5f;
        AetherAccessibilityService.updateFromGesture(pinchX,pinchY,gesture,pinchActive,twoFingerScroll,palmX,palmY);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){super.onStartCommand(intent,flags,startId);return START_STICKY;}
    @Override public void onDestroy(){
        running=false;if(provider!=null)provider.unbindAll();
        if(recognizer!=null)recognizer.close();if(cameraExecutor!=null)cameraExecutor.shutdown();super.onDestroy();
    }
}