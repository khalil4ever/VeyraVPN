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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.ui.LicenseUiState
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors

@Composable
fun AccountScreen(
    licenseState: LicenseUiState,
    onVerifyNow: () -> Unit,
    onDeactivateLocal: () -> Unit,
    onCopyInfo: (String) -> Unit
) {
    val ext = LocalVeyraColors.current
    val session = licenseState.session
    val clipboard = LocalClipboardManager.current
    var showDeactivateDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Account & License",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Hero License Status Card
        VeyraSurfaceCard(
            borderColor = ext.accentConnected.copy(alpha = 0.45f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ext.accentConnected.copy(alpha = 0.16f),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = ext.accentConnected,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Veyra Licensed Device",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (licenseState.verifiedOnline) {
                            "Active • Verified with licensing server"
                        } else {
                            "Active • Offline grace window"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.accentConnected
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.6f))
            Spacer(Modifier.height(12.dp))

            AccountFieldRow("License Key", session?.keyHint ?: "—")
            AccountFieldRow("License ID", session?.licenseId ?: "—")
            AccountFieldRow("Status", (session?.status ?: "active").uppercase())
            AccountFieldRow("Activated (UTC)", session?.activatedAt?.take(19)?.replace("T", " ") ?: "—")
            AccountFieldRow(
                "Expires (UTC)",
                session?.expiresAt?.take(19)?.replace("T", " ") ?: "Perpetual",
                isLast = true
            )
        }

        // One-Device Binding Info
        VeyraSectionLabel("Device Binding")
        VeyraSurfaceCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Devices,
                    contentDescription = null,
                    tint = ext.accentCobalt,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "One-Device Hardware Vault",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "ID: ${licenseState.installationId.take(20)}…",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        val info = "License ID: ${session?.licenseId ?: "None"}\nInstallation ID: ${licenseState.installationId.take(16)}"
                        clipboard.setText(AnnotatedString(info))
                        onCopyInfo("License & installation reference copied.")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy license reference",
                        tint = ext.accentCobalt,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Your license key is cryptographically bound to this single installation. If you change phones or reinstall Veyra VPN, contact your administrator with your License ID to request a device reset.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Actions
        Button(
            onClick = onVerifyNow,
            enabled = !licenseState.isWorking,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ext.accentCobalt)
        ) {
            if (licenseState.isWorking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text("Verifying…", style = MaterialTheme.typography.labelLarge)
            } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Verify License Online", style = MaterialTheme.typography.labelLarge)
            }
        }

        OutlinedButton(
            onClick = { showDeactivateDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ext.accentError.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.accentError)
        ) {
            Icon(Icons.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sign Out / Switch License Key", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showDeactivateDialog) {
        AlertDialog(
            onDismissRequest = { showDeactivateDialog = false },
            title = { Text("Sign Out of License?") },
            text = {
                Text(
                    "This disconnects any active VPN session and clears the local Keystore token so you can enter another key. " +
                        "Note: Device binding on the server remains intact unless reset by an administrator."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeactivateDialog = false
                        onDeactivateLocal()
                    }
                ) {
                    Text("Sign Out", color = ext.accentError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeactivateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AccountFieldRow(
    label: String,
    value: String,
    isLast: Boolean = false
) {
    val ext = LocalVeyraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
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
