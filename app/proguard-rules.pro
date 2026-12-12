# Release ProGuard / R8 configuration for SedaTunnel
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Keep Firebase Firestore data models annotated with @Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class com.example.data.model.** { *; }

# Keep Jetpack Credential Manager & Google Identity classes
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
