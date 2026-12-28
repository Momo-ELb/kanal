package be.elbejjati.filezz.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.ui.apps.AppsScreen
import be.elbejjati.filezz.app.ui.backup.BackupScreen
import be.elbejjati.filezz.app.ui.home.HomeScreen
import be.elbejjati.filezz.app.ui.home.HomeViewModel
import be.elbejjati.filezz.app.ui.link.PairAskDialog
import be.elbejjati.filezz.app.ui.link.PairScreen
import be.elbejjati.filezz.app.ui.network.NetworkScreen
import be.elbejjati.filezz.app.ui.support.SupportScreen
import be.elbejjati.filezz.app.ui.theme.DarkK
import be.elbejjati.filezz.app.ui.theme.FilezzTheme
import be.elbejjati.filezz.app.ui.theme.KColors
import be.elbejjati.filezz.app.ui.theme.LightK
import be.elbejjati.filezz.app.ui.transfer.TransferScreen
import be.elbejjati.filezz.app.ui.transfer.TransferSettingsScreen
import be.elbejjati.filezz.app.ui.trash.TrashScreen
import be.elbejjati.filezz.app.ui.vault.VaultScreen
import be.elbejjati.filezz.app.util.I18n
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Contrastes des deux thèmes, selon WCAG 2.1 AA : 4,5 pour un texte, 3 pour une icône. */
class ContrastTest {

