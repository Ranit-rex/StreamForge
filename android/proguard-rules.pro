# CastDoo release rules. The app's own code is shrunk and renamed by R8; only code that is
# reached from native (JNI) or by reflection from libraries is kept by name.

# Readable crash reports in Play Console (the mapping file ships inside the bundle).
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# WebRTC calls back into Java by name from native code.
# Preserve JNI entry points, AudioDeviceModule callbacks and native-backed media types.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# WebRTC's JNI_OnLoad also looks up org.jni_zero.JniZero by name.
# R8 otherwise removes this native-only entry point, causing SIGABRT during
# PeerConnectionFactory.initialize() with "java_class == null".
-keepclasseswithmembers class org.jni_zero.** {
    @org.jni_zero.CalledByNative <methods>;
}

# RootEncoder (streaming, screen capture, GL filters) uses MediaCodec / GL callbacks.
-keep class com.pedro.** { *; }
-dontwarn com.pedro.**

# UnifiedPush connector and the embedded FCM distributor.
-keep class org.unifiedpush.** { *; }
-dontwarn org.unifiedpush.**

# Native methods keep their names.
-keepclasseswithmembernames class * { native <methods>; }

# Optional TLS providers and annotation-only dependencies referenced by OkHttp, Tink and Guava.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn kotlin.Unit


# Controlled R8 rollout: preserve Android entry points and stateful media services.
# Other app implementation code remains eligible for shrinking/obfuscation.
-keep class app.streamforge.MainActivity { *; }
-keep class app.streamforge.ui.PartyVoiceEngine { *; }
-keep class app.streamforge.ui.PartyVoiceEngine$* { *; }
-keep class app.streamforge.ui.PartyVoiceService { *; }
-keep class app.streamforge.stream.StreamService { *; }
-keep class app.streamforge.ui.CastDooGlobalCallOverlay { *; }

# Party lobby/create/join Compose entry point: preserve generated callbacks during the R8 rollout.
-keep class app.streamforge.ui.PartyVoicePanelKt { *; }
-keep class app.streamforge.ui.PartyVoicePanelKt$* { *; }
# Voice state models are shared across Compose and the long-lived foreground service.
-keep class app.streamforge.ui.VoiceParticipant { *; }
-keep class app.streamforge.ui.VoiceEngineState { *; }
-keep class app.streamforge.ui.SupportVoiceEngine { *; }
-keep class app.streamforge.ui.SupportVoiceEngine$* { *; }
