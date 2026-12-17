# Keep native WebRTC entry points used through JNI while shrinking unused app/dependency code.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
-keepclasseswithmembers class org.jni_zero.** {
    @org.jni_zero.CalledByNative <methods>;
}
-keepclasseswithmembernames class * { native <methods>; }
-keep class app.castdoo.admin.AdminMainActivity { *; }
-keep class app.castdoo.admin.SupportVoiceEngine { *; }
-keep class app.castdoo.admin.SupportVoiceEngine { *; }
-keep class app.castdoo.admin.SupportVoiceEngine$* { *; }
