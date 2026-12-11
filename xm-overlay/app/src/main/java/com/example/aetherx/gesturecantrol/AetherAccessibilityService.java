package com.example.aetherx.gesturecantrol;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class AetherAccessibilityService extends AccessibilityService {
    private static volatile AetherAccessibilityService active;
    private static volatile long lastPostedAt;
    private final Handler main=new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Cursor cursor;
    private WindowManager.LayoutParams params;
    private int width,height;
    private float cursorX=Float.NaN,cursorY=Float.NaN;
    private float handAnchorX,handAnchorY,cursorAnchorX,cursorAnchorY;
    private float previousPointY=Float.NaN,previousPalmX=Float.NaN;
    private float lastTargetX=Float.NaN,lastTargetY=Float.NaN;
    private boolean handVisible=false, pinchWasDown=false;
    private long lastClickAt=0,lastScrollAt=0,lastSwipeAt=0,lastFrameAt=0;

    public static boolean isConnected(){return active!=null;}
    public static void updateFromGesture(float nx,float ny,String gesture,boolean pinch,float palmX){
        AetherAccessibilityService s=active;
        long now=SystemClock.elapsedRealtime();
        if(s!=null && now-lastPostedAt>=16){
            lastPostedAt=now;
            s.main.post(()->s.update(nx,ny,gesture,pinch,palmX,now));
        }
    }
    public static void markHandLost(){
        AetherAccessibilityService s=active;
        if(s!=null)s.main.post(s::onHandLost);
    }

    @Override protected void onServiceConnected(){
        super.onServiceConnected();active=this;
        wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(dm);
        width=dm.widthPixels;height=dm.heightPixels;
        cursor=new Cursor();
        params=new WindowManager.LayoutParams(dp(34),dp(42),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.START;
        try{wm.addView(cursor,params);}catch(Exception e){cursor=null;}
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}

    private void update(float nx,float ny,String gesture,boolean pinch,float palmX,long now){
        // CameraX analysis frames are not preview-mirrored: keep natural X direction.
        if(!handVisible){
            // Reacquire at the existing pointer location; do not jump to the screen centre.
            handAnchorX=nx;handAnchorY=ny;
            cursorAnchorX=Float.isNaN(cursorX)?width*0.5f:cursorX;
            cursorAnchorY=Float.isNaN(cursorY)?height*0.5f:cursorY;
            lastTargetX=cursorAnchorX;lastTargetY=cursorAnchorY;
            handVisible=true;pinchWasDown=false;
            previousPointY=Float.NaN;previousPalmX=Float.NaN;
        }
        float targetX=cursorAnchorX+(nx-handAnchorX)*width*1.05f;
        float targetY=cursorAnchorY+(ny-handAnchorY)*height*1.05f;
        targetX=clamp(targetX,dp(2),width-dp(3));
        targetY=clamp(targetY,dp(2),height-dp(3));
        if(Float.isNaN(cursorX)){cursorX=targetX;cursorY=targetY;}
        float dt=lastFrameAt==0?0.033f:Math.max(0.008f,Math.min(0.080f,(now-lastFrameAt)/1000f));
        lastFrameAt=now;
        float dx=targetX-cursorX,dy=targetY-cursorY;
        float distance=(float)Math.hypot(dx,dy);
        // Dead zone + adaptive low-pass + maximum pointer speed to suppress jitter and runaway jumps.
        if(distance>dp(2.0f)){
            float alpha=distance>dp(70)?0.34f:(distance>dp(18)?0.24f:0.15f);
            float stepX=dx*alpha,stepY=dy*alpha;
            float maxStep=dp(82)*dt;
            float step=(float)Math.hypot(stepX,stepY);
            if(step>maxStep && step>0){stepX*=maxStep/step;stepY*=maxStep/step;}
            cursorX+=stepX;cursorY+=stepY;
        }
        moveCursor();

        // Press begins on pinch; exactly one click is emitted only after fingers separate.
        if(pinch && !pinchWasDown){pinchWasDown=true;}
        else if(!pinch && pinchWasDown){
            pinchWasDown=false;
            if(now-lastClickAt>260){tap(cursorX,cursorY);lastClickAt=now;}
        }

        if("Pointing_Up".equals(gesture)){
            if(Float.isNaN(previousPointY))previousPointY=ny;
            float fingerDelta=ny-previousPointY;
            if(Math.abs(fingerDelta)>=0.10f && now-lastScrollAt>360){
                scroll(fingerDelta<0);lastScrollAt=now;previousPointY=ny;
            }else if(Math.abs(fingerDelta)<0.035f){
                previousPointY=previousPointY*0.90f+ny*0.10f;
            }
        }else previousPointY=Float.NaN;

        if("Open_Palm".equals(gesture)){
            if(Float.isNaN(previousPalmX))previousPalmX=palmX;
            float palmDelta=palmX-previousPalmX;
            if(Math.abs(palmDelta)>=0.22f && now-lastSwipeAt>650){
                horizontalSwipe(palmDelta<0);lastSwipeAt=now;previousPalmX=palmX;
            }
        }else previousPalmX=Float.NaN;
    }

    private float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
    private void moveCursor(){
        if(cursor==null)return;
        int px=Math.max(0,Math.min(width-dp(34),(int)cursorX-dp(4)));
        int py=Math.max(0,Math.min(height-dp(42),(int)cursorY-dp(4)));
        if(Math.abs(params.x-px)>0||Math.abs(params.y-py)>0){
            params.x=px;params.y=py;
            try{wm.updateViewLayout(cursor,params);}catch(Exception ignored){}
        }
    }
    private void onHandLost(){
        if(!handVisible)return;
        handVisible=false;
        // If the hand leaves while pinching, cancel the pending press; never fire a click.
        pinchWasDown=false;previousPointY=Float.NaN;previousPalmX=Float.NaN;lastFrameAt=0;
    }
    private void tap(float x,float y){
        Path p=new Path();p.moveTo(x,y);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,75)).build(),null,null);
    }
    private void scroll(boolean up){
        float cx=width*0.50f,fromY=up?height*0.72f:height*0.30f,toY=up?height*0.30f:height*0.72f;
        Path p=new Path();p.moveTo(cx,fromY);p.lineTo(cx,toY);
        dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,260)).build(),null,null);
    }
    private void horizontalSwipe(boolean left){
        float fromX=left?width*0.78f:width*0.22f,toX=left?width*0.22f:width*0.78f,cy=height*0.52f;
        Path p=new Path();p.moveTo(fromX,cy);p.lineTo(toX,cy);
        dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,240)).build(),null,null);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){
        if(active==this)active=null;
        if(cursor!=null&&wm!=null)try{wm.removeView(cursor);}catch(Exception ignored){}
        cursor=null;super.onDestroy();
    }

    // Compact PC-style arrow pointer, drawn as a filled white arrow with dark outline.
    private final class Cursor extends View{
        private final Paint fill=new Paint(3),outline=new Paint(3);
        Cursor(){super(AetherAccessibilityService.this);
            fill.setColor(Color.WHITE);fill.setStyle(Paint.Style.FILL);
            outline.setColor(Color.rgb(15,25,25));outline.setStyle(Paint.Style.STROKE);outline.setStrokeWidth(dp(1.5f));}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            Path arrow=new Path();arrow.moveTo(dp(3),dp(2));arrow.lineTo(dp(3),dp(31));
            arrow.lineTo(dp(10),dp(24));arrow.lineTo(dp(16),dp(38));
            arrow.lineTo(dp(21),dp(36));arrow.lineTo(dp(15),dp(22));
            arrow.lineTo(dp(26),dp(22));arrow.close();
            c.drawPath(arrow,outline);c.drawPath(arrow,fill);
        }
    }
}