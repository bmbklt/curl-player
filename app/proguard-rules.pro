# AppCompat instantiates this class by its name in the theme.
-keep class app.mpvnova.player.OutlinedAppCompatViewInflater {
    public <init>();
}

# RecyclerView instantiates this LayoutManager by name from XML layouts.
-keep class app.mpvnova.player.TvWeightedLinearLayoutManager {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

# Native callbacks are reached through JNI rather than Java references.
-keep class app.mpvnova.player.MPVLib {
    *;
}

# smbj (SMB2/SMB3 client), sshj (SFTP client), commons-net (FTP/FTPS), + BouncyCastle crypto.
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-keep class net.schmizz.** { *; }
-dontwarn net.schmizz.**
-keep class net.i2p.crypto.eddsa.** { *; }
-dontwarn net.i2p.crypto.eddsa.**
-keep class org.apache.commons.net.** { *; }
-dontwarn org.apache.commons.net.**
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler *;
}
-dontwarn net.engio.mbassy.**
-dontwarn javax.el.**
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.jce.** { *; }
-keep class org.bouncycastle.jcajce.** { *; }
-keep class org.bouncycastle.util.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn org.ietf.jgss.**
-dontwarn com.jcraft.jzlib.**

# ML Kit (Lingo's offline translation) creates its registrars by class name with their empty
# constructor. The library's own rule keeps only the classes, and R8 full mode then drops the
# constructors: MlKitContext finds no components and the first offline lookup crashes.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}

# NewPipe Extractor (Lingo's YouTube search): its own rules, from NewPipe.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
