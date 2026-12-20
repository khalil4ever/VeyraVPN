package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSubScreenHeader
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ext = LocalVeyraColors.current
    val context = LocalContext.current
    val repoUrl = "https://github.com/${BuildConfig.GITHUB_RELEASES_OWNER}/${BuildConfig.GITHUB_RELEASES_REPO}"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        VeyraSubScreenHeader(
            title = "About Godki 5.0 VPN",
            subtitle = "v${BuildConfig.VERSION_NAME} (Build #${BuildConfig.VERSION_CODE})",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            VeyraSurfaceCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_veyra_emblem),
                        contentDescription = "Godki 5.0 VPN Emblem",
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column {
                        Text(
                            text = "Godki 5.0 VPN",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Commercial Android VPN Client",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
                Spacer(Modifier.height(10.dp))

                AboutRow("Version", BuildConfig.VERSION_NAME)
                AboutRow("Build Code", "#${BuildConfig.VERSION_CODE}")
                AboutRow("Package ID", BuildConfig.APPLICATION_ID)
                AboutRow("Protocols", "VLESS • VMess • SSH-WS")
                AboutRow("Update Channel", "GitHub Releases", isLast = true)
            }

            VeyraSectionLabel("Architecture & Attributions")
            VeyraSurfaceCard {
                Text(
                    text = "Built on the proven ZedVPN Android tunneling engine (preserving V2Ray VLESS/VMess/SSH-WS protocols, TUN routing, and AES-256-GCM configuration delivery), redesigned with a Material 3 Jetpack Compose interface, GitHub Releases updater, and backend-enforced one-device licensing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Open-Source Libraries: Jetpack Compose & Material 3 (Apache-2.0), AndroidX Navigation & DataStore (Apache-2.0), OkHttp & Retrofit & Moshi (Apache-2.0), mwiede/jsch (BSD-3-Clause).",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl)))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(999.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Open GitHub Releases Page")
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AboutRow(label: String, value: String, isLast: Boolean = false) {
    val ext = LocalVeyraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
    if (!isLast) {
        HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.45f))
    }
}
