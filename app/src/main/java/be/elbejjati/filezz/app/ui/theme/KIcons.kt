package be.elbejjati.filezz.app.ui.theme

import be.elbejjati.filezz.app.util.tr

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icônes au trait (grille 24), identiques à celles du canvas Claude Design. */
object KIcons {
    /** Icônes de direction : retournées en arabe (lecture de droite à gauche). */
    private val mirrored = setOf("back", "chevron", "arrow-left", "arrow-right")

    private fun stroke(name: String, width: Float = 1.8f, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = name in mirrored).apply {
            paths.forEach { d ->
                addPath(
                    pathData = addPathNodes(d),
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun filled(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { d -> addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black)) }
        }.build()

    const val FOLDER_PATH = "M3 7.5A2.5 2.5 0 0 1 5.5 5h3.6a2 2 0 0 1 1.6.8l1 1.4a2 2 0 0 0 1.6.8h5.2A2.5 2.5 0 0 1 21 10.5v6a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16.5z"
    private const val FILE_PATH = "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"

    val Folder by lazy { stroke("folder", 1.8f, FOLDER_PATH) }
    val FolderFilled by lazy { filled("folderFilled", FOLDER_PATH) }
    val FolderRing by lazy { stroke("folderRing", 1.2f, FOLDER_PATH) }
    val FolderPlus by lazy { stroke("folderPlus", 1.8f, FOLDER_PATH, "M12 11v5M9.5 13.5h5") }
    val GlyphArrows by lazy { stroke("glyphArrows", 1.6f, "M9.5 16.6v-5.2M7.7 13.1l1.8-1.8 1.8 1.8M14.5 11.4v5.2M12.7 14.9l1.8 1.8 1.8-1.8") }
    val File by lazy { stroke("file", 1.8f, FILE_PATH, "M14 3v5h5") }
    val Doc by lazy { stroke("doc", 1.8f, FILE_PATH, "M14 3v5h5", "M9 13h6M9 17h6M9 9h2") }
    val Image by lazy { stroke("image", 1.8f, "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M9 10.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3z", "M20 15l-4.5-4.5L6 20") }
    val Video by lazy { stroke("video", 1.8f, "M4 6.5A1.5 1.5 0 0 1 5.5 5h9A1.5 1.5 0 0 1 16 6.5v11a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 4 17.5z", "M16 10l4.2-2.4a.5.5 0 0 1 .8.4v8a.5.5 0 0 1-.8.4L16 14") }
    val Music by lazy { stroke("music", 1.8f, "M9 18V6l11-2v12", "M6 21a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M17 19a3 3 0 1 0 0-6 3 3 0 0 0 0 6z") }
    val Apk by lazy { stroke("apk", 1.8f, "M12 3l8 4.5v9L12 21l-8-4.5v-9z", "M4 7.5l8 4.5 8-4.5", "M12 12v9") }
    val Archive by lazy { stroke("archive", 1.8f, "M4 8h16v11a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z", "M3 4h18v4H3z", "M10 12h4") }
    val Download by lazy { stroke("download", 1.8f, "M12 4v11", "M7 10l5 5 5-5", "M5 20h14") }
    val Upload by lazy { stroke("upload", 1.8f, "M12 20V9", "M7 14l5-5 5 5", "M5 4h14") }
    val Home by lazy { stroke("home", 1.8f, "M4 10.5L12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-6h-5v6H5a1 1 0 0 1-1-1z") }
    val Wifi by lazy { stroke("wifi", 1.8f, "M2.5 9a14 14 0 0 1 19 0", "M5.5 12.5a9.5 9.5 0 0 1 13 0", "M8.5 16a5 5 0 0 1 7 0", "M12 19.5h.01") }
    val Search by lazy { stroke("search", 1.8f, "M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14z", "M20 20l-4-4") }
    val Settings by lazy { stroke("settings", 1.8f, "M4 7h10M18 7h2M4 17h4M12 17h8", "M16 9a2 2 0 1 0 0-4 2 2 0 0 0 0 4z", "M10 19a2 2 0 1 0 0-4 2 2 0 0 0 0 4z") }
    val More by lazy { stroke("more", 2.6f, "M12 5h.01M12 12h.01M12 19h.01") }
    val Plus by lazy { stroke("plus", 2.2f, "M12 5v14M5 12h14") }
    val Close by lazy { stroke("close", 1.8f, "M6 6l12 12M18 6L6 18") }
    val Check by lazy { stroke("check", 2.4f, "M5 12.5l4.5 4.5L19 7") }
    val Back by lazy { stroke("back", 1.8f, "M19 12H5", "M11 6l-6 6 6 6") }
    val Chevron by lazy { stroke("chevron", 1.8f, "M9 6l6 6-6 6") }
    val ChevronDown by lazy { stroke("chevronDown", 1.8f, "M6 9l6 6 6-6") }
    val Copy by lazy { stroke("copy", 1.8f, "M9 9h10a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V10a1 1 0 0 1 1-1z", "M5 15H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v1") }
    val Cut by lazy { stroke("cut", 1.8f, "M6 9a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M6 21a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M20 4L8.1 15.9", "M14.5 14.5L20 20", "M8.1 8.1L12 12") }
    val Paste by lazy { stroke("paste", 1.8f, "M9 3h6v4H9z", "M15 5h2a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h2") }
    val Trash by lazy { stroke("trash", 1.8f, "M4 7h16", "M10 11v6M14 11v6", "M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12", "M9 7V4h6v3") }
    val Share by lazy { stroke("share", 1.8f, "M18 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M6 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M18 22a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M8.6 13.5l6.8 4M15.4 6.5l-6.8 4") }
    val Edit by lazy { stroke("edit", 1.8f, "M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16z", "M13.5 6.5l4 4") }
    val Info by lazy { stroke("info", 1.8f, "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M12 11v5M12 8h.01") }
    val Grid by lazy { stroke("grid", 1.8f, "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z") }
    val List by lazy { stroke("list", 1.8f, "M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01") }
    val Sort by lazy { stroke("sort", 1.8f, "M7 4v16", "M3 16l4 4 4-4", "M14 6h7M14 11h5M14 16h3") }
    val Phone by lazy { stroke("phone", 1.8f, "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M11 18h2") }
    val Sd by lazy { stroke("sd", 1.8f, "M8 3h8l3 3v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6a3 3 0 0 1 3-3z", "M9 7v3M12 7v3M15 7v3") }
    val Laptop by lazy { stroke("laptop", 1.8f, "M4 5h16a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z", "M8 21h8M12 17v4") }
    val Unlock by lazy { stroke("unlock", 1.8f, "M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z", "M8 11V8a4 4 0 0 1 7.5-2") }
    val Fingerprint by lazy {
        stroke(
            "fingerprint", 1.8f,
            "M7 20c1-2 1.5-4.5 1.5-8a3.5 3.5 0 0 1 7 0c0 2-.2 4-.7 6", "M4.5 16c.6-1.5 1-3 1-4a6.5 6.5 0 0 1 13 0c0 1-.1 2-.3 3",
            "M12 12c0 4-.8 7-2 9", "M3 9a9.5 9.5 0 0 1 18 0",
        )
    }
    val Backup by lazy { stroke("backup", 1.8f, "M4 12a8 8 0 1 0 2.4-5.7", "M4 4v4h4", "M12 16V9", "M9 12l3-3 3 3") }
    val Lock by lazy { stroke("lock", 1.8f, "M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z", "M8 11V8a4 4 0 0 1 8 0v3") }
    val Eye by lazy { stroke("eye", 1.8f, "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z") }
    val EyeOff by lazy { stroke("eyeOff", 1.8f, "M3 3l18 18", "M10.6 6.1A9.7 9.7 0 0 1 12 6c6.5 0 10 6 10 6a17 17 0 0 1-3 3.6M6.6 6.6C3.7 8.4 2 12 2 12s3.5 6 10 6a9.6 9.6 0 0 0 5.4-1.6", "M9.9 9.9a3 3 0 0 0 4.2 4.2") }
    val Power by lazy { stroke("power", 1.8f, "M12 3v9", "M6.3 6.3a8 8 0 1 0 11.4 0") }
    val Shield by lazy { stroke("shield", 1.8f, "M12 3l8 3v6c0 4.5-3.4 8-8 9-4.6-1-8-4.5-8-9V6z", "M9 12l2 2 4-4") }
    val Server by lazy { stroke("server", 1.8f, "M4 4h16a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M4 14h16a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z", "M7 7h.01M7 17h.01") }
    val SelectAll by lazy { stroke("selectAll", 1.8f, "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M8 12l3 3 5-6") }
    val External by lazy { stroke("external", 1.8f, "M14 4h6v6", "M20 4l-9 9", "M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5") }
    val Refresh by lazy { stroke("refresh", 1.8f, "M20 11a8 8 0 0 0-14.5-4.5L4 8", "M4 4v4h4", "M4 13a8 8 0 0 0 14.5 4.5L20 16", "M20 20v-4h-4") }
    val Extract by lazy { stroke("extract", 1.8f, "M12 3v11", "M7 9l5 5 5-5", "M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4") }
    val Network by lazy { stroke("network", 1.8f, "M4 4h16a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M12 14v4", "M5 20h14", "M12 18v2") }
    val Pie by lazy { stroke("pie", 1.8f, "M12 3a9 9 0 1 0 9 9h-9z", "M15 3.3A9 9 0 0 1 20.7 9H15z") }
    val Layers by lazy { stroke("layers", 1.8f, "M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5") }
    val Heart by lazy { stroke("heart", 1.8f, "M12 20s-7.5-4.6-7.5-10.2A4.3 4.3 0 0 1 12 7.1a4.3 4.3 0 0 1 7.5 2.7C19.5 15.4 12 20 12 20z") }
    val Coffee by lazy { stroke("coffee", 1.8f, "M5 10h11v4.5a4.5 4.5 0 0 1-4.5 4.5h-2A4.5 4.5 0 0 1 5 14.5z", "M16 11.5h1.2a2.3 2.3 0 0 1 0 4.6H16", "M9 4.5v2.5M12.5 4.5v2.5") }
    val Bowl by lazy { stroke("bowl", 1.8f, "M4 11h16a8 8 0 0 1-16 0z", "M9 20.5h6", "M9.5 4.5c-.9.9.9 2.1 0 3.5M14.5 4.5c-.9.9.9 2.1 0 3.5") }
    val Sparkle by lazy { stroke("sparkle", 1.8f, "M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z", "M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z") }
    val Clock by lazy { stroke("clock", 1.8f, "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M12 7v5l3 2") }

    // Phase 3, lot 1
    val Pin by lazy { stroke("pin", 1.8f, "M9 4h6l-1 6 4 3v2H6v-2l4-3z", "M12 15v6") }
    val Restore by lazy { stroke("restore", 1.8f, "M4 12a8 8 0 1 0 2.3-5.6L4 8.7", "M4 4v4.7h4.7", "M12 8v4l3 2") }
    val Play by lazy { filled("play", "M8 5.5v13a1 1 0 0 0 1.5.9l10.4-6.5a1 1 0 0 0 0-1.8L9.5 4.6A1 1 0 0 0 8 5.5z") }
    val Pause by lazy { filled("pause", "M7.5 5h3v14h-3zM13.5 5h3v14h-3z") }
    val Back10 by lazy { stroke("back10", 1.8f, "M11 5L7 9l4 4", "M7 9h7a6 6 0 1 1-6 6") }
    val Fwd10 by lazy { stroke("fwd10", 1.8f, "M13 5l4 4-4 4", "M17 9h-7a6 6 0 1 0 6 6") }
    val ZoomIn by lazy { stroke("zoomIn", 1.8f, "M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14z", "M20 20l-4-4", "M11 8v6M8 11h6") }
    val ZoomOut by lazy { stroke("zoomOut", 1.8f, "M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14z", "M20 20l-4-4", "M8 11h6") }
    val Slides by lazy { stroke("slides", 1.8f, "M4 5h16v11H4z", "M10 9v4l3-2z", "M8 20h8") }
    val Undo by lazy { stroke("undo", 1.8f, "M9 7L5 11l4 4", "M5 11h9a5 5 0 0 1 0 10h-2") }
    val Redo by lazy { stroke("redo", 1.8f, "M15 7l4 4-4 4", "M19 11h-9a5 5 0 0 0 0 10h2") }
    val Wrap by lazy { stroke("wrap", 1.8f, "M4 6h16", "M4 12h13a3 3 0 0 1 0 6h-4", "M15 16l-2 2 2 2", "M4 18h5") }
    val Rename by lazy { stroke("rename", 1.8f, "M4 7h9M4 12h6M4 17h9", "M15 19l5-5-2-2-5 5v2z") }
    val Apps by lazy { stroke("apps", 1.8f, "M5 4h5v5H5zM14 4h5v5h-5zM5 14h5v5H5zM14 14h5v5h-5z") }
    val Uninstall by lazy { stroke("uninstall", 1.8f, "M4 7h16", "M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12", "M10 11l4 4M14 11l-4 4") }
    val Speed by lazy { stroke("speed", 1.8f, "M12 20a8 8 0 1 1 8-8", "M12 12l4-3") }

    // Lot 2
    val Globe by lazy { stroke("globe", 1.8f, "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M3 12h18", "M12 3c2.5 2.6 3.8 5.6 3.8 9s-1.3 6.4-3.8 9c-2.5-2.6-3.8-5.6-3.8-9S9.5 5.6 12 3z") }
    val Cloud by lazy { stroke("cloud", 1.8f, "M7 18a4.5 4.5 0 0 1-.6-8.96A6 6 0 0 1 18 9.5a4 4 0 0 1-.5 8.5z") }
    val Key by lazy { stroke("key", 1.8f, "M14.5 9.5a4.5 4.5 0 1 1-9 0 4.5 4.5 0 0 1 9 0z", "M13.2 12.8L20 19.6", "M17 16.6l2-2", "M18.8 18.4l1.6-1.6") }
    val Split by lazy { stroke("split", 1.8f, "M4 5h16v14H4z", "M12 5v14") }
    val Usb by lazy { stroke("usb", 1.8f, "M12 3v13", "M9 6l3-3 3 3", "M8 11v2l4 3 4-3v-3", "M12 16a2 2 0 1 0 0 4 2 2 0 0 0 0-4z") }

    // Lot 3 : Filezz Link
    val Tv by lazy { stroke("tv", 1.8f, "M3 5h18v12H3z", "M8 21h8", "M12 17v4") }
    val Send by lazy { stroke("send", 1.8f, "M4 12l16-8-6 16-2.5-6.5z", "M11.5 13.5L20 4") }
    val Link by lazy { stroke("link", 1.8f, "M10 14a4 4 0 0 0 5.66 0l3-3a4 4 0 0 0-5.66-5.66l-1 1", "M14 10a4 4 0 0 0-5.66 0l-3 3a4 4 0 0 0 5.66 5.66l1-1") }
    val Remote by lazy { stroke("remote", 1.8f, "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M12 10a2 2 0 1 0 0-4 2 2 0 0 0 0 4z", "M10 14h.01M14 14h.01M10 17h.01M14 17h.01") }
    val ArrowUp by lazy { stroke("arrow-up", 2f, "M12 19V5", "M6 11l6-6 6 6") }
    val ArrowDown by lazy { stroke("arrow-down", 2f, "M12 5v14", "M6 13l6 6 6-6") }
    val ArrowLeft by lazy { stroke("arrow-left", 2f, "M19 12H5", "M11 6l-6 6 6 6") }
    val ArrowRight by lazy { stroke("arrow-right", 2f, "M5 12h14", "M13 6l6 6-6 6") }
}
