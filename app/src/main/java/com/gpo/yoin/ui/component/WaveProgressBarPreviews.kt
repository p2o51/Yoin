package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun WaveProgressBarPreview() {
    YoinTheme {
        Box(modifier = Modifier.padding(24.dp)) {
            WaveProgressBar(
                progress = 0.42f,
                buffered = 0.72f,
                durationMs = 220_000L,
                onSeek = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
