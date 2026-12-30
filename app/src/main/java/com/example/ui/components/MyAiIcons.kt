package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Shared 24-unit outline artwork. Compose supplies the tint and accessibility label. */
internal object MyAiIcons {
    private fun outline(name: String, data: String, filled: Boolean = false) = lazy {
        val ink = SolidColor(Color.Black)
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = PathParser().parsePathString(data).toNodes(),
                fill = if (filled) ink else null,
                stroke = ink,
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ).build()
    }

    val NewChat by outline("NewChat", "M9 3H6.5Q3 3 3 6.5V17.5Q3 21 6.5 21H17.5Q21 21 21 17.5V15 M9 14.9L9.65 11.55Q9.75 11 10.15 10.6L17.1 3.65C19.45 1.3 22.7 4.55 20.35 6.9L13.4 13.85Q13 14.25 12.45 14.35L9.35 15Q8.9 15.1 9 14.9Z")
    val Library by outline("Library", "M3.6 3.25H6.2Q7.9 3.25 7.9 5V19Q7.9 20.75 6.2 20.75H3.6Q2 20.75 2 19V5Q2 3.25 3.6 3.25Z M7.9 5Q7.9 3.25 9.6 3.25H12Q13.7 3.25 13.7 5V19Q13.7 20.75 12 20.75H9.6Q7.9 20.75 7.9 19 M15.1 3.85L17.5 3.4Q19 3.1 19.3 4.7L22 18.4Q22.3 20 20.7 20.3L18.3 20.75Q16.7 21.05 16.4 19.45L13.75 5.75Q13.45 4.15 15.1 3.85Z")
    val Chat by outline("Chat", "M9 19L5.5 21Q4 21.8 4.4 20L5 16.9C3.5 15.5 2.8 13.8 2.8 11.5C2.8 6.5 6.5 3 12 3S21.2 6.5 21.2 11.5S17.5 19.8 12 19.8Q10.4 19.8 9 19Z")
    val Menu by outline("Menu", "M3.5 5.5H20.5M3.5 12H20.5M3.5 18.5H15")
    val Close by outline("Close", "M5.5 5.5L18.5 18.5M18.5 5.5L5.5 18.5")
    val ExpandMore by outline("ExpandMore", "M5.5 9L12 15.5L18.5 9")
    val Search by outline("Search", "M17.6 10.5A7.1 7.1 0 1 1 3.4 10.5A7.1 7.1 0 1 1 17.6 10.5Z M15.6 15.6L21 21")
    val History by outline("History", "M3 10A9 9 0 1 1 3.8 16 M3 4.6V10H8.4 M12 7.2V12L15.5 14.3")
    val Settings by outline("Settings", "M10 3Q10.2 2 11.2 2H12.8Q13.8 2 14 3L14.5 4.4L17 5.8L18.5 5.5Q19.5 5.2 20 6.1L21 7.9Q21.5 8.8 20.8 9.5L19.7 10.6V13.4L20.8 14.5Q21.5 15.2 21 16.1L20 17.9Q19.5 18.8 18.5 18.5L17 18.2L14.5 19.6L14 21Q13.8 22 12.8 22H11.2Q10.2 22 10 21L9.5 19.6L7 18.2L5.5 18.5Q4.5 18.8 4 17.9L3 16.1Q2.5 15.2 3.2 14.5L4.3 13.4V10.6L3.2 9.5Q2.5 8.8 3 7.9L4 6.1Q4.5 5.2 5.5 5.5L7 5.8L9.5 4.4Z M15.2 12A3.2 3.2 0 1 1 8.8 12A3.2 3.2 0 1 1 15.2 12Z")
    val Memory by outline("Memory", "M8 5H16Q19 5 19 8V16Q19 19 16 19H8Q5 19 5 16V8Q5 5 8 5Z M9.5 9.5H14.5V14.5H9.5Z M9 2V5M15 2V5M9 19V22M15 19V22M2 9H5M2 15H5M19 9H22M19 15H22")
    val Add by outline("Add", "M12 3.5V20.5M3.5 12H20.5")
    val Tune by outline("Tune", "M4.5 3V6M4.5 11V21M12 3V13M12 18V21M19.5 3V8M19.5 13V21 M7 8.5A2.5 2.5 0 1 1 2 8.5A2.5 2.5 0 1 1 7 8.5Z M14.5 15.5A2.5 2.5 0 1 1 9.5 15.5A2.5 2.5 0 1 1 14.5 15.5Z M22 10.5A2.5 2.5 0 1 1 17 10.5A2.5 2.5 0 1 1 22 10.5Z")
    val Send by outline("Send", "M3.8 4.8Q3 2.8 5 3.7L20.6 11Q22.4 12 20.6 13L5 20.3Q3 21.2 3.8 19.2L6.6 12Z M6.6 12H14")
    val Stop by outline("Stop", "M8 4.5H16Q19.5 4.5 19.5 8V16Q19.5 19.5 16 19.5H8Q4.5 19.5 4.5 16V8Q4.5 4.5 8 4.5Z")
    val Download by outline("Download", "M12 2.8V15M7 10.3L12 15.3L17 10.3M3.5 15.5V17.5Q3.5 21 7 21H17Q20.5 21 20.5 17.5V15.5")
    val Share by outline("Share", "M12 15V2.8M7.5 7.2L12 2.7L16.5 7.2 M6.5 10H6Q3.5 10 3.5 13V18Q3.5 21 6.5 21H17.5Q20.5 21 20.5 18V13Q20.5 10 18 10H17.5")
    val Copy by outline("Copy", "M7.5 11Q7.5 8 10.5 8H18Q21 8 21 11V18Q21 21 18 21H10.5Q7.5 21 7.5 18Z M3 15V6Q3 3 6 3H15")
    val Refresh by outline("Refresh", "M3 10A9.2 9.2 0 0 1 20 7.6L21 9.5M21 4V9.5H15.5M21 14A9.2 9.2 0 0 1 4 16.4L3 14.5M3 20V14.5H8.5")
    val Upscale by outline("Upscale", "M13 3H21V11M21 3L13 11M11 21H3V13M3 21L11 13")
    val Info by outline("Info", "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12Z M12 11.5V16.4M12 7.5V7.8")
    val Globe by outline("Globe", "M21.5 12A9.5 9.5 0 1 1 2.5 12A9.5 9.5 0 1 1 21.5 12Z M2.5 12H21.5M12 2.5C6.6 7 6.6 17 12 21.5C17.4 17 17.4 7 12 2.5Z")
    val ThumbsUp by outline("ThumbsUp", "M7 10V20M7 10L10 6L11 2.7Q14 2.7 14 5.7L13.6 9H19Q22 9 21.3 12L19.7 18Q19.1 20.5 16.5 20.5H5Q2.5 20.5 2.5 18V12.5Q2.5 10 5 10Z")
    val ThumbsDown by outline("ThumbsDown", "M7 14V4M7 14L10 18L11 21.3Q14 21.3 14 18.3L13.6 15H19Q22 15 21.3 12L19.7 6Q19.1 3.5 16.5 3.5H5Q2.5 3.5 2.5 6V11.5Q2.5 14 5 14Z")
    val Sparkles by outline("Sparkles", "M10 4C11.2 10 12 11 18 12.5C12 14 11.2 15 10 21C8.8 15 8 14 2 12.5C8 11 8.8 10 10 4Z M19 2V7M16.5 4.5H21.5M20 17.5V21.5M18 19.5H22")
    val Cancel by outline("Cancel", "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12Z M9 9L15 15M15 9L9 15")
    val CheckCircle by outline("CheckCircle", "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12Z M8 12L11 15L16.5 9.5")
    private const val checkBoxOutlineBlankPath = "M7 3H17Q21 3 21 7V17Q21 21 17 21H7Q3 21 3 17V7Q3 3 7 3Z"
    val CheckBoxOutlineBlank by outline("CheckBoxOutlineBlank", checkBoxOutlineBlankPath)
    private const val favoriteBorderPath = "M12 20.5C9 18.4 2.5 13.7 2.5 8.8C2.5 3.4 8.8 1.7 12 6.5C15.2 1.7 21.5 3.4 21.5 8.8C21.5 13.7 15 18.4 12 20.5Z"
    val FavoriteBorder by outline("FavoriteBorder", favoriteBorderPath)
    val Pause by outline("Pause", "M8 4.5V19.5M16 4.5V19.5")
    val PlayArrow by outline("PlayArrow", "M6 5Q6 2.8 8 4L20 11Q21.7 12 20 13L8 20Q6 21.2 6 19Z")
    val Star by outline("Star", "M12 2.5L15 8.7L21.8 9.6L16.8 14.4L18 21.2L12 18L6 21.2L7.2 14.4L2.2 9.6L9 8.7Z")
    val Photo by outline("Photo", "M6.5 3.5H17.5Q21 3.5 21 7V17Q21 20.5 17.5 20.5H6.5Q3 20.5 3 17V7Q3 3.5 6.5 3.5Z M3.5 17.5L8 13Q9 12 10 13L13 16L16 13Q17 12 18 13L21 16M10 8.5A1.5 1.5 0 1 1 7 8.5A1.5 1.5 0 1 1 10 8.5Z")
    val AddPhotoAlternate by outline("AddPhotoAlternate", "M12 3.5H6.5Q3 3.5 3 7V17Q3 20.5 6.5 20.5H17.5Q21 20.5 21 17V11M4 18L9 13Q10 12 11 13L14 16L17 13L21 17M18.5 2V8M15.5 5H21.5M9 8.5H9.2")
    val CameraAlt by outline("CameraAlt", "M5 6.5H7L8.5 4Q9 3.5 10 3.5H14Q15 3.5 15.5 4L17 6.5H19Q22 6.5 22 9.5V17Q22 20 19 20H5Q2 20 2 17V9.5Q2 6.5 5 6.5Z M16 13A4 4 0 1 1 8 13A4 4 0 1 1 16 13Z")
    val CloudDownload by outline("CloudDownload", "M6 18C.5 17 .8 9 6 8.5C8 1 18 2.5 18.5 9C23.5 10 23 17 18 18 M12 11V21M8.5 17.5L12 21L15.5 17.5")
    val Delete by outline("Delete", "M3 6H21M9 6V4Q9 2.5 10.5 2.5H13.5Q15 2.5 15 4V6 M5 6L6 18.5Q6.2 21.5 9 21.5H15Q17.8 21.5 18 18.5L19 6 M10 10.5V17M14 10.5V17")
    val Edit by outline("Edit", "M3 21L4 16.3L16.7 3.6C19 1.3 22.7 5 20.4 7.3L7.7 20Z M14 6.3L17.7 10")
    val Extension by outline("Extension", "M12 2L21.5 7.3V16.7L12 22L2.5 16.7V7.3Z M2.5 7.3L12 12.5L21.5 7.3M12 12.5V22")
    private const val folderPath = "M2.5 7Q2.5 4 5.5 4H9L12 7H18.5Q21.5 7 21.5 10V17Q21.5 20 18.5 20H5.5Q2.5 20 2.5 17Z"
    val Folder by outline("Folder", folderPath)
    val FolderOpen by outline("FolderOpen", "M2.5 17V7Q2.5 4 5.5 4H9L12 7H18Q20 7 20 9V11M2.5 17L4.5 12.5Q5 11 7 11H20.5Q22.5 11 22 13L20 18Q19.3 20 17 20H5Q2 20 2.5 17Z")
    val Fullscreen by outline("Fullscreen", "M3 9V5Q3 3 5 3H9M15 3H19Q21 3 21 5V9M21 15V19Q21 21 19 21H15M9 21H5Q3 21 3 19V15")
    val Lock by outline("Lock", "M7.5 10V7A4.5 4.5 0 1 1 16.5 7V10 M7 10H17Q20 10 20 13V18Q20 21 17 21H7Q4 21 4 18V13Q4 10 7 10Z M12 14V17")
    val Palette by outline("Palette", "M12 21.5A9.5 9.5 0 1 1 12 2.5C23 2.5 24.5 15 17 15H15Q12.5 15 14 18Q15.5 21.5 12 21.5Z M7 12H7.2M9 7.8H9.2M13.5 6.9H13.7M17.4 9.5H17.6")
    val PushPin by outline("PushPin", "M10 5L13 2L22 11L19 14L17 13L13 17L12 21L3 12L7 11L11 7Z M7.5 16.5L2.5 21.5")
    val Schedule by outline("Schedule", "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12Z M12 7V12L15.5 14.3")
    val Security by outline("Security", "M12 2L20 5V11Q20 18 12 22Q4 18 4 11V5Z M8.5 11.5L11 14L15.5 9.5")
    val Storage by outline("Storage", "M3 6C3 1.5 21 1.5 21 6S3 10.5 3 6V18C3 22.5 21 22.5 21 18V6 M3 12C3 16.5 21 16.5 21 12")
    val VisibilityOff by outline("VisibilityOff", "M3 3L21 21M9 5.5Q16 3.5 22 12Q21 14 18.5 16.5M15 18.5Q8 20.5 2 12Q3 10 5.5 7.5M9.5 9.5A3.5 3.5 0 0 0 14.5 14.5")
    val Widgets by outline("Widgets", "M5 3H8Q10 3 10 5V8Q10 10 8 10H5Q3 10 3 8V5Q3 3 5 3Z M14 6.5H21M17.5 3V10 M5 14H8Q10 14 10 16V19Q10 21 8 21H5Q3 21 3 19V16Q3 14 5 14Z M16 14H19Q21 14 21 16V19Q21 21 19 21H16Q14 21 14 19V16Q14 14 16 14Z")
    val Wand by outline("Wand", "M3 18L14 7L17 10L6 21Z M11 10L14 13M6 3V8M3.5 5.5H8.5M19 14V19M16.5 16.5H21.5M20 2V6M18 4H22")
    val CheckBox by outline("CheckBox", "$checkBoxOutlineBlankPath M7.5 12L10.5 15L16.5 9")
    val FolderSpecial by outline("FolderSpecial", "$folderPath M9 13.5L11 15.5L15 11.5")
    val Favorite by outline("Favorite", favoriteBorderPath, filled = true)
}
