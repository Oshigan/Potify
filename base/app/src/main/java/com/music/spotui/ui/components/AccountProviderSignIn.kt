package com.music.spotui.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.myspoti.api.account.AccountProviders
import app.myspoti.engine.R

/** The name of an account provider, as the service writes it (never translated), or "None". */
@Composable
fun accountProviderLabel(id: String): String = when (id) {
    AccountProviders.SPOTIFY -> "Spotify"
    AccountProviders.DEEZER -> "Deezer"
    else -> stringResource(R.string.settings_account_provider_none)
}
