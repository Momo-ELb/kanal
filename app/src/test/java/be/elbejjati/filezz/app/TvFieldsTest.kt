package be.elbejjati.filezz.app

import android.content.pm.PackageManager
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import be.elbejjati.filezz.app.ui.components.WholePixels
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/** Champs de texte sur TV : le focus seul n'ouvre pas la saisie (donc pas le clavier), OK ou un clic l'ouvre. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class TvFieldsTest {

    @get:Rule val rule = createComposeRule()

    private val typing = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)
    private val notTyping = SemanticsMatcher.keyNotDefined(SemanticsActions.SetText)

    private fun show(tv: Boolean) {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, tv)
        rule.setContent { Column { Field("haut"); Field("bas") } }
    }

    @Composable
    private fun Field(tag: String) {
        var value by remember { mutableStateOf("") }
        val kb = rememberKeyboardOnClick()
        OutlinedTextField(
            value, { value = it }, singleLine = true,
            readOnly = kb.readOnly, interactionSource = kb.interactionSource, modifier = kb.modifier.testTag(tag),
        )
    }

    private fun field(tag: String) = rule.onNodeWithTag(tag)

    @Test fun `TV, passer sur un champ n'ouvre pas la saisie, OK l'ouvre, partir la referme`() {
        show(tv = true)
        field("haut").requestFocus().assertIsFocused().assert(notTyping)
        field("haut").performKeyInput { pressKey(Key.DirectionCenter) }
        field("haut").assertIsFocused().assert(typing)
        field("bas").requestFocus().assertIsFocused().assert(notTyping)
        field("haut").assert(notTyping)
    }

    @Test fun `TV, les fleches passent d'un champ a l'autre sans ouvrir la saisie`() {
        show(tv = true)
        field("haut").requestFocus()
        field("haut").performKeyInput { pressKey(Key.DirectionDown) }
        field("bas").assertIsFocused().assert(notTyping)
        field("bas").performKeyInput { pressKey(Key.DirectionUp) }
        field("haut").assertIsFocused().assert(notTyping)
    }

    @Test fun `TV, souris et lecteur d'ecran ouvrent aussi la saisie`() {
        show(tv = true)
        field("haut").performTouchInput { click() }
        field("haut").assertIsFocused().assert(typing)
        field("bas").performSemanticsAction(SemanticsActions.OnClick)
        field("bas").assertIsFocused().assert(typing)
    }

    @Test fun `telephone, rien ne change`() {
        show(tv = false)
        field("haut").assert(typing)
        field("haut").requestFocus().assertIsFocused().assert(typing)
    }

    @Test fun `TV, le defilement vise un pixel entier et s'arrete`() {
        val third = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - 0.3f * containerSize
        }
        val spec = WholePixels(third)
        assertEquals(76f, spec.calculateScrollDistance(400f, 64f, 1_081f), 0f) // 75,7
        assertEquals(0f, spec.calculateScrollDistance(324f, 64f, 1_081f), 0f) // il restait 0,3 px à poursuivre
    }

    @Test fun `tous les champs de l'app suivent cette regle`() {
        val root = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val call = Regex("""(?<![\w.])(?:Outlined|Basic)?(?:Secure)?TextField\(""")
        var count = 0
        val forgotten = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            val text = f.readText()
            call.findAll(text).mapNotNull { m ->
                count++
                // Arguments de l'appel : jusqu'à la parenthèse qui le referme.
                var depth = 1
                var i = m.range.last + 1
                while (depth > 0) { if (text[i] == '(') depth++ else if (text[i] == ')') depth--; i++ }
                val args = text.substring(m.range.last, i)
                if (Regex("""readOnly = \w+\.readOnly""").containsMatchIn(args) && Regex("""\w+\.modifier""").containsMatchIn(args)) null
                else "${f.name}:${text.substring(0, m.range.first).count { it == '\n' } + 1}"
            }
        }.toList()
        assertTrue("trop peu de champs trouvés : $count", count >= 15)
        assertEquals("champs sans rememberKeyboardOnClick()", emptyList<String>(), forgotten)
    }
}
