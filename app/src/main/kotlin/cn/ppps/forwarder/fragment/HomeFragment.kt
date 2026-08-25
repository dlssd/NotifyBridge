package cn.ppps.forwarder.fragment

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import cn.ppps.forwarder.R
import cn.ppps.forwarder.activity.MainActivity
import cn.ppps.forwarder.core.BaseFragment
import cn.ppps.forwarder.database.AppDatabase
import cn.ppps.forwarder.database.entity.RecentForwardRecord
import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.databinding.FragmentHomeBinding
import cn.ppps.forwarder.service.ForegroundService
import cn.ppps.forwarder.utils.CHECK_SIM_SLOT_ALL
import cn.ppps.forwarder.utils.CommonUtils
import cn.ppps.forwarder.utils.FILED_PACKAGE_NAME
import cn.ppps.forwarder.utils.KeepAliveUtils
import cn.ppps.forwarder.utils.SettingUtils
import cn.ppps.forwarder.utils.TYPE_BARK
import com.xuexiang.xpage.annotation.Page
import com.xuexiang.xui.widget.actionbar.TitleBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

@Page(name = "NotifyBridge")
class HomeFragment : BaseFragment<FragmentHomeBinding?>() {

    private var refreshJob: Job? = null

    override fun viewBindingInflate(
        inflater: LayoutInflater,
        container: ViewGroup,
    ): FragmentHomeBinding = FragmentHomeBinding.inflate(inflater, container, false)

    override fun initTitle(): TitleBar? {
        // The dashboard has its own branded header. Its root is a NestedScrollView,
        // which cannot accept the dynamic TitleBar as a second direct child.
        return null
    }

    override fun initViews() {
        binding!!.buttonMenu.setOnClickListener {
            (activity as? MainActivity)?.openMenu()
        }
        binding!!.rowPermission.setOnClickListener { openRuntimeSettings() }
        binding!!.rowService.setOnClickListener { openRuntimeSettings() }
        binding!!.rowBattery.setOnClickListener { openRuntimeSettings() }
        binding!!.rowBark.setOnClickListener {
            (activity as? MainActivity)?.navigateToPrimaryPage(MainActivity.PRIMARY_BARK)
        }
        binding!!.cardRules.setOnClickListener {
            (activity as? MainActivity)?.navigateToPrimaryPage(MainActivity.PRIMARY_RULES)
        }
        binding!!.cardRecent.setOnClickListener {
            (activity as? MainActivity)?.navigateToPrimaryPage(MainActivity.PRIMARY_LOGS)
        }
        refreshDashboard()
    }

    override fun onResume() {
        super.onResume()
        if (binding != null) refreshDashboard()
    }

    override fun onDestroyView() {
        refreshJob?.cancel()
        super.onDestroyView()
    }

    private fun openRuntimeSettings() {
        openNewPage(RuntimeSettingsFragment::class.java)
    }

    private fun refreshDashboard() {
        val context = requireContext()
        val permissionReady = CommonUtils.isNotificationListenerServiceEnabled(context)
        setStatus(
            binding!!.statusPermission,
            permissionReady && SettingUtils.enableAppNotify,
            when {
                permissionReady && SettingUtils.enableAppNotify -> getString(R.string.status_enabled)
                permissionReady -> getString(R.string.status_authorized_paused)
                else -> getString(R.string.status_not_authorized)
            }
        )
        setStatus(
            binding!!.statusService,
            ForegroundService.isRunning,
            getString(if (ForegroundService.isRunning) R.string.status_running else R.string.status_stopped)
        )
        val batteryReady = KeepAliveUtils.isIgnoreBatteryOptimization(requireActivity())
        setStatus(
            binding!!.statusBattery,
            batteryReady,
            getString(if (batteryReady) R.string.status_background_ready else R.string.status_needs_setup)
        )

        refreshJob?.cancel()
        refreshJob = viewLifecycleOwner.lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val database = AppDatabase.getInstance(context.applicationContext)
                DashboardData(
                    rules = database.ruleDao().getRuleList("app", 1, CHECK_SIM_SLOT_ALL),
                    recent = database.logsDao().getRecentAppForwards(TYPE_BARK, 4),
                    enabledBarkCount = database.senderDao().countEnabledByType(TYPE_BARK),
                )
            }
            if (binding == null) return@launch
            setStatus(
                binding!!.statusBark,
                data.enabledBarkCount > 0,
                if (data.enabledBarkCount > 0) {
                    resources.getQuantityString(
                        R.plurals.status_bark_configured,
                        data.enabledBarkCount,
                        data.enabledBarkCount,
                    )
                } else {
                    getString(R.string.status_not_configured)
                }
            )
            renderRules(data.rules)
            renderRecent(data.recent)
        }
    }

    private fun setStatus(view: TextView, ready: Boolean, text: String) {
        view.text = text
        view.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (ready) R.color.notifybridge_success else R.color.notifybridge_warning,
            )
        )
    }

    private fun renderRules(rules: List<Rule>) {
        val container = binding!!.rulesContainer
        container.removeAllViews()
        binding!!.rulesSummary.text = resources.getQuantityString(
            R.plurals.home_active_rule_count,
            rules.size,
            rules.size,
        )
        binding!!.rulesEmpty.visibility = if (rules.isEmpty()) View.VISIBLE else View.GONE
        rules.take(3).forEach { rule ->
            val row = layoutInflater.inflate(R.layout.item_home_rule, container, false)
            val title = row.findViewById<TextView>(R.id.rule_title)
            val detail = row.findViewById<TextView>(R.id.rule_detail)
            title.text = rule.title.ifBlank {
                if (rule.filed == FILED_PACKAGE_NAME && rule.value.isNotBlank()) {
                    resolveAppLabel(rule.value)
                } else {
                    getString(R.string.home_all_notifications)
                }
            }
            detail.text = if (rule.value.isNotBlank()) rule.value else rule.getName(false)
            container.addView(row)
        }
    }

    @SuppressLint("SetTextI18n", "SimpleDateFormat")
    private fun renderRecent(records: List<RecentForwardRecord>) {
        val container = binding!!.recentContainer
        container.removeAllViews()
        binding!!.recentEmpty.visibility = if (records.isEmpty()) View.VISIBLE else View.GONE
        val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        records.forEach { record ->
            val row = layoutInflater.inflate(R.layout.item_home_forward, container, false)
            val app = row.findViewById<TextView>(R.id.forward_app)
            val time = row.findViewById<TextView>(R.id.forward_time)
            val summary = row.findViewById<TextView>(R.id.forward_summary)
            val status = row.findViewById<TextView>(R.id.forward_status)
            app.text = resolveAppLabel(record.sourcePackage)
            time.text = formatter.format(record.forwardTime)
            summary.text = listOf(record.notificationTitle, record.notificationContent)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { record.sourcePackage }
            val isSuccess = record.forwardStatus == 2
            status.text = getString(
                when (record.forwardStatus) {
                    2 -> R.string.status_forward_success
                    1 -> R.string.status_forward_pending
                    else -> R.string.status_forward_failed
                }
            )
            status.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isSuccess) R.color.notifybridge_success else R.color.notifybridge_warning,
                )
            )
            container.addView(row)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveAppLabel(packageName: String): String {
        return runCatching {
            val info = requireContext().packageManager.getApplicationInfo(packageName, 0)
            requireContext().packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)
    }

    private data class DashboardData(
        val rules: List<Rule>,
        val recent: List<RecentForwardRecord>,
        val enabledBarkCount: Int,
    )
}
