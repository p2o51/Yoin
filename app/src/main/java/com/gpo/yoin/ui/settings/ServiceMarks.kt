package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbolStrokeWidth
import com.gpo.yoin.ui.theme.YoinTheme

// Music services' marks redrawn in the Yoin Symbols hand (24 × 24 grid,
// 1.5 stroke, round caps and joins, circles on an r 8.5 centre line) so they
// sit with the rest of the icon set instead of pasting in brand artwork.
// Candidates for the Yoin Symbols library itself.

internal object ServiceMarks {

    /** Spotify: three arcs, widest on top, each leaning a little clockwise (no outer round). */
    val Spotify: ImageVector by lazy {
        mark("Spotify") {
            stroke("M4.16 7.76 C9.2 6 15.6 6.48 19.92 9.12")
            stroke("M5.04 12.48 C9.28 11.2 14.64 11.52 18.32 13.68")
            stroke("M5.92 17.12 C9.52 16.16 13.52 16.48 16.72 18.08")
        }
    }

    /** Apple Music: two eighth notes joined by a heavy slanted beam. */
    val AppleMusic: ImageVector by lazy {
        mark("AppleMusic") {
            // Note heads, on the same outline weight as MusicNote's.
            stroke("M7.55 14.75 C8.903 14.75 10 15.847 10 17.2 C10 18.553 8.903 19.65 7.55 19.65 C6.197 19.65 5.1 18.553 5.1 17.2 C5.1 15.847 6.197 14.75 7.55 14.75 Z")
            stroke("M16.05 12.95 C17.403 12.95 18.5 14.047 18.5 15.4 C18.5 16.753 17.403 17.85 16.05 17.85 C14.697 17.85 13.6 16.753 13.6 15.4 C13.6 14.047 14.697 12.95 16.05 12.95 Z")
            // Stems up to the beam.
            stroke("M10 17.2 L10 8.6")
            stroke("M18.5 15.4 L18.5 6.7")
            // The beam: filled, its stroke rounds the corners.
            fillStroke("M10 6.35 L18.5 4.45 L18.5 6.7 L10 8.6 Z")
        }
    }

    /**
     * Plex: a home server, two boxes with a light each. Not Plex's own mark: their trademark rules allow nothing like
     * their chevron or a play symbol, nor their black, grey and orange.
     */
    val Plex: ImageVector by lazy {
        mark("Plex") {
            stroke("M6.25 4.25 H17.75 A2.5 2.5 0 0 1 20.25 6.75 V8.25 A2.5 2.5 0 0 1 17.75 10.75 H6.25 A2.5 2.5 0 0 1 3.75 8.25 V6.75 A2.5 2.5 0 0 1 6.25 4.25 Z")
            stroke("M6.25 13.25 H17.75 A2.5 2.5 0 0 1 20.25 15.75 V17.25 A2.5 2.5 0 0 1 17.75 19.75 H6.25 A2.5 2.5 0 0 1 3.75 17.25 V15.75 A2.5 2.5 0 0 1 6.25 13.25 Z")
            dot("M7.4 7.5 L7.4 7.5")
            dot("M7.4 16.5 L7.4 16.5")
        }
    }

    /** Gemini: a plain four-pointed star, as Google's assistant is known by; drawn in Yoin's hand, not their logo. */
    val Gemini: ImageVector by lazy {
        mark("Gemini") {
            stroke("M12 3.5 C12.6 8.6 15.4 11.4 20.5 12 C15.4 12.6 12.6 15.4 12 20.5 C11.4 15.4 8.6 12.6 3.5 12 C8.6 11.4 11.4 8.6 12 3.5 Z")
        }
    }

