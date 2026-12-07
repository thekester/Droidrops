package com.readrops.app.util.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.readrops.app.R
import com.readrops.app.util.diagnostics.readableDescription
import com.readrops.app.util.theme.ShortSpacer
import com.readrops.app.util.theme.VeryShortSpacer

@Composable
fun ErrorMessage(
    exception: Throwable?,
    @StringRes titleRes: Int = R.string.error_occurred,
    onRetry: (() -> Unit)? = null
) {
    CenteredColumn(modifier = Modifier.padding(horizontal = 24.dp)) {
        DropMascot(
            modifier = Modifier.size(132.dp),
            concerned = true
        )

        ShortSpacer()

        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )

        VeryShortSpacer()

        if (exception != null) {
            Text(
                // never "NullPointerException: null": many exceptions carry no message
                text = exception.readableDescription(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        if (onRetry != null) {
            ShortSpacer()
            Button(onClick = onRetry) {
                Text(stringResource(R.string.try_again))
            }
        }
    }
}
