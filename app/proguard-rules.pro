# Preserve PassForge domain models & kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations, AnnotationDefault
-keep,includedescriptorclasses class com.passforge.core.** { *; }
-keepclassmembers class com.passforge.core.** {
    *** Companion;
}
-keepclasseswithmembers class com.passforge.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontnote kotlinx.serialization.SerializationKt

# Preserve AndroidX Room / Startup / Work / DataStore / Biometric reflection constructors
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.work.** { *; }
-keep class androidx.startup.** { *; }
-keep class androidx.biometric.** { *; }
-keep class androidx.datastore.** { *; }

# Preserve BouncyCastle crypto & SSH providers
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# JGit optional desktop/SSH/SLF4J bindings
-keep class org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn org.slf4j.**
-dontwarn com.jcraft.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**

# Android Credential Manager, Autofill, FileProvider
-keep class androidx.credentials.** { *; }
-dontwarn androidx.credentials.**
-keep class com.passforge.app.autofill.** { *; }
-keep class com.passforge.app.passkeys.** { *; }
