package com.limelight;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.Switch;
import com.limelight.binding.PlatformBinding;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.http.*;
import org.json.JSONObject;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;

/** Complete Game activity against an explicitly supplied disposable Apollo guest. */
public final class MicrophoneSessionChecks {
    private final Instrumentation test;
    private final File state, command;
    private Game game;
    private Intent intent;
    private long lastCommand;
    private String phase="starting";
    private int starts;
    private int speechFrames;
    private int speechLateFrames;
    private long speechMaxLateUs;
    private long speechMaxSendUs;
    private String downloadedHash;
    private boolean downloadChecked;
    private LiveShortcutChecks liveShortcuts;
    private long shortcutDone;
    private long shortcutStarted;
    private long clipboardVerified;
    private final String testRun=java.util.UUID.randomUUID().toString();
    public MicrophoneSessionChecks(Instrumentation test) {
        this.test=test;
        File dir=test.getTargetContext().getFilesDir();
        state=new File(dir,"session-state.json"); command=new File(test.getTargetContext().getFilesDir(),"session-command.json");
    }
    private Object field(Object owner,String name) throws Exception {
        Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);
    }
    private void publish() throws Exception {
        JSONObject data=new JSONObject();data.put("phase",phase);data.put("starts",starts);
        data.put("shortcutDone",shortcutDone);
        data.put("shortcutStarted",shortcutStarted);
        data.put("clipboardVerified",clipboardVerified);
        if(liveShortcuts!=null)data.put("shortcutTrace",liveShortcuts.trace());
        data.put("downloadSha256",downloadedHash);
        android.app.NotificationManager notices=(android.app.NotificationManager)test.getTargetContext().getSystemService(android.content.Context.NOTIFICATION_SERVICE);
        for(android.service.notification.StatusBarNotification notice:notices.getActiveNotifications()) if(notice.getId()==7301) {
            android.app.Notification notification=notice.getNotification();
            data.put("downloadTitle",notification.extras.getString(android.app.Notification.EXTRA_TITLE,""));
            data.put("downloadOngoing",(notification.flags&android.app.Notification.FLAG_ONGOING_EVENT)!=0);
            data.put("downloadProgress",notification.extras.getInt(android.app.Notification.EXTRA_PROGRESS,0));
            data.put("downloadError",notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT,"").toString());
        }
        for(android.service.notification.StatusBarNotification notice:notices.getActiveNotifications()) if(notice.getId()==7302) {
            android.app.Notification notification=notice.getNotification();
            data.put("uploadTitle",notification.extras.getString(android.app.Notification.EXTRA_TITLE,""));
            data.put("uploadOngoing",(notification.flags&android.app.Notification.FLAG_ONGOING_EVENT)!=0);
            data.put("uploadText",String.valueOf(notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT,"")));
        }
        data.put("testRun",testRun);
        data.put("speechFrames",speechFrames);
        data.put("speechLateFrames",speechLateFrames);data.put("speechMaxLateUs",speechMaxLateUs);
        data.put("speechMaxSendUs",speechMaxSendUs);
        if(game!=null) {
            data.put("connected",field(game,"connected"));data.put("connecting",field(game,"connecting"));
            com.limelight.preferences.PreferenceConfiguration quality=(com.limelight.preferences.PreferenceConfiguration)field(game,"prefConfig");
            data.put("width",quality.width);data.put("height",quality.height);data.put("fps",quality.fps);data.put("bitrate",quality.bitrate);
            data.put("finishing",game.isFinishing());data.put("microphoneEnabled",field(game,"microphoneEnabled"));
            View stream=game.findViewById(R.id.surfaceView);
            data.put("keyboardVisible",stream.getRootWindowInsets()!=null && stream.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.ime()));
            data.put("microphoneStatus",field(game,"microphoneStatus"));
            data.put("microphoneStatusName",game.getResources().getResourceEntryName((Integer)field(game,"microphoneStatus")));
            Object renderer=field(game,"decoderRenderer");
            if(renderer!=null) {
                data.put("videoWidth",field(renderer,"initialWidth"));data.put("videoHeight",field(renderer,"initialHeight"));
                // The size the host currently encodes, which adaptive resolution may hold below the negotiated one.
                int[] decoded=((com.limelight.binding.video.MediaCodecDecoderRenderer)renderer).getDecodedSize();
                if(decoded!=null) {data.put("decodedWidth",decoded[0]);data.put("decodedHeight",decoded[1]);}
                Object global=field(renderer,"globalVideoStats"),active=field(renderer,"activeWindowVideoStats");
                if(global!=null && active!=null) {
                    data.put("videoFramesReceived",(Integer)field(global,"totalFramesReceived")+(Integer)field(active,"totalFramesReceived"));
                    // Bytes of encoded video handed to the decoder: what the wire traffic is measured against.
                    data.put("videoBytesReceived",(Long)field(global,"videoBytes")+(Long)field(active,"videoBytes"));
                    data.put("videoFramesRendered",(Integer)field(global,"totalFramesRendered")+(Integer)field(active,"totalFramesRendered"));
                    data.put("videoFramesLost",(Integer)field(global,"framesLost")+(Integer)field(active,"framesLost"));
                }
            }
            if(renderer!=null)data.put("renderTargetDetached",field(renderer,"renderTargetDetached"));
            data.put("filePickerOpen",field(game,"filePickerOpen"));
            data.put("controlRightClick",field(game,"controlRightClick"));
            Object bitrateRunner=field(game,"adaptiveBitrate");
            data.put("adaptiveBitrate",bitrateRunner!=null);
            if(bitrateRunner!=null)data.put("adaptiveBitrateKbps",((com.limelight.nvstream.AdaptiveBitrateRunner)bitrateRunner).getAppliedKbps());
            Object mic=field(game,"microphone");
            if(mic!=null) {
                android.media.AudioRecord recorder=(android.media.AudioRecord)field(mic,"recorder");
                data.put("recorder",recorder!=null);
                data.put("microphoneCompressed",field(mic,"compressed"));
                if(recorder!=null) {data.put("captureSampleRate",recorder.getSampleRate());data.put("captureChannels",recorder.getChannelCount());data.put("captureEncoding",recorder.getAudioFormat());data.put("captureAudioSource",recorder.getAudioSource());}
            }
            NvConnection conn=(NvConnection)field(game,"conn");
            if(conn!=null) {
                data.put("microphoneHost",conn.getMicrophoneHost());data.put("microphonePort",conn.getMicrophonePort());
                // The session credential itself is never written to test artifacts.
                String token=conn.getMicrophoneToken();data.put("microphoneTokenHash",token==null?0:token.hashCode());
            }
        }
        Files.write(state.toPath(),data.toString().getBytes(StandardCharsets.UTF_8));
    }
    private void startGame() {
        game=(Game)test.startActivitySync(new Intent(intent));starts++;
    }
    public void verifyCommandInbox() throws Exception {
        Files.deleteIfExists(command.toPath());phase="command-inbox-ready";publish();
        long until=SystemClock.elapsedRealtime()+30000;
        while(SystemClock.elapsedRealtime()<until) {
            if(command.exists()) {
                JSONObject request=new JSONObject(new String(Files.readAllBytes(command.toPath()),StandardCharsets.UTF_8));
                if(!"storage-probe".equals(request.getString("action")))throw new IllegalStateException("Unexpected probe command");
                Files.delete(command.toPath());return;
            }
            SystemClock.sleep(100);
        }
        throw new IllegalStateException("Private command inbox was not readable");
    }
    // File fixture measures DSP/transport/driver separately from emulator input routing.
    private void speechFile() throws Exception {
        NvConnection connection=(NvConnection)field(game,"conn");
        Object mic=field(game,"microphone");
        if((Boolean)field(game,"microphoneEnabled") || field(mic,"recorder")!=null)throw new IllegalStateException("Switch microphone OFF before the file fixture");
        java.util.concurrent.atomic.AtomicInteger generations=(java.util.concurrent.atomic.AtomicInteger)field(mic,"generation");
        int epoch=generations.addAndGet(2);
        byte[] token=com.limelight.binding.audio.MicrophoneWire.token(connection.getMicrophoneToken());
        byte[] wav=Files.readAllBytes(new File(test.getTargetContext().getFilesDir(),"speech-input.wav").toPath());
        java.nio.ByteBuffer bytes=java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        if(wav.length<12 || bytes.getInt(0)!=0x46464952 || bytes.getInt(8)!=0x45564157)throw new IllegalArgumentException("Expected RIFF/WAVE fixture");
        int offset=12,dataOffset=-1,dataLength=0;boolean format=false;
        while(offset+8<=wav.length) {
            int size=bytes.getInt(offset+4);
            if(size<0 || offset+8L+size>wav.length)throw new IllegalArgumentException("Malformed WAV fixture");
            if(bytes.getInt(offset)==0x20746d66) {
                format=size>=16 && bytes.getShort(offset+8)==1 && bytes.getShort(offset+10)==1 && bytes.getInt(offset+12)==48000 && bytes.getShort(offset+22)==16;
            }
            if(wav[offset]=='d'&&wav[offset+1]=='a'&&wav[offset+2]=='t'&&wav[offset+3]=='a'){dataOffset=offset+8;dataLength=size;break;}
            offset+=8+size+(size&1);
        }
        if(dataOffset<0 || !format || dataLength%960!=0)throw new IllegalArgumentException("Expected complete 48 kHz mono PCM16 fixture");
        // Prepare the known source before starting the real-time clock. JIT/GC while
        // producing this fixture otherwise creates artificial catch-up bursts which
        // are unrelated to AudioRecord's naturally paced production capture path.
        java.util.ArrayList<java.net.DatagramPacket> packets=new java.util.ArrayList<>();
        com.limelight.binding.audio.MicrophonePcm processor=new com.limelight.binding.audio.MicrophonePcm(48000);
        short[] input=new short[480];
        for(int p=dataOffset;p+960<=dataOffset+dataLength;p+=960) {
            for(int i=0;i<480;i++)input[i]=bytes.getShort(p+i*2);
            processor.feed(input,input.length,pcm->{
                byte[] packet=com.limelight.binding.audio.MicrophoneWire.packet(token,2,epoch,packets.size(),pcm);
                packets.add(new java.net.DatagramPacket(packet,packet.length));
            });
        }
        try(java.net.DatagramSocket socket=new java.net.DatagramSocket()) {
            socket.connect(java.net.InetAddress.getByName(connection.getMicrophoneHost()),connection.getMicrophonePort());socket.setSoTimeout(50);
            boolean ready=false;byte[] reply=new byte[41];
            for(int n=0;n<60&&!ready;n++) {
                byte[] hello=com.limelight.binding.audio.MicrophoneWire.packet(token,1,epoch,0,null);socket.send(new java.net.DatagramPacket(hello,hello.length));
                java.net.DatagramPacket ack=new java.net.DatagramPacket(reply,reply.length);
                try {socket.receive(ack);int status=com.limelight.binding.audio.MicrophoneWire.ack(reply,ack.getLength(),token,epoch);ready=status==1||status==2;}catch(java.net.SocketTimeoutException ignored){}
                if(!ready)SystemClock.sleep(50);
            }
            if(!ready)throw new IllegalStateException("Apollo microphone file fixture not ready");
            // Drain session acknowledgements just as the production sender
            // does. An unread UDP receive queue distorts the emulator test.
            socket.setSoTimeout(20);
            java.util.concurrent.atomic.AtomicBoolean receiving=new java.util.concurrent.atomic.AtomicBoolean(true);
            Thread acknowledgements=new Thread(()->{
                byte[] data=new byte[41];
                while(receiving.get()) {
                    try {socket.receive(new java.net.DatagramPacket(data,data.length));}
                    catch(java.io.IOException ignored){}
                }
            },"MicrophoneFixtureAcknowledgements");
            acknowledgements.start();
            phase="speech-file-start";speechFrames=0;speechLateFrames=0;speechMaxLateUs=0;speechMaxSendUs=0;publish();
            int priority=android.os.Process.getThreadPriority(android.os.Process.myTid());
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            long start=System.nanoTime();
            try { for(java.net.DatagramPacket packet:packets) {
                long late=(System.nanoTime()-start-speechFrames*10000000L)/1000;
                speechMaxLateUs=Math.max(speechMaxLateUs,late);if(late>20000)speechLateFrames++;
                long beforeSend=System.nanoTime();socket.send(packet);
                speechMaxSendUs=Math.max(speechMaxSendUs,(System.nanoTime()-beforeSend)/1000);speechFrames++;
                long delay=start+speechFrames*10000000L-System.nanoTime();if(delay>0)java.util.concurrent.locks.LockSupport.parkNanos(delay);
            }} finally {android.os.Process.setThreadPriority(priority);receiving.set(false);acknowledgements.join(1000);}
            byte[] mute=com.limelight.binding.audio.MicrophoneWire.packet(token,3,epoch+1,0,null);
            for(int i=0;i<3;i++)socket.send(new java.net.DatagramPacket(mute,mute.length));
            generations.set(epoch+1);
            phase="speech-file-complete";publish();
        }
    }
    public void run(Bundle args) throws Exception {
        // A previous interrupted run must never replay a resume/toggle command.
        Files.deleteIfExists(command.toPath());
        publish();
        String host=args.getString("sessionHost");
        if(host==null)throw new IllegalArgumentException("An explicit disposable sessionHost is required");
        String unique="apollo-microphone-lab";
        File certFile=new File(test.getTargetContext().getFilesDir(),"session-test-cert.der");
        X509Certificate cert=certFile.exists()?(X509Certificate)java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(new java.io.FileInputStream(certFile)):null;
        NvHTTP http=new NvHTTP(new ComputerDetails.AddressTuple(host,47989),47984,unique,cert,PlatformBinding.getCryptoProvider(test.getTargetContext()));
        String info=http.getServerInfo(true);
        PairingManager pairing=http.getPairingManager();
        if(http.getPairState(info)!=PairingManager.PairState.PAIRED || !certFile.exists()) {
            phase="pairing";publish();
            if(pairing.pair(info,"8237")!=PairingManager.PairState.PAIRED)throw new IllegalStateException("Lab pairing failed");
            cert=pairing.getPairedCert();Files.write(certFile.toPath(),cert.getEncoded());
        } else {
            cert=(X509Certificate)java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(new java.io.FileInputStream(certFile));
        }
        http=new NvHTTP(new ComputerDetails.AddressTuple(host,47989),47984,unique,cert,PlatformBinding.getCryptoProvider(test.getTargetContext()));
        ComputerDetails pc=http.getComputerDetails(true);
        NvApp desktop=null;
        String desktopName=args.getString("sessionAppName","Desktop");
        for(NvApp app:http.getAppList())if(desktopName.equals(app.getAppName()))desktop=app;
        if(desktop==null)throw new IllegalStateException("Desktop application missing");
        // Stream performance runs override the small, slow defaults the other suites rely on.
        PreferenceManager.getDefaultSharedPreferences(test.getTargetContext()).edit()
            .putString("list_resolution",args.getString("sessionResolution","1280x720"))
            .putString("list_fps",args.getString("sessionFps","30"))
            .putString("video_format",args.getString("sessionVideoFormat","neverh265"))
            .putInt("seekbar_bitrate_kbps",Integer.parseInt(args.getString("sessionBitrateKbps","3000")))
            .putBoolean("checkbox_adaptive_bitrate",!"false".equals(args.getString("sessionAdaptiveBitrate")))
            // The data-saving options are off in a test unless it asks for them, the microphone codec on.
            .putBoolean("checkbox_adaptive_resolution","true".equals(args.getString("sessionAdaptiveResolution")))
            .putString("list_quality_cap",args.getString("sessionQualityCap","0"))
            .putBoolean("checkbox_microphone_opus",!"false".equals(args.getString("sessionMicrophoneOpus")))
            .putBoolean("checkbox_enable_pip",false).putBoolean("checkbox_usb_driver",false).commit();
        test.getTargetContext().getSharedPreferences("Microphone",0).edit().putBoolean(pc.uuid,true).commit();
        intent=new Intent(test.getTargetContext(),Game.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("TestDownloadReadDelayMs",100L)
            .putExtra(Game.EXTRA_HOST,host).putExtra(Game.EXTRA_PORT,47989).putExtra(Game.EXTRA_HTTPS_PORT,47984)
            .putExtra(Game.EXTRA_APP_NAME,desktop.getAppName()).putExtra(Game.EXTRA_APP_ID,desktop.getAppId())
            .putExtra(Game.EXTRA_UNIQUEID,unique).putExtra(Game.EXTRA_PC_UUID,pc.uuid)
            .putExtra(Game.EXTRA_PC_NAME,pc.name).putExtra(Game.EXTRA_SERVER_CERT,cert.getEncoded());
        startGame();phase="session";
        long deadline=SystemClock.elapsedRealtime()+1200000;
        try {
            while(SystemClock.elapsedRealtime()<deadline) {
                if(command.exists()) {
                    JSONObject request=new JSONObject(new String(Files.readAllBytes(command.toPath()),StandardCharsets.UTF_8));
                    long id=request.getLong("id");
                    if(id!=lastCommand) {
                        lastCommand=id;String action=request.getString("action");
                        if("stop".equals(action))break;
                        if("live-shortcut".equals(action)) {
                            if(liveShortcuts==null)liveShortcuts=new LiveShortcutChecks(test);
                            shortcutStarted=id;publish();
                            liveShortcuts.run(game,request);shortcutDone=id;continue;
                        }
                        if("copy-selection".equals(action)) {
                            String expected=request.getString("expectedText");
                            test.runOnMainSync(()->{
                                android.content.ClipboardManager clipboard=(android.content.ClipboardManager)game.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("lab","Previous Android clipboard"));
                                com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                                View copy=game.findViewById(R.id.floatingCopy);
                                if(!copy.isEnabled())throw new IllegalStateException("Host clipboard copy is unavailable");
                                copy.performClick();
                            });
                            long until=SystemClock.elapsedRealtime()+45000;
                            while((Boolean)field(game,"clipboardCopyInProgress") && SystemClock.elapsedRealtime()<until)SystemClock.sleep(50);
                            if((Boolean)field(game,"clipboardCopyInProgress"))throw new IllegalStateException("Clipboard copy did not finish");
                            test.runOnMainSync(()->{
                                android.content.ClipboardManager clipboard=(android.content.ClipboardManager)game.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                                android.content.ClipData clip=clipboard.getPrimaryClip();
                                if(clip==null || clip.getItemCount()!=1 || !expected.contentEquals(clip.getItemAt(0).getText()))
                                    throw new IllegalStateException("The selected Windows text was not copied to Android");
                            });
                            clipboardVerified=id;continue;
                        }
                        if("speech-file".equals(action)) {speechFile();continue;}
                        if("verify-download".equals(action)) {
                            android.content.Context context=test.getTargetContext();
                            try(android.database.Cursor files=context.getContentResolver().query(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                    new String[]{"_id","_display_name","is_pending"},"_display_name LIKE ?",new String[]{"Fichier été%"},"date_added DESC")) {
                                if(files==null || !files.moveToFirst() || files.getInt(2)!=0)throw new IllegalStateException("Completed download missing");
                                android.net.Uri uri=android.content.ContentUris.withAppendedId(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,files.getLong(0));
                                java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
                                try(java.io.InputStream input=context.getContentResolver().openInputStream(uri)){byte[] buffer=new byte[65536];int count;while((count=input.read(buffer))!=-1)hash.update(buffer,0,count);}
                                StringBuilder value=new StringBuilder();for(byte b:hash.digest())value.append(String.format(java.util.Locale.ROOT,"%02x",b));downloadedHash=value.toString();
                            }
                            android.app.NotificationManager manager=(android.app.NotificationManager)context.getSystemService(android.content.Context.NOTIFICATION_SERVICE);
                            android.service.notification.StatusBarNotification[] notifications=manager.getActiveNotifications();
                            boolean done=false;
                            for(android.service.notification.StatusBarNotification notification:notifications) {
                                if(notification.getId()==7301 && notification.getNotification().extras.getString(android.app.Notification.EXTRA_TITLE,"").startsWith("Fichier été") &&
                                        (notification.getNotification().flags&android.app.Notification.FLAG_ONGOING_EVENT)==0)done=true;
                            }
                            if(!done)throw new IllegalStateException("Completed notification missing");downloadChecked=true;
                        }
                        else if("quality-resolution".equals(action)||"quality-fps".equals(action)) {
                            Instrumentation.ActivityMonitor monitor=test.addMonitor(Game.class.getName(),null,false);
                            test.runOnMainSync(()->{
                                com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                                game.findViewById("quality-resolution".equals(action)?R.id.floatingResolution:R.id.floatingFps).performClick();
                                findText(menu,"quality-resolution".equals(action)?"854×480":game.getString(R.string.floating_fps_value,60)).performClick();
                            });
                            Game resumed=(Game)monitor.waitForActivityWithTimeout(30000);test.removeMonitor(monitor);
                            if(resumed==null)throw new IllegalStateException("Quality resume did not launch");
                            game=resumed;intent=new Intent(game.getIntent());starts++;
                        }
                        else if("quality-bitrate".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                            game.findViewById(R.id.floatingBitrate).performClick();
                            ((android.widget.SeekBar)game.findViewById(R.id.floatingBitrateSlider)).setProgress(4);
                            game.findViewById(R.id.floatingApplyQuality).performClick();menu.close();
                        });
                        else if("keyboard-on".equals(action)||"keyboard-off".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                            Switch keyboard=game.findViewById(R.id.floatingKeyboard);
                            if(keyboard.isChecked()!="keyboard-on".equals(action))keyboard.performClick();else menu.close();
                        });
                        else if("upload".equals(action)) {
                            // The picker's answer, without the picker: the file the driver pushed into the app's files.
                            // It is pushed under a plain name; the name to send may hold characters adb would mangle.
                            java.io.File pushed=new java.io.File(test.getTargetContext().getFilesDir(),request.getString("source"));
                            java.io.File fixture=new java.io.File(test.getTargetContext().getFilesDir(),request.getString("name"));
                            if(!pushed.isFile())throw new IllegalStateException("Upload fixture missing");
                            Files.copy(pushed.toPath(),fixture.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                            test.runOnMainSync(()->{
                                try {
                                    java.lang.reflect.Method start=Game.class.getDeclaredMethod("startFileUpload",android.net.Uri.class);
                                    start.setAccessible(true);start.invoke(game,android.net.Uri.fromFile(fixture));
                                } catch(Exception e) {throw new RuntimeException(e);}
                            });
                        }
                        else if("upload-picker".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                            if(!game.findViewById(R.id.floatingUpload).isEnabled())throw new IllegalStateException("Sending files is not offered");
                            game.findViewById(R.id.floatingUpload).performClick();
                        });
                        else if("control-click-on".equals(action)||"control-click-off".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                            Switch control=game.findViewById(R.id.floatingControlClick);
                            if(control.isChecked()!="control-click-on".equals(action))control.performClick();
                            menu.close();
                        });
                        else if("download".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();
                            if(!game.findViewById(R.id.floatingDownload).isEnabled())throw new IllegalStateException("File download not allowed");
                            game.findViewById(R.id.floatingDownload).performClick();
                        });
                        else if("disconnect-menu".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();game.findViewById(R.id.floatingDisconnect).performClick();
                        });
                        else if("close-session-menu".equals(action)) test.runOnMainSync(()->{
                            com.limelight.ui.FloatingMenu menu=game.findViewById(R.id.floatingMenu);menu.close();menu.show();game.findViewById(R.id.floatingCloseSession).performClick();
                        });
                        else if("confirm-close".equals(action)) {
                            android.app.UiAutomation automation=test.getUiAutomation();
                            android.accessibilityservice.AccessibilityServiceInfo accessibilityInfo=automation.getServiceInfo();
                            accessibilityInfo.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
                            automation.setServiceInfo(accessibilityInfo);
                            boolean clicked=false;long until=SystemClock.elapsedRealtime()+10000;
                            while(!clicked && SystemClock.elapsedRealtime()<until) {
                                android.view.accessibility.AccessibilityNodeInfo root=automation.getRootInActiveWindow();
                                if(root!=null && test.getTargetContext().getPackageName().contentEquals(root.getPackageName())) {
                                    java.util.List<android.view.accessibility.AccessibilityNodeInfo> buttons=root.findAccessibilityNodeInfosByViewId("android:id/button1");
                                    clicked=buttons.size()==1 && buttons.get(0).performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                                }
                                if(!clicked)SystemClock.sleep(250);
                            }
                            if(!clicked)throw new IllegalStateException("Owned close confirmation missing");
                        }
                        else if("resume-fast".equals(action))startGame();
                        else if("resume".equals(action)) { if(game!=null&&!game.isFinishing())test.runOnMainSync(()->game.finish());SystemClock.sleep(2000);startGame(); }
                        else if("disconnect".equals(action))test.runOnMainSync(()->game.finish());
                        else if("on".equals(action)||"off".equals(action)) {
                            boolean enabled="on".equals(action);
                            test.runOnMainSync(()->{
                                View bubble=game.findViewById(R.id.floatingMenuButton);
                                if(game.findViewById(R.id.floatingMicrophone)==null&&bubble!=null)bubble.performClick();
                                Switch toggle=game.findViewById(R.id.floatingMicrophone);
                                if(toggle==null)throw new IllegalStateException("Real floating microphone switch missing");
                                if(toggle.isChecked()!=enabled)toggle.performClick();
                            });
                        }
                    }
                }
                publish();SystemClock.sleep(250);
            }
        } finally { if(game!=null&&!game.isFinishing())test.runOnMainSync(()->game.finish()); }
        phase="complete";publish();
    }
    private View findText(View view,String text) {
        if(view instanceof android.widget.TextView && text.contentEquals(((android.widget.TextView)view).getText()))return view;
        if(view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View found=findText(group.getChildAt(i),text);if(found!=null)return found;}
        }
        return null;
    }
}
