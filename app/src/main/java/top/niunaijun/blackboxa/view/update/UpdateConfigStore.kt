package top.niunaijun.blackboxa.view.update

import android.content.Context
import top.niunaijun.blackboxa.BuildConfig

/**
 * Persists GitHub auto-update configuration (repository, startup check, mirror acceleration, ignored version).
 */
object UpdateConfigStore {

    private const val PREF_NAME = "app_update_config"
    private const val KEY_GITHUB_REPO = "github_repo"
    private const val KEY_AUTO_CHECK = "auto_check_on_launch"
    private const val KEY_USE_MIRROR = "use_download_mirror"
    private const val KEY_MIRROR_PREFIX = "download_mirror_prefix"
    private const val KEY_IGNORED_TAG = "ignored_version_tag"

    const val DEFAULT_MIRROR_PREFIX = "https://gh-proxy.com/"
    const val PLACEHOLDER_REPO = "YOUR_GITHUB_USER/fenshendashi"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getGitHubRepo(context: Context): String {
        val saved = prefs(context).getString(KEY_GITHUB_REPO, null)?.trim()
        if (!saved.isNullOrEmpty()) return saved
        return BuildConfig.UPDATE_GITHUB_REPO
    }

    fun setGitHubRepo(context: Context, repo: String) {
        val cleaned = repo.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix(".git")
            .trim('/')
        prefs(context).edit().putString(KEY_GITHUB_REPO, cleaned).apply()
    }

    fun isRepoConfigured(context: Context): Boolean {
        val repo = getGitHubRepo(context)
        if (repo.isBlank() || repo.equals(PLACEHOLDER_REPO, ignoreCase = true)) return false
        val parts = repo.split("/")
        return parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()
    }

    fun isAutoCheckEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_AUTO_CHECK, true)
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    fun isMirrorEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_USE_MIRROR, false)
    }

    fun setMirrorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_MIRROR, enabled).apply()
    }

    fun getMirrorPrefix(context: Context): String {
        val prefix = prefs(context).getString(KEY_MIRROR_PREFIX, DEFAULT_MIRROR_PREFIX)?.trim()
        return if (prefix.isNullOrEmpty()) DEFAULT_MIRROR_PREFIX else prefix
    }

    fun setMirrorPrefix(context: Context, prefix: String) {
        val normalized = prefix.trim().let {
            if (it.isEmpty()) DEFAULT_MIRROR_PREFIX
            else if (it.endsWith("/")) it else "$it/"
        }
        prefs(context).edit().putString(KEY_MIRROR_PREFIX, normalized).apply()
    }

    fun getIgnoredTag(context: Context): String? {
        return prefs(context).getString(KEY_IGNORED_TAG, null)
    }

    fun setIgnoredTag(context: Context, tag: String?) {
        prefs(context).edit().putString(KEY_IGNORED_TAG, tag).apply()
    }
}
