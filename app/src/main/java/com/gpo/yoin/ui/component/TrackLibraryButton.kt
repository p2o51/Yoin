package com.gpo.yoin.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/** What the button shows. Two states with the same sign are one: nothing plays between them. */
private enum class LibrarySign { Add, Working, Pending, Added }

/** A library add/confirmation action, deliberately distinct from the favorite heart. */
@Composable
fun TrackLibraryButton(
    membership: LibraryMembership,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isWorking: Boolean = false,
) {
    IconButton(
        onClick = onClick,
        enabled = !isWorking && membership != LibraryMembership.Added,
        modifier = modifier.handPointer(enabled = !isWorking && membership != LibraryMembership.Added),
    ) {
        // One sign at a time: the old one fades out, then the next one in. An answer that comes before the ring did
        // goes straight to its own sign.
        val sign = when {
            isWorking -> LibrarySign.Working
            membership == LibraryMembership.Added -> LibrarySign.Added
            membership == LibraryMembership.Pending -> LibrarySign.Pending
            else -> LibrarySign.Add
        }
        var shown by remember { mutableStateOf(sign) }
        val alpha = remember { Animatable(1f) }
        val fade = YoinMotion.fastEffectsSpec<Float>(role = YoinMotionRole.Standard)
        LaunchedEffect(sign) {
            if (shown != sign) {
                alpha.animateTo(0f, fade)
                shown = sign
            }
            alpha.animateTo(1f, fade)
        }
        val addedDescription = stringResource(R.string.cmp_library_cd_added)
        val pendingDescription = stringResource(R.string.cmp_library_cd_pending)
        val addDescription = stringResource(R.string.cmp_library_cd_add)
        // One size for the ring and the icons, so no swap moves anything.
        Box(
            modifier = Modifier.size(24.dp).graphicsLayer { this.alpha = alpha.value },
            contentAlignment = Alignment.Center,
        ) {
            if (shown == LibrarySign.Working) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = when (shown) {
                        LibrarySign.Added -> YoinSymbols.LibraryAdded
                        LibrarySign.Pending -> YoinSymbols.Refresh
                        else -> YoinSymbols.LibraryAdd
                    },
                    contentDescription = when (shown) {
                        LibrarySign.Added -> addedDescription
                        LibrarySign.Pending -> pendingDescription
                        else -> addDescription
                    },
                    tint = if (shown == LibrarySign.Added) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview
@Composable
private fun TrackLibraryButtonPreview() {
    YoinTheme { TrackLibraryButton(LibraryMembership.NotAdded, {}) }
}
