# Regles ProGuard DRABO73 VIP PRONOS
-keep class com.drabo73.vip.pronos.data.model.** { *; }
-keep class androidx.room.** { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