    /** OpenAI's logo as it comes with their "Continue with ChatGPT" button: used unchanged, in black or white only. */
    val OpenAi: ImageVector by lazy {
        ImageVector.Builder(
            name = "ServiceMarks.OpenAi",
            defaultWidth = 21.dp,
            defaultHeight = 21.dp,
            viewportWidth = 21f,
            viewportHeight = 21f,
        ).addPath(
            pathData = addPathNodes(
                @Suppress("MaxLineLength")
                "M11.8102 19.1625C11.2327 19.1625 10.6841 19.0528 10.1643 18.8334C9.64459 18.6139 9.18259 18.3078 8.77834 17.9151C8.33944 18.0653 7.88322 18.1404 7.40967 18.1404C6.63582 18.1404 5.91972 17.9498 5.26137 17.5686C4.60302 17.1875 4.07172 16.6677 3.66747 16.0094C3.27477 15.351 3.07842 14.6176 3.07842 13.8091C3.07842 13.4742 3.12462 13.1103 3.21702 12.7176C2.75502 12.2903 2.39697 11.7994 2.14287 11.245C1.88877 10.679 1.76172 10.09 1.76172 9.47785C1.76172 8.85415 1.89454 8.25355 2.16019 7.67605C2.42584 7.09855 2.79544 6.6019 3.26899 6.1861C3.75409 5.75875 4.31427 5.46422 4.94952 5.30252C5.07657 4.64417 5.34222 4.05512 5.74647 3.53537C6.16227 3.00407 6.67047 2.58827 7.27107 2.28797C7.87167 1.98767 8.51269 1.83752 9.19414 1.83752C9.77164 1.83752 10.3203 1.94725 10.84 2.1667C11.3598 2.38615 11.8218 2.69222 12.226 3.08492C12.6649 2.93477 13.1211 2.8597 13.5947 2.8597C14.3685 2.8597 15.0846 3.05027 15.743 3.43142C16.4013 3.81257 16.9269 4.33232 17.3196 4.99067C17.7238 5.64902 17.9259 6.38245 17.9259 7.19095C17.9259 7.5259 17.8797 7.88973 17.7873 8.28242C18.2493 8.70977 18.6074 9.20643 18.8615 9.77238C19.1156 10.3268 19.2426 10.91 19.2426 11.5222C19.2426 12.1459 19.1098 12.7465 18.8442 13.324C18.5785 13.9015 18.2031 14.4039 17.718 14.8313C17.2445 15.2471 16.6901 15.5358 16.0548 15.6975C15.9278 16.3559 15.6564 16.9449 15.2406 17.4647C14.8363 17.996 14.3339 18.4118 13.7333 18.7121C13.1327 19.0124 12.4917 19.1625 11.8102 19.1625ZM7.53094 16.9969C8.10844 16.9969 8.61087 16.8756 9.03822 16.6331L12.2953 14.762C12.4108 14.6811 12.4686 14.5714 12.4686 14.4328V12.9429L8.27592 15.351C8.02182 15.5012 7.76772 15.5012 7.51362 15.351L4.23919 13.4626C4.23919 13.4973 4.23342 13.5377 4.22187 13.5839C4.22187 13.6301 4.22187 13.6994 4.22187 13.7918C4.22187 14.3808 4.36047 14.9237 4.63767 15.4203C4.92642 15.9054 5.32489 16.2866 5.83309 16.5638C6.34129 16.8525 6.90724 16.9969 7.53094 16.9969ZM7.70419 14.1729C7.77349 14.2076 7.83702 14.2249 7.89477 14.2249C7.95252 14.2249 8.01027 14.2076 8.06802 14.1729L9.36739 13.4279L5.19207 11.0024C4.93797 10.8523 4.81092 10.6271 4.81092 10.3268V6.56725C4.23342 6.82135 3.77142 7.21405 3.42492 7.74535C3.07842 8.2651 2.90517 8.8426 2.90517 9.47785C2.90517 10.0438 3.04954 10.5866 3.33829 11.1064C3.62704 11.6261 4.00242 12.0189 4.46442 12.2845L7.70419 14.1729ZM11.8102 18.0191C12.4224 18.0191 12.9768 17.8805 13.4734 17.6033C13.9701 17.3261 14.3628 16.9449 14.6515 16.4598C14.9403 15.9747 15.0846 15.4319 15.0846 14.8313V11.0891C15.0846 10.9505 15.0269 10.8465 14.9114 10.7772L13.5947 10.0149V14.8486C13.5947 15.1489 13.4676 15.3741 13.2135 15.5243L9.93912 17.4127C10.5051 17.817 11.1288 18.0191 11.8102 18.0191ZM12.4686 11.6781V9.32192L10.5108 8.21312L8.53579 9.32192V11.6781L10.5108 12.7869L12.4686 11.6781ZM7.40967 6.15145C7.40967 5.85115 7.53672 5.62592 7.79082 5.47577L11.0652 3.58735C10.4993 3.1831 9.87559 2.98097 9.19414 2.98097C8.58199 2.98097 8.02759 3.11957 7.53094 3.39677C7.03429 3.67397 6.64159 4.05512 6.35284 4.54022C6.07564 5.02532 5.93704 5.56817 5.93704 6.16878V9.89365C5.93704 10.0323 5.99479 10.142 6.11029 10.2228L7.40967 10.9851V6.15145ZM16.2108 14.4328C16.7883 14.1787 17.2445 13.786 17.5794 13.2547C17.9259 12.7234 18.0992 12.1459 18.0992 11.5222C18.0992 10.9562 17.9548 10.4134 17.6661 9.89365C17.3773 9.3739 17.0019 8.9812 16.5399 8.71555L13.3002 6.84445C13.2309 6.79825 13.1673 6.78092 13.1096 6.79248C13.0518 6.79248 12.9941 6.8098 12.9363 6.84445L11.637 7.5721L15.8296 10.0149C15.9567 10.0842 16.0491 10.1766 16.1068 10.2921C16.1761 10.3961 16.2108 10.5231 16.2108 10.6733V14.4328ZM12.7284 5.6317C12.9825 5.47 13.2366 5.47 13.4907 5.6317L16.7825 7.55477C16.7825 7.47393 16.7825 7.36997 16.7825 7.24292C16.7825 6.68852 16.6439 6.163 16.3667 5.66635C16.101 5.15815 15.7141 4.7539 15.2059 4.4536C14.7093 4.1533 14.1318 4.00315 13.4734 4.00315C12.8959 4.00315 12.3935 4.12442 11.9661 4.36697L8.70904 6.23808C8.59354 6.31892 8.53579 6.42865 8.53579 6.56725V8.0572L12.7284 5.6317Z",
            ),
            fill = SolidColor(Color.Black),
        ).build()
    }
}

