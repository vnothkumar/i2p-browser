# Keep GeckoView classes and native JNI hooks intact
-keep class org.mozilla.geckoview.** { *; }
-dontwarn org.mozilla.geckoview.**

-keep class org.mozilla.gecko.** { *; }
-dontwarn org.mozilla.gecko.**

# GeckoView bundles SnakeYAML to parse geckoview-config.yaml; ignore desktop java.beans references
-dontwarn java.beans.**
-keep class org.yaml.snakeyaml.** { *; }
-dontwarn org.yaml.snakeyaml.**
