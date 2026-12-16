# Serveurs FTP / SFTP : ces bibliothèques chargent des classes par réflexion
# (fabriques de commandes, fournisseurs de sécurité, registrars SSHD).
-keep class org.apache.ftpserver.** { *; }
-keep class org.apache.mina.** { *; }
-keep class org.apache.sshd.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class org.slf4j.** { *; }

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
-ignorewarnings
