package app.streamforge.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One inset owner for a full-screen workspace, including its drawer. Union takes the largest
 * obstruction (IME, gesture handle, navigation bar, cutout) instead of summing them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Modifier.creatorSafeArea(): Modifier {
    val reserved = WindowInsets.safeDrawing
        .union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))
        .union(WindowInsets.navigationBarsIgnoringVisibility)
        .union(WindowInsets(bottom = 40.dp))
    return windowInsetsPadding(reserved).padding(bottom = 12.dp)
}
