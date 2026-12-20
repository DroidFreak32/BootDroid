package win.droidfreak32.bootdroid.data

import android.content.Context
import android.content.SharedPreferences

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var imageDirectories: List<String>
        get() {
            val saved = prefs.getString(KEY_IMAGE_DIRS, null)
            if (saved.isNullOrBlank()) return DEFAULT_DIRECTORIES
            return saved.split('\n').map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { DEFAULT_DIRECTORIES }
        }
        set(value) {
            val cleaned = value.map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }.distinct()
            prefs.edit().putString(KEY_IMAGE_DIRS, cleaned.joinToString("\n")).apply()
        }

    var keepAdbDefault: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ADB_DEFAULT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_KEEP_ADB_DEFAULT, value).apply()
        }

    var scanSubdirectories: Boolean
        get() = prefs.getBoolean(KEY_SCAN_SUBDIRS, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SCAN_SUBDIRS, value).apply()
        }

    var dynamicColor: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_COLOR, true)
        set(value) {
            prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, value).apply()
        }

    var themeMode: AppThemeMode
        get() {
            val raw = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
            return AppThemeMode.entries.firstOrNull { it.name == raw } ?: AppThemeMode.SYSTEM
        }
        set(value) {
            prefs.edit().putString(KEY_THEME_MODE, value.name).apply()
        }

    var amoledBlack: Boolean
        get() = prefs.getBoolean(KEY_AMOLED_BLACK, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AMOLED_BLACK, value).apply()
        }

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "bootdroid_prefs"
        private const val KEY_IMAGE_DIRS = "image_directories"
        private const val KEY_KEEP_ADB_DEFAULT = "keep_adb_default"
        private const val KEY_SCAN_SUBDIRS = "scan_subdirectories"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AMOLED_BLACK = "amoled_black"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"

        val DEFAULT_DIRECTORIES = listOf(
            "/storage/emulated/0/Download/BootDroid",
        )
    }
}
