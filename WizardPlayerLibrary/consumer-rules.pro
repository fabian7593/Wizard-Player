# Rules the app gets together with Wizard Player (they apply when it shrinks with R8).

# LibVLC's native code calls back into its Java classes by name, and its AAR ships no rules:
# without these, a minified app crashes as soon as it plays a video.
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**