# Preserve JNI callbacks & kotlinx.serialization serializers
-keep class com.mobilebot.app.nativebridge.NativeEngineBridge { *; }
-keepattributes *Annotation*,InnerClasses
