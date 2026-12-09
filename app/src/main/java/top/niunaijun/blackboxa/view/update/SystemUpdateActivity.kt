package top.niunaijun.blackboxa.view.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivitySystemUpdateBinding
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.util.toast
import top.niunaijun.blackboxa.view.base.BaseActivity
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-app "System & Update" screen styled after the clean card layout:
 * checks GitHub Releases, displays release notes, downloads the ABI-matched APK with live progress,
 * and triggers Android's package installer via FileProvider.
 */
class SystemUpdateActivity : BaseActivity() {

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, SystemUpdateActivity::class.java)
            context.startActivity(intent)
        }
    }

    private val binding: ActivitySystemUpdateBinding by inflate()
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val cancelDownloadFlag = AtomicBoolean(false)

    private var latestRelease: GitHubUpdateManager.ReleaseInfo? = null
    private var pendingInstallFile: File? = null
    private var isDownloading: Boolean = false

    private val unknownSourcesLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val file = pendingInstallFile
            if (file != null && file.exists() && GitHubUpdateManager.canRequestPackageInstalls(this)) {
                pendingInstallFile = null
                GitHubUpdateManager.installApk(this, file)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        initToolbar(binding.toolbarLayout.toolbar, R.string.system_and_update, true)
        initViews()
        performCheckUpdate()
    }

    private fun initViews() {
        val currentVersion = GitHubUpdateManager.getCurrentVersionName()
        binding.tvCardHeader.text = getString(R.string.update_card_title_fmt, currentVersion)

        refreshConfigSection()

        binding.btnCheckNow.setOnClickListener {
            if (!isDownloading) {
                performCheckUpdate()
            }
        }

        binding.btnPrimaryAction.setOnClickListener {
            if (isDownloading) {
                cancelDownloadFlag.set(true)
                return@setOnClickListener
            }
            val info = latestRelease ?: return@setOnClickListener
            val apk = info.bestApk
            if (apk == null) {
                openReleaseInBrowser(info.htmlUrl)
                return@setOnClickListener
            }
            if (GitHubUpdateManager.isApkAlreadyDownloaded(this, apk)) {
                triggerInstall(GitHubUpdateManager.getDownloadedApkFile(this, apk))
            } else {
                startDownload(apk)
            }
        }

        binding.btnOpenBrowserRelease.setOnClickListener {
            latestRelease?.let { openReleaseInBrowser(it.htmlUrl) }
        }

        binding.btnEditRepo.setOnClickListener {
            showEditRepoDialog()
        }

        binding.switchAutoCheck.setOnCheckedChangeListener { _, isChecked ->
            UpdateConfigStore.setAutoCheckEnabled(this, isChecked)
        }

        binding.switchMirrorProxy.setOnCheckedChangeListener { _, isChecked ->
            UpdateConfigStore.setMirrorEnabled(this, isChecked)
        }
    }

    private fun refreshConfigSection() {
        binding.tvRepoValue.text = UpdateConfigStore.getGitHubRepo(this)
        binding.switchAutoCheck.isChecked = UpdateConfigStore.isAutoCheckEnabled(this)
        binding.switchMirrorProxy.isChecked = UpdateConfigStore.isMirrorEnabled(this)
    }

    private fun performCheckUpdate() {
        binding.btnCheckNow.isEnabled = false
        binding.btnPrimaryAction.isEnabled = false
        binding.tvUpdateBanner.text = getString(R.string.update_banner_checking)
        binding.tvVersionSummary.text = getString(R.string.update_checking)

        ioExecutor.execute {
            val result = GitHubUpdateManager.checkLatestRelease(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.btnCheckNow.isEnabled = true
                when (result) {
                    is GitHubUpdateManager.CheckResult.Success -> renderReleaseInfo(result.info)
                    is GitHubUpdateManager.CheckResult.Error -> renderError(result.message)
                }
            }
        }
    }

    private fun renderReleaseInfo(info: GitHubUpdateManager.ReleaseInfo) {
        latestRelease = info
        binding.btnOpenBrowserRelease.visibility = View.VISIBLE
        binding.tvReleaseTitle.text = getString(R.string.update_release_notes_title_fmt, info.title)
        binding.tvReleaseBody.text = info.body.ifEmpty { getString(R.string.update_notes_empty) }

        val apk = info.bestApk
        val assetMeta = if (apk != null) {
            " (${apk.name} · ${GitHubUpdateManager.formatSize(apk.sizeBytes)})"
        } else {
            ""
        }

        if (info.hasUpdate) {
            binding.tvUpdateBanner.text = getString(R.string.update_banner_new_version, info.tagName)
            binding.tvVersionSummary.text = getString(R.string.update_status_new_version, info.tagName, assetMeta)
            binding.btnPrimaryAction.isEnabled = true
            binding.btnPrimaryAction.text = when {
                apk == null -> getString(R.string.update_open_github_btn)
                GitHubUpdateManager.isApkAlreadyDownloaded(this, apk) -> getString(R.string.update_install_now)
                else -> getString(R.string.update_download_now)
            }
        } else {
            val current = GitHubUpdateManager.getCurrentVersionName()
            binding.tvUpdateBanner.text = getString(R.string.update_banner_latest, current)
            binding.tvVersionSummary.text = getString(R.string.update_status_latest, info.tagName, assetMeta)
            if (apk != null) {
                binding.btnPrimaryAction.isEnabled = true
                binding.btnPrimaryAction.text = if (GitHubUpdateManager.isApkAlreadyDownloaded(this, apk)) {
                    getString(R.string.update_install_now)
                } else {
                    getString(R.string.update_redownload)
                }
            } else {
                binding.btnPrimaryAction.isEnabled = false
                binding.btnPrimaryAction.text = getString(R.string.update_already_latest)
            }
        }
    }

    private fun renderError(message: String) {
        latestRelease = null
        binding.btnOpenBrowserRelease.visibility = View.GONE
        binding.tvUpdateBanner.text = message
        binding.tvVersionSummary.text = message
        binding.btnPrimaryAction.isEnabled = false
        binding.btnPrimaryAction.text = getString(R.string.update_download_now)
    }

    private fun startDownload(asset: GitHubUpdateManager.ReleaseAsset) {
        isDownloading = true
        cancelDownloadFlag.set(false)
        binding.btnCheckNow.isEnabled = false
        binding.btnPrimaryAction.isEnabled = true
        binding.btnPrimaryAction.text = getString(R.string.update_cancel_download)
        binding.downloadProgressGroup.visibility = View.VISIBLE
        binding.progressDownload.isIndeterminate = asset.sizeBytes <= 0
        binding.progressDownload.progress = 0
        binding.tvDownloadProgress.text = getString(R.string.update_downloading_prepare)

        ioExecutor.execute {
            GitHubUpdateManager.downloadApk(
                context = this,
                asset = asset,
                cancelFlag = cancelDownloadFlag,
                callback = object : GitHubUpdateManager.DownloadCallback {
                    override fun onProgress(downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (totalBytes > 0) {
                                val percent = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                binding.progressDownload.isIndeterminate = false
                                binding.progressDownload.progress = percent
                                val speedStr = if (speedBytesPerSec > 0) {
                                    " · ${GitHubUpdateManager.formatSize(speedBytesPerSec)}/s"
                                } else ""
                                binding.tvDownloadProgress.text = String.format(
                                    Locale.US,
                                    "正在下载 %d%%  (%s / %s)%s",
                                    percent,
                                    GitHubUpdateManager.formatSize(downloadedBytes),
                                    GitHubUpdateManager.formatSize(totalBytes),
                                    speedStr
                                )
                            } else {
                                binding.tvDownloadProgress.text =
                                    "已下载 ${GitHubUpdateManager.formatSize(downloadedBytes)}"
                            }
                        }
                    }

                    override fun onSuccess(apkFile: File) {
                        runOnUiThread {
                            isDownloading = false
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            binding.btnCheckNow.isEnabled = true
                            binding.progressDownload.isIndeterminate = false
                            binding.progressDownload.progress = 100
                            binding.tvDownloadProgress.text = getString(R.string.update_download_complete)
                            binding.btnPrimaryAction.text = getString(R.string.update_install_now)
                            triggerInstall(apkFile)
                        }
                    }

                    override fun onError(message: String) {
                        runOnUiThread {
                            isDownloading = false
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            binding.btnCheckNow.isEnabled = true
                            binding.downloadProgressGroup.visibility = View.GONE
                            binding.btnPrimaryAction.text = getString(R.string.update_download_now)
                            toast(getString(R.string.update_download_failed, message))
                        }
                    }

                    override fun onCancelled() {
                        runOnUiThread {
                            isDownloading = false
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            binding.btnCheckNow.isEnabled = true
                            binding.downloadProgressGroup.visibility = View.GONE
                            binding.btnPrimaryAction.text = getString(R.string.update_download_now)
                            toast(getString(R.string.update_download_cancelled))
                        }
                    }
                }
            )
        }
    }

    private fun triggerInstall(apkFile: File) {
        if (!GitHubUpdateManager.canRequestPackageInstalls(this)) {
            pendingInstallFile = apkFile
            toast(getString(R.string.update_need_install_permission))
            unknownSourcesLauncher.launch(GitHubUpdateManager.createUnknownSourcesSettingsIntent(this))
            return
        }
        GitHubUpdateManager.installApk(this, apkFile)
    }

    private fun showEditRepoDialog() {
        val input = EditText(this).apply {
            hint = "例如：yourname/fenshendashi"
            setText(UpdateConfigStore.getGitHubRepo(this@SystemUpdateActivity))
        }
        val wrapper = LinearLayout(this).apply {
            setPadding(48, 24, 48, 12)
            addView(
                input,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.update_github_repo_label)
            .setMessage(R.string.update_repo_dialog_hint)
            .setView(wrapper)
            .setPositiveButton(R.string.done) { _, _ ->
                UpdateConfigStore.setGitHubRepo(this, input.text.toString())
                refreshConfigSection()
                performCheckUpdate()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openReleaseInBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        cancelDownloadFlag.set(true)
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
