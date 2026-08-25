package cn.ppps.forwarder.fragment

import android.content.Intent
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import cn.ppps.forwarder.R
import cn.ppps.forwarder.activity.MainActivity
import cn.ppps.forwarder.core.BaseFragment
import cn.ppps.forwarder.database.AppDatabase
import cn.ppps.forwarder.databinding.FragmentRuntimeSettingsBinding
import cn.ppps.forwarder.service.ForegroundService
import cn.ppps.forwarder.service.NotificationService
import cn.ppps.forwarder.utils.ACTION_START
import cn.ppps.forwarder.utils.CommonUtils
import cn.ppps.forwarder.utils.KeepAliveUtils
import cn.ppps.forwarder.utils.SettingUtils
import cn.ppps.forwarder.utils.TYPE_BARK
import cn.ppps.forwarder.utils.XToastUtils
import com.hjq.permissions.OnPermissionCallback
import com.hjq.permissions.XXPermissions
import com.hjq.permissions.permission.PermissionLists
import com.hjq.permissions.permission.base.IPermission
import com.xuexiang.xpage.annotation.Page
import com.xuexiang.xui.widget.actionbar.TitleBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Page(name = "运行设置")
class RuntimeSettingsFragment : BaseFragment<FragmentRuntimeSettingsBinding?>() {

    private var updatingNotificationSwitch = false

    override fun viewBindingInflate(
        inflater: LayoutInflater,
        container: ViewGroup,
    ): FragmentRuntimeSettingsBinding =
        FragmentRuntimeSettingsBinding.inflate(inflater, container, false)

    override fun initTitle(): TitleBar? {
        return super.initTitle()!!.setImmersive(false).apply {
            setTitle(R.string.menu_runtime_settings)
        }
    }

    override fun initViews() {
        binding!!.cardNotification.setOnClickListener { toggleNotificationBridge() }
        binding!!.switchNotification.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingNotificationSwitch && isChecked != isNotificationBridgeEnabled()) {
                toggleNotificationBridge()
            }
        }
        binding!!.cardService.setOnClickListener { ensureForegroundService() }
        binding!!.cardBattery.setOnClickListener {
            runCatching { KeepAliveUtils.ignoreBatteryOptimization(requireActivity()) }
                .onFailure { XToastUtils.error(R.string.unsupport) }
        }
        binding!!.cardBark.setOnClickListener {
            val intent = Intent(requireContext(), MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_PRIMARY_PAGE, MainActivity.PRIMARY_BARK)
            }
            startActivity(intent)
            requireActivity().finish()
        }
        refreshStatus()
    }

    private fun isNotificationBridgeEnabled(): Boolean =
        CommonUtils.isNotificationListenerServiceEnabled(requireContext()) &&
            SettingUtils.enableAppNotify

    override fun onResume() {
        super.onResume()
        if (binding != null) refreshStatus()
    }

    private fun toggleNotificationBridge() {
        if (SettingUtils.enableAppNotify && CommonUtils.isNotificationListenerServiceEnabled(requireContext())) {
            SettingUtils.enableAppNotify = false
            refreshStatus()
            return
        }

        XXPermissions.with(this)
            .permission(
                PermissionLists.getBindNotificationListenerServicePermission(
                    NotificationService::class.java
                )
            )
            .permission(PermissionLists.getPostNotificationsPermission())
            .request(object : OnPermissionCallback {
                override fun onResult(
                    grantedList: MutableList<IPermission>,
                    deniedList: MutableList<IPermission>,
                ) {
                    if (deniedList.isNotEmpty()) {
                        SettingUtils.enableAppNotify = false
                        XToastUtils.error(R.string.tips_notification_listener)
                    } else {
                        SettingUtils.enableAppNotify = true
                        ensureForegroundService()
                    }
                    refreshStatus()
                }
            })
    }

    private fun ensureForegroundService() {
        if (ForegroundService.isRunning) {
            XToastUtils.info(R.string.runtime_service_running)
            return
        }
        val intent = Intent(requireContext(), ForegroundService::class.java).apply {
            action = ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(requireContext(), intent)
        } else {
            requireContext().startService(intent)
        }
        binding!!.root.postDelayed({ if (binding != null) refreshStatus() }, 500)
    }

    private fun refreshStatus() {
        val notificationGranted = CommonUtils.isNotificationListenerServiceEnabled(requireContext())
        val bridgeEnabled = notificationGranted && SettingUtils.enableAppNotify
        binding!!.notificationStatus.text = getString(
            when {
                bridgeEnabled && NotificationService.listenerConnected -> R.string.runtime_notification_enabled
                bridgeEnabled -> R.string.runtime_notification_disconnected
                notificationGranted -> R.string.runtime_notification_paused
                else -> R.string.runtime_notification_missing
            }
        )
        updatingNotificationSwitch = true
        binding!!.switchNotification.isChecked = bridgeEnabled
        updatingNotificationSwitch = false
        binding!!.notificationAction.setText(
            if (bridgeEnabled) R.string.status_enabled else R.string.status_disabled
        )
        binding!!.notificationAction.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (bridgeEnabled) R.color.notifybridge_success else R.color.notifybridge_warning,
            )
        )
        binding!!.serviceStatus.setText(
            if (ForegroundService.isRunning) R.string.runtime_service_running else R.string.runtime_service_stopped
        )
        binding!!.serviceAction.setText(
            if (ForegroundService.isRunning) R.string.status_running else R.string.runtime_start_service
        )
        val batteryReady = KeepAliveUtils.isIgnoreBatteryOptimization(requireActivity())
        binding!!.batteryStatus.setText(
            if (batteryReady) R.string.runtime_battery_ready else R.string.runtime_battery_missing
        )
        binding!!.batteryAction.setText(
            if (batteryReady) R.string.status_enabled else R.string.action_check_settings
        )

        viewLifecycleOwner.lifecycleScope.launch {
            val barkCount = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(requireContext().applicationContext)
                    .senderDao().countEnabledByType(TYPE_BARK)
            }
            if (binding == null) return@launch
            binding!!.barkStatus.text = if (barkCount > 0) {
                resources.getQuantityString(R.plurals.status_bark_configured, barkCount, barkCount)
            } else {
                getString(R.string.runtime_bark_missing)
            }
        }
    }
}
