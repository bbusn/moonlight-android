package com.limelight;

import android.app.Instrumentation;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.touch.AbsoluteTouchContext;
import com.limelight.binding.input.touch.TouchContext;
import com.limelight.nvstream.*;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.input.*;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.*;
import java.lang.reflect.*;
import java.util.*;

/** Actual Game key/touch entry points and Android clipboard, with a recording host transport. */
public final class GameInputShortcutChecks {
    private static final String TEXT="Bonjour — été\n😀";
    private final Instrumentation test;
    private BareGame game;
    private RecordingConnection host;
    private StreamView view;
    private static class BareGame extends Game {
        BareGame(Context context) {attachBaseContext(context);}
        @Override public boolean hasWindowFocus(){return true;}
    }
    private static class RecordingConnection extends NvConnection {
        final List<String> events=Collections.synchronizedList(new ArrayList<>());
        final Set<Short> keys=new HashSet<>();
        int pastes, positions, nativeTouches;
        RecordingConnection(Context context){super(context,new ComputerDetails.AddressTuple("127.0.0.1",47989),47984,"fixture",new StreamConfiguration.Builder().build(),null,null);}
        @Override public void sendKeyboardInput(short key,byte direction,byte modifiers,byte flags){
            events.add("key:"+(key&255)+":"+direction);
            if(direction==KeyboardPacket.KEY_DOWN)keys.add(key);else keys.remove(key);
        }
        @Override public void sendUtf8Text(String text){
            check(keys.isEmpty(),"Clipboard text was sent before host modifiers were released");
            check(TEXT.equals(text),"Clipboard Unicode or line breaks changed");pastes++;
        }
        @Override public void sendMouseButtonDown(byte button){events.add("down:"+button);}
        @Override public void sendMouseButtonUp(byte button){events.add("up:"+button);}
        @Override public void sendMousePosition(short x,short y,short width,short height){positions++;}
        @Override public int sendTouchEvent(byte type,int id,float x,float y,float pressure,float major,float minor,short rotation){nativeTouches++;return 0;}
    }
    public GameInputShortcutChecks(Instrumentation test){this.test=test;}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void set(Object value,String field,Object data)throws Exception{Field f=Game.class.getDeclaredField(field);f.setAccessible(true);f.set(value,data);}
    private void reset()throws Exception {Method m=Game.class.getDeclaredMethod("resetClientShortcuts");m.setAccessible(true);m.invoke(game);set(game,"modifierFlags",0);host.events.clear();host.keys.clear();host.positions=host.nativeTouches=0;}
    private void key(int code,boolean down,int meta,int repeat){long now=SystemClock.uptimeMillis();KeyEvent event=new KeyEvent(now,now,down?KeyEvent.ACTION_DOWN:KeyEvent.ACTION_UP,code,repeat,meta,-1,0,0,InputDevice.SOURCE_KEYBOARD);if(down)game.handleKeyDown(event);else game.handleKeyUp(event);}
    private void chord(int[] order,boolean vFirst) {
        key(KeyEvent.KEYCODE_CTRL_LEFT,true,0,0);key(KeyEvent.KEYCODE_SHIFT_LEFT,true,0,0);key(KeyEvent.KEYCODE_ALT_LEFT,true,0,0);
        key(KeyEvent.KEYCODE_V,true,0,0);key(KeyEvent.KEYCODE_V,true,0,1);
        if(vFirst)key(KeyEvent.KEYCODE_V,false,0,0);
        for(int code:order)key(code,false,0,0);
        if(!vFirst)key(KeyEvent.KEYCODE_V,false,0,0);
    }
    private void motion(int action,int meta,int buttons,int fingers,float x,long elapsed,boolean mouse,int flags) {
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[fingers];MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[fingers];
        for(int i=0;i<fingers;i++){props[i]=new MotionEvent.PointerProperties();props[i].id=i;props[i].toolType=mouse?MotionEvent.TOOL_TYPE_MOUSE:MotionEvent.TOOL_TYPE_FINGER;coords[i]=new MotionEvent.PointerCoords();coords[i].x=x+i*20;coords[i].y=100;coords[i].pressure=1;}
        MotionEvent event=MotionEvent.obtain(1000,1000+elapsed,action,fingers,props,coords,meta,buttons,1,1,-1,0,mouse?InputDevice.SOURCE_MOUSE:InputDevice.SOURCE_TOUCHSCREEN,flags);
        try {game.onTouch(view,event);}finally{event.recycle();}
    }
    private void mode(TouchMode mode)throws Exception{set(game,"touchMode",mode);PreferenceConfiguration prefs=PreferenceConfiguration.readPreferences(game);prefs.touchscreenTrackpad=mode.isTrackpad();set(game,"prefConfig",prefs);}
    private void onMain(Checked action){test.runOnMainSync(()->{try{action.run();}catch(Exception e){throw new RuntimeException(e);}});}
    private interface Checked{void run()throws Exception;}
    public void run()throws Exception {
        FloatingMenuPreview preview=(FloatingMenuPreview)test.startActivitySync(new Intent(test.getTargetContext(),FloatingMenuPreview.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();SystemClock.sleep(500);
        ClipboardManager clipboard=(ClipboardManager)preview.getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData previous=clipboard.getPrimaryClip();
        try {
            onMain(()->{
                clipboard.setPrimaryClip(ClipData.newPlainText("fixture",TEXT));
                game=new BareGame(preview);host=new RecordingConnection(preview);view=new StreamView(preview);view.layout(0,0,1280,720);
                set(game,"conn",host);set(game,"connected",true);set(game,"keyboardTranslator",new KeyboardTranslator());set(game,"streamView",view);
                InputCaptureProvider capture=new InputCaptureProvider(){};capture.enableCapture();set(game,"inputCaptureProvider",capture);mode(TouchMode.DIRECT);
                int c=KeyEvent.KEYCODE_CTRL_LEFT,s=KeyEvent.KEYCODE_SHIFT_LEFT,a=KeyEvent.KEYCODE_ALT_LEFT;
                for(int[] order:new int[][]{{c,s,a},{c,a,s},{s,c,a},{s,a,c},{a,c,s},{a,s,c}})for(boolean first:new boolean[]{true,false}){
                    reset();int before=host.pastes;chord(order,first);check(host.pastes==before+1,"Paste must occur once per chord");
                    check(host.events.stream().noneMatch(e->e.startsWith("key:86:")),"Paste shortcut leaked V to the host");
                }
                reset();int before=host.pastes;int meta=KeyEvent.META_CTRL_ON|KeyEvent.META_SHIFT_ON|KeyEvent.META_ALT_ON;
                key(KeyEvent.KEYCODE_V,true,meta,0);key(KeyEvent.KEYCODE_V,false,meta,0);check(host.pastes==before+1,"Meta-only shortcut missing");
                reset();before=host.pastes;game.keyboardEvent(true,(short)c);game.keyboardEvent(true,(short)s);game.keyboardEvent(true,(short)a);game.keyboardEvent(true,(short)KeyEvent.KEYCODE_V);game.keyboardEvent(false,(short)KeyEvent.KEYCODE_V);game.keyboardEvent(false,(short)a);game.keyboardEvent(false,(short)s);game.keyboardEvent(false,(short)c);check(host.pastes==before+1,"Raw keyboard shortcut missing");
                reset();before=host.pastes;key(c,true,0,0);key(KeyEvent.KEYCODE_V,true,0,0);key(KeyEvent.KEYCODE_V,false,0,0);key(c,false,0,0);check(host.pastes==before && host.events.stream().filter(e->e.startsWith("key:86:")).count()==2,"Normal Ctrl+V changed");
                reset();before=host.pastes;key(c,true,0,0);key(s,true,0,0);key(a,true,0,0);key(KeyEvent.KEYCODE_V,true,0,0);
                check(host.pastes==before+1,"Paste waited for modifier releases");
                reset();key(KeyEvent.KEYCODE_V,false,0,0);key(a,false,0,0);key(s,false,0,0);key(c,false,0,0);check(host.pastes==before+1,"Cancelled shortcut pasted again after input capture was lost");
            });
            for(int modifier:new int[]{KeyEvent.KEYCODE_FUNCTION,KeyEvent.KEYCODE_CTRL_LEFT})for(TouchMode mode:TouchMode.values()) {
                onMain(()->{reset();mode(mode);key(modifier,true,0,0);motion(MotionEvent.ACTION_DOWN,0,0,1,80,0,false,0);key(modifier,false,0,0);motion(MotionEvent.ACTION_UP,0,0,1,80,50,false,0);});
                SystemClock.sleep(150);
                List<String> mouse=new ArrayList<>();for(String event:host.events)if(!event.startsWith("key:"))mouse.add(event);
                check(mouse.equals(mode==TouchMode.DISABLED?Collections.emptyList():Arrays.asList("down:"+MouseButtonPacket.BUTTON_RIGHT,"up:"+MouseButtonPacket.BUTTON_RIGHT)),"Wrong modified tap output in "+mode+": "+host.events);
                check(host.nativeTouches==0,"Fn tap leaked native touches");
                check(host.positions==(mode==TouchMode.DISABLED||mode.isTrackpad()?0:1),"Fn tap moved the wrong cursor");
            }
            onMain(()->{reset();mode(TouchMode.DIRECT);motion(MotionEvent.ACTION_DOWN,KeyEvent.META_FUNCTION_ON,0,1,80,0,false,0);motion(MotionEvent.ACTION_UP,0,0,1,80,50,false,0);reset();check(host.events.isEmpty(),"Reset did not release a pending Fn click");});
            for(int cancellation=0;cancellation<5;cancellation++) {
                final int kind=cancellation;
                onMain(()->{reset();motion(MotionEvent.ACTION_DOWN,KeyEvent.META_FUNCTION_ON,0,1,80,0,false,0);
                    if(kind==0)motion(MotionEvent.ACTION_MOVE,0,0,1,400,20,false,0);
                    if(kind==1)motion(MotionEvent.ACTION_POINTER_DOWN|(1<<8),0,0,2,80,20,false,0);
                    if(kind==2)motion(MotionEvent.ACTION_CANCEL,0,0,1,80,20,false,0);
                    if(kind!=2)motion(MotionEvent.ACTION_UP,0,0,1,80,kind==3?1000:50,false,kind==4?0x20:0);
                });SystemClock.sleep(150);check(host.events.isEmpty(),"Cancelled/moved/held/multi-finger Fn gesture clicked");
            }
            onMain(()->{reset();key(KeyEvent.KEYCODE_FUNCTION,true,0,0);motion(MotionEvent.ACTION_BUTTON_PRESS,0,MotionEvent.BUTTON_PRIMARY,1,80,0,true,0);key(KeyEvent.KEYCODE_FUNCTION,false,0,0);motion(MotionEvent.ACTION_BUTTON_RELEASE,0,0,1,80,50,true,0);check(host.events.equals(Arrays.asList("down:"+MouseButtonPacket.BUTTON_RIGHT,"up:"+MouseButtonPacket.BUTTON_RIGHT)),"Fn mouse tap release changed button");});
            // Ctrl + click can be switched off, as Windows needs for a multiple selection. Fn + click stays.
            onMain(()->{
                java.lang.reflect.Field shortcuts=Game.class.getDeclaredField("inputShortcuts");shortcuts.setAccessible(true);
                com.limelight.binding.input.SessionInputShortcuts input=(com.limelight.binding.input.SessionInputShortcuts)shortcuts.get(game);
                int ctrl=KeyEvent.KEYCODE_CTRL_LEFT;
                try {
                    for(boolean enabled:new boolean[]{true,false}) {
                        input.setControlRightClick(enabled);
                        int expected=enabled?MouseButtonPacket.BUTTON_RIGHT:MouseButtonPacket.BUTTON_LEFT;
                        reset();mode(TouchMode.DIRECT);key(ctrl,true,0,0);
                        motion(MotionEvent.ACTION_BUTTON_PRESS,KeyEvent.META_CTRL_ON,MotionEvent.BUTTON_PRIMARY,1,80,0,true,0);
                        motion(MotionEvent.ACTION_BUTTON_RELEASE,KeyEvent.META_CTRL_ON,0,1,80,50,true,0);key(ctrl,false,0,0);
                        List<String> mouse=new ArrayList<>();for(String event:host.events)if(!event.startsWith("key:"))mouse.add(event);
                        check(mouse.equals(Arrays.asList("down:"+expected,"up:"+expected)),"Ctrl + click with the switch "+(enabled?"on":"off")+": "+host.events);
                        check(host.events.stream().anyMatch(e->e.startsWith("key:")),"Ctrl itself must still reach the host");
                    }
                    reset();key(KeyEvent.KEYCODE_FUNCTION,true,0,0);motion(MotionEvent.ACTION_BUTTON_PRESS,0,MotionEvent.BUTTON_PRIMARY,1,80,0,true,0);
                    key(KeyEvent.KEYCODE_FUNCTION,false,0,0);motion(MotionEvent.ACTION_BUTTON_RELEASE,0,0,1,80,50,true,0);
                    check(host.events.equals(Arrays.asList("down:"+MouseButtonPacket.BUTTON_RIGHT,"up:"+MouseButtonPacket.BUTTON_RIGHT)),"Fn + click must stay a right click with the Ctrl switch off");
                    reset();mode(TouchMode.DIRECT);key(ctrl,true,0,0);motion(MotionEvent.ACTION_DOWN,KeyEvent.META_CTRL_ON,0,1,80,0,false,0);
                    key(ctrl,false,0,0);motion(MotionEvent.ACTION_UP,0,0,1,80,50,false,0);
                    check(host.events.stream().noneMatch(e->e.equals("down:"+MouseButtonPacket.BUTTON_RIGHT)),"Ctrl + tap stayed a right click with the switch off: "+host.events);
                } finally {input.setControlRightClick(true);reset();}
            });
        }finally{onMain(()->{if(game!=null)reset();if(previous!=null)clipboard.setPrimaryClip(previous);else clipboard.setPrimaryClip(ClipData.newPlainText("",""));preview.finish();});}
    }
}
