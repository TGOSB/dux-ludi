# ML Kit finds these by name and creates them with their empty constructor.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# ML Kit's native code creates and calls these.
-keep class com.google.mlkit.nl.translate.internal.** { *; }
-keep class com.google.mlkit.nl.languageid.** { *; }
