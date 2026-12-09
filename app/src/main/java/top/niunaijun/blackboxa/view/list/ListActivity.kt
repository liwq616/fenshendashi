package top.niunaijun.blackboxa.view.list

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.InputMethodManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import cbfg.rvadapter.RVAdapter
import com.afollestad.materialdialogs.MaterialDialog
import com.ferfalk.simplesearchview.SimpleSearchView
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.bean.InstalledAppBean
import top.niunaijun.blackboxa.databinding.ActivityListBinding
import top.niunaijun.blackboxa.util.InjectionUtil
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.view.base.BaseActivity

class ListActivity : BaseActivity() {

    private val viewBinding: ActivityListBinding by inflate()

    private lateinit var mAdapter: RVAdapter<InstalledAppBean>

    private lateinit var viewModel: ListViewModel

    private var appList: List<InstalledAppBean> = ArrayList()
    private var currentUserId: Int = 0
    private var hasPromptedAppListPermission: Boolean = false
    private var needReloadOnResume: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)

        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.installed_app, true)

        mAdapter =
                RVAdapter<InstalledAppBean>(this, ListAdapter())
                        .bind(viewBinding.recyclerView)
                        .setItemClickListener { _, item, _ -> finishWithResult(item.packageName) }

        viewBinding.recyclerView.layoutManager = LinearLayoutManager(this)

        currentUserId = intent.getIntExtra("userID", 0)

        initSearchView()
        initViewModel()
        requestInstalledAppsPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        if (needReloadOnResume) {
            needReloadOnResume = false
            viewModel.getInstallAppList(currentUserId)
        }
    }

    private fun requestInstalledAppsPermissionIfNeeded() {
        try {
            // Xiaomi HyperOS / MIUI and China MSA devices require runtime GET_INSTALLED_APPS permission
            val pmInfo = try {
                packageManager.getPermissionInfo(PERMISSION_GET_INSTALLED_APPS, 0)
            } catch (_: Exception) {
                null
            }
            if (pmInfo != null &&
                ContextCompat.checkSelfPermission(this, PERMISSION_GET_INSTALLED_APPS) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(PERMISSION_GET_INSTALLED_APPS),
                    REQ_GET_INSTALLED_APPS
                )
            }
        } catch (_: Exception) {
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_GET_INSTALLED_APPS) {
            viewModel.getInstallAppList(currentUserId)
        }
    }

    private fun initSearchView() {
        viewBinding.searchView.setOnQueryTextListener(
                object : SimpleSearchView.OnQueryTextListener {
                    override fun onQueryTextChange(newText: String): Boolean {
                        filterApp(newText)
                        return true
                    }

                    override fun onQueryTextCleared(): Boolean {
                        filterApp("")
                        return true
                    }

                    override fun onQueryTextSubmit(query: String): Boolean {
                        filterApp(query)
                        return true
                    }
                }
        )
    }

    private fun initViewModel() {
        viewModel =
                ViewModelProvider(this, InjectionUtil.getListFactory())
                        .get(ListViewModel::class.java)
        viewModel.getInstallAppList(currentUserId)
        viewBinding.toolbarLayout.toolbar.setTitle(R.string.installed_app)

        viewModel.loadingLiveData.observe(this) {
            if (it) {
                viewBinding.stateView.showLoading()
            } else {
                viewBinding.stateView.showContent()
            }
        }

        viewModel.appsLiveData.observe(this) {
            if (it != null) {
                this.appList = it
                viewBinding.searchView.setQuery("", false)
                filterApp("")
                if (it.isNotEmpty()) {
                    viewBinding.stateView.showContent()
                } else {
                    viewBinding.stateView.showEmpty()
                    maybeShowAppListPermissionGuide()
                }
            }
        }
    }

    private fun maybeShowAppListPermissionGuide() {
        if (hasPromptedAppListPermission) return
        hasPromptedAppListPermission = true
        MaterialDialog(this).show {
            title(R.string.app_list_perm_title)
            message(R.string.app_list_perm_message)
            positiveButton(R.string.app_list_perm_go_settings) {
                needReloadOnResume = true
                openAppSettings()
            }
            negativeButton(R.string.cancel)
        }
    }

    private fun openAppSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun filterApp(newText: String) {
        val query = newText.trim()
        val newList = if (query.isEmpty()) {
            this.appList
        } else {
            this.appList.filter {
                it.name.contains(query, true) || it.packageName.contains(query, true)
            }
        }
        mAdapter.setItems(newList)
    }

    private val openDocumentedResult =
            registerForActivityResult(ActivityResultContracts.GetContent()) {
                it?.run { finishWithResult(it.toString()) }
            }

    private fun finishWithResult(source: String) {
        intent.putExtra("source", source)
        setResult(Activity.RESULT_OK, intent)
        val imm: InputMethodManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        window.peekDecorView()?.run { imm.hideSoftInputFromWindow(windowToken, 0) }
        finish()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (viewBinding.searchView.isSearchOpen) {
            viewBinding.searchView.closeSearch()
        } else {
            super.onBackPressed()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.list_choose -> {
                openDocumentedResult.launch("application/vnd.android.package-archive")
            }
            R.id.list_refresh -> {
                hasPromptedAppListPermission = false
                viewModel.getInstallAppList(currentUserId)
            }
        }
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.menu_list, menu)
        val item = menu!!.findItem(R.id.list_search)
        viewBinding.searchView.setMenuItem(item)
        return true
    }

    companion object {
        private const val PERMISSION_GET_INSTALLED_APPS = "com.android.permission.GET_INSTALLED_APPS"
        private const val REQ_GET_INSTALLED_APPS = 2001

        fun start(context: Context) {
            val intent = Intent(context, ListActivity::class.java)
            context.startActivity(intent)
        }
    }
}
