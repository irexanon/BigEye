-dontwarn io.github.libxposed.annotation.**
-dontwarn io.github.libxposed.api.**
-dontwarn io.netty.**
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.Unsafe

-keep class com.example.xposed.** { *; }
-keep class com.example.daemon.BigEyeRootDaemon {
    public static void main(java.lang.String[]);
}
-keep class * extends androidx.room.RoomDatabase
-keepclassmembers class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
