package com.mbox.app.ads

import android.content.Context
import android.content.Intent
import com.mbox.app.activities.StartupAdActivity
import com.mbox.app.models.AdsConfig
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants

object SmartLinkAdManager {

    @Volatile
    private var startupAdShownInSession = false

    fun resetSessionFlag() {
        startupAdShownInSession = false
    }

    fun shouldShowStartupAd(adsConfig: AdsConfig): Boolean {
        if (startupAdShownInSession) return false
        if (!adsConfig.enabled || !adsConfig.showOnAppLaunch) return false
        return InputValidator.isSafeWebUrl(adsConfig.smartLinkUrl)
    }

    fun createLaunchIntent(context: Context, adsConfig: AdsConfig): Intent {
        startupAdShownInSession = true
        return Intent(context, StartupAdActivity::class.java).apply {
            putExtra(Constants.EXTRA_SMARTLINK_URL, adsConfig.smartLinkUrl.trim())
            putExtra(Constants.EXTRA_COUNTDOWN_SEC, adsConfig.countdownSeconds.coerceIn(3, 60))
            putExtra(Constants.EXTRA_SKIP_ENABLED, adsConfig.skipEnabled)
        }
    }
}
