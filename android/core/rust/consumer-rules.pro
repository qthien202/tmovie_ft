# JNA finds tmovie-core's functions and structures by reflection, and the UniFFI Kotlin implements JNA
# callback interfaces: keep both as they are in release builds (R8).
-dontwarn java.awt.**
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class com.thientech.tmovie.core.model.** { *; }
