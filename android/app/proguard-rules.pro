# The engine bridge and SDL's Java side are called from native code (JNI).
-keep class com.bt3neon.app.engine.** { *; }
-keep class org.libsdl.app.** { *; }
