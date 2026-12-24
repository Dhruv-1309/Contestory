# Keep Gson-serialized models and API response DTOs
-keepattributes Signature, *Annotation*
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keep class com.example.contesttracker.ContestResponse { *; }
-keep class com.example.contesttracker.ContestModel { *; }
-keep class com.example.contesttracker.Platform { *; }
-keep class com.example.contesttracker.PersistedContestAlarm { *; }
-keep class com.example.contesttracker.AlarmSnapshot { *; }
-keep class com.example.contesttracker.update.** { *; }

# Retrofit & OkHttp
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# Keep Gson @SerializedName fields
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep enum values/valueOf
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep WorkManager / BroadcastReceiver / Service / Activity classes
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class * extends android.content.BroadcastReceiver
-keep class * extends android.app.Service
-keep class * extends android.app.Activity
