package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Https
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.ui.components.VeyraSubScreenHeader
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.theme.LocalVeyraColors

@Composable
fun PrivacySecurityScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        VeyraSubScreenHeader(
            title = "Privacy & Security",
            subtitle = "Cryptographic architecture & data practices",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SecurityHighlightCard(
                icon = Icons.Rounded.Fingerprint,
                title = "Privacy-First One-Device Licensing",
                body = "Godki 5.0 VPN generates a cryptographically random installation identifier stored inside an Android Keystore AES-256-GCM vault. We never collect IMEI numbers, phone numbers, SIM identifiers, or contact data."
            )
            SecurityHighlightCard(
                icon = Icons.Rounded.Https,
                title = "HTTPS-Only API Communication",
                body = "All license activations, session verifications, encrypted server feed syncs, and GitHub Releases checks use TLS/HTTPS exclusively. Android cleartext HTTP traffic is blocked via network_security_config.xml."
            )
            SecurityHighlightCard(
                icon = Icons.Rounded.Verified,
                title = "Signed & Checksummed App Updates",
                body = "Updates fetched from GitHub Releases are verified against their SHA-256 checksum AND matched against Godki 5.0 VPN's installed APK signing certificate before Android's package installer is opened."
            )
            SecurityHighlightCard(
                icon = Icons.Rounded.Shield,
                title = "Encrypted Tunnel & Zero Plaintext Key Storage",
                body = "VPN server configurations are encrypted in transit with AES-256-GCM. On the licensing backend, license keys and device identifiers are stored only as HMAC-SHA256 digests — never in plaintext."
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SecurityHighlightCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    val ext = LocalVeyraColors.current
    VeyraSurfaceCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ext.accentConnected,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
