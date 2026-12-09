# Proguard rules for ScanIPCamera

# Keep models for JSON/XML reflection & serialization
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep native methods and classes with native calls
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Dahua NetSDK and PlaySDK JNI classes & methods
-keep class com.company.NetSDK.** { *; }
-keep interface com.company.NetSDK.** { *; }
-keep class com.company.PlaySDK.** { *; }
-keep interface com.company.PlaySDK.** { *; }

# Keep Hikvision & EZVIZ OpenSDK classes
-keep class com.videogo.** { *; }
-keep class com.hikvision.** { *; }
-keep class com.hik.** { *; }
-keep class com.ezviz.** { *; }

# Keep Application Data Models & Repositories
-keep class com.scanipcamera.app.data.model.** { *; }
-keep class com.scanipcamera.app.data.player.** { *; }
-keep class com.scanipcamera.app.data.config.** { *; }
-keep class com.scanipcamera.app.data.network.** { *; }
-keep class com.scanipcamera.app.data.bluetooth.** { *; }

# OkHttp & Coroutines & Gson rules
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses
-keepattributes EnclosingMethod
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn java.lang.invoke.**
-dontwarn javax.jmdns.**
-dontwarn com.hikvision.wifi.**

# Tink (androidx.security-crypto) tham chiếu chú thích errorprone chỉ dùng lúc biên dịch
-dontwarn com.google.errorprone.annotations.**

# Gson TypeToken: giữ tham số kiểu của TypeToken và các lớp con ẩn danh
# (thiếu thì R8 bỏ "<T>" và Gson báo "TypeToken must be created with a type argument")
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken

# Model Gson của tính năng DDNS (đọc/ghi theo tên trường)
-keep class com.scanipcamera.app.data.ddns.** { *; }
