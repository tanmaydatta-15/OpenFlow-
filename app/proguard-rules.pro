# OpenWhispr ProGuard / R8 Rules
# Keep JNI native signatures and Android system-instantiated components intact.

-keepclasseswithmembernames class com.tanmaydatta.openwhispr.engine.TinyAsrEngine {
    native <methods>;
}

-keep class com.tanmaydatta.openwhispr.engine.TinyAsrEngine {
    *;
}

-keep class com.tanmaydatta.openwhispr.ime.OpenWhisprIMEService {
    *;
}

-keep class com.tanmaydatta.openwhispr.OpenWhisprApplication {
    *;
}

-keep class com.tanmaydatta.openwhispr.ui.VoiceWaveView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keep class com.tanmaydatta.openwhispr.ui.KeyboardView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**
