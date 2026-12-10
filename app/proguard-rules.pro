# LibVLC JNI & callbacks
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**

# SMBJ & ASN.1 / BouncyCastle crypto providers
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.hierynomus.**
-dontwarn net.engio.mbassy.**
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn javax.security.**
-dontwarn java.lang.management.**
-dontwarn org.slf4j.**

# jCIFS-ng (SMBv1/2/3 fallback)
-keep class jcifs.** { *; }
-dontwarn jcifs.**

# Room entities & DAOs
-keep class com.avp.tv.data.db.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Share AVP: TvPusher reads dadb's stream internals by reflection to add per-packet flow control
-keep class dadb.AdbStreamImpl { *; }
-keep class dadb.AdbWriter { *; }
