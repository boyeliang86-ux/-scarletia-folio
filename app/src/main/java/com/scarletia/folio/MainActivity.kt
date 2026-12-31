package com.scarletia.folio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.scarletia.folio.domain.model.ThemePreference
import com.scarletia.folio.ui.FolioRoot
import com.scarletia.folio.ui.theme.FolioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FolioApp).container
        setContent {
            val settings by container.settings.collectAsState()
            val dark = when (settings.theme) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            FolioTheme(darkTheme = dark) {
                FolioRoot(container)
            }
        }
    }
}