    private fun ratio(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun check(k: KColors, theme: String) {
        val texts = mapOf(
            "ink/bg" to (k.ink to k.bg), "ink/surface" to (k.ink to k.surface), "ink/surface2" to (k.ink to k.surface2),
            "ink2/bg" to (k.ink2 to k.bg), "ink2/surface" to (k.ink2 to k.surface), "ink2/surface2" to (k.ink2 to k.surface2),
            "ink3/bg" to (k.ink3 to k.bg), "ink3/surface" to (k.ink3 to k.surface), "ink3/surface2" to (k.ink3 to k.surface2),
            "onAccent/accent" to (k.onAccent to k.accent), "accentInk/accentSoft" to (k.accentInk to k.accentSoft),
            "accentInk/bg" to (k.accentInk to k.bg), "accentInk/surface" to (k.accentInk to k.surface),
            "okInk/okSoft" to (k.okInk to k.okSoft), "dangerInk/dangerSoft" to (k.dangerInk to k.dangerSoft),
            "dangerInk/bg" to (k.dangerInk to k.bg), "dangerInk/surface" to (k.dangerInk to k.surface),
            "onBar/bar" to (k.onBar to k.bar), "onBar2/bar" to (k.onBar2 to k.bar),
        )
        val icons = mapOf("accent/bg" to (k.accent to k.bg), "accent/surface" to (k.accent to k.surface), "sky" to (k.sky.second to k.sky.first)) +
            k.cats.map { (kind, c) -> kind.name to (c.second to c.first) }
        val weak = texts.filter { (_, c) -> ratio(c.first, c.second) < 4.5f } + icons.filter { (_, c) -> ratio(c.first, c.second) < 3f }
        assertTrue("$theme, trop peu lisible : ${weak.mapValues { (_, c) -> "%.2f".format(ratio(c.first, c.second)) }}", weak.isEmpty())
    }

    @Test fun `theme clair`() = check(LightK, "clair")
    @Test fun `theme sombre`() = check(DarkK, "sombre")
}

/**
 * Chaque écran affiché pour de vrai (Robolectric) en français, en arabe (de droite à gauche), et avec le texte du
 * téléphone au double : utilisable au doigt, au lecteur d'écran, et entièrement traduit.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ScreensUxTest(private val screen: String, private val variant: String) {

    companion object {
        private val screens: Map<String, @Composable () -> Unit> = linkedMapOf(
            "accueil" to {
                HomeScreen(
                    HomeViewModel(RuntimeEnvironment.getApplication()), showHidden = false, foldersFirst = true, onShowHidden = {}, onFoldersFirst = {},
                    onOpenDir = {}, onOpenCategory = {}, onSearch = {}, onTool = {},
                )
            },
            "transfert" to { TransferScreen(onOpenSettings = {}) },
            "réglages du serveur" to { TransferSettingsScreen(onBack = {}) },
            "connexions" to { NetworkScreen(onBack = {}, onOpenServer = {}) },
            "corbeille" to { TrashScreen(onBack = {}) },
            "apps" to { AppsScreen(onBack = {}) },
            "coffre" to { VaultScreen(pending = emptyList(), onPendingTaken = {}, onBack = {}, onView = {}) },
            "sauvegarde" to { BackupScreen(addPath = null, onPathTaken = {}, onBack = {}, onChooseFolder = {}) },
            "soutenir" to { SupportScreen(onBack = {}) },
            "appairage" to { PairScreen(onBack = {}) },
            "demande d'appairage" to {
                remember { LinkHub.asks.ask("tel-1", "Pixel", "phone", visible = true) }
                PairAskDialog()
            },
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}, {1}")
        fun params() = screens.keys.flatMap { s -> listOf("français", "arabe", "grand texte").map { arrayOf(s, it) } }
    }

    @get:Rule val rule = createComposeRule()

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        LinkHub.init(app)
        Prefs(app).saveRemote(RemoteConn(type = ConnType.SFTP, label = "Serveur du bureau", host = "192.168.1.9"))
        I18n.set(if (variant == "arabe") "ar" else "fr")
    }

    @After fun tearDown() = I18n.set("fr")

    private fun nodes(match: (SemanticsNode) -> Boolean) =
        rule.onAllNodes(SemanticsMatcher("") { match(it) }).fetchSemanticsNodes(atLeastOneRootRequired = true)

    private fun SemanticsNode.words(): List<String> =
        (config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text)).filter { it.isNotBlank() }

    @Test fun `utilisable au doigt et au lecteur d'ecran`() {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides if (variant == "arabe") LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(d.density, if (variant == "grand texte") 2f else 1f),
            ) { FilezzTheme { screens.getValue(screen)() } }
        }
        rule.mainClock.advanceTimeBy(1_000)
        val clickable = nodes { it.config.contains(SemanticsActions.OnClick) }
        assertTrue("aucun bouton à l'écran", clickable.isNotEmpty())
        val problems = ArrayList<String>()

        for (n in clickable) {
            val name = n.words().joinToString(" · ").ifEmpty { "sans nom (${n.boundsInRoot})" }
            if (n.words().isEmpty()) problems += "le lecteur d'écran ne sait pas nommer : $name"
            // Zone tactile : 48 dp (recommandation Android). Un élément coupé par le bord de l'écran n'est pas jugé.
            val min = with(rule.density) { 48f * density } - 1
            val b = n.touchBoundsInRoot
            val whole = n.size.width <= b.width + 1 && n.size.height <= b.height + 1
            if (whole && (b.width < min || b.height < min)) {
                problems += "zone tactile trop petite : $name (${(b.width / rule.density.density).toInt()} × ${(b.height / rule.density.density).toInt()} dp)"
            }
            val role = n.config.getOrNull(SemanticsProperties.Role)
            if (role in setOf(Role.Switch, Role.Checkbox) && !n.config.contains(SemanticsProperties.ToggleableState)) {
                problems += "état activé ou non jamais annoncé : $name"
            }
            if (role == Role.RadioButton && !n.config.contains(SemanticsProperties.Selected)) problems += "choix actuel jamais annoncé : $name"
        }
        if (variant == "arabe") {
            val french = I18n.table("ar").filter { (src, t) -> src != t && src.length > 3 }.keys
            nodes { true }.flatMap { it.words() }.filter { it in french }.forEach { problems += "resté en français : « $it »" }
        }
        assertTrue("Écran « $screen », $variant :\n" + problems.distinct().joinToString("\n"), problems.isEmpty())
    }
}
