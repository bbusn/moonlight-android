package com.limelight.binding.input;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import com.limelight.nvstream.input.KeyboardPacket;

/** Client shortcuts consume their own keys/contacts before host input is generated. */
public final class SessionInputShortcuts {
    public interface Sink {
        void paste();
        void position(float x, float y);
        void rightButton(boolean down);
    }
    private final Sink sink;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean function;
    private volatile int controlKeys;
    private volatile boolean controlRightClick=true;
    private boolean pasteKeyDown, pasteReady;
    private boolean gesture, tap, rightDown;
    private float downX, downY;
    private long downTime;
    private final Runnable release=this::releaseRight;
    private void releaseRight() {
        if(rightDown) {rightDown=false;sink.rightButton(false);}
    }
    public SessionInputShortcuts(Sink sink) {this.sink=sink;}
    public boolean functionKey(int key,boolean down) {
        if(key==KeyEvent.KEYCODE_CTRL_LEFT || key==KeyEvent.KEYCODE_CTRL_RIGHT) {
            int bit=key==KeyEvent.KEYCODE_CTRL_LEFT?1:2;
            if(down)controlKeys|=bit;else controlKeys&=~bit;
            return false;
        }
        if(key!=KeyEvent.KEYCODE_FUNCTION)return false;
        function=down;return true;
    }
    /**
     * Whether Ctrl turns a primary click or a tap into a right click. Off, Ctrl goes
     * to the host with the click, as Windows needs for a multiple selection. Fn
     * means nothing to the host and keeps this role either way.
     */
    public void setControlRightClick(boolean enabled) {
        controlRightClick=enabled;
        if(!enabled && !function)cancelTouch();
    }
    public boolean rightClickModifierPressed(int meta) {
        if(function || (meta&KeyEvent.META_FUNCTION_ON)!=0)return true;
        return controlRightClick && (controlKeys!=0 || (meta&KeyEvent.META_CTRL_ON)!=0);
    }
    public boolean key(int key,boolean down,int heldModifiers,int eventModifiers,boolean allowed) {
        if(key==KeyEvent.KEYCODE_V) {
            if(down && pasteKeyDown)return true; // Auto-repeat must not paste twice.
            int chord=KeyboardPacket.MODIFIER_CTRL|KeyboardPacket.MODIFIER_SHIFT|KeyboardPacket.MODIFIER_ALT;
            if(down && allowed && ((heldModifiers|eventModifiers)&chord)==chord &&
                    ((heldModifiers|eventModifiers)&KeyboardPacket.MODIFIER_META)==0) {
                pasteKeyDown=pasteReady=true;return true;
            }
            if(!down && pasteKeyDown) {
                pasteKeyDown=false;
                return true;
            }
        }
        return false;
    }
    /** The sink suspends host modifiers for the paste, then restores the physical key state. */
    public void flushPaste() {
        if(pasteReady) {pasteReady=false;sink.paste();}
    }
    public boolean touch(MotionEvent event,float offsetX,float offsetY,boolean absolute,int slop) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            if(!rightClickModifierPressed(event.getMetaState()))return false;
            cancelTouch();gesture=tap=true;
            downX=event.getX()+offsetX;downY=event.getY()+offsetY;downTime=event.getEventTime();
        }
        if(!gesture)return false;
        float x=event.getX()+offsetX,y=event.getY()+offsetY;
        if(event.getPointerCount()!=1 || action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_POINTER_UP)tap=false;
        if(Math.hypot(x-downX,y-downY)>slop)tap=false;
        for(int i=0;i<event.getHistorySize();i++) {
            if(Math.hypot(event.getHistoricalX(0,i)+offsetX-downX,event.getHistoricalY(0,i)+offsetY-downY)>slop)tap=false;
        }
        if(action==MotionEvent.ACTION_CANCEL) {gesture=tap=false;return true;}
        if(action==MotionEvent.ACTION_UP) {
            gesture=false;
            if(tap && event.getEventTime()-downTime<=ViewConfiguration.getLongPressTimeout() &&
                    (event.getFlags()&0x20)==0) { // FLAG_CANCELED, also safe on Android before API 33.
                if(absolute)sink.position(downX,downY);
                rightDown=true;sink.rightButton(true);handler.postDelayed(release,100);
            }
            tap=false;
        }
        return true;
    }
    public void cancelTouch() {
        gesture=tap=false;handler.removeCallbacks(release);release.run();
    }
    public void reset() {controlKeys=0;function=pasteKeyDown=pasteReady=false;cancelTouch();}
}
