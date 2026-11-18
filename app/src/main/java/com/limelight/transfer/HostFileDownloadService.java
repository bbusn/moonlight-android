package com.limelight.transfer;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import com.limelight.Game;
import com.limelight.BuildConfig;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import java.io.*;
import java.security.cert.*;
import org.json.JSONObject;
import okhttp3.Call;
import okhttp3.Response;

/** One authenticated download, independent of the video Activity's lifecycle. */
public final class HostFileDownloadService extends Service {
    private static final int NOTIFICATION=7301;
    private static final String CHANNEL="host-downloads";
    private volatile boolean cancelled;
    private volatile Call call;
    private Thread worker;
    private NotificationManager notifications;
    private String name;
    private Uri pending;
    private File legacyFile;
    private boolean completed;

    @Override public void onCreate() {
        super.onCreate();
        notifications=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(Build.VERSION.SDK_INT<24) notifications.cancel("completed",NOTIFICATION);
        if (Build.VERSION.SDK_INT>=26) notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                getString(R.string.floating_download),NotificationManager.IMPORTANCE_LOW));
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if (intent==null) {stopSelf();return START_NOT_STICKY;}
        if ("cancel".equals(intent.getAction())) {cancelled=true;Call active=call;if(active!=null)active.cancel();if(worker!=null)worker.interrupt();else stopSelf();return START_NOT_STICKY;}
        if (worker!=null) return START_NOT_STICKY;
        cancelled=false;
        startForeground(NOTIFICATION,notification(getString(R.string.floating_download),true,0,0).build());
        worker=new Thread(() -> transfer(intent),"Moonlight host download");worker.start();
        return START_NOT_STICKY;
    }

    private Notification.Builder notification(String title,boolean ongoing,long done,long total) {
        Notification.Builder builder=Build.VERSION.SDK_INT>=26 ? new Notification.Builder(this,CHANNEL) : new Notification.Builder(this);
        builder.setSmallIcon(ongoing ? android.R.drawable.stat_sys_download : android.R.drawable.stat_sys_download_done)
                .setContentTitle(title).setOnlyAlertOnce(true).setOngoing(ongoing).setAutoCancel(!ongoing);
        if (ongoing) {
            builder.setProgress(1000,total>0?(int)(done*1000.0/total):0,total<=0);
            Intent cancel=new Intent(this,HostFileDownloadService.class).setAction("cancel");
            builder.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,getString(android.R.string.cancel),
                    PendingIntent.getService(this,1,cancel,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE)).build());
        }
        return builder;
    }

    private void terminalNotification(Notification notification) {
        if(Build.VERSION.SDK_INT>=24) {
            stopForeground(STOP_FOREGROUND_DETACH);
            notifications.notify(NOTIFICATION,notification);
        } else {
            // Before Android 7, stopping a service always cancels its foreground notification.
            // Replace that single card under a separate tag so service cleanup cannot erase completion.
            stopForeground(true);
            notifications.notify("completed",NOTIFICATION,notification);
        }
    }

    private Response request(NvHTTP http,String operation,String token,long offset) throws IOException {
        if(cancelled) throw new InterruptedIOException();
        call=http.fileRequest(operation,token,offset);
        Response response=call.execute();
        if(!response.isSuccessful()) {int code=response.code();response.close();throw new IOException("HTTP "+code);}
        return response;
    }

    private JSONObject json(NvHTTP http,String operation,String token) throws Exception {
        for(int attempt=0;;attempt++) {
            try(Response response=request(http,operation,token,0)) {
                if(response.body()==null || response.body().contentLength()>65536) throw new IOException();
                StringBuilder value=new StringBuilder();
                try(Reader input=response.body().charStream()) {
                    char[] buffer=new char[2048];int count;
                    while((count=input.read(buffer))!=-1) {value.append(buffer,0,count);if(value.length()>65536)throw new IOException();}
                }
                return new JSONObject(value.toString());
            } catch(IOException error) {
                if(cancelled || attempt>=3)throw error;
                Thread.sleep(500L*(attempt+1));
            }
        }
    }

    private void transfer(Intent intent) {
        NvHTTP http=null;String token=null;
        try {
            cleanupAbandonedDownload();
            byte[] cert=intent.getByteArrayExtra(Game.EXTRA_SERVER_CERT);
            if(cert==null) throw new IOException();
            X509Certificate certificate=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(cert));
            http=new NvHTTP(new ComputerDetails.AddressTuple(intent.getStringExtra(Game.EXTRA_HOST),intent.getIntExtra(Game.EXTRA_PORT,NvHTTP.DEFAULT_HTTP_PORT)),
                    intent.getIntExtra(Game.EXTRA_HTTPS_PORT,0),intent.getStringExtra(Game.EXTRA_UNIQUEID),certificate,PlatformBinding.getCryptoProvider(this));
            JSONObject status=json(http,"pick",java.util.UUID.randomUUID().toString());token=status.getString("id");
            long deadline=SystemClock.elapsedRealtime()+615000;
            while("pending".equals(status.getString("state"))) {
                if(SystemClock.elapsedRealtime()>deadline) throw new IOException();
                Thread.sleep(500);status=json(http,"status",token);
            }
            if("cancelled".equals(status.getString("state"))) {cancelled=true;return;}
            if(!"ready".equals(status.getString("state"))) throw new IOException();
            name=safeName(status.getString("name"));
            long size=status.getLong("size"), done=0;
            if(size<0) throw new IOException();
            OutputStream destination=createDestination(name);
            notifications.notify(NOTIFICATION,notification(name,true,0,size).build());
            // The emulator test can slow its reader without blocking the emulator's global network/ADB loop.
            // R8 removes this branch and extra entirely from production builds.
            long testReadDelay=BuildConfig.DEBUG ? Math.min(250,Math.max(0,intent.getLongExtra("TestDownloadReadDelayMs",0))) : 0;
            try(OutputStream output=destination) {
                int retries=0;long lastNotification=0;
                while(done<size || (size==0 && retries==0)) {
                    try(Response response=request(http,"content",token,done)) {
                        if(response.code()!=(done>0?206:200) || response.body()==null || response.body().contentLength()!=size-done) throw new IOException();
                        if(done>0 && !(("bytes "+done+"-"+(size-1)+"/"+size).equals(response.header("Content-Range")))) throw new IOException();
                        try(InputStream input=response.body().byteStream()) {
                            byte[] buffer=new byte[128*1024];int count;
                            while((count=input.read(buffer))!=-1) {
                                if(cancelled || done+count>size) throw new InterruptedIOException();
                                output.write(buffer,0,count);done+=count;
                                if(testReadDelay>0) Thread.sleep(Math.max(1,testReadDelay*count/(128*1024)));
                                long now=SystemClock.elapsedRealtime();
                                if(now-lastNotification>400) {notifications.notify(NOTIFICATION,notification(name,true,done,size).build());lastNotification=now;}
                            }
                        }
                        if(done!=size) throw new EOFException();
                        break;
                    } catch(IOException error) {
                        if(cancelled || ++retries>12) throw error;
                        Thread.sleep(Math.min(5000,500L*retries));
                    }
                }
                output.flush();
            }
            if(Build.VERSION.SDK_INT>=29) {
                ContentValues published=new ContentValues();published.put(MediaStore.Downloads.IS_PENDING,0);
                if(getContentResolver().update(pending,published,null,null)!=1) throw new IOException();
            } else {
                android.media.MediaScannerConnection.scanFile(this,new String[]{legacyFile.getAbsolutePath()},null,null);
            }
            completed=true;
            Notification.Builder doneNotification=notification(name,false,0,0);
            if(pending!=null) {
                Intent open=new Intent(Intent.ACTION_VIEW).setDataAndType(pending,mimeType(name))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
                doneNotification.setContentIntent(PendingIntent.getActivity(this,2,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
            } else {
                doneNotification.setContentIntent(PendingIntent.getActivity(this,2,new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
            }
            terminalNotification(doneNotification.build());
        } catch(Exception error) {
            com.limelight.LimeLog.warning("Host download failed: "+error.getClass().getSimpleName());
            if(!cancelled) {
                terminalNotification(notification(name==null?getString(R.string.floating_download):name,false,0,0)
                        .setSmallIcon(android.R.drawable.stat_notify_error).setContentText(getString(R.string.floating_download_failed)).build());
            }
        } finally {
            Thread.interrupted();
            if(http!=null && (token!=null || cancelled)) {
                try(Response ignored=http.fileRequest("release",token,0).execute()) {} catch(Exception ignored) {}
            }
            try {cleanup();} catch(RuntimeException ignored) {}
            if(cancelled) {stopForeground(true);notifications.cancel(NOTIFICATION);}
            stopSelf();
        }
    }

    static String safeName(String value) throws IOException {
        String name=value.replaceAll("[\\\\/\\p{Cntrl}]","_").trim();
        if(name.isEmpty() || name.equals(".") || name.equals("..")) throw new IOException();
        // Keep room for collision suffixes and UTF-8 filesystem limits.
        while(name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>220) name=name.substring(0,name.offsetByCodePoints(name.length(),-1));
        return name;
    }

    private OutputStream createDestination(String filename) throws IOException {
        if(Build.VERSION.SDK_INT>=29) {
            ContentValues values=new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME,filename);
            values.put(MediaStore.Downloads.MIME_TYPE,mimeType(filename));
            values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING,1);
            pending=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if(pending==null) throw new IOException();
            if(!getSharedPreferences("HostFileDownload",MODE_PRIVATE).edit().putString("pendingUri",pending.toString()).commit()) throw new IOException();
            try(android.database.Cursor row=getContentResolver().query(pending,new String[]{MediaStore.Downloads.DISPLAY_NAME},null,null,null)) {
                if(row!=null && row.moveToFirst()) name=row.getString(0);
            }
            OutputStream output=getContentResolver().openOutputStream(pending,"w");
            if(output==null) throw new IOException();return output;
        }
        File directory=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if(!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
        File file=new File(directory,filename);
        int index=1;
        while(!file.createNewFile()) file=new File(directory,"("+(index++)+") "+filename);
        legacyFile=file;name=file.getName();return new FileOutputStream(file);
    }

    private static String mimeType(String filename) {
        int dot=filename.lastIndexOf('.');
        String mime=dot<0?null:android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(filename.substring(dot+1).toLowerCase(java.util.Locale.ROOT));
        return mime==null?"application/octet-stream":mime;
    }

    private void cleanup() {
        if(!completed) {
            if(pending!=null) getContentResolver().delete(pending,null,null);
            if(legacyFile!=null) legacyFile.delete();
        }
        getSharedPreferences("HostFileDownload",MODE_PRIVATE).edit().remove("pendingUri").commit();
    }

    private void cleanupAbandonedDownload() {
        if(Build.VERSION.SDK_INT<29) return;
        SharedPreferences saved=getSharedPreferences("HostFileDownload",MODE_PRIVATE);
        String previous=saved.getString("pendingUri",null);
        if(previous==null) return;
        Uri uri=Uri.parse(previous);
        // Only remove our previous unpublished item. A crash after publication must retain the completed file.
        if("content".equals(uri.getScheme()) && "media".equals(uri.getAuthority())) {
            try(android.database.Cursor row=getContentResolver().query(uri,new String[]{MediaStore.Downloads.IS_PENDING},null,null,null)) {
                if(row!=null && row.moveToFirst() && row.getInt(0)==1) getContentResolver().delete(uri,null,null);
            } catch(RuntimeException ignored) {}
        }
        saved.edit().remove("pendingUri").commit();
    }
    @Override public void onDestroy() {
        cancelled=true;Call active=call;if(active!=null)active.cancel();
        if(worker!=null)worker.interrupt();super.onDestroy();
    }
    @Override public void onTimeout(int startId,int type) {
        cancelled=true;Call active=call;if(active!=null)active.cancel();
        if(worker!=null)worker.interrupt();stopSelf();
    }
    @Override public IBinder onBind(Intent intent) {return null;}
}
