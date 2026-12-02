package com.gpo.yoin.ui.brand

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.gpo.yoin.R
import com.gpo.yoin.shared.openin.YoinMusicLinkService

/*
 * The music services' own logos, as brand artwork (AGENTS.md: brand marks stay in the app, they are not Yoin
 * Symbols). Shared by Share elsewhere's tiles and, later, Settings › Smart assist › Music links.
 *
 * Logos from Simple Icons (https://simpleicons.org, CC0 1.0; NOTICE): Spotify, Apple Music, TIDAL, LINE (for
 * LINE MUSIC), NetEase Cloud Music and Deezer, as single-path vector drawables (res/drawable/ic_service_*.xml) drawn in
 * one colour. Simple Icons has no Amazon Music, Qobuz or QQ Music (its "QQ" is the messenger): those keep a
 * monogram until there is artwork Yoin may use.
 */
object ServiceLogos {
    /** The service's logo drawable, or null where Yoin has none (a monogram stands in). */
    @DrawableRes
    fun logo(service: YoinMusicLinkService): Int? = when (service) {
        YoinMusicLinkService.Spotify -> R.drawable.ic_service_spotify
        YoinMusicLinkService.AppleMusic -> R.drawable.ic_service_apple_music
        YoinMusicLinkService.Tidal -> R.drawable.ic_service_tidal
        YoinMusicLinkService.LineMusic -> R.drawable.ic_service_line_music
        YoinMusicLinkService.NetEaseMusic -> R.drawable.ic_service_netease_music
        YoinMusicLinkService.Deezer -> R.drawable.ic_service_deezer
        YoinMusicLinkService.AmazonMusic,
        YoinMusicLinkService.Qobuz,
        YoinMusicLinkService.QQMusic -> null
    }

    /** The brand colour (Simple Icons' hex where it has the logo); null for a black mark (TIDAL): the theme's ink. */
    fun brandColor(service: YoinMusicLinkService): Color? = when (service) {
        YoinMusicLinkService.Spotify -> Color(0xFF1ED760)
        YoinMusicLinkService.AppleMusic -> Color(0xFFFA243C)
        YoinMusicLinkService.LineMusic -> Color(0xFF00C300)
        YoinMusicLinkService.NetEaseMusic -> Color(0xFFD43C33)
        YoinMusicLinkService.Deezer -> Color(0xFFA238FF)
        YoinMusicLinkService.QQMusic -> Color(0xFF31C27C)
        YoinMusicLinkService.Qobuz -> Color(0xFF4A86F7)
        YoinMusicLinkService.AmazonMusic -> Color(0xFF25D1DA)
        YoinMusicLinkService.Tidal -> null
    }

    /** The stand-in letters for a service without a logo (as Settings › Smart assist › Music links draws them). */
    fun monogram(service: YoinMusicLinkService): String = when (service) {
        YoinMusicLinkService.Tidal -> "T"
        YoinMusicLinkService.Qobuz -> "Q"
        YoinMusicLinkService.QQMusic -> "QQ"
        YoinMusicLinkService.NetEaseMusic -> "网" // i18n-allow: the app's own mark
        YoinMusicLinkService.AmazonMusic -> "a"
        YoinMusicLinkService.LineMusic -> "L"
        YoinMusicLinkService.Deezer -> "D"
        YoinMusicLinkService.Spotify, YoinMusicLinkService.AppleMusic -> ""
    }
}

/**
 * The logo's ink: the brand colour pulled toward the theme's ink until it reads on the surface (a little in the
 * dark, more in the light, where a bright green or red would glare); a black mark (TIDAL) takes the theme's ink.
 */
@Composable
fun serviceLogoInk(service: YoinMusicLinkService): Color {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val brand = ServiceLogos.brandColor(service) ?: return onSurface
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return lerp(brand, onSurface, if (dark) 0.08f else 0.28f)
}

/** The service's logo (or monogram) in [ink], [size] across. */
@Composable
fun ServiceLogo(service: YoinMusicLinkService, size: Dp, ink: Color = serviceLogoInk(service), modifier: Modifier = Modifier) {
    val logo = ServiceLogos.logo(service)
    if (logo != null) {
        Icon(painterResource(logo), contentDescription = null, tint = ink, modifier = modifier.size(size))
    } else {
        val monogram = ServiceLogos.monogram(service)
        val fontSize = with(LocalDensity.current) { (size * if (monogram.length > 1) 0.62f else 0.8f).toSp() }
        Text(
            text = monogram,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = fontSize, fontWeight = FontWeight.Bold),
            color = ink,
            maxLines = 1,
            modifier = modifier,
        )
    }
}
