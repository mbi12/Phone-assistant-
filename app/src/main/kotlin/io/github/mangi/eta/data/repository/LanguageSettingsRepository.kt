package io.github.mangi.eta.data.repository

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import java.util.Locale

class LanguageSettingsRepository(context: Context) {
    private val appContext = context.applicationContext

    val supportedLocales: List<Locale> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching {
            requireNotNull(LocaleConfig(appContext).supportedLocales)
                .let { locales -> List(locales.size()) { locales[it] } }
        }.getOrDefault(emptyList())
    } else {
        emptyList()
    }

    val isSupportedOnDevice: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        supportedLocales.isNotEmpty()

    fun selectedLocale(): Locale? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val localeManager = appContext.getSystemService(LocaleManager::class.java) ?: return null
        return localeManager.applicationLocales
            .takeIf { !it.isEmpty }
            ?.get(0)
    }

    fun selectLocale(locale: Locale?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val localeManager = appContext.getSystemService(LocaleManager::class.java) ?: return
        require(locale == null || locale in supportedLocales)
        val locales = if (locale == null) LocaleList.getEmptyLocaleList() else LocaleList(locale)
        // 系统统一保存应用语言并分发配置变更，避免与系统设置形成两份偏好。
        if (localeManager.applicationLocales != locales) {
            localeManager.applicationLocales = locales
        }
    }
}
