package top.niunaijun.bcore.core.system;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.utils.compat.BuildCompat;

public class DaemonService extends Service {
    public static final String TAG = "DaemonService";
    private static final int NOTIFY_ID = BlackBoxCore.getHostPkg().hashCode();

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 必须先建立前台服务身份，再启动内部服务。
        // 顺序反了会出现：内部服务先取消通知 -> 系统停掉前台服务 -> :black 进程被回收
        if (BuildCompat.isOreo()) {
            showNotification();
        }
        Intent innerIntent = new Intent(this, DaemonInnerService.class);
        startService(innerIntent);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "onDestroy");
        // 前台服务被系统停止后立刻重启，保证 :black 服务进程持续存活。
        // 没有它，进程一旦失去前台服务身份就会被回收，
        // 分身进程随即取不到 binder（启动卡住黑屏）。
        try {
            Intent intent = new Intent(this, DaemonService.class);
            if (BuildCompat.isOreo()) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Throwable t) {
            Log.w(TAG, "restart daemon failed: " + t);
        }
    }

    private void showNotification() {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(getApplicationContext(), getPackageName() + ".blackbox_core")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentTitle("DuoSpace 虚拟环境运行中")
                .setContentText("保持虚拟环境服务存活")
                .setOngoing(true)
                .setSmallIcon(getApplicationInfo().icon);
        startForeground(NOTIFY_ID, builder.build());
    }

    public static class DaemonInnerService extends Service {
        @Override
        public void onCreate() {
            Log.i(TAG, "DaemonInnerService -> onCreate");
            super.onCreate();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            Log.i(TAG, "DaemonInnerService -> onStartCommand");
            // 这里绝对不能取消前台服务的通知！
            // Android 13+ 在前台服务通知被移除（cancel/dismiss）时会停止该前台服务，
            // :black 服务进程随即失去保活能力被系统回收，
            // 分身进程取不到 binder，表现为"启动卡住黑屏"。
            // 内部服务只作为普通 started service 持有进程即可。
            return START_STICKY;
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public void onDestroy() {
            Log.i(TAG, "DaemonInnerService -> onDestroy");
            super.onDestroy();
        }
    }
}
