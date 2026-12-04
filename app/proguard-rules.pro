-keepclassmembers class * extends androidx.viewbinding.ViewBinding {
    public static *** inflate(...);
    public static *** bind(...);
}

-keep class androidx.appcompat.widget.** { *; }
-keep class com.google.android.material.** { *; }

-keep public class com.example.faketimestampgallery.CompassOverlayView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
}

-keep public class com.example.faketimestampgallery.TimestampMapOverlayView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
}

-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
