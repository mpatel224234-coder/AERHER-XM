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
    private float smoothX=Float.NaN,smoothY=Float.NaN;
    private float previousPointY=Float.NaN,previousPalmX=Float.NaN;
    private boolean pinchArmed=true;
    private int pinchFrames=0;
    private long lastClickAt=0,lastScrollAt=0,lastSwipeAt=0;

    public static boolean isConnected(){return active!=null;}
    public static void updateFromGesture(float nx,float ny,String gesture,boolean pinch,float palmX){
        AetherAccessibilityService s=active;
        long now=SystemClock.elapsedRealtime();
        if(s!=null && now-lastPostedAt>=20){
            lastPostedAt=now;
            s.main.post(()->s.update(nx,ny,gesture,pinch,palmX));
        }
    }

    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        active=this;
        wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm=new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        width=dm.widthPixels;height=dm.heightPixels;
        cursor=new Cursor();
        params=new WindowManager.LayoutParams(dp(32),dp(32),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.START;
        try{wm.addView(cursor,params);}catch(Exception e){cursor=null;}
    }

    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}

    private void update(float nx,float ny,String gesture,boolean pinch,float palmX){
        // Exponential smoothing removes camera landmark jitter without making the cursor sluggish.
        float rawX=Math.max(0,Math.min(1,nx))*width;
        float rawY=Math.max(0,Math.min(1,ny))*height;
        if(Float.isNaN(smoothX)){smoothX=rawX;smoothY=rawY;}
        smoothX += (rawX-smoothX)*0.30f;
        smoothY += (rawY-smoothY)*0.30f;
        if(cursor!=null){
            int px=Math.max(0,Math.min(width-dp(32),(int)smoothX-dp(16)));
            int py=Math.max(0,Math.min(height-dp(32),(int)smoothY-dp(16)));
            if(Math.abs(params.x-px)>1 || Math.abs(params.y-py)>1){
                params.x=px;params.y=py;
                try{wm.updateViewLayout(cursor,params);}catch(Exception ignored){}
            }
        }

        long now=SystemClock.elapsedRealtime();
        // Pinch requires two consecutive frames and a fresh release before another click.
        if(pinch){
            pinchFrames++;
            if(pinchArmed && pinchFrames>=2 && now-lastClickAt>420){
                tap(smoothX,smoothY);
                lastClickAt=now;
                pinchArmed=false;
            }
        }else{
            pinchFrames=0;
            pinchArmed=true;
        }

        if("Pointing_Up".equals(gesture)){
            if(Float.isNaN(previousPointY)) previousPointY=ny;
            float dy=ny-previousPointY;
            if(Math.abs(dy)>=0.085f && now-lastScrollAt>520){
                // Finger moving up (smaller camera Y) scrolls content upward.
                if(dy<0) scroll(true); else scroll(false);
                lastScrollAt=now;
                previousPointY=ny;
            }else if(Math.abs(dy)<0.035f){
                previousPointY=previousPointY*0.88f+ny*0.12f;
            }
        }else previousPointY=Float.NaN;

        if("Open_Palm".equals(gesture)){
            if(Float.isNaN(previousPalmX)) previousPalmX=palmX;
            float dx=palmX-previousPalmX;
            if(Math.abs(dx)>=0.18f && now-lastSwipeAt>700){
                if(dx<0) horizontalSwipe(true); else horizontalSwipe(false);
                lastSwipeAt=now;
                previousPalmX=palmX;
            }
        }else previousPalmX=Float.NaN;
    }

    private void tap(float px,float py){
        Path p=new Path();p.moveTo(px,py);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,65)).build(),null,null);
    }

    private void scroll(boolean up){
        float cx=width*0.50f;
        float fromY=up?height*0.72f:height*0.30f;
        float toY=up?height*0.30f:height*0.72f;
        Path p=new Path();p.moveTo(cx,fromY);p.lineTo(cx,toY);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,260)).build(),null,null);
    }

    private void horizontalSwipe(boolean left){
        float fromX=left?width*0.78f:width*0.22f;
        float toX=left?width*0.22f:width*0.78f;
        float cy=height*0.52f;
        Path p=new Path();p.moveTo(fromX,cy);p.lineTo(toX,cy);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,240)).build(),null,null);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){}

    @Override public void onDestroy(){
        if(active==this)active=null;
        if(cursor!=null&&wm!=null)try{wm.removeView(cursor);}catch(Exception ignored){}
        cursor=null;super.onDestroy();
    }

    private final class Cursor extends View{
        private final Paint ring=new Paint(3),dot=new Paint(3),halo=new Paint(3);
        Cursor(){super(AetherAccessibilityService.this);
            ring.setStyle(Paint.Style.STROKE);ring.setStrokeWidth(dp(2.5f));
            ring.setColor(Color.rgb(54,230,165));dot.setColor(Color.WHITE);
            halo.setStyle(Paint.Style.STROKE);halo.setStrokeWidth(dp(1));
            halo.setColor(Color.argb(110,54,230,165));}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float cx=getWidth()/2f,cy=getHeight()/2f;
            c.drawCircle(cx,cy,dp(14),halo);c.drawCircle(cx,cy,dp(10),ring);
            c.drawCircle(cx,cy,dp(2.5f),dot);
        }
    }
}
