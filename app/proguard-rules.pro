# Room database & entities
-keep class com.example.data.local.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }

# Reflection for StorageVolume.getPath() on Android 7.0–10 TVs
-keepclassmembers class android.os.storage.StorageVolume {
    public java.lang.String getPath();
}
-dontwarn android.os.storage.StorageVolume

# libaums USB Mass Storage driver (uses reflection/ServiceLoader for partition tables & filesystems)
-keep class me.jahnen.libaums.** { *; }
-dontwarn me.jahnen.libaums.**
-keep class com.github.mjdev.libaums.** { *; }
-dontwarn com.github.mjdev.libaums.**
-keep class com.example.data.usb.fs.** { *; }
