package com.mlmvpn.scanner.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.mlmvpn.scanner.R

/**
 * The app's approved infinity mark on its Soft Dusk launcher field.
 *
 * This composes the same background and foreground resources as the adaptive launcher icon, so
 * in-app brand surfaces cannot drift from the home-screen artwork. It deliberately leaves sizing
 * to the caller and accepts a null description when the adjacent app name already labels it.
 */
@Composable
fun DuskLogo(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Box(modifier = modifier.clip(DuskTheme.cardShape)) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
