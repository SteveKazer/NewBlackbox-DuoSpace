package black.android.app;

import android.os.IBinder;
import android.os.IInterface;

import black.Reflector;

public class ILocaleManager {
    public static class Stub {
        public static final Reflector REF = Reflector.on("android.app.ILocaleManager$Stub");
        public static Reflector.StaticMethodWrapper<IInterface> asInterface = REF.staticMethod("asInterface", IBinder.class);
    }
}
