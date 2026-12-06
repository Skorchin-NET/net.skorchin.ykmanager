package net.skorchin.ykmanager.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.skorchin.ykmanager.R

// The FobHelm logo is silver on black, so it always sits on a black surface, in light and dark
// theme alike, the same way the launcher icon does.
private val BrandBlack = Color(0xFF000000)
private val BrandSilver = Color(0xFFC9CDD2)

/** The FobHelm mark on a black rounded square, like the launcher icon. */
@Composable
fun FobHelmBadge(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f))
            .background(BrandBlack),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.fobhelm_mark),
            contentDescription = "FobHelm",
            contentScale = ContentScale.Fit,
            modifier = Modifier.padding(size * 0.14f),
        )
    }
}

/** Black banner with the FobHelm wordmark and an optional line under it. */
@Composable
fun FobHelmBanner(subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BrandBlack)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painterResource(R.drawable.fobhelm_wordmark),
            contentDescription = "FobHelm",
            contentScale = ContentScale.Fit,
            modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
        )
        if (subtitle != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = BrandSilver,
                textAlign = TextAlign.Center,
            )
        }
    }
}
