from pathlib import Path
r=Path(__file__).resolve().parents[1]; o=r.parents[1]/'moonlight-android'
def read(p): return p.read_text('utf-8')
def save(p,s): p.write_text(s,encoding='utf-8',newline='\n')
def region(s,a,b): return s[s.index(a):s.index(b,s.index(a))]
p=r/'app/src/main/java/com/limelight/nvstream/NvConnection.java'; s=read(p); old=read(o/p.relative_to(r))
s=s.replace('import java.util.concurrent.Semaphore;', 'import java.util.concurrent.Semaphore;\nimport java.util.concurrent.atomic.AtomicBoolean;')
s=s.replace('    private static Semaphore connectionAllowed = new Semaphore(1);',region(old,'    private static final Semaphore connectionAllowed','    private final boolean isMonkey;').rstrip())
s=s.replace('    {\n        this.appContext = appContext;', '''    {
        this(appContext, host, httpsPort, uniqueId, config, cryptoProvider, serverCert, null);
    }

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert, String hostUuid)
    {
        this.appContext = appContext;
        sessionHostKey = HostSessionLifecycle.hostKey(hostUuid, host.address);''',1)
s=s.replace(region(s,'    public void stop()','    private InetAddress resolveServerAddress()'),region(old,'    public void stop()','    private InetAddress resolveServerAddress()'))
s=s.replace(region(s,'    public void start(final AudioRenderer','    public void sendMouseMove('),region(old,'    public void start(final AudioRenderer','    public void sendMouseMove('));save(p,s)
p=r/'app/src/main/java/com/limelight/nvstream/http/NvHTTP.java';s=read(p)
s=s.replace('        // Newer GFE versions will just return success', '''        if ("1".equals(getXmlString(xmlStr, "cancel_complete", false))) return true;

        // Newer GFE versions will just return success''');save(p,s)
p=r/'app/src/main/java/com/limelight/Game.java';s=read(p);old=read(o/p.relative_to(r))
s=s.replace('import com.limelight.nvstream.NvConnection;', 'import com.limelight.nvstream.NvConnection;\nimport com.limelight.nvstream.HostSessionLifecycle;')
s=s.replace('    private boolean displayedFailureDialog = false;', '    private boolean displayedFailureDialog = false;\n    private boolean sessionExitRequested;\n    private Thread connectionStopThread;')
s=s.replace('PlatformBinding.getCryptoProvider(this), serverCert);','PlatformBinding.getCryptoProvider(this), serverCert, getIntent().getStringExtra(EXTRA_PC_UUID));',1)
s=s.replace('            @Override\n            public void onMicrophoneChanged', '''            @Override public void onDisconnect() { exitSession(false); }
            @Override public void onCloseSession() {
                UiHelper.displayQuitConfirmationDialog(Game.this, () -> exitSession(true), null);
            }

            @Override
            public void onMicrophoneChanged''')
s=s.replace(region(s,'    private void stopConnection()','    private String connectionErrorCode('),region(old,'    private void exitSession(','    private String connectionErrorCode(').replace('    private void stopConnection(Runnable afterStop) {','    private void stopConnection(Runnable afterStop) {\n        closeMicrophone();'))
save(p,s)
# Pinned footer is independent of the scrollable controls.
p=r/'app/src/main/java/com/limelight/ui/FloatingMenu.java';s=read(p);old=read(o/p.relative_to(r))
s=s.replace('        void onTouchChanged(TouchMode mode);','        void onTouchChanged(TouchMode mode);\n        default void onDisconnect() {}\n        default void onCloseSession() {}')
s=s.replace('    private final ScrollView sheet;', '    private final LinearLayout sheet;\n    private final ScrollView scroll;\n    private final LinearLayout sessionActions;')
s=s.replace(region(s,'        sheet = new ScrollView(context);','        bubble = new ImageButton(context);'),region(old,'        sheet = new LinearLayout(context);','        bubble = new ImageButton(context);'))
s=s.replace('        sheet.scrollTo(0, 0);','        scroll.scrollTo(0, 0);')
s=s.replace('        String label = getContext().getString(R.string.floating_menu_touch) + " · " +\n                getContext().getString(modeLabel(touchMode));\n        touch.setText(label);','')
s=s.replace('        touch.setOnClickListener(view -> buildModes());','        touch.setOnClickListener(view -> buildModes());\n        buildSessionActions();')
s=s.replace('    private void buildMicrophone() {',region(old,'    private void buildSessionActions()','    private void buildModes()')+'    private void buildMicrophone() {')
s=s.replace('        header(R.string.floating_menu_touch, true);','        sessionActions.setVisibility(GONE);\n        header(R.string.floating_menu_touch, true);')
save(p,s)
print('Session controls restored without replacing microphone/pairing/RTSP code')
