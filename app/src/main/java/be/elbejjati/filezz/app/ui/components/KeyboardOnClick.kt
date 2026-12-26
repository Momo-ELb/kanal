package be.elbejjati.filezz.app.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import be.elbejjati.filezz.app.util.Device

/**
 * Sur TV, un champ qui reçoit le focus ne doit pas ouvrir le clavier : on ne fait souvent que passer dessus avec la
 * télécommande. Il s'ouvre avec la touche OK (ou un clic de souris, ou TalkBack) et se referme en quittant le champ.
 *
 * Les champs `value` / `onValueChange` de Compose ignorent `KeyboardOptions.showKeyboardOnFocus` : le champ reste donc en
 * lecture seule tant qu'on n'a pas cliqué. À brancher sur chaque champ de texte ([readOnly], [interactionSource],
 * [modifier] en premier) ; `TvFieldsTest` le vérifie. Sur téléphone et tablette, rien ne change.
 */
@Stable
class KeyboardOnClick internal constructor(
    val readOnly: Boolean,
    val interactionSource: MutableInteractionSource?,
    val modifier: Modifier,
)

private val onFocus = KeyboardOnClick(readOnly = false, interactionSource = null, modifier = Modifier)

@Composable
fun rememberKeyboardOnClick(): KeyboardOnClick {
    val context = LocalContext.current
    val tv = remember(context) { Device.isTv(context) }
    if (!tv) return onFocus

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember(focusManager, keyboard) { TvField(focusManager, keyboard) }
    LaunchedEffect(field) {
        field.interactionSource.interactions.collect { if (it is PressInteraction.Release) field.edit() }
    }
    return KeyboardOnClick(readOnly = !field.editing, interactionSource = field.interactionSource, modifier = field.modifier)
}

private class TvField(private val focusManager: FocusManager, private val keyboard: SoftwareKeyboardController?) {
    var editing by mutableStateOf(false)
        private set
    val interactionSource = MutableInteractionSource()
    private val requester = FocusRequester()
    private var focused = false
    private var okDown = false

    fun edit() {
        editing = true
        keyboard?.show() // déjà en saisie, clavier refermé avec Retour : on le rouvre
    }

    val modifier: Modifier = Modifier
        .focusRequester(requester)
        .onFocusChanged {
            focused = it.isFocused
            if (!focused) {
                editing = false
                okDown = false
            }
        }
        .onPreviewKeyEvent { onKey(it.nativeKeyEvent) }
        .semantics {
            onClick {
                requester.requestFocus()
                edit()
                true
            }
        }

    private fun onKey(e: KeyEvent): Boolean {
        if (!focused) return false // le focus est sur un bouton du champ (« Afficher le mot de passe »)
        return when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER -> ok(e)
            // Clavier physique : Entrée ouvre la saisie, puis redevient une touche normale.
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> !editing && ok(e)
            // Compose ne le fait que pour une vraie télécommande, pas pour celle de Filezz sur le téléphone.
            KeyEvent.KEYCODE_DPAD_UP -> move(e, FocusDirection.Up)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(e, FocusDirection.Down)
            KeyEvent.KEYCODE_DPAD_LEFT -> move(e, FocusDirection.Left)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(e, FocusDirection.Right)
            else -> false
        }
    }

    /** Au relâchement, et seulement si l'appui a commencé ici : sinon le « Suivant » du clavier rouvrirait le champ d'après. */
    private fun ok(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) {
            okDown = true
        } else if (e.action == KeyEvent.ACTION_UP && okDown) {
            okDown = false
            edit()
        }
        return true
    }

    /** En saisie, les flèches restent au champ (elles viennent du clavier à l'écran : déplacer le curseur). */
    private fun move(e: KeyEvent, direction: FocusDirection): Boolean =
        !editing && e.action == KeyEvent.ACTION_DOWN && focusManager.moveFocus(direction)
}
