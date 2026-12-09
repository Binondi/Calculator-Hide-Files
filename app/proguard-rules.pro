# Keep Application, Activities, Custom Views, and AndroidManifest components
-keep public class devs.org.calculator.CalculatorApp
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class devs.org.calculator.views.** { *; }

# Keep Room database, entities, DAOs, and type converters
-keep class devs.org.calculator.database.** { *; }

# Keep ViewBinding / DataBinding generated classes
-keep class devs.org.calculator.databinding.** { *; }

# Keep exp4j library since it's used for expression evaluation
-keep class net.objecthunter.exp4j.** { *; }
-dontwarn net.objecthunter.exp4j.**
-dontwarn javax.annotation.**

# Keep Google Material and AndroidX components
-keep class com.google.android.material.** { *; }
-dontwarn com.google.android.material.**
-keep class androidx.** { *; }
-keep interface androidx.** { *; }

# Keep callback interfaces and Parcelable classes
-keep class devs.org.calculator.callbacks.** { *; }
-keep interface devs.org.calculator.callbacks.** { *; }
-keep class * implements android.os.Parcelable {
  public static final android.os.Parcelable$Creator *;
}

# Keep annotations, signatures, inner classes, and R fields
-keepattributes *Annotation*,Signature,InnerClasses,SourceFile,LineNumberTable
-keepclassmembers class **.R$* {
    public static <fields>;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
    public void onCreate(android.os.Bundle);
}
