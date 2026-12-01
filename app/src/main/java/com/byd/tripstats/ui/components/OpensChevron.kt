package com.byd.tripstats.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The ">" that says an element opens something: another page, or a dialog over this one. The
 * Essentials shortcuts and the Settings overview cards had it first. Only for elements that do —
 * a tile that switches what it shows in place, or a chip that picks a value, doesn't get one.
 * Mirrored in right-to-left languages.
 */
@Composable
fun OpensChevron(modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.then(Modifier.size(size))
    )
}
