-keep class org.mozilla.geckoview.** { *; }
-keep class org.mozilla.gecko.** { *; }
-dontwarn org.mozilla.geckoview.**
-dontwarn org.mozilla.gecko.**
-keepclassmembers class * extends androidx.fragment.app.Fragment {
    public <init>();
}
