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
    private float previousPalmX=Float.NaN;
    private boolean handVisible=false;
    private long lastScrollAt=0,lastSwipeAt=0;
    private boolean pointerActive=false,pointerMoved=false;
    private float pointerStartX,pointerStartY,pointerCursorStartX,pointerCursorStartY;
    private long pointerStartAt=0;
    private int pendingPinches=0;
    private long lastPinchAt=0;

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
    private boolean dragWasDown=false,dragGestureInFlight=false,dragStrokeOpen=false;
    private GestureDescription.StrokeDescription dragStroke;
    private float dragLastX=Float.NaN,dragLastY=Float.NaN;
    private float dragScreenX,dragScreenY,dragPendingX,dragPendingY;
    private boolean dragTracking=false;
    private float dragAnchorX,dragAnchorY,dragOriginX,dragOriginY;
    private long scrollGestureStartedAt=0;
    private boolean scrollModeUp=false,scrollModeDown=false,scrollGestureActive=false;
    private void update(float nx,float ny,String gesture,boolean pointerPinch,boolean dragPinch,boolean scrollUp,boolean scrollDown,float palmX,float palmY,long now){
        if(!handVisible){
            if(Float.isNaN(cursorX)){cursorX=width*.5f;cursorY=height*.5f;moveCursor();}
            handVisible=true;previousPalmX=Float.NaN;
        }

        int activeCount=(pointerPinch?1:0)+(dragPinch?1:0)+(scrollUp?1:0)+(scrollDown?1:0);
        if(activeCount>1){
            cancelPointer();stopDrag();cancelScroll();previousPalmX=Float.NaN;
            return;
        }

        // Each frame belongs to exactly one command. Scroll never falls through to click, drag or cursor.
        if(scrollUp||scrollDown){
            cancelPointer();stopDrag();previousPalmX=Float.NaN;
            handleScroll(scrollUp,scrollDown,now);
            return;
        }
        if(dragPinch){
            cancelPointer();cancelScroll();previousPalmX=Float.NaN;
            handleDrag(nx,ny);
            return;
        }
        if(pointerPinch){
            stopDrag();cancelScroll();previousPalmX=Float.NaN;
            handlePointer(nx,ny,now);
            return;
        }

        finishPointer(now);
        stopDrag();
        finishScroll(now);
        if("Open_Palm".equals(gesture)){
            if(Float.isNaN(previousPalmX))previousPalmX=palmX;
            float d=palmX-previousPalmX;
            if(Math.abs(d)>=.22f&&now-lastSwipeAt>650){horizontalSwipe(d<0);lastSwipeAt=now;previousPalmX=palmX;}
        }else previousPalmX=Float.NaN;
    }

    private void handlePointer(float nx,float ny,long now){
        if(!pointerActive){
            pointerActive=true;pointerMoved=false;
            pointerStartX=nx;pointerStartY=ny;pointerStartAt=now;
            pointerCursorStartX=cursorX;pointerCursorStartY=cursorY;
        }
        // A sustained 8+4 contact for 30 ms becomes cursor movement.
        // Short contacts are reserved for click counting and never move the cursor.
        if(!pointerMoved&&now-pointerStartAt>=30)pointerMoved=true;
        if(pointerMoved){
            float sens=sensitivity()/100f;
            float signX=pref("invert_x",true)?-1f:1f;
            float signY=pref("invert_y",false)?-1f:1f;
            float targetX=clamp(pointerCursorStartX+(nx-pointerStartX)*width*3.0f*sens*signX,dp(2),width-dp(3));
            float targetY=clamp(pointerCursorStartY+(ny-pointerStartY)*height*2.0f*sens*signY,dp(2),height-dp(3));
            // Exponential smoothing keeps movement stable. Releasing 8+4 locks the cursor.
            cursorX+=(targetX-cursorX)*0.48f;
            cursorY+=(targetY-cursorY)*0.42f;
            moveCursor();
        }
    }

    private void finishPointer(long now){
        if(pointerActive){
            pointerActive=false;
            long contactDuration=now-pointerStartAt;
            boolean movementMode=pointerMoved||contactDuration>=30;
            if(movementMode){
                // A 30 ms (or longer) contact is movement-only: release locks, never clicks.
                pendingPinches=0;lastPinchAt=0;
            }else if(pref("pinch_click",true)){
                // Brief 8+4 contacts (typically about 20 ms) accumulate as multi-clicks.
                if(now-lastPinchAt>1000)pendingPinches=0;
                pendingPinches++;
                lastPinchAt=now;
            }
            pointerMoved=false;pointerStartAt=0;
        }
        if(pendingPinches>0&&now-lastPinchAt>1000){
            if(pref("pinch_click",true)){
                int count=pendingPinches;
                float x=cursorX,y=cursorY;
                for(int i=0;i<count;i++){
                    final long delay=i*115L;
                    main.postDelayed(()->tap(x,y),delay);
                }
            }
            pendingPinches=0;lastPinchAt=0;
        }
    }

    private void cancelPointer(){
        pointerActive=false;pointerMoved=false;pointerStartAt=0;
        pendingPinches=0;lastPinchAt=0;
    }

    private void handleDrag(float nx,float ny){
        if(!dragTracking){
            // Arm drag first; do not generate any screen contact for tiny hand tremors.
            if(dragStrokeOpen||dragGestureInFlight)return;
            dragTracking=true;
            dragAnchorX=nx;dragAnchorY=ny;
            dragOriginX=cursorX;dragOriginY=cursorY;
            dragLastX=nx;dragLastY=ny;
            return;
        }
        float totalDx=(nx-dragAnchorX)*width;
        float totalDy=(ny-dragAnchorY)*height;
        if(!dragWasDown){
            // Require a deliberate hand movement before the screen is touched.
            if(Math.hypot(totalDx,totalDy)<dp(28))return;
            dragWasDown=true;
            dragScreenX=dragOriginX;dragScreenY=dragOriginY;
        }
        // Horizontal drag is amplified because the front camera has less reliable
        // left/right travel; vertical drag remains deliberately less sensitive.
        dragPendingX=clamp(dragOriginX+totalDx*6.5f,dp(2),width-dp(3));
        dragPendingY=clamp(dragOriginY+totalDy*2.0f,dp(2),height-dp(3));
        dragLastX=nx;dragLastY=ny;
        dispatchDragSegment();
    }

    private void dispatchDragSegment(){
        if(!dragWasDown||dragGestureInFlight)return;
        final float targetX=dragPendingX,targetY=dragPendingY;
        if(Math.hypot(targetX-dragScreenX,targetY-dragScreenY)<dp(5))return;
        Path p=new Path();p.moveTo(dragScreenX,dragScreenY);p.lineTo(targetX,targetY);
        GestureDescription.StrokeDescription nextStroke;
        try{
            nextStroke=dragStrokeOpen
                ?dragStroke.continueStroke(p,0,110,true)
                :new GestureDescription.StrokeDescription(p,0,110,true);
        }catch(IllegalStateException e){
            dragStroke=null;dragStrokeOpen=false;return;
        }
        dragStroke=nextStroke;dragStrokeOpen=true;dragGestureInFlight=true;
        boolean accepted=dispatchGesture(new GestureDescription.Builder().addStroke(nextStroke).build(),
            new GestureResultCallback(){
                @Override public void onCompleted(GestureDescription gesture){
                    dragScreenX=targetX;dragScreenY=targetY;
                    dragGestureInFlight=false;
                    if(dragWasDown)dispatchDragSegment();
                    else finishDragStroke();
                }
                @Override public void onCancelled(GestureDescription gesture){
                    dragGestureInFlight=false;dragStroke=null;dragStrokeOpen=false;
                    if(dragWasDown){
                        dragScreenX=cursorX;dragScreenY=cursorY;
                        dragPendingX=dragScreenX;dragPendingY=dragScreenY;
                    }
                }
            },null);
        if(!accepted){dragGestureInFlight=false;dragStroke=null;dragStrokeOpen=false;}
    }

    private void finishDragStroke(){
        if(!dragStrokeOpen||dragGestureInFlight||dragStroke==null)return;
        Path p=new Path();p.moveTo(dragScreenX,dragScreenY);p.lineTo(dragScreenX+0.1f,dragScreenY+0.1f);
        GestureDescription.StrokeDescription ending;
        try{ending=dragStroke.continueStroke(p,0,45,false);}
        catch(IllegalStateException e){dragStroke=null;dragStrokeOpen=false;return;}
        dragStroke=ending;dragGestureInFlight=true;
        boolean accepted=dispatchGesture(new GestureDescription.Builder().addStroke(ending).build(),
            new GestureResultCallback(){
                @Override public void onCompleted(GestureDescription gesture){
                    dragGestureInFlight=false;dragStroke=null;dragStrokeOpen=false;
                }
                @Override public void onCancelled(GestureDescription gesture){
                    dragGestureInFlight=false;dragStroke=null;dragStrokeOpen=false;
                }
            },null);
        if(!accepted){dragGestureInFlight=false;dragStroke=null;dragStrokeOpen=false;}
    }

    private void stopDrag(){
        dragTracking=false;
        if(dragWasDown)dragWasDown=false;
        dragLastX=Float.NaN;dragLastY=Float.NaN;
        if(dragStrokeOpen&&!dragGestureInFlight)finishDragStroke();
    }

    private void handleScroll(boolean up,boolean down,long now){
        if(up&&down){cancelScroll();return;}
        boolean active=up||down;
        if(!active)return;
        if(!scrollGestureActive||(up&&!scrollModeUp)||(down&&!scrollModeDown)){
            scrollGestureActive=true;scrollGestureStartedAt=now;
            scrollModeUp=up;scrollModeDown=down;lastScrollAt=0;
        }else if(now-scrollGestureStartedAt>=2000&&(lastScrollAt==0||now-lastScrollAt>=360)){
            scroll(up);lastScrollAt=now;
        }
    }

    private void finishScroll(long now){
        if(scrollGestureActive){
            if(now-scrollGestureStartedAt<2000)scroll(scrollModeUp);
            cancelScroll();
        }
    }

    private void cancelScroll(){
        scrollGestureActive=false;scrollModeUp=false;scrollModeDown=false;
        scrollGestureStartedAt=0;lastScrollAt=0;
    }
    private float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
    private void moveCursor(){
        if(cursor==null)return;int px=Math.max(0,Math.min(width-dp(34),(int)cursorX-dp(4)));
        int py=Math.max(0,Math.min(height-dp(42),(int)cursorY-dp(4)));
        if(params.x!=px||params.y!=py){params.x=px;params.y=py;try{wm.updateViewLayout(cursor,params);}catch(Exception ignored){}}
    }
    private void onHandLost(){
        if(!handVisible)return;
        handVisible=false;airSwipePinching=false;airSwipeAnchorX=Float.NaN;airSwipeAnchorY=Float.NaN;
        previousPalmX=Float.NaN;cancelPointer();stopDrag();cancelScroll();
    }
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