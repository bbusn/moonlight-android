package com.limelight;

import android.app.Instrumentation;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import com.limelight.ui.*;
import org.json.*;
import java.lang.reflect.*;
import java.util.*;

/** Injects through Android's real input dispatcher while Game streams to the disposable VM. */
public final class LiveShortcutChecks {
    private final Instrumentation test;
    private Game owner;
    private int meta;
    private final List<String> trace=new ArrayList<>();
    public LiveShortcutChecks(Instrumentation test){this.test=test;}
    private synchronized void record(String value){trace.add(value);if(trace.size()>256)trace.remove(0);}
    public synchronized JSONArray trace(){return new JSONArray(trace);}
    private void attach(Game game) {
        if(owner==game)return;owner=game;
        test.runOnMainSync(()->{
            ((StreamView)game.findViewById(R.id.surfaceView)).setInputCallbacks(new StreamView.InputCallbacks() {
                public boolean handleKeyDown(KeyEvent event){record("pre:down:"+event.getKeyCode()+":"+event.getMetaState());return game.handleKeyDown(event);}
                public boolean handleKeyUp(KeyEvent event){record("pre:up:"+event.getKeyCode()+":"+event.getMetaState());return game.handleKeyUp(event);}
            });
            Window.Callback original=game.getWindow().getCallback();
            game.getWindow().setCallback((Window.Callback)Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),new Class<?>[]{Window.Callback.class},(proxy,method,args)->{
                if("dispatchKeyEvent".equals(method.getName())) {KeyEvent e=(KeyEvent)args[0];record("key:"+e.getAction()+":"+e.getKeyCode()+":"+e.getMetaState());}
                if("onWindowFocusChanged".equals(method.getName()))record("focus:"+args[0]);
                try{return method.invoke(original,args);}catch(InvocationTargetException error){throw error.getCause();}
            }));
        });
    }
    private static int flag(int key) {
        switch(key) {
            case KeyEvent.KEYCODE_CTRL_LEFT:return KeyEvent.META_CTRL_ON|KeyEvent.META_CTRL_LEFT_ON;
            case KeyEvent.KEYCODE_CTRL_RIGHT:return KeyEvent.META_CTRL_ON|KeyEvent.META_CTRL_RIGHT_ON;
            case KeyEvent.KEYCODE_SHIFT_LEFT:return KeyEvent.META_SHIFT_ON|KeyEvent.META_SHIFT_LEFT_ON;
            case KeyEvent.KEYCODE_SHIFT_RIGHT:return KeyEvent.META_SHIFT_ON|KeyEvent.META_SHIFT_RIGHT_ON;
            case KeyEvent.KEYCODE_ALT_LEFT:return KeyEvent.META_ALT_ON|KeyEvent.META_ALT_LEFT_ON;
            case KeyEvent.KEYCODE_ALT_RIGHT:return KeyEvent.META_ALT_ON|KeyEvent.META_ALT_RIGHT_ON;
            case KeyEvent.KEYCODE_FUNCTION:return KeyEvent.META_FUNCTION_ON;
            default:return 0;
        }
    }
    private void key(int code,boolean down,int delay) {
        if(down)meta|=flag(code);else meta&=~flag(code);
        long now=SystemClock.uptimeMillis();
        test.sendKeySync(new KeyEvent(now,now,down?KeyEvent.ACTION_DOWN:KeyEvent.ACTION_UP,code,0,meta,-1,0,KeyEvent.FLAG_FROM_SYSTEM,InputDevice.SOURCE_KEYBOARD));
        if(delay>0)SystemClock.sleep(delay);
    }
    public void run(Game game,JSONObject request)throws Exception {
        attach(game);synchronized(this){trace.clear();}meta=0;
        test.runOnMainSync(()->{game.findViewById(R.id.surfaceView).requestFocus();});
        if(!game.hasWindowFocus()) {
            long until=SystemClock.elapsedRealtime()+8000;
            while(!game.hasWindowFocus() && SystemClock.elapsedRealtime()<until)SystemClock.sleep(100);
            if(!game.hasWindowFocus())throw new IllegalStateException("Game does not have input focus");
        }
        String scenario=request.optString("case","paste");int delay=request.optInt("delay",20);
        if("paste".equals(scenario)) {
            String text=request.getString("text");
            test.runOnMainSync(()->((ClipboardManager)game.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("VM fixture",text)));
            int[] codes=request.optBoolean("rightModifiers")?new int[]{KeyEvent.KEYCODE_CTRL_RIGHT,KeyEvent.KEYCODE_SHIFT_RIGHT,KeyEvent.KEYCODE_ALT_RIGHT}:new int[]{KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_ALT_LEFT};
            for(int code:codes)key(code,true,delay);
            key(KeyEvent.KEYCODE_V,true,delay);
            if(request.optBoolean("vFirst",true))key(KeyEvent.KEYCODE_V,false,delay);
            if(request.optInt("holdModifiersMs")>0)SystemClock.sleep(request.getInt("holdModifiersMs"));
            int[][] orders={{0,1,2},{0,2,1},{1,0,2},{1,2,0},{2,0,1},{2,1,0}};
            for(int index:orders[request.optInt("order",0)%6])key(codes[index],false,delay);
            if(!request.optBoolean("vFirst",true))key(KeyEvent.KEYCODE_V,false,delay);
        } else if("paste-menu".equals(scenario)) {
            String text=request.getString("text");
            test.runOnMainSync(()->{
                ((ClipboardManager)game.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("VM fixture",text));
                FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                game.findViewById(R.id.floatingPaste).performClick();
            });
        } else if("tap".equals(scenario)) {
            int modifier=request.optString("modifier","fn").equals("ctrl")?KeyEvent.KEYCODE_CTRL_LEFT:KeyEvent.KEYCODE_FUNCTION;
            int[] point=new int[2];
            test.runOnMainSync(()->{View view=game.findViewById(R.id.surfaceView);view.getLocationOnScreen(point);point[0]+=view.getWidth()/2;point[1]+=view.getHeight()/2;});
            key(modifier,true,delay);
            long down=SystemClock.uptimeMillis();
            boolean mouse=request.optBoolean("mouse");
            MotionEvent first=pointer(down,MotionEvent.ACTION_DOWN,point,mouse);
            test.sendPointerSync(first);first.recycle();
            SystemClock.sleep(60);
            if(request.optBoolean("earlyRelease"))key(modifier,false,delay);
            MotionEvent last=pointer(down,MotionEvent.ACTION_UP,point,mouse);
            test.sendPointerSync(last);last.recycle();
            if(!request.optBoolean("earlyRelease"))key(modifier,false,delay);
        } else if("mode".equals(scenario)) {
            TouchMode mode=TouchMode.valueOf(request.getString("mode"));
            Method apply=Game.class.getDeclaredMethod("applyTouchMode",TouchMode.class);apply.setAccessible(true);
            test.runOnMainSync(()->{try{apply.invoke(game,mode);}catch(Exception error){throw new RuntimeException(error);}});
        } else throw new IllegalArgumentException("Unknown input fixture action");
        test.waitForIdleSync();SystemClock.sleep(200);
    }
    private MotionEvent pointer(long down,int action,int[] point,boolean mouse) {
        MotionEvent.PointerProperties properties=new MotionEvent.PointerProperties();properties.id=0;properties.toolType=mouse?MotionEvent.TOOL_TYPE_MOUSE:MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();coords.x=point[0];coords.y=point[1];coords.pressure=1;
        return MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,1,new MotionEvent.PointerProperties[]{properties},new MotionEvent.PointerCoords[]{coords},meta,
                mouse && action==MotionEvent.ACTION_DOWN?MotionEvent.BUTTON_PRIMARY:0,1,1,-1,0,mouse?InputDevice.SOURCE_MOUSE:InputDevice.SOURCE_TOUCHSCREEN,0);
    }
}
