package be.elbejjati.filezz.app

import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.xmlpull.v1.XmlPullParser

/**
 * Le manifeste tel qu'il est livré, bibliothèques comprises : une autorisation ou un composant ouvert aux autres apps,
 * ajouté par une mise à jour de bibliothèque, fait échouer ce test au lieu de passer inaperçu.
 */
@RunWith(RobolectricTestRunner::class)
class ManifestSecurityTest {

    private val app = RuntimeEnvironment.getApplication()

    @Suppress("DEPRECATION")
    private val pkg = app.packageManager.getPackageInfo(
        app.packageName,
        PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS,
    )

    @Test fun `exactement les autorisations prevues`() {
        val android = setOf(
            "INTERNET", "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "WAKE_LOCK", "FOREGROUND_SERVICE",
            "FOREGROUND_SERVICE_SPECIAL_USE", "POST_NOTIFICATIONS", "MANAGE_EXTERNAL_STORAGE", "QUERY_ALL_PACKAGES", "REQUEST_INSTALL_PACKAGES", "REQUEST_DELETE_PACKAGES",
            // READ / WRITE_EXTERNAL_STORAGE n'y sont pas : limitées à Android 12 et 10 (maxSdkVersion), ce test tourne sur 15.
            // Apportées par les bibliothèques : empreinte du coffre, WorkManager (sauvegarde automatique)
            "USE_BIOMETRIC", "USE_FINGERPRINT", "RECEIVE_BOOT_COMPLETED",
        ).map { "android.permission.$it" }
        val others = setOf("com.android.vending.BILLING", "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        assertEquals((android + others).toSortedSet(), pkg.requestedPermissions!!.toSortedSet())
    }

    @Test fun `seuls l'accueil et le partage sont ouverts aux autres apps`() {
        fun open(list: Array<out ComponentInfo>?, permission: (ComponentInfo) -> String?) =
            list.orEmpty().filter { it.exported && permission(it) == null }.map { it.name }
        val opened = open(pkg.activities) { (it as android.content.pm.ActivityInfo).permission } +
            open(pkg.receivers) { (it as android.content.pm.ActivityInfo).permission } +
            open(pkg.services) { (it as android.content.pm.ServiceInfo).permission } +
            open(pkg.providers) { (it as android.content.pm.ProviderInfo).readPermission }
        // Outils de développement, absents de la release (dépendances debugImplementation).
        val debugOnly = setOf("androidx.compose.ui.tooling.PreviewActivity", "androidx.activity.ComponentActivity")
        assertEquals(setOf(MainActivity::class.java.name, ShareActivity::class.java.name), opened.toSet() - debugOnly)
    }

    @Test fun `rien de prive dans la sauvegarde Google`() {
        // Mots de passe des serveurs enregistrés, clé privée SFTP, appareils appairés, clé du coffre par empreinte.
        fun rules(res: Int): List<Triple<String, String, Map<String, String>>> {
            val x = app.resources.getXml(res)
            val out = ArrayList<Triple<String, String, Map<String, String>>>()
            var section = ""
            while (x.next() != XmlPullParser.END_DOCUMENT) {
                if (x.eventType != XmlPullParser.START_TAG) continue
                if (x.name == "include" || x.name == "exclude") {
                    out += Triple(section, x.name, (0 until x.attributeCount).associate { x.getAttributeName(it) to x.getAttributeValue(it) })
                } else {
                    section = x.name
                }
            }
            return out
        }
        val cloud = rules(R.xml.data_extraction_rules).filter { it.first == "cloud-backup" }
        assertTrue("un fichier est inclus dans la sauvegarde", cloud.none { it.second == "include" })
        val excluded = cloud.filter { it.third["path"] == "." }.map { it.third["domain"] }.toSet()
        assertEquals(setOf("root", "file", "database", "sharedpref", "external"), excluded)
        // Android 11 et moins : seulement d'un téléphone à l'autre.
        val old = rules(R.xml.backup_rules)
        assertTrue(old.isNotEmpty() && old.all { it.second == "include" && it.third["requireFlags"] == "deviceToDeviceTransfer" })
    }

    @Test fun `le manifeste branche bien les regles de sauvegarde`() {
        val xml = java.io.File("src/main/AndroidManifest.xml").readText()
        assertTrue(xml.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(xml.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertFalse(xml.contains("android:testOnly=\"true\""))
        assertFalse("HTTP en clair doit rester décrit dans network_security_config", xml.contains("usesCleartextTraffic"))
    }

    @Test fun `le partage de fichiers n'est accessible qu'avec une autorisation donnee fichier par fichier`() {
        val p = pkg.providers!!.first { it.name == "androidx.core.content.FileProvider" }
        assertFalse(p.exported)
        assertTrue(p.grantUriPermissions)
    }

    @Test fun `Android recent vise, version minimale tenue`() {
        assertTrue(app.applicationInfo.targetSdkVersion >= 36)
        assertEquals(26, app.applicationInfo.minSdkVersion)
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_TEST_ONLY)
    }
}
