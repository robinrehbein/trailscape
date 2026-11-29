package de.trailscape.app.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Neutraler Nebenknopf der App — delegiert an [TrailscapeSecondaryButton],
 * damit jede Nebenaktion (in Karten, Blaettern und Dialogen) dieselbe
 * 16-dp-Form und feine 1-dp-Kartenkante im Atlas-Stil traegt statt weiss auf
 * weiss zu verschwinden.
 */
@Composable
fun NeutralButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    TrailscapeSecondaryButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        destructive = destructive,
        content = content,
    )
}
