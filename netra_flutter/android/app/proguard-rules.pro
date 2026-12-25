# Flutter / Dart engine
-keep class io.flutter.app.** { *; }
-keep class io.flutter.plugin.** { *; }
-keep class io.flutter.util.** { *; }
-keep class io.flutter.view.** { *; }
-keep class io.flutter.** { *; }
-keep class io.flutter.plugins.** { *; }

# Flutter's embedding references Play Core deferred components, which this app does not use
-dontwarn com.google.android.play.core.**

# Secure storage (AndroidX Security / Tink)
-keep class androidx.security.crypto.** { *; }
-keep class com.it_nomads.fluttersecurestorage.** { *; }
-dontwarn org.conscrypt.**
-dontwarn javax.annotation.**

# Plugins that are referenced by the Flutter plugin registry
-keep class com.llfbandit.record.** { *; }
-keep class com.eyedeadevelopment.fluttertts.** { *; }

# Keep annotations used by serialization/reflection
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses
