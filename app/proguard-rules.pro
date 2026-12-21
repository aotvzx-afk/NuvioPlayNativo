# Nuvio Play nativo

# Pontes JavaScript da casca: metodos chamados pelo site.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.nuvio.play.SiteActivity$* { *; }
