package de.trailscape.core

import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.WheelStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class GameQuestsAndShopTest {

    @Test
    fun shopItemsUpdateRealThreeDimensionalRiderAvatar() {
        val base = RiderAvatar.DEFAULT
        val aero = GameQuestsAndShop.applyShopItemToAvatar(
            GameQuestsAndShop.shopCatalog.first { it.id == "frame_aero_s1" },
            base,
        )
        assertEquals("bianchi_oltre_rc_celeste", aero.bikeModelId)
        assertEquals(0xEF4444, aero.frameAccent)

        val wheels = GameQuestsAndShop.applyShopItemToAvatar(
            GameQuestsAndShop.shopCatalog.first { it.id == "wheels_60mm" },
            base,
        )
        assertEquals(WheelStyle.AERO_CARBON_60, wheels.wheelStyle)

        val kit = GameQuestsAndShop.applyShopItemToAvatar(
            GameQuestsAndShop.shopCatalog.first { it.id == "kit_neon_pro" },
            base,
        )
        assertEquals(0xFC6719, kit.jersey)
        assertEquals(JerseyPattern.PRO_STRIPE, kit.pattern)
        assertNotEquals(base.jersey, kit.jersey)

        val tron = GameQuestsAndShop.applyShopItemToAvatar(
            GameQuestsAndShop.shopCatalog.first { it.isTron },
            base,
        )
        assertEquals(base, tron)
    }
}
