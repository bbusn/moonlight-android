package com.limelight.nvstream;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.os.Build;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import org.xmlpull.v1.XmlPullParserException;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;

public class NvConnection {
    // Context parameters
    private LimelightCryptoProvider cryptoProvider;
    private String uniqueId;
    private ConnectionContext context;
    private static final Semaphore connectionAllowed = new Semaphore(1, true);
    private final AtomicBoolean ownsConnection = new AtomicBoolean();
    private final AtomicBoolean startRequested = new AtomicBoolean();
    private final AtomicBoolean stopRequested = new AtomicBoolean();
    private final Object ownershipLock = new Object();
    private volatile Thread startThread;
    private boolean bridgeSetup;
    private final String sessionHostKey;
    private final boolean isMonkey;
    private final Context appContext;
    private boolean taskManagerShortcut;
    private boolean clipboardCopy;
    private boolean fileDownload, fileDownloadSupport, runtimeBitrate, runtimeBitrateControl;
    private boolean fileUpload, fileUploadSupport;

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert)
    {
        this(appContext, host, httpsPort, uniqueId, config, cryptoProvider, serverCert, null);
    }

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert, String hostUuid)
    {
        this.appContext = appContext;
        sessionHostKey = HostSessionLifecycle.hostKey(hostUuid, host.address);
        this.cryptoProvider = cryptoProvider;
        this.uniqueId = uniqueId;
        sessionHostKey = HostSessionLifecycle.hostKey(hostUuid, host.address);

        this.context = new ConnectionContext();
        this.context.serverAddress = host;
        this.context.httpsPort = httpsPort;
        this.context.streamConfig = config;
        this.context.serverCert = serverCert;

        // This is unique per connection
        this.context.riKey = generateRiAesKey();
        this.context.riKeyId = generateRiKeyId();

        this.isMonkey = ActivityManager.isUserAMonkey();
    }
    
    private static SecretKey generateRiAesKey() {
        try {
            KeyGenerator keyGen = KeyGenerator.getInstance("AES");

            // RI keys are 128 bits
            keyGen.init(128);

            return keyGen.generateKey();
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }
    
    private static int generateRiKeyId() {
        return new SecureRandom().nextInt();
    }

    public boolean isNvidiaServerSoftware() {
        return context.isNvidiaServerSoftware;
    }

    public boolean hasTaskManagerShortcut() {
        return taskManagerShortcut;
    }

    public boolean hasClipboardCopy() { return clipboardCopy; }
    public String copyHostSelection() throws IOException {
        return new NvHTTP(context.serverAddress,context.httpsPort,uniqueId,context.serverCert,cryptoProvider).copyHostSelection();
    }

    public boolean hasFileDownload() { return fileDownload; }
    public boolean hasFileDownloadSupport() { return fileDownloadSupport; }
    public boolean hasFileUpload() { return fileUpload; }
    public boolean hasFileUploadSupport() { return fileUploadSupport; }
    public boolean hasRuntimeBitrate() { return runtimeBitrate; }
    public boolean hasRuntimeBitrateControl() { return runtimeBitrateControl; }
    public int getNegotiatedPacketSize() { return context.negotiatedPacketSize; }
    public int setBitrate(int bitrate) throws IOException, XmlPullParserException {
        return new NvHTTP(context.serverAddress,context.httpsPort,uniqueId,context.serverCert,cryptoProvider).setBitrate(bitrate);
    }

    public String getMicrophoneToken() {
        return context.microphoneToken;
    }

    public int getMicrophonePort() {
        return context.microphonePort;
    }

    /** The host accepts the microphone compressed with Opus. */
    public boolean hasMicrophoneOpus() {
        return context.microphoneOpus;
    }

    public String getMicrophoneHost() {
        String address = MoonBridge.getHostAddress();
        return address != null ? address : context.serverAddress.address;
    }

    public void stop() {
        stopRequested.set(true);
        Thread starter = startThread;
        synchronized (ownershipLock) {
            if (!ownsConnection.get()) {
                // A queued connection does not own the global native bridge and must not stop another one.
                if (starter != null) starter.interrupt();
                return;
            }
            // Serialize this check with permit release: a repeated stop must not interrupt the next owner.
            MoonBridge.interruptConnection();
        }
        synchronized (MoonBridge.class) {
            releaseConnection(true);
        }
    }

    // Caller holds the native bridge lock. Release its permit exactly once, including startup failures.
    private void releaseConnection(boolean stopNative) {
        synchronized (ownershipLock) {
            if (!ownsConnection.compareAndSet(true, false)) return;
        }
        try {
            if (bridgeSetup && stopNative) MoonBridge.stopConnection();
        } finally {
            try {
                if (bridgeSetup) MoonBridge.cleanupBridge();
            } finally {
                bridgeSetup = false;
                connectionAllowed.release();
            }
        }
    }

    public HostSessionLifecycle.Ticket beginSessionClose() {
        return HostSessionLifecycle.beginClose(sessionHostKey);
    }

    public boolean quitApp() throws IOException, XmlPullParserException {
        NvHTTP http = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId,
                context.serverCert, cryptoProvider);
        return http.quitApp();
    }

    private InetAddress resolveServerAddress() throws IOException {
        // Try to find an address that works for this host
        InetAddress[] addrs = InetAddress.getAllByName(context.serverAddress.address);
        for (InetAddress addr : addrs) {
            try (Socket s = new Socket()) {
                s.setSoLinger(true, 0);
                s.connect(new InetSocketAddress(addr, context.serverAddress.port), 1000);
                return addr;
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        // If we made it here, we didn't manage to find a working address. If DNS returned any
        // address, we'll use the first available address and hope for the best.
        if (addrs.length > 0) {
            return addrs[0];
        }
        else {
            throw new IOException("No addresses found for "+context.serverAddress);
        }
    }

    private int detectServerConnectionType() {
        ConnectivityManager connMgr = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network activeNetwork = connMgr.getActiveNetwork();
            if (activeNetwork != null) {
                NetworkCapabilities netCaps = connMgr.getNetworkCapabilities(activeNetwork);
                if (netCaps != null) {
                    if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                            !netCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                        // VPNs are treated as remote connections
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                    else if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        // Cellular is always treated as remote to avoid any possible
                        // issues with 464XLAT or similar technologies.
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                }

                // Check if the server address is on-link
                LinkProperties linkProperties = connMgr.getLinkProperties(activeNetwork);
                if (linkProperties != null) {
                    InetAddress serverAddress;
                    try {
                        serverAddress = resolveServerAddress();
                    } catch (IOException e) {
                        e.printStackTrace();

                        // We can't decide without being able to resolve the server address
                        return StreamConfiguration.STREAM_CFG_AUTO;
                    }

                    // If the address is in the NAT64 prefix, always treat it as remote
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        IpPrefix nat64Prefix = linkProperties.getNat64Prefix();
                        if (nat64Prefix != null && nat64Prefix.contains(serverAddress)) {
                            return StreamConfiguration.STREAM_CFG_REMOTE;
                        }
                    }

                    for (RouteInfo route : linkProperties.getRoutes()) {
                        // Skip non-unicast routes (which are all we get prior to Android 13)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && route.getType() != RouteInfo.RTN_UNICAST) {
                            continue;
                        }

                        // Find the first route that matches this address
                        if (route.matches(serverAddress)) {
                            // If there's no gateway, this is an on-link destination
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                // We want to use hasGateway() because getGateway() doesn't adhere
                                // to documented behavior of returning null for on-link addresses.
                                if (!route.hasGateway()) {
                                    return StreamConfiguration.STREAM_CFG_LOCAL;
                                }
                            }
                            else {
                                // getGateway() is documented to return null for on-link destinations,
                                // but it actually returns the unspecified address (0.0.0.0 or ::).
                                InetAddress gateway = route.getGateway();
                                if (gateway == null || gateway.isAnyLocalAddress()) {
                                    return StreamConfiguration.STREAM_CFG_LOCAL;
                                }
                            }

                            // We _should_ stop after the first matching route, but for some reason
                            // Android doesn't always report IPv6 routes in descending order of
                            // specificity and metric. To handle that case, we enumerate all matching
                            // routes, assuming that an on-link route will always be preferred.
                        }
                    }
                }
            }
        }
        else {
            NetworkInfo activeNetworkInfo = connMgr.getActiveNetworkInfo();
            if (activeNetworkInfo != null) {
                switch (activeNetworkInfo.getType()) {
                    case ConnectivityManager.TYPE_VPN:
                    case ConnectivityManager.TYPE_MOBILE:
                    case ConnectivityManager.TYPE_MOBILE_DUN:
                    case ConnectivityManager.TYPE_MOBILE_HIPRI:
                    case ConnectivityManager.TYPE_MOBILE_MMS:
                    case ConnectivityManager.TYPE_MOBILE_SUPL:
                    case ConnectivityManager.TYPE_WIMAX:
                        // VPNs and cellular connections are always remote connections
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                }
            }
        }

        // If we can't determine the connection type, let moonlight-common-c decide.
        return StreamConfiguration.STREAM_CFG_AUTO;
    }
    
    /** Time the host takes to end the session a client has left, and to put its display away after a quit. */
    private static final long HOST_SESSION_END_MS = 1500;

    /**
     * The host's desktop entry runs no program: ending its session closes nothing
     * on the PC, where ending a game's session would close the game.
     */
    static boolean isDesktopApp(String appName) {
        String name = appName == null ? "" : appName.trim();
        return name.equalsIgnoreCase("Desktop") || name.equalsIgnoreCase("Bureau");
    }

    /**
     * Starts the stream that follows a frame rate change. Coming straight back to
     * the session, the host treats the stream as a second client of the one it is
     * still closing: it keeps the display made for the old frame rate and sets no
     * frame limiter. For the desktop the session is ended and launched again, as
     * leaving and reopening it by hand does. Any other application is resumed once
     * the host has closed the old stream, so that nothing running on the PC is lost.
     */
    private boolean startFreshSession(NvHTTP h, NvApp app) throws XmlPullParserException, IOException, InterruptedException
    {
        if (isDesktopApp(app.getAppName())) {
            boolean ended = false;
            try {
                ended = h.quitApp();
            } catch (HostHttpResponseException e) {
                // Another device started this session: it stays, and is resumed below.
                LimeLog.info("The session could not be ended for a frame rate change: " + e.getErrorCode());
            }
            if (ended) {
                Thread.sleep(HOST_SESSION_END_MS);
                return launchNotRunningApp(h, context);
            }
        }
        Thread.sleep(HOST_SESSION_END_MS);
        if (!h.launchApp(context, "resume", app.getAppId(), context.negotiatedHdr)) {
            context.connListener.displayMessage("Failed to resume existing session");
            return false;
        }
        LimeLog.info("Resumed existing game session after a frame rate change");
        return true;
    }

    private boolean startApp() throws XmlPullParserException, IOException, InterruptedException
    {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);

        String serverInfo = h.getServerInfo(true);
        taskManagerShortcut = NvHTTP.hasTaskManagerShortcut(serverInfo);
        clipboardCopy = NvHTTP.hasClipboardCopy(serverInfo);
        fileDownload = NvHTTP.hasFileDownload(serverInfo);
        fileDownloadSupport = NvHTTP.hasFileDownloadSupport(serverInfo);
        fileUpload = NvHTTP.hasFileUpload(serverInfo);
        fileUploadSupport = NvHTTP.hasFileUploadSupport(serverInfo);
        runtimeBitrate = NvHTTP.hasRuntimeBitrate(serverInfo);
        runtimeBitrateControl = NvHTTP.hasRuntimeBitrateControl(serverInfo);
        context.microphoneSupported = NvHTTP.hasMicrophone(serverInfo);
        context.microphoneOpus = NvHTTP.hasMicrophoneOpus(serverInfo);
        
        context.serverAppVersion = h.getServerVersion(serverInfo);
        if (context.serverAppVersion == null) {
            context.connListener.displayMessage("Server version malformed");
            return false;
        }

        ComputerDetails details = h.getComputerDetails(serverInfo);
        context.isNvidiaServerSoftware = details.nvidiaServer;

        // May be missing for older servers
        context.serverGfeVersion = h.getGfeVersion(serverInfo);
                
        if (h.getPairState(serverInfo) != PairingManager.PairState.PAIRED) {
            context.connListener.displayMessage("Device not paired with computer");
            return false;
        }

        context.serverCodecModeSupport = (int)h.getServerCodecModeSupport(serverInfo);

        context.negotiatedHdr = (context.streamConfig.getSupportedVideoFormats() & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0;
        if ((context.serverCodecModeSupport & 0x20200) == 0 && context.negotiatedHdr) {
            context.connListener.displayTransientMessage("Your PC GPU does not support streaming HDR. The stream will be SDR.");
            context.negotiatedHdr = false;
        }
        
        //
        // Decide on negotiated stream parameters now
        //
        
        // Check for a supported stream resolution
        if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (h.getServerCodecModeSupport(serverInfo) & 0x200) == 0 && context.isNvidiaServerSoftware) {
            context.connListener.displayMessage("Your host PC does not support streaming at resolutions above 4K.");
            return false;
        }
        else if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (context.streamConfig.getSupportedVideoFormats() & ~MoonBridge.VIDEO_FORMAT_MASK_H264) == 0) {
            context.connListener.displayMessage("Your streaming device must support HEVC or AV1 to stream at resolutions above 4K.");
            return false;
        }
        else if (context.streamConfig.getHeight() >= 2160 && !h.supports4K(serverInfo)) {
            // Client wants 4K but the server can't do it
            context.connListener.displayTransientMessage("You must update GeForce Experience to stream in 4K. The stream will be 1080p.");
            
            // Lower resolution to 1080p
            context.negotiatedWidth = 1920;
            context.negotiatedHeight = 1080;
        }
        else {
            // Take what the client wanted
            context.negotiatedWidth = context.streamConfig.getWidth();
            context.negotiatedHeight = context.streamConfig.getHeight();
        }

        // We will perform some connection type detection if the caller asked for it
        if (context.streamConfig.getRemote() == StreamConfiguration.STREAM_CFG_AUTO) {
            context.negotiatedRemoteStreaming = detectServerConnectionType();
            context.negotiatedPacketSize =
                    context.negotiatedRemoteStreaming == StreamConfiguration.STREAM_CFG_REMOTE ?
                            1024 : context.streamConfig.getMaxPacketSize();
        }
        else {
            context.negotiatedRemoteStreaming = context.streamConfig.getRemote();
            context.negotiatedPacketSize = context.streamConfig.getMaxPacketSize();
        }
        
        //
        // Video stream format will be decided during the RTSP handshake
        //
        
        NvApp app = context.streamConfig.getApp();
        
        // If the client did not provide an exact app ID, do a lookup with the applist
        if (!context.streamConfig.getApp().isInitialized()) {
            LimeLog.info("Using deprecated app lookup method - Please specify an app ID in your StreamConfiguration instead");
            app = h.getAppByName(context.streamConfig.getApp().getAppName());
            if (app == null) {
                context.connListener.displayMessage("The app " + context.streamConfig.getApp().getAppName() + " is not in GFE app list");
                return false;
            }
        }
        
        // If there's a game running, resume it
        if (h.getCurrentGame(serverInfo) != 0) {
            try {
                if (h.getCurrentGame(serverInfo) == app.getAppId()) {
                    if (context.streamConfig.getFreshSession()) {
                        return startFreshSession(h, app);
                    }
                    if (!h.launchApp(context, "resume", app.getAppId(), context.negotiatedHdr)) {
                        context.connListener.displayMessage("Failed to resume existing session");
                        return false;
                    }
                } else {
                    return quitAndLaunch(h, context);
                }
            } catch (HostHttpResponseException e) {
                if (e.getErrorCode() == 470) {
                    // This is the error you get when you try to resume a session that's not yours.
                    // Because this is fairly common, we'll display a more detailed message.
                    context.connListener.displayMessage("This session wasn't started by this device," +
                            " so it cannot be resumed. End streaming on the original " +
                            "device or the PC itself and try again. (Error code: "+e.getErrorCode()+")");
                    return false;
                }
                else if (e.getErrorCode() == 525) {
                    context.connListener.displayMessage("The application is minimized. Resume it on the PC manually or " +
                            "quit the session and start streaming again.");
                    return false;
                } else {
                    throw e;
                }
            }
            
            LimeLog.info("Resumed existing game session");
            return true;
        }
        else {
            return launchNotRunningApp(h, context);
        }
    }

    protected boolean quitAndLaunch(NvHTTP h, ConnectionContext context) throws IOException,
            XmlPullParserException {
        try {
            if (!h.quitApp()) {
                context.connListener.displayMessage("Failed to quit previous session! You must quit it manually");
                return false;
            } 
        } catch (HostHttpResponseException e) {
            if (e.getErrorCode() == 599) {
                context.connListener.displayMessage("This session wasn't started by this device," +
                        " so it cannot be quit. End streaming on the original " +
                        "device or the PC itself. (Error code: "+e.getErrorCode()+")");
                return false;
            }
            else {
                throw e;
            }
        }

        return launchNotRunningApp(h, context);
    }
    
    private boolean launchNotRunningApp(NvHTTP h, ConnectionContext context)
            throws IOException, XmlPullParserException {
        // Launch the app since it's not running
        if (!h.launchApp(context, "launch", context.streamConfig.getApp().getAppId(), context.negotiatedHdr)) {
            context.connListener.displayMessage("Failed to launch application");
            return false;
        }
        
        LimeLog.info("Launched new game session");
        
        return true;
    }

    public void start(final AudioRenderer audioRenderer, final VideoDecoderRenderer videoDecoderRenderer, final NvConnectionListener connectionListener)
    {
        if (!startRequested.compareAndSet(false, true) || stopRequested.get()) return;
        startThread = new Thread(new Runnable() {
            public void run() {
                context.connListener = connectionListener;
                context.videoCapabilities = videoDecoderRenderer.getCapabilities();
                String appName = context.streamConfig.getApp().getAppName();
                boolean nativeStarted = false;
                try {
                    if (stopRequested.get()) return;
                    HostSessionLifecycle.awaitClose(sessionHostKey);
                    connectionAllowed.acquire();
                    ownsConnection.set(true);
                    // Serialize the HTTP launch too: an old teardown must finish before the next launch request.
                    synchronized (MoonBridge.class) {
                        if (stopRequested.get()) return;
                        context.connListener.stageStarting(appName);
                        if (!startApp()) {
                            context.connListener.stageFailed(appName, 0, 0);
                            return;
                        }
                        if (stopRequested.get()) return;
                        context.connListener.stageComplete(appName);
                        ByteBuffer ib = ByteBuffer.allocate(16);
                        ib.putInt(context.riKeyId);
                        MoonBridge.setupBridge(videoDecoderRenderer, audioRenderer, connectionListener);
                        bridgeSetup = true;
                        int ret = MoonBridge.startConnection(context.serverAddress.address,
                                context.serverAppVersion, context.serverGfeVersion, context.rtspSessionUrl,
                                context.serverCodecModeSupport,
                                context.negotiatedWidth, context.negotiatedHeight,
                                context.streamConfig.getRefreshRate(), context.streamConfig.getBitrate(),
                                context.negotiatedPacketSize, context.negotiatedRemoteStreaming,
                                context.streamConfig.getAudioConfiguration().toInt(),
                                context.streamConfig.getSupportedVideoFormats(),
                                context.streamConfig.getClientRefreshRateX100(),
                                context.riKey.getEncoded(), ib.array(), context.videoCapabilities,
                                context.streamConfig.getColorSpace(), context.streamConfig.getColorRange());
                        nativeStarted = ret == 0;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (!stopRequested.get()) context.connListener.stageFailed(appName, 0, 0);
                } catch (HostHttpResponseException e) {
                    if (!stopRequested.get()) {
                        context.connListener.displayMessage(e.getMessage());
                        context.connListener.stageFailed(appName, 0, e.getErrorCode());
                    }
                } catch (XmlPullParserException | IOException e) {
                    if (!stopRequested.get()) {
                        context.connListener.displayMessage(e.getMessage());
                        context.connListener.stageFailed(appName, MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989, 0);
                    }
                } finally {
                    if (!nativeStarted && ownsConnection.get()) {
                        synchronized (MoonBridge.class) { releaseConnection(true); }
                    }
                    startThread = null;
                }
            }
        }, "Moonlight connection start");
        startThread.start();
    }
    
    public void sendMouseMove(final short deltaX, final short deltaY)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseMove(deltaX, deltaY);
        }
    }

    public void sendMousePosition(short x, short y, short referenceWidth, short referenceHeight)
    {
        if (!isMonkey) {
            MoonBridge.sendMousePosition(x, y, referenceWidth, referenceHeight);
        }
    }

    public void sendMouseMoveAsMousePosition(short deltaX, short deltaY, short referenceWidth, short referenceHeight)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight);
        }
    }

    public void sendMouseButtonDown(final byte mouseButton)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.PRESS_EVENT, mouseButton);
        }
    }
    
    public void sendMouseButtonUp(final byte mouseButton)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.RELEASE_EVENT, mouseButton);
        }
    }
    
    public void sendControllerInput(final short controllerNumber,
            final short activeGamepadMask, final int buttonFlags,
            final byte leftTrigger, final byte rightTrigger,
            final short leftStickX, final short leftStickY,
            final short rightStickX, final short rightStickY)
    {
        if (!isMonkey) {
            MoonBridge.sendMultiControllerInput(controllerNumber, activeGamepadMask, buttonFlags,
                    leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
        }
    }

    public void sendKeyboardInput(final short keyMap, final byte keyDirection, final byte modifier, final byte flags) {
        if (!isMonkey) {
            MoonBridge.sendKeyboardInput(keyMap, keyDirection, modifier, flags);
        }
    }
    
    public void sendMouseScroll(final byte scrollClicks) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHScroll(final byte scrollClicks) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHighResScroll(final short scrollAmount) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll(scrollAmount);
        }
    }

    public void sendMouseHighResHScroll(final short scrollAmount) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll(scrollAmount);
        }
    }

    public int sendTouchEvent(byte eventType, int pointerId, float x, float y, float pressureOrDistance,
                              float contactAreaMajor, float contactAreaMinor, short rotation) {
        if (!isMonkey) {
            return MoonBridge.sendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendPenEvent(byte eventType, byte toolType, byte penButtons, float x, float y,
                            float pressureOrDistance, float contactAreaMajor, float contactAreaMinor,
                            short rotation, byte tilt) {
        if (!isMonkey) {
            return MoonBridge.sendPenEvent(eventType, toolType, penButtons, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation, tilt);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerArrivalEvent(byte controllerNumber, short activeGamepadMask, byte type,
                                          int supportedButtonFlags, short capabilities) {
        return MoonBridge.sendControllerArrivalEvent(controllerNumber, activeGamepadMask, type, supportedButtonFlags, capabilities);
    }

    public int sendControllerTouchEvent(byte controllerNumber, byte eventType, int pointerId,
                                        float x, float y, float pressure) {
        if (!isMonkey) {
            return MoonBridge.sendControllerTouchEvent(controllerNumber, eventType, pointerId, x, y, pressure);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerMotionEvent(byte controllerNumber, byte motionType,
                                         float x, float y, float z) {
        if (!isMonkey) {
            return MoonBridge.sendControllerMotionEvent(controllerNumber, motionType, x, y, z);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public void sendControllerBatteryEvent(byte controllerNumber, byte batteryState, byte batteryPercentage) {
        MoonBridge.sendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage);
    }

    public void sendUtf8Text(final String text) {
        if (!isMonkey) {
            MoonBridge.sendUtf8Text(text);
        }
    }

    public static String findExternalAddressForMdns(String stunHostname, int stunPort) {
        return MoonBridge.findExternalAddressIP4(stunHostname, stunPort);
    }
}
