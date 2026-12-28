# Paraguacraft Mobile — R8 / ProGuard keep rules
# Preserves JNI native bridges, reflection-based AWT/LWJGL hooks, Gson data models,
# Fragment constructors, and Compose / AndroidX components.

# Keep all JNI native methods and classes that declare them
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Core Pojav / Amethyst JNI callbacks invoked from C/C++ (pojavexec, exithook, awt_bridge)
-keep class net.kdt.pojavlaunch.utils.JREUtils { *; }
-keep class net.kdt.pojavlaunch.Logger { *; }
-keep class net.kdt.pojavlaunch.AWTCanvasView { *; }
-keep class net.kdt.pojavlaunch.AWTInputBridge { *; }
-keep class org.lwjgl.glfw.CallbackBridge { *; }
-keep class org.libsdl.app.** { *; }

# Keep AWT shim classes if present (never obfuscate java.awt.*)
-keep class java.awt.** { *; }
-keep class javax.** { *; }
-keep class sun.** { *; }

# Reflection-instantiated Fragments and Preference screens
-keep class net.kdt.pojavlaunch.prefs.screens.** { *; }
-keep public class * extends androidx.fragment.app.Fragment {
    public <init>();
}
-keep public class * extends androidx.fragment.app.DialogFragment {
    public <init>();
}

# Gson & JSON reflection models (profiles, versions, accounts, modpacks, skins)
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class net.kdt.pojavlaunch.value.** { *; }
-keep class net.kdt.pojavlaunch.JMinecraftVersionList** { *; }
-keep class net.kdt.pojavlaunch.modloaders.** { *; }
-keep class net.paraguacraft.mobile.OptimizedManifest** { *; }
-keep class net.paraguacraft.mobile.YggdrasilAuth** { *; }

# ExpressionBuilder reflection used by dynamic control positioning
-keep class net.objecthunter.exp4j.ExpressionBuilder** { *; }
-keepclassmembers class net.objecthunter.exp4j.ExpressionBuilder** { *; }

# Gamepad remapper & virtual joystick
-keep class fr.spse.gamepad_remapper.** { *; }
-keep class io.github.controlwear.virtual.joystick.** { *; }

# ByteHook & TouchController native bindings
-keep class com.bytedance.android.bytehook.** { *; }
-keep class top.fifthlight.touchcontroller.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }

# Don't warn on optional JVM/desktop classes referenced by libraries
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.w3c.dom.**
-dontwarn org.ietf.jgss.**
