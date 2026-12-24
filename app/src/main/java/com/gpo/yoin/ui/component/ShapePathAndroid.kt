package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

/** The outline of [this], as Compose draws it. */
internal fun RoundedPolygon.toComposePath(): Path = toPath().asComposePath()

/** The outline of [this], [progress] of the way over, as Compose draws it. */
internal fun Morph.toComposePath(progress: Float): Path = toPath(progress).asComposePath()
