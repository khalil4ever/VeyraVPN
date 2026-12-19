package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.AegisVpnApp
import com.example.ui.VpnViewModel

class MainActivity : ComponentActivity() {
    private val vpnViewModel: VpnViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AegisVpnApp(viewModel = vpnViewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        vpnViewModel.verifyLicenseIfDue()
        vpnViewModel.checkForConfigUpdateIfDue()
        vpnViewModel.checkForAppUpdateIfDue()
    }
}
