package top.niunaijun.blackboxa.view.fake

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import cbfg.rvadapter.RVAdapter
import com.afollestad.materialdialogs.MaterialDialog
import com.ferfalk.simplesearchview.SimpleSearchView
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.bean.FakeLocationBean
import top.niunaijun.blackboxa.databinding.ActivityFakeManagerBinding
import top.niunaijun.blackboxa.util.InjectionUtil
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.util.toast
import top.niunaijun.blackboxa.view.base.BaseActivity
import java.util.Locale

class FakeManagerActivity : BaseActivity() {
    val TAG: String = "FakeManagerActivity"

    private val viewBinding: ActivityFakeManagerBinding by inflate()

    private lateinit var mAdapter: RVAdapter<FakeLocationBean>

    private lateinit var viewModel: FakeLocationViewModel

    private var appList: List<FakeLocationBean> = ArrayList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)

        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.fake_location, true)

        mAdapter = RVAdapter<FakeLocationBean>(this, FakeLocationAdapter())
            .bind(viewBinding.recyclerView)
            .setItemClickListener { _, data, _ ->
                val intent = Intent(this, FollowMyLocationOverlay::class.java).apply {
                    putExtra(FollowMyLocationOverlay.EXTRA_LOCATION, data.fakeLocation)
                    putExtra(FollowMyLocationOverlay.EXTRA_PKG, data.packageName)
                    putExtra(FollowMyLocationOverlay.EXTRA_APP_NAME, data.name)
                    putExtra(FollowMyLocationOverlay.EXTRA_USER_ID, currentUserID())
                    putExtra(FollowMyLocationOverlay.EXTRA_GLOBAL_MODE, false)
                }
                locationResult.launch(intent)
            }
            .setItemLongClickListener { _, item, position ->
                showAppLocationOptions(item, position)
            }

        viewBinding.recyclerView.layoutManager = LinearLayoutManager(this)

        initGlobalControls()
        initSearchView()
        initViewModel()
    }

    override fun onResume() {
        super.onResume()
        refreshGlobalCard()
    }

    private fun initGlobalControls() {
        viewBinding.btnPickGlobalLocation.setOnClickListener {
            val globalLoc = BLocationManager.get().globalLocation
            val intent = Intent(this, FollowMyLocationOverlay::class.java).apply {
                putExtra(FollowMyLocationOverlay.EXTRA_LOCATION, globalLoc)
                putExtra(FollowMyLocationOverlay.EXTRA_USER_ID, currentUserID())
                putExtra(FollowMyLocationOverlay.EXTRA_GLOBAL_MODE, true)
            }
            locationResult.launch(intent)
        }

        viewBinding.btnToggleJoystick.setOnClickListener {
            if (LocationJoystickService.isRunning) {
                LocationJoystickService.stop(this)
                toast(getString(R.string.joystick_stopped))
                refreshGlobalCard()
                return@setOnClickListener
            }

            if (!LocationJoystickService.canDrawOverlays(this)) {
                toast(getString(R.string.joystick_need_overlay_permission))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
                return@setOnClickListener
            }

            val globalLoc = BLocationManager.get().globalLocation
            if (globalLoc == null || globalLoc.isEmpty()) {
                toast(getString(R.string.fake_pick_global_first))
                return@setOnClickListener
            }

            LocationJoystickService.start(
                context = this,
                userId = currentUserID(),
                pkg = null,
                globalMode = true,
                lat = globalLoc.latitude,
                lng = globalLoc.longitude
            )
            toast(getString(R.string.joystick_started))
            refreshGlobalCard()
        }

        viewBinding.btnApplyGlobalAll.setOnClickListener {
            val globalLoc = BLocationManager.get().globalLocation
            if (globalLoc == null || globalLoc.isEmpty()) {
                toast(getString(R.string.fake_pick_global_first))
                return@setOnClickListener
            }
            if (appList.isEmpty()) {
                toast(getString(R.string.empty_empty))
                return@setOnClickListener
            }
            appList.forEach { app ->
                BLocationManager.get().setPattern(currentUserID(), app.packageName, BLocationManager.GLOBAL_MODE)
            }
            toast(getString(R.string.fake_applied_all_global, appList.size))
            loadAppList()
        }

        refreshGlobalCard()
    }

    private fun refreshGlobalCard() {
        val globalLoc = BLocationManager.get().globalLocation
        if (globalLoc == null || globalLoc.isEmpty()) {
            viewBinding.tvGlobalLocationStatus.text = getString(R.string.fake_global_unset)
        } else {
            viewBinding.tvGlobalLocationStatus.text = String.format(
                Locale.US,
                "全局坐标 (WGS-84): %.6f, %.6f",
                globalLoc.latitude,
                globalLoc.longitude
            )
        }
        viewBinding.btnToggleJoystick.text = if (LocationJoystickService.isRunning) {
            getString(R.string.fake_stop_joystick)
        } else {
            getString(R.string.fake_start_joystick)
        }
    }

    private fun showAppLocationOptions(item: FakeLocationBean, position: Int) {
        MaterialDialog(this).show {
            title(text = item.name)
            message(text = getString(R.string.close_app_fake_location, item.name))
            negativeButton(R.string.cancel)
            neutralButton(R.string.fake_use_global_mode) {
                val globalLoc = BLocationManager.get().globalLocation
                if (globalLoc == null || globalLoc.isEmpty()) {
                    toast(getString(R.string.fake_pick_global_first))
                } else {
                    BLocationManager.get().setPattern(currentUserID(), item.packageName, BLocationManager.GLOBAL_MODE)
                    item.fakeLocationPattern = BLocationManager.GLOBAL_MODE
                    item.fakeLocation = globalLoc
                    mAdapter.replaceAt(position, item)
                }
            }
            positiveButton(R.string.close_fake_location) {
                BLocationManager.disableFakeLocation(currentUserID(), item.packageName)
                toast(getString(R.string.close_fake_location_success, item.name))
                item.fakeLocationPattern = BLocationManager.CLOSE_MODE
                mAdapter.replaceAt(position, item)
            }
        }
    }

    private fun initSearchView() {
        viewBinding.searchView.setOnQueryTextListener(object :
            SimpleSearchView.OnQueryTextListener {
            override fun onQueryTextChange(newText: String): Boolean {
                filterApp(newText)
                return true
            }

            override fun onQueryTextCleared(): Boolean = true

            override fun onQueryTextSubmit(query: String): Boolean = true
        })
    }

    private fun initViewModel() {
        viewModel = ViewModelProvider(this, InjectionUtil.getFakeLocationFactory()).get(
            FakeLocationViewModel::class.java
        )
        loadAppList()
        viewBinding.toolbarLayout.toolbar.setTitle(R.string.fake_location)

        viewModel.appsLiveData.observe(this) {
            if (it != null) {
                this.appList = it
                viewBinding.searchView.setQuery("", false)
                filterApp("")
                if (it.isNotEmpty()) {
                    viewBinding.stateView.showContent()
                } else {
                    viewBinding.stateView.showEmpty()
                }
            }
        }
    }

    private fun loadAppList() {
        viewBinding.stateView.showLoading()
        viewModel.getInstallAppList(currentUserID())
    }

    private val locationResult =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                it.data?.let { data ->
                    val latitude = data.getDoubleExtra(FollowMyLocationOverlay.RESULT_LATITUDE, 0.0)
                    val longitude = data.getDoubleExtra(FollowMyLocationOverlay.RESULT_LONGITUDE, 0.0)
                    val isGlobal = data.getBooleanExtra(FollowMyLocationOverlay.EXTRA_GLOBAL_MODE, false)
                    val pkg = data.getStringExtra(FollowMyLocationOverlay.EXTRA_PKG)

                    val bLocation = BLocation(latitude, longitude)
                    if (isGlobal) {
                        BLocationManager.get().setGlobalLocation(bLocation)
                        toast(getString(R.string.set_location,
                            String.format(Locale.US, "%.5f", latitude),
                            String.format(Locale.US, "%.5f", longitude)))
                    } else if (!pkg.isNullOrEmpty()) {
                        viewModel.setPattern(currentUserID(), pkg, BLocationManager.OWN_MODE)
                        viewModel.setLocation(currentUserID(), pkg, bLocation)
                        toast(getString(R.string.set_location,
                            String.format(Locale.US, "%.5f", latitude),
                            String.format(Locale.US, "%.5f", longitude)))
                    }

                    refreshGlobalCard()
                    loadAppList()
                }
            }
        }

    private fun filterApp(newText: String) {
        val newList = this.appList.filter {
            it.name.contains(newText, true) or it.packageName.contains(newText, true)
        }
        mAdapter.setItems(newList)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (viewBinding.searchView.isSearchOpen) {
            viewBinding.searchView.closeSearch()
        } else {
            super.onBackPressed()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.menu_search, menu)
        val item = menu!!.findItem(R.id.list_search)
        viewBinding.searchView.setMenuItem(item)
        return true
    }

    companion object {
        fun start(context: Context, userId: Int = 0) {
            val intent = Intent(context, FakeManagerActivity::class.java)
            intent.putExtra("userID", userId)
            context.startActivity(intent)
        }
    }
}
