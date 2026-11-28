package app.plainoss.suntracker.ui.map

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.ui.theme.SunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MapStylePickerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun picksAStyle() {
        var picked: MapStyle? = null
        compose.setContent {
            SunTheme { MapStylePicker(MapStyle.Streets, MapStyle.entries, onSelect = { picked = it }) }
        }
        compose.onNodeWithTag("map_style_button").performClick()
        compose.onNodeWithTag("map_style_Streets").assertIsSelected()
        compose.onNodeWithTag("map_style_Satellite").performClick()
        assertEquals(MapStyle.Satellite, picked)
    }
}
