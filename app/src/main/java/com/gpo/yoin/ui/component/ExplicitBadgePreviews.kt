package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme

@Preview(showBackground = true)
@Composable
private fun ExplicitTitlePreview() {
    YoinTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            listOf(
                MaterialTheme.typography.titleSmall,
                MaterialTheme.typography.titleMedium,
                MaterialTheme.typography.headlineSmall,
            ).forEach { style ->
                ExplicitTitle(text = "HUMBLE.", explicit = true, style = style) { m ->
                    Text("HUMBLE.", style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m)
                }
            }
            Row(modifier = Modifier.width(200.dp), verticalAlignment = Alignment.CenterVertically) {
                val style = MaterialTheme.typography.titleMedium
                ExplicitTitle(
                    text = "A title far too long to fit in the row",
                    explicit = true,
                    style = style,
                ) { m ->
                    Text(
                        "A title far too long to fit in the row",
                        style = style,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = m,
                    )
                }
            }
        }
    }
}
