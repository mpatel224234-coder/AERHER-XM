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
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class AetherAccessibilityService extends AccessibilityService {
    private static volatile AetherAccessibilityService active;
    private final Handler main=new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Cursor cursor;
    private WindowManager.LayoutParams params;
    private int width,height;
    private float x,y;
    private boolean pinching;
    private String lastAction="";
    private long lastActionAt;

    public static boolean isConnected(){ return active!=null; }
    public static void updateFromGesture(float nx,float ny,String gesture,boolean pinch){
        AetherAccessibilityService s=active;
        if(s!=null) s.main.post(()->s.update(nx,ny,gesture,pinch));
    }
    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        active=this; wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm=getResources().getDisplayMetrics(); width=dm.widthPixels; height=dm.heightPixels;
        cursor=new Cursor();
        params=new WindowManager.LayoutParams(dp(34),dp(34),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.START;
        try{wm.addView(cursor,params);}catch(Exception e){cursor=null;}
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}
    private void update(float nx,float ny,String gesture,boolean pinch){
        x=Math.max(0,Math.min(width-1,nx*width)); y=Math.max(0,Math.min(height-1,ny*height));
        if(cursor!=null){
            params.x=Math.max(0,Math.min(width-dp(34),(int)x-dp(17)));
            params.y=Math.max(0,Math.min(height-dp(34),(int)y-dp(17)));
            try{wm.updateViewLayout(cursor,params);}catch(Exception ignored){}
            cursor.invalidate();
        }
        if(pinch&&!pinching) tap(x,y);
        pinching=pinch;
        long now=System.currentTimeMillis();
        if(gesture!=null&&!gesture.equals(lastAction)&&now-lastActionAt>800){
            switch(gesture){
                case "Thumb_Up": performGlobalAction(GLOBAL_ACTION_BACK); mark(gesture,now); break;
                case "Thumb_Down": performGlobalAction(GLOBAL_ACTION_HOME); mark(gesture,now); break;
                case "ILoveYou": performGlobalAction(GLOBAL_ACTION_RECENTS); mark(gesture,now); break;
                case "Victory": doubleTap(x,y); mark(gesture,now); break;
                case "Closed_Fist": swipe(x,y,x,Math.max(dp(40),y-dp(220))); mark(gesture,now); break;
                default: break;
            }
        }
        if(gesture!=null&&!gesture.equals(lastAction)&&now-lastActionAt>800) lastAction="";
    }
    private void mark(String g,long t){lastAction=g;lastActionAt=t;}
    private void tap(float px,float py){
        Path p=new Path();p.moveTo(px,py);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,70)).build(),null,null);
    }
    private void doubleTap(float px,float py){
        Path a=new Path();a.moveTo(px,py);Path b=new Path();b.moveTo(px,py);
        GestureDescription.Builder g=new GestureDescription.Builder();
        g.addStroke(new GestureDescription.StrokeDescription(a,0,55));
        g.addStroke(new GestureDescription.StrokeDescription(b,140,55));
        dispatchGesture(g.build(),null,null);
    }
    private void swipe(float x1,float y1,float x2,float y2){
        Path p=new Path();p.moveTo(x1,y1);p.lineTo(x2,y2);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,250)).build(),null,null);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){
        if(active==this)active=null;
        if(cursor!=null&&wm!=null)try{wm.removeView(cursor);}catch(Exception ignored){}
        cursor=null;super.onDestroy();
    }
    private final class Cursor extends View{
        private final Paint ring=new Paint(3),dot=new Paint(3);
        Cursor(){super(AetherAccessibilityService.this);ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(2.5f));ring.setColor(Color.rgb(54,230,165));dot.setColor(Color.WHITE);}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float cx=getWidth()/2f,cy=getHeight()/2f;
            c.drawCircle(cx,cy,dp(12),ring);c.drawCircle(cx,cy,dp(3),dot);}
    }
}
