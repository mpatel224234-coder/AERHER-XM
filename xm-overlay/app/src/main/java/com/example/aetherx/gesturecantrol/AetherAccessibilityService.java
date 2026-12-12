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
    private WindowManager wm; private Cursor cursor; private WindowManager.LayoutParams params;
    private int width,height;
    private float cursorX=Float.NaN,cursorY=Float.NaN;
    private float handAnchorX,handAnchorY,cursorAnchorX,cursorAnchorY;
    private float previousPointY=Float.NaN,previousPalmX=Float.NaN,lastTargetX=Float.NaN,lastTargetY=Float.NaN;
    private boolean handVisible=false,pinchWasDown=false;
    private float pinchStartX,pinchStartY;
    private long pinchStartedAt=0;
    private long lastClickAt=0,lastScrollAt=0,lastSwipeAt=0,lastFrameAt=0;

    public static boolean isConnected(){return active!=null;}
    public static void updateFromGesture(float nx,float ny,String gesture,boolean pointerPinch,boolean dragPinch,boolean scrollUp,boolean scrollDown,float palmX,float palmY){
        AetherAccessibilityService s=active; long now=SystemClock.elapsedRealtime();
        if(s!=null&&now-lastPostedAt>=16){lastPostedAt=now;s.main.post(()->s.update(nx,ny,gesture,pointerPinch,dragPinch,scrollUp,scrollDown,palmX,palmY,now));}
    }
    private boolean airSwipePinching=false;
    private float airSwipeAnchorX=Float.NaN,airSwipeAnchorY=Float.NaN;
    private long lastAirPageSwipeAt=0;
    public static void updateAirPageSwipe(float nx,float ny,boolean pinching){
        AetherAccessibilityService s=active;
        if(s!=null){long now=SystemClock.elapsedRealtime();s.main.post(()->s.handleAirPageSwipe(nx,ny,pinching,now));}
    }
    private void handleAirPageSwipe(float nx,float ny,boolean pinching,long now){
        if(pinching){
            if(!airSwipePinching){
                airSwipePinching=true;airSwipeAnchorX=nx;airSwipeAnchorY=ny;
            }
        }else if(airSwipePinching){
            float dx=nx-airSwipeAnchorX,dy=ny-airSwipeAnchorY;
            airSwipePinching=false;
            // Treat middle+thumb as a held touchscreen contact; release after a directional drag.
            if((float)Math.hypot(dx,dy)>=0.035f&&now-lastAirPageSwipeAt>180){
                swipeBetween(airSwipeAnchorX,airSwipeAnchorY,nx,ny);
                lastAirPageSwipeAt=now;
            }
            airSwipeAnchorX=Float.NaN;airSwipeAnchorY=Float.NaN;
        }
    }
    private void swipeBetween(float startX,float startY,float endX,float endY){
        float sx=clamp(startX*width,dp(4),width-dp(4));
        float sy=clamp(startY*height,dp(4),height-dp(4));
        float ex=clamp(endX*width,dp(4),width-dp(4));
        float ey=clamp(endY*height,dp(4),height-dp(4));
        Path p=new Path();p.moveTo(sx,sy);p.lineTo(ex,ey);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,260)).build(),null,null);
    }
    public static void markHandLost(){AetherAccessibilityService s=active;if(s!=null)s.main.post(s::onHandLost);}
    @Override protected void onServiceConnected(){
        super.onServiceConnected();active=this;wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(dm);width=dm.widthPixels;height=dm.heightPixels;
        cursor=new Cursor();
        params=new WindowManager.LayoutParams(dp(34),dp(42),WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.START;try{wm.addView(cursor,params);}catch(Exception e){cursor=null;}
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}
    private boolean pref(String key,boolean fallback){return getSharedPreferences("cursor_settings",MODE_PRIVATE).getBoolean(key,fallback);}
    private int sensitivity(){return getSharedPreferences("cursor_settings",MODE_PRIVATE).getInt("sensitivity",100);}
    private boolean dragWasDown=false;
    private float dragLastX=Float.NaN,dragLastY=Float.NaN;
    private long dragLastAt=0,scrollGestureStartedAt=0;
    private boolean scrollModeUp=false,scrollModeDown=false,scrollGestureActive=false;
    private int pinchReleaseCount=0;
    private long lastPinchReleaseAt=0;
    private void update(float nx,float ny,String gesture,boolean pointerPinch,boolean dragPinch,boolean scrollUp,boolean scrollDown,float palmX,float palmY,long now){
        if(!handVisible){
            if(Float.isNaN(cursorX)){cursorX=width*.5f;cursorY=height*.5f;moveCursor();}
            handAnchorX=nx;handAnchorY=ny;cursorAnchorX=cursorX;cursorAnchorY=cursorY;
            handVisible=true;pinchWasDown=false;previousPalmX=Float.NaN;
        }
        // 8+4: smooth full-screen cursor movement while pinched.
        if(pointerPinch){
            if(!pinchWasDown){
                pinchWasDown=true;handAnchorX=nx;handAnchorY=ny;cursorAnchorX=cursorX;cursorAnchorY=cursorY;lastFrameAt=0;
            }
            float sens=sensitivity()/100f;
            float signX=pref("invert_x",true)?-1f:1f,signY=pref("invert_y",false)?-1f:1f;
            float targetX=cursorAnchorX+(nx-handAnchorX)*width*2.20f*sens*signX;
            float targetY=cursorAnchorY+(ny-handAnchorY)*height*1.20f*sens*signY;
            targetX=clamp(targetX,dp(2),width-dp(3));targetY=clamp(targetY,dp(2),height-dp(3));
            float dt=lastFrameAt==0?.033f:Math.max(.008f,Math.min(.080f,(now-lastFrameAt)/1000f));lastFrameAt=now;
            float dx=targetX-cursorX,dy=targetY-cursorY,dist=(float)Math.hypot(dx,dy);
            if(dist>dp(1.5f)){
                float alphaX=dist>dp(70)?.48f:(dist>dp(18)?.36f:.28f);
                float alphaY=dist>dp(70)?.42f:(dist>dp(18)?.30f:.20f);
                float sx=clamp(dx*alphaX,-dp(260)*dt,dp(260)*dt);
                float sy=clamp(dy*alphaY,-dp(180)*dt,dp(180)*dt);
                cursorX+=sx;cursorY+=sy;moveCursor();
            }
        }else if(pinchWasDown){
            pinchWasDown=false;lastFrameAt=0;
            if(now-lastPinchReleaseAt>520)pinchReleaseCount=0;
            pinchReleaseCount++;lastPinchReleaseAt=now;
        }
        // Resolve multi-pinch only after the short grouping window:
        // 2 pinches => one click; 3 pinches => double click.
        if(!pointerPinch&&pinchReleaseCount>0&&now-lastPinchReleaseAt>520){
            if(pref("pinch_click",true)){
                if(pinchReleaseCount==2)tap(cursorX,cursorY);
                else if(pinchReleaseCount>=3){tap(cursorX,cursorY);main.postDelayed(()->tap(cursorX,cursorY),110);}
            }
            pinchReleaseCount=0;
        }
        // 12+4: held drag. Send short continuous directional drag segments.
        if(dragPinch){
            if(!dragWasDown){dragWasDown=true;dragLastX=nx;dragLastY=ny;dragLastAt=now;}
            else if(now-dragLastAt>=110){
                float dx=(nx-dragLastX)*width,dy=(ny-dragLastY)*height;
                if(Math.hypot(dx,dy)>=3f){
                    float sx=clamp(cursorX,dp(2),width-dp(3)),sy=clamp(cursorY,dp(2),height-dp(3));
                    Path p=new Path();p.moveTo(sx,sy);p.lineTo(clamp(sx+dx,dp(2),width-dp(3)),clamp(sy+dy,dp(2),height-dp(3)));
                    dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,180)).build(),null,null);
                    cursorX=clamp(cursorX+dx,dp(2),width-dp(3));cursorY=clamp(cursorY+dy,dp(2),height-dp(3));moveCursor();
                }
                dragLastX=nx;dragLastY=ny;dragLastAt=now;
            }
        }else{dragWasDown=false;dragLastX=Float.NaN;dragLastY=Float.NaN;}
        // New isolated scroll: 4+16 UP, 4+20 DOWN.
        // Short touch = one scroll on release; hold >=2 seconds = repeated scrolling until release.
        boolean activeScroll=scrollUp||scrollDown;
        if(scrollUp&&scrollDown){
            // Ambiguous frame: cancel rather than accidentally choosing UP or DOWN.
            scrollGestureActive=false;scrollModeUp=false;scrollModeDown=false;
            scrollGestureStartedAt=0;lastScrollAt=0;
        }else if(activeScroll){
            boolean up=scrollUp;
            if(!scrollGestureActive || (up&&!scrollModeUp) || (!up&&!scrollModeDown)){
                scrollGestureActive=true;scrollGestureStartedAt=now;
                scrollModeUp=up;scrollModeDown=!up;lastScrollAt=0;
            }else if(now-scrollGestureStartedAt>=2000 && (lastScrollAt==0 || now-lastScrollAt>=360)){
                scroll(up);lastScrollAt=now;
            }
        }else if(scrollGestureActive){
            if(now-scrollGestureStartedAt<2000)scroll(scrollModeUp);
            scrollGestureActive=false;scrollModeUp=false;scrollModeDown=false;
            scrollGestureStartedAt=0;lastScrollAt=0;
        }
        if("Open_Palm".equals(gesture)&&!pointerPinch&&!dragPinch&&!activeScroll){
            if(Float.isNaN(previousPalmX))previousPalmX=palmX;
            float d=palmX-previousPalmX;
            if(Math.abs(d)>=.22f&&now-lastSwipeAt>650){horizontalSwipe(d<0);lastSwipeAt=now;previousPalmX=palmX;}
        }else previousPalmX=Float.NaN;
    }
    private float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
    private void moveCursor(){
        if(cursor==null)return;int px=Math.max(0,Math.min(width-dp(34),(int)cursorX-dp(4)));
        int py=Math.max(0,Math.min(height-dp(42),(int)cursorY-dp(4)));
        if(params.x!=px||params.y!=py){params.x=px;params.y=py;try{wm.updateViewLayout(cursor,params);}catch(Exception ignored){}}
    }
    private void onHandLost(){if(!handVisible)return;handVisible=false;pinchWasDown=false;airSwipePinching=false;airSwipeAnchorX=Float.NaN;airSwipeAnchorY=Float.NaN;previousPointY=Float.NaN;previousPalmX=Float.NaN;lastFrameAt=0;scrollGestureActive=false;scrollModeUp=false;scrollModeDown=false;scrollGestureStartedAt=0;lastScrollAt=0;}
    private void tap(float x,float y){Path p=new Path();p.moveTo(x,y);dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,75)).build(),null,null);}
    private void scroll(boolean up){float cx=width*.50f,from=up?height*.72f:height*.30f,to=up?height*.30f:height*.72f;Path p=new Path();p.moveTo(cx,from);p.lineTo(cx,to);dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,260)).build(),null,null);}
    private void horizontalSwipe(boolean left){float from=left?width*.78f:width*.22f,to=left?width*.22f:width*.78f,cy=height*.52f;Path p=new Path();p.moveTo(from,cy);p.lineTo(to,cy);dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,240)).build(),null,null);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){if(active==this)active=null;if(cursor!=null&&wm!=null)try{wm.removeView(cursor);}catch(Exception ignored){}cursor=null;super.onDestroy();}
    private final class Cursor extends View{
        private final Paint fill=new Paint(3),outline=new Paint(3);
        Cursor(){super(AetherAccessibilityService.this);fill.setColor(Color.WHITE);fill.setStyle(Paint.Style.FILL);outline.setColor(Color.rgb(15,25,25));outline.setStyle(Paint.Style.STROKE);outline.setStrokeWidth(dp(1.5f));}
        @Override protected void onDraw(Canvas c){super.onDraw(c);Path a=new Path();a.moveTo(dp(3),dp(2));a.lineTo(dp(3),dp(31));a.lineTo(dp(10),dp(24));a.lineTo(dp(16),dp(38));a.lineTo(dp(21),dp(36));a.lineTo(dp(15),dp(22));a.lineTo(dp(26),dp(22));a.close();c.drawPath(a,outline);c.drawPath(a,fill);}
    }
}