private class MarkScope(private val builder: ImageVector.Builder) {
    private val ink = SolidColor(Color.Black)

    fun stroke(pathData: String, width: Float = YoinSymbolStrokeWidth) {
        builder.addPath(
            pathData = addPathNodes(pathData),
            fill = null,
            stroke = ink,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    /** A round dot, 2 wide: a zero-length line, round-capped. */
    fun dot(pathData: String) = stroke(pathData, width = 2f)

    fun fillStroke(pathData: String) {
        builder.addPath(
            pathData = addPathNodes(pathData),
            fill = ink,
            stroke = ink,
            strokeLineWidth = YoinSymbolStrokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
}

private fun mark(name: String, block: MarkScope.() -> Unit): ImageVector {
    val builder = ImageVector.Builder(
        name = "ServiceMarks.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    MarkScope(builder).block()
    return builder.build()
}

@Preview(showBackground = true)
@Composable
private fun ServiceMarksPreview() {
    YoinTheme {
        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(ServiceMarks.Spotify, contentDescription = null, modifier = Modifier.size(48.dp))
            Icon(ServiceMarks.AppleMusic, contentDescription = null, modifier = Modifier.size(48.dp))
            Icon(ServiceMarks.Plex, contentDescription = null, modifier = Modifier.size(48.dp))
        }
    }
}
