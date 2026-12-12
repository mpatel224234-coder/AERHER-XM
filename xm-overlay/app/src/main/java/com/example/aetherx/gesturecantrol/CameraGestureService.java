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
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CameraGestureService extends LifecycleService {
    private static final String TAG="AERHER_CAMERA",CHANNEL="aerher_air_cursor";
    private static final int NOTIFICATION_ID=42;
    public static volatile boolean running=false;
    private ExecutorService cameraExecutor;
    private HandLandmarker landmarker;
    private ProcessCameraProvider provider;
    private boolean pointerContact=false,dragContact=false,scrollUpContact=false,scrollDownContact=false;
    private long lastFrameTimestamp=0;

    @Override public void onCreate(){
        super.onCreate();createChannel();Notification n=buildNotification();
        if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        else startForeground(NOTIFICATION_ID,n);
        cameraExecutor=Executors.newSingleThreadExecutor();
        try{
            BaseOptions base=BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build();
            HandLandmarker.HandLandmarkerOptions options=HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base).setRunningMode(RunningMode.LIVE_STREAM).setNumHands(2)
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
    private float distance(NormalizedLandmark a,NormalizedLandmark b){
        return (float)Math.hypot(a.x()-b.x(),a.y()-b.y());
    }
    private boolean extended(List<NormalizedLandmark> hand,int mcp,int pip,int tip){
        NormalizedLandmark a=hand.get(mcp),b=hand.get(pip),c=hand.get(tip),wrist=hand.get(0);
        float ax=a.x()-b.x(),ay=a.y()-b.y();
        float bx=c.x()-b.x(),by=c.y()-b.y();
        float lengths=(float)(Math.hypot(ax,ay)*Math.hypot(bx,by));
        if(lengths<0.00001f)return false;
        float straightness=(ax*bx+ay*by)/lengths;
        return straightness< -0.55f&&distance(c,wrist)>distance(b,wrist)*1.05f;
    }
    private boolean contact(boolean wasActive,float d,float enter,float release){
        return wasActive?d<release:d<enter;
    }
    private void resetContacts(){
        pointerContact=false;dragContact=false;scrollUpContact=false;scrollDownContact=false;
    }
    private void onResult(HandLandmarkerResult result,MPImage input){
        if(result==null||result.landmarks().isEmpty()){
            resetContacts();AetherAccessibilityService.markHandLost();return;
        }
        // Either left or right hand can control the app; all controls use the same landmark indices.
        var hand=result.landmarks().get(0);
        if(hand.size()<21){resetContacts();AetherAccessibilityService.markHandLost();return;}
        var thumb=hand.get(4);
        var indexTip=hand.get(8);
        var middleTip=hand.get(12);
        var ringTip=hand.get(16);
        var littleTip=hand.get(20);
        var wrist=hand.get(0);
        var indexMcp=hand.get(5);var middleMcp=hand.get(9);
        var ringMcp=hand.get(13);var littleMcp=hand.get(17);

        boolean indexUp=extended(hand,5,6,8);
        boolean middleUp=extended(hand,9,10,12);
        boolean ringUp=extended(hand,13,14,16);
        boolean littleUp=extended(hand,17,18,20);

        // Scale touch thresholds to the detected hand so distant and close hands behave consistently.
        float palmWidth=distance(indexMcp,littleMcp);
        float touchEnter=Math.max(0.018f,Math.min(0.050f,palmWidth*0.28f));
        float touchRelease=touchEnter*1.40f;
        float d84=distance(indexTip,thumb);
        float d124=distance(middleTip,thumb);
        float d416=distance(ringTip,thumb);
        float d420=distance(littleTip,thumb);

        // Every command requires its own pair AND the three unused fingers extended.
        pointerContact=middleUp&&ringUp&&littleUp&&contact(pointerContact,d84,touchEnter,touchRelease);
        dragContact=indexUp&&ringUp&&littleUp&&contact(dragContact,d124,touchEnter,touchRelease);
        scrollUpContact=indexUp&&middleUp&&littleUp&&contact(scrollUpContact,d416,touchEnter,touchRelease);
        scrollDownContact=indexUp&&middleUp&&ringUp&&contact(scrollDownContact,d420,touchEnter,touchRelease);

        int candidates=(pointerContact?1:0)+(dragContact?1:0)+(scrollUpContact?1:0)+(scrollDownContact?1:0);
        if(candidates!=1){
            if(candidates>1)resetContacts();
            pointerContact=false;dragContact=false;scrollUpContact=false;scrollDownContact=false;
        }
        boolean pointerPinch=pointerContact;
        boolean dragPinch=dragContact;
        boolean scrollUp=scrollUpContact;
        boolean scrollDown=scrollDownContact;

        float controlX=(dragPinch?(middleTip.x()+thumb.x())*.5f:(indexTip.x()+thumb.x())*.5f);
        float controlY=(dragPinch?(middleTip.y()+thumb.y())*.5f:(indexTip.y()+thumb.y())*.5f);
        float palmX=(wrist.x()+indexMcp.x()+middleMcp.x()+ringMcp.x()+littleMcp.x())/5f;
        float palmY=(wrist.y()+indexMcp.y()+middleMcp.y()+ringMcp.y()+littleMcp.y())/5f;
        String gesture=(indexUp&&middleUp&&ringUp&&littleUp)?"Open_Palm":"HAND";
        AetherAccessibilityService.updateFromGesture(controlX,controlY,gesture,pointerPinch,dragPinch,scrollUp,scrollDown,palmX,palmY);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){super.onStartCommand(intent,flags,startId);return START_STICKY;}
    @Override public void onDestroy(){
        running=false;if(provider!=null)provider.unbindAll();
        if(landmarker!=null)landmarker.close();if(cameraExecutor!=null)cameraExecutor.shutdown();super.onDestroy();
    }
}