package com.edde746.plezy.ui.theme

import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.ui.adaptive.WidthClass
import com.edde746.plezy.ui.adaptive.WindowLayout
import kotlin.test.Test
import kotlin.test.assertTrue

/** Card sizes across form factors: Force TV mode lays a handheld or a desktop out with larger cards than its own layout. */
class DimensTest {
    @Test
    fun forceTvCardsAreLargerThanTheDevicesOwn() {
        for (device in listOf(FormFactor.HANDHELD, FormFactor.DESKTOP)) {
            for (width in WidthClass.entries) {
                val own = PlezyDimens.of(WindowLayout(device, width))
                val forced = PlezyDimens.of(WindowLayout(FormFactor.TV, width), device)
                for (shape in CardShape.entries) {
                    assertTrue(
                        forced.cardWidth(shape) > own.cardWidth(shape),
                        "$device $width $shape: Force TV ${forced.cardWidth(shape)}, own ${own.cardWidth(shape)}",
                    )
                }
            }
        }
    }
}
