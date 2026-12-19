package app.plainoss.arruler.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.platform.LocalRulerPlatform
import app.plainoss.arruler.platform.RulerPlatform
import app.plainoss.arruler.platform.StaticPlatform
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Shows [content] in the app's colours with a [StaticPlatform] (or the one given), like the app's root. */
@Composable
internal fun TestTheme(platform: RulerPlatform = StaticPlatform(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalRulerPlatform provides platform) {
        MaterialTheme(colorScheme = RulerColors, content = content)
    }
}

/** A saved one-metre distance named "Desk". */
@OptIn(ExperimentalUuidApi::class)
internal fun deskRecord(id: String = Uuid.random().toString(), photo: Boolean = false) = MeasurementRecord(
    id, 1234L, MeasurementMode.DISTANCE, 1.0, DistanceUnit.METERS, AngleUnit.DEGREES,
    listOf(Point3D(0.0, 0.0, 0.0), Point3D(1.0, 0.0, 0.0)), "Desk", photo)
