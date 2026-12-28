# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.osbin.butaca.data.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.osbin.butaca.data.**$$serializer { *; }

# Retrofit
-keepattributes Signature, Exceptions
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface com.osbin.butaca.data.ButacaApi { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# Proveedores dinámicos (JAR/DEX)
-keep class com.linarez.nexusfilm.provider.** { *; }
-keep interface com.linarez.nexusfilm.provider.** { *; }
-keep class com.google.gson.** { *; }
-keep class org.jsoup.** { *; }

# Transmitir a la tele: el SDK de Cast carga esta clase por nombre desde el AndroidManifest
-keep class com.osbin.butaca.cast.ButacaCastOptionsProvider { *; }
