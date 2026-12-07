package com.yeshandev.kinematv.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.tv.material3.ButtonBorder
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ButtonScale
import androidx.tv.material3.ButtonShape
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.SelectableChipScale

/*
 * The app's buttons. They are the TV library's, with one focus growth for
 * all, small enough that a focused button stays clear of its neighbour at
 * [Spacing.buttons]. The library's own grows by a tenth, which on a wide
 * button eats the whole gap.
 */

/** How much a focused button or chip grows. The white fill shows focus; this only adds a little lift. */
const val FOCUS_GROWTH = 1.04f

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    scale: ButtonScale = ButtonDefaults.scale(focusedScale = FOCUS_GROWTH),
    shape: ButtonShape = ButtonDefaults.shape(),
    colors: ButtonColors = ButtonDefaults.colors(),
    border: ButtonBorder = ButtonDefaults.border(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = androidx.tv.material3.Button(
    onClick = onClick,
    modifier = modifier,
    scale = scale,
    shape = shape,
    colors = colors,
    border = border,
    contentPadding = contentPadding,
    content = content,
)

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: ButtonColors = OutlinedButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit,
) = androidx.tv.material3.OutlinedButton(
    onClick = onClick,
    modifier = modifier,
    scale = OutlinedButtonDefaults.scale(focusedScale = FOCUS_GROWTH),
    colors = colors,
    content = content,
)

/** The focus growth for chips; pass it with [chipColors]. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun chipScale(): SelectableChipScale = FilterChipDefaults.scale(focusedScale = FOCUS_GROWTH)
