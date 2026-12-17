# Serveurs FTP / SFTP : ces bibliothèques chargent des classes par réflexion
# (fabriques de commandes, fournisseurs de sécurité, registrars SSHD).
-keep class org.apache.ftpserver.** { *; }
-keep class org.apache.mina.** { *; }
-keep class org.apache.sshd.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class org.slf4j.** { *; }
-keep class net.lingala.zip4j.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-keep class com.github.junrar.** { *; }
-keep class jcifs.** { *; }

# Dépendances optionnelles référencées mais absentes sur Android.
-dontwarn org.apache.ftpserver.**
-dontwarn org.apache.mina.**
-dontwarn org.apache.sshd.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn org.springframework.**
-dontwarn net.i2p.crypto.**
-dontwarn org.apache.tomcat.jni.**
-dontwarn javax.management.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**
-dontwarn org.apache.log4j.**
-dontwarn org.osgi.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-dontwarn org.apache.commons.lang3.**
-dontwarn org.objectweb.asm.**
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn jcifs.**
-dontwarn javax.servlet.**
-ignorewarnings

# Lot 2 : client FTP (parseurs de listes chargés par nom de classe)
-keep class org.apache.commons.net.** { *; }
-dontwarn org.apache.commons.net.**
-dontwarn com.google.zxing.**

# Lot 4 : Quick Share (protobuf « lite » lit les champs générés par réflexion)
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class be.elbejjati.filezz.app.quickshare.proto.** { *; }
