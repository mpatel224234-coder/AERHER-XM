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
import android.graphics.Matrix;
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
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CameraGestureService extends LifecycleService {
    private static final String TAG="AERHER_CAMERA",CHANNEL="aerher_air_cursor";
    private static final int NOTIFICATION_ID=42;
    public static volatile boolean running=false;
    private ExecutorService cameraExecutor;
    private HandLandmarker landmarker;
    private ProcessCameraProvider provider;
    private boolean pinchActive=false;
    private long lastFrameTimestamp=0;

    @Override public void onCreate(){
        super.onCreate();createChannel();Notification n=buildNotification();
        if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        else startForeground(NOTIFICATION_ID,n);
        cameraExecutor=Executors.newSingleThreadExecutor();
        try{
            BaseOptions base=BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build();
            HandLandmarker.HandLandmarkerOptions options=HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base).setRunningMode(RunningMode.LIVE_STREAM).setNumHands(1)
                .setMinHandDetectionConfidence(0.55f).setMinHandPresenceConfidence(0.55f)
                .setMinTrackingConfidence(0.50f).setResultListener(this::onResult)
                .setErrorListener(e->Log.e(TAG,"HandLandmarker: "+e.getMessage())).build();
            landmarker=HandLandmarker.createFromOptions(this,options);
            startCameraAnalysis();
        }catch(Exception e){Log.e(TAG,"Could not start hand landmark engine",e);stopSelf();}
    }
    private void createChannel(){
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel c=new NotificationChannel(CHANNEL,"AERHER-XM Air Cursor",NotificationManager.IMPORTANCE_LOW);
            c.setDescription("Visible notification while the front camera tracks hand landmarks.");
            NotificationManager nm=getSystemService(NotificationManager.class);if(nm!=null)nm.createNotificationChannel(c);
        }
    }
    private Notification buildNotification(){
        Intent open=new Intent(this,MainActivity.class);
        PendingIntent pi=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AERHER-XM Air Cursor is active").setContentText("Front camera is tracking 21 hand landmarks.")
            .setContentIntent(pi).setOngoing(true).setCategory(NotificationCompat.CATEGORY_SERVICE).build();
    }
    private Bitmap rotateToUpright(Bitmap source,int rotationDegrees){
        int rotation=((rotationDegrees%360)+360)%360;
        if(rotation==0)return source;
        Matrix matrix=new Matrix();matrix.postRotate(rotation);
        Bitmap rotated=Bitmap.createBitmap(source,0,0,source.getWidth(),source.getHeight(),matrix,true);
        if(rotated!=source)source.recycle();
        return rotated;
    }
    private void startCameraAnalysis(){
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){stopSelf();return;}
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            try{
                provider=future.get();
                ImageAnalysis analysis=new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(cameraExecutor,proxy->{
                    try{
                        if(landmarker!=null){
                            Bitmap bitmap=rotateToUpright(proxy.toBitmap(),proxy.getImageInfo().getRotationDegrees());
                            MPImage image=new BitmapImageBuilder(bitmap).build();
                            long timestamp=Math.max(SystemClock.uptimeMillis(),lastFrameTimestamp+1);
                            lastFrameTimestamp=timestamp;
                            landmarker.detectAsync(image,timestamp);
                        }
                    }catch(Exception e){Log.e(TAG,"Frame analysis failed",e);}
                    finally{proxy.close();}
                });
                provider.unbindAll();provider.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,analysis);running=true;
            }catch(Exception e){Log.e(TAG,"Camera binding failed",e);stopSelf();}
        },ContextCompat.getMainExecutor(this));
    }
    private void onResult(HandLandmarkerResult result,MPImage input){
        if(result==null||result.landmarks().isEmpty()||result.landmarks().get(0).size()<21){
            pinchActive=false;AetherAccessibilityService.markHandLost();return;
        }
        var hand=result.landmarks().get(0);
        var indexTip=hand.get(8);var thumbTip=hand.get(4);var wrist=hand.get(0);
        var indexMcp=hand.get(5);var middleMcp=hand.get(9);
        var ringMcp=hand.get(13);var pinkyMcp=hand.get(17);
        var middleTip=hand.get(12);
        boolean indexUp=indexTip.y()<hand.get(6).y()&&hand.get(6).y()<indexMcp.y();
        boolean middleUp=middleTip.y()<hand.get(10).y()&&hand.get(10).y()<middleMcp.y();
        boolean ringFolded=hand.get(16).y()>hand.get(14).y();
        boolean pinkyFolded=hand.get(20).y()>hand.get(18).y();
        boolean middleFolded=middleTip.y()>hand.get(10).y();
        boolean indexFolded=indexTip.y()>hand.get(6).y();
        // Index-thumb is the ONLY click/cursor pinch. Require the remaining fingers folded.
        float indexThumbDistance=(float)Math.hypot(indexTip.x()-thumbTip.x(),indexTip.y()-thumbTip.y());
        boolean indexThumbPose=indexUp&&middleFolded&&ringFolded&&pinkyFolded;
        if(!pinchActive&&indexThumbPose&&indexThumbDistance<=0.040f)pinchActive=true;
        else if(pinchActive&&(!indexThumbPose||indexThumbDistance>=0.065f))pinchActive=false;
        float palmX=(wrist.x()+indexMcp.x()+middleMcp.x()+ringMcp.x()+pinkyMcp.x())/5f;
        float palmY=(wrist.y()+indexMcp.y()+middleMcp.y()+ringMcp.y()+pinkyMcp.y())/5f;
        // Scroll mode: middle finger alone is extended; index, ring, pinky and thumb stay folded.
        boolean indexFolded=hand.get(8).y()>hand.get(6).y();
        float thumbToIndexMcp=(float)Math.hypot(thumbTip.x()-indexMcp.x(),thumbTip.y()-indexMcp.y());
        boolean thumbFolded=thumbToIndexMcp<0.18f;
        boolean middleOnlyScroll=middleUp&&indexFolded&&ringFolded&&pinkyFolded&&thumbFolded;
        float pinchX=(indexTip.x()+thumbTip.x())*.5f;
        float pinchY=(indexTip.y()+thumbTip.y())*.5f;
        // Dedicated middle-finger + thumb pinch controls horizontal page turning.
        float middleThumbDx=middleTip.x()-thumbTip.x();
        float middleThumbDy=middleTip.y()-thumbTip.y();
        float middleThumbDistance=(float)Math.hypot(middleThumbDx,middleThumbDy);
        boolean pageSwipePose=middleUp&&indexFolded&&ringFolded&&pinkyFolded;
        boolean pageSwipePinch=pageSwipePose&&middleThumbDistance<=0.045f;
        float pageSwipeX=(middleTip.x()+thumbTip.x())*.5f;
        float pageSwipeY=(middleTip.y()+thumbTip.y())*.5f;
        AetherAccessibilityService.updateAirPageSwipe(pageSwipeX,pageSwipeY,pageSwipePinch);
        AetherAccessibilityService.updateFromGesture(pinchX,pinchY,"HAND",pinchActive,middleOnlyScroll,palmX,middleTip.y());
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){super.onStartCommand(intent,flags,startId);return START_STICKY;}
    @Override public void onDestroy(){
        running=false;if(provider!=null)provider.unbindAll();
        if(landmarker!=null)landmarker.close();if(cameraExecutor!=null)cameraExecutor.shutdown();super.onDestroy();
    }
}