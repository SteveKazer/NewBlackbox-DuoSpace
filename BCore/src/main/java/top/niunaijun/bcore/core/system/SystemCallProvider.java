package top.niunaijun.bcore.core.system;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.utils.Slog;
import top.niunaijun.bcore.utils.compat.BundleCompat;

public class SystemCallProvider extends ContentProvider {
    public static final String TAG = "SystemCallProvider";

    @Override
    public boolean onCreate() {
        try {
            return initSystem();
        } catch (Throwable t) {
            // startup() 抛异常会让 provider 安装失败，
            // 分身进程就永远拿不到 binder（表现为启动卡住/黑屏），必须兜住
            Slog.e(TAG, "initSystem failed: " + t);
            t.printStackTrace();
            try {
                BlackBoxCore.get().recordEngineError("SystemCallProvider startup failed: " + t);
            } catch (Throwable ignored) {
            }
            return true;
        }
    }

    private boolean initSystem() {
        BlackBoxSystem.getSystem().startup();
        return true;
    }

    @Nullable
    @Override
    public Bundle call(@NonNull String method, @Nullable String arg, @Nullable Bundle extras) {
        Slog.d(TAG, "call: " + method + ", " + extras);
        if ("VM".equals(method)) {
            Bundle bundle = new Bundle();
            if (extras != null) {
                String name = extras.getString("_B_|_server_name_");
                IBinder binder = null;
                try {
                    binder = ServiceManager.getService(name);
                } catch (Throwable t) {
                    Slog.e(TAG, "getService(" + name + ") failed: " + t);
                    BlackBoxCore.get().recordEngineError("VM getService(" + name + ") failed: " + t);
                }
                BundleCompat.putBinder(bundle, "_B_|_server_", binder);
            }
            return bundle;
        }
        return super.call(method, arg, extras);
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection, @Nullable String[] selectionArgs, @Nullable String sortOrder) {
        return null;
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }
}
