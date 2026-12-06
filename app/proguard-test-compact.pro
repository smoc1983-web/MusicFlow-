# Intentionally conservative, temporary TEST size experiment. No app logic/JNI renaming,
# inlining or member removal outside the static Compose icon library.
-dontobfuscate
-dontoptimize
-keepattributes *
-keep class !androidx.compose.material.icons.**,** { *; }
# Instrumentation tests may access public Icon defaults independently of app code.
-keep class androidx.compose.material.icons.Icons** { *; }
