package app.justread.ui

import androidx.compose.runtime.Composable
import app.justread.ui.theme.LocalNightAppearance

@Composable
fun isNight(): Boolean = LocalNightAppearance.current
