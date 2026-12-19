package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.AppUpdateDownloadStatus
import com.example.ui.AppUpdateUiState
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSubScreenHeader
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.khalil4ever.veyravpn.update.GitHubUpdateRepository

@Composable
fun UpdatesScreen(
    updateState: AppUpdateUiState,
    onBack: () -> Unit,
    onCheckNow: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallVerified: () -> Unit
) {
    val ext = LocalVeyraColors.current
    val update = updateState.availableUpdate

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        VeyraSubScreenHeader(
            title = "Application Updates",
            subtitle = "GitHub Releases • ${BuildConfig.GITHUB_RELEASES_OWNER}/${BuildConfig.GITHUB_RELEASES_REPO}",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Installed Build Card
            VeyraSurfaceCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ext.accentCobalt.copy(alpha = 0.14f),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = ext.accentCobalt,
                            modifier = Modifier.padding(11.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Veyra VPN v${updateState.currentVersionName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Installed Build #${updateState.currentVersionCode} • HTTPS Verified",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (updateState.isChecking) {
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { updateState.checkProgress.coerceIn(0.1f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = ext.accentCobalt
                    )
                }

                if (!updateState.statusMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = updateState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (updateState.errorMessage != null) ext.accentError else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onCheckNow,
                    enabled = !updateState.isChecking && updateState.downloadStatus != AppUpdateDownloadStatus.DOWNLOADING,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (updateState.isChecking) "Checking…" else "Check GitHub Releases")
                }
            }

            // Available Release Card
            if (update != null) {
                VeyraSectionLabel("Available Release")
                VeyraSurfaceCard(borderColor = ext.accentCobalt.copy(alpha = 0.45f)) {
                    Text(
                        text = update.releaseTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "v${update.versionName} (Build #${update.versionCode}) • ${GitHubUpdateRepository.formatBytes(update.apkSizeBytes)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = ext.accentCobalt
                    )

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.6f))
                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "Release Notes",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = update.releaseNotes.ifBlank { "Security improvements, stability fixes, and UI enhancements." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ext.surfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Expected SHA-256",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.textMuted
                            )
                            Text(
                                text = update.expectedSha256,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    when (updateState.downloadStatus) {
                        AppUpdateDownloadStatus.IDLE, AppUpdateDownloadStatus.FAILED -> {
                            if (!updateState.downloadError.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    border = BorderStroke(1.dp, ext.accentError.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ErrorOutline,
                                            contentDescription = null,
                                            tint = ext.accentError,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = updateState.downloadError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }

                            Button(
                                onClick = onStartDownload,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.accentCobalt)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Download & Verify APK", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        AppUpdateDownloadStatus.DOWNLOADING -> {
                            Text(
                                text = updateState.downloadStage.ifBlank { "Downloading…" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = ext.accentCobalt
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "${GitHubUpdateRepository.formatBytes(updateState.downloadedBytes)} / ${GitHubUpdateRepository.formatBytes(updateState.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = ext.textMuted
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = onCancelDownload,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel Download")
                            }
                        }

                        AppUpdateDownloadStatus.VERIFIED_READY -> {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.accentConnected.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, ext.accentConnected.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = ext.accentConnected,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Integrity & Signing Key Verified",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ext.accentConnected
                                        )
                                        Text(
                                            text = "SHA-256 and release certificate match installed app.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (!updateState.installError.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = updateState.installError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.accentError
                                )
                            }

                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = onInstallVerified,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ext.accentConnected)
                            ) {
                                Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Install Verified Update", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            // Verification Security Guarantee Card
            VeyraSurfaceCard {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = ext.accentConnected,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Every release downloaded from GitHub is verified against its published SHA-256 digest and checked against Veyra VPN's Android signing certificate before invoking Android's system package installer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
