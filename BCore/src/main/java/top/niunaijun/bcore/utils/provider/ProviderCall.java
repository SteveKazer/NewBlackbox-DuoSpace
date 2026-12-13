package top.niunaijun.bcore.utils.provider;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.utils.compat.ContentProviderCompat;

public class ProviderCall {
    public static Bundle callSafely(String authority, String methodName, String arg, Bundle bundle) {
        return callSafely(authority, methodName, arg, bundle, 5);
    }

    public static Bundle callSafely(String authority, String methodName, String arg, Bundle bundle, int retryCount) {
        try {
            return call(authority, BlackBoxCore.getContext(), methodName, arg, bundle, retryCount);
        } catch (Throwable e) {
            // 捕获所有异常：server 进程重启窗口内 provider 会抛各种 RuntimeException，
            // 这里吞掉返回 null，由上层做重试，而不是让异常冒泡打断分身启动
            e.printStackTrace();
        }
        return null;
    }

    public static Bundle call(String authority, Context context, String method, String arg, Bundle bundle, int retryCount) throws IllegalAccessException {
        Uri uri = Uri.parse("content://" + authority);
        return ContentProviderCompat.call(context, uri, method, arg, bundle, retryCount);
    }
}
