package com.readrops.app.util.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.readrops.app.R

/** Decorative Droidrops mascot. The surrounding UI already explains each empty/loading state. */
@Composable
fun DropMascot(
    modifier: Modifier = Modifier,
    concerned: Boolean = false
) {
    Image(
        painter = painterResource(
            if (concerned) R.drawable.mascot_drop_concerned
            else R.drawable.mascot_drop_curious
        ),
        contentDescription = null,
        modifier = modifier
    )
}
