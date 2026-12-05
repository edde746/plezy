package com.edde746.plezy.ui.ratings

import androidx.compose.ui.graphics.PathFillType
import com.edde746.plezy.ui.icons.materialSymbol

/** The ratings' Material Symbols (rounded) the app's icon set lacks: a filled heart, a saved row's mark. */
internal object RatingGlyphs {
    val Favorite by materialSymbol(
        "M451.5-152q-14.5-5-25.5-16l-69-63q-106-97-191.5-192.5T80-634q0-94 63-157t157-63q53 0 100 22.5t80 61.5q33-39 80" +
            "-61.5T660-854q94 0 157 63t63 157q0 115-85 211T602-230l-68 62q-11 11-25.5 16t-28.5 5q-14 0-28.5-5Z",
        PathFillType.EvenOdd,
    )

    val CheckCircle by materialSymbol(
        "m424-408-86-86q-11-11-28-11t-28 11q-11 11-11 28t11 28l114 114q12 12 28 12t28-12l226-226q11-11 11-28t-11-28q-11" +
            "-11-28-11t-28 11L424-408Zm56 328q-83 0-156-31.5T197-197q-54-54-85.5-127T80-480q0-83 31.5-156T197-763q54-54 127" +
            "-85.5T480-880q83 0 156 31.5T763-763q54 54 85.5 127T880-480q0 83-31.5 156T763-197q-54 54-127 85.5T480-80Z",
        PathFillType.EvenOdd,
    )
}
