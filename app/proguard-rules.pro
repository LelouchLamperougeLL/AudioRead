# WebView JavaScript bridge
-keep class com.audioread.app.reader.FoliateBridge {
    *;
}
-keepattributes JavascriptInterface

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.audioread.app.data.drive.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.data.parser.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.data.prefs.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.reader.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.ui.reader.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.update.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.tts.**$$serializer { *; }
-keep,includedescriptorclasses class com.audioread.app.data.sync.**$$serializer { *; }
-keepclassmembers class com.audioread.app.data.drive.** {
    *** Companion;
}
-keepclassmembers class com.audioread.app.data.parser.** {
    *** Companion;
}
-keepclassmembers class com.audioread.app.data.prefs.** {
    *** Companion;
}
-keepclassmembers class com.audioread.app.reader.** {
    *** Companion;
}
-keepclassmembers class com.audioread.app.ui.reader.** {
    *** Companion;
}
-keepclassmembers class com.audioread.app.update.** {
    *** Companion;
}
-keepclassmembers class com.audioread.app.tts.** {
    *** Companion;
}

# Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Media3 / OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepclassmembers class androidx.media3.** { *; }

# Google Play Services Auth
-keep class com.google.android.gms.auth.api.identity.** { *; }
-dontwarn com.google.errorprone.annotations.**
