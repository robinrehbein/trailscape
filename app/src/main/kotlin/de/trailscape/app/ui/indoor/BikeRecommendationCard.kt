package de.trailscape.app.ui.indoor

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.core.SurfaceClass
import de.trailscape.core.garage.BikePhysicsMapper
import de.trailscape.core.garage.BikeRecommendation
import de.trailscape.core.garage.BikeRecommendationReason
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.catalog.CatalogRideKind

/** Schotteranteil der eingebauten Testwelt (5 unbefestigte von 11 gleichen Abschnitten). */
internal const val TEST_WORLD_GRAVEL_RATIO: Double = 5.0 / 11.0
private const val TEST_WORLD_LENGTH_M: Double = 3_000.0
private const val TEST_WORLD_ASCENT_M: Double = 45.0
private const val FALLBACK_GRAVEL_RATIO: Double = 0.7

/**
 * Ermittelt fuer die aktuell gewaehlte Strecke die 1-Tipp-Radempfehlung,
 * sofern sich das empfohlene Katalograd vom aktuell ausgeruesteten Rad
 * ([equippedBikeId]) unterscheidet.
 */
internal fun routeBikeRecommendation(
    option: IndoorRouteOption?,
    catalog: IndoorCatalogUi,
    equippedBikeId: String?,
): BikeRecommendation? {
    if (option == null || equippedBikeId == null) return null
    val (gravelRatio, avgGradePct) = when (option) {
        IndoorRouteOption.TestWorld ->
            TEST_WORLD_GRAVEL_RATIO to (TEST_WORLD_ASCENT_M / TEST_WORLD_LENGTH_M * 100.0)
        is IndoorRouteOption.Saved -> {
            val distM = option.distanceKm * 1000.0
            val grade = if (distM > 0.0) (option.ascentM / distM * 100.0).coerceAtLeast(0.0) else 0.0
            option.gravelRatio.coerceIn(0.0, 1.0) to grade
        }
        is IndoorRouteOption.Catalog -> {
            val item = catalog.items.firstOrNull { it.id == option.catalogId }
            val gravel = catalogGravelRatio(item?.surfaces.orEmpty(), item?.kind)
            val distM = option.distanceKm * 1000.0
            val grade = if (distM > 0.0) (option.ascentM / distM * 100.0).coerceAtLeast(0.0) else 0.0
            gravel to grade
        }
        is IndoorRouteOption.Generated -> {
            val ascentM = option.profile.legs
                .filter { it.gradePct > 0.0 }
                .sumOf { it.lengthM * it.gradePct / 100.0 }
            val lengthM = option.profile.lengthM
            val grade = if (lengthM > 0.0) (ascentM / lengthM * 100.0).coerceAtLeast(0.0) else 0.0
            0.0 to grade
        }
    }
    val recommendation = BikePhysicsMapper.recommendBike(gravelRatio, avgGradePct)
    return recommendation.takeIf { it.bike.id != equippedBikeId }
}

/** Ermittelt fuer eine Katalog-Detailansicht die 1-Tipp-Radempfehlung. */
internal fun catalogItemBikeRecommendation(
    item: IndoorCatalogItemUi,
    equippedBikeId: String?,
): BikeRecommendation? {
    if (equippedBikeId == null) return null
    val gravelRatio = catalogGravelRatio(item.surfaces, item.kind)
    val distM = item.distanceKm * 1000.0
    val avgGradePct = if (distM > 0.0) (item.ascentM / distM * 100.0).coerceAtLeast(0.0) else 0.0
    val recommendation = BikePhysicsMapper.recommendBike(gravelRatio, avgGradePct)
    return recommendation.takeIf { it.bike.id != equippedBikeId }
}

private fun catalogGravelRatio(
    surfaces: List<Pair<SurfaceKind, Double>>,
    kind: CatalogRideKind?,
): Double {
    if (surfaces.isNotEmpty()) {
        return surfaces
            .filter { it.first.coarse == SurfaceClass.UNPAVED && it.second.isFinite() && it.second > 0.0 }
            .sumOf { it.second }
            .coerceIn(0.0, 1.0)
    }
    return if (kind == CatalogRideKind.GRAVEL) FALLBACK_GRAVEL_RATIO else 0.0
}

@StringRes
internal fun bikeRecommendationReasonRes(reason: BikeRecommendationReason): Int = when (reason) {
    BikeRecommendationReason.GRAVEL -> R.string.indoor_app_recommend_reason_gravel
    BikeRecommendationReason.CLIMB -> R.string.indoor_app_recommend_reason_climb
    BikeRecommendationReason.AERO -> R.string.indoor_app_recommend_reason_aero
}

/**
 * Kompakte 1-Tipp-Empfehlungskarte am Indoor-Start und in der Streckenvorschau:
 * zeigt den empfohlenen Radnamen samt kurzem Grund und ruestet es mit einem Tipp aus.
 */
@Composable
internal fun BikeRecommendationCard(
    recommendation: BikeRecommendation,
    onEquip: (GarageCatalog.BikeSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reasonText = stringResource(bikeRecommendationReasonRes(recommendation.reason))
    val bikeName = recommendation.bike.displayName
    val cd = stringResource(R.string.indoor_app_recommend_cd, bikeName, reasonText)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = cd },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.DirectionsBike,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.indoor_app_recommend_eyebrow, reasonText),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = bikeName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(
                onClick = { onEquip(recommendation.bike) },
                modifier = Modifier.heightIn(min = 40.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    text = stringResource(R.string.indoor_app_recommend_equip_action),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
