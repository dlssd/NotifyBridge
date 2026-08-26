package cn.ppps.forwarder.fragment.senders

import android.text.TextUtils
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import com.google.gson.Gson
import cn.ppps.forwarder.App.Companion.BARK_ENCRYPTION_ALGORITHM_MAP
import cn.ppps.forwarder.App.Companion.BARK_LEVEL_MAP
import cn.ppps.forwarder.R
import cn.ppps.forwarder.core.BaseFragment
import cn.ppps.forwarder.core.Core
import cn.ppps.forwarder.database.entity.Sender
import cn.ppps.forwarder.database.viewmodel.BaseViewModelFactory
import cn.ppps.forwarder.database.viewmodel.SenderViewModel
import cn.ppps.forwarder.databinding.FragmentSendersBarkBinding
import cn.ppps.forwarder.entity.MsgInfo
import cn.ppps.forwarder.entity.setting.BarkSetting
import cn.ppps.forwarder.utils.CommonUtils
import cn.ppps.forwarder.utils.EVENT_TOAST_ERROR
import cn.ppps.forwarder.utils.EndpointSecurity
import cn.ppps.forwarder.utils.EndpointTransport
import cn.ppps.forwarder.utils.KEY_SENDER_CLONE
import cn.ppps.forwarder.utils.KEY_SENDER_ID
import cn.ppps.forwarder.utils.KEY_SENDER_TEST
import cn.ppps.forwarder.utils.KEY_SENDER_TYPE
import cn.ppps.forwarder.utils.Log
import cn.ppps.forwarder.utils.SettingUtils
import cn.ppps.forwarder.utils.XToastUtils
import cn.ppps.forwarder.utils.sender.BarkUtils
import cn.ppps.forwarder.utils.sender.BarkSendOutcome
import com.jeremyliao.liveeventbus.LiveEventBus
import com.xuexiang.xaop.annotation.SingleClick
import com.xuexiang.xpage.annotation.Page
import com.xuexiang.xrouter.annotation.AutoWired
import com.xuexiang.xrouter.launcher.XRouter
import com.xuexiang.xui.utils.CountDownButtonHelper
import com.xuexiang.xui.utils.CountDownButtonHelper.OnCountDownListener
import com.xuexiang.xui.widget.actionbar.TitleBar
import com.xuexiang.xui.widget.dialog.materialdialog.DialogAction
import com.xuexiang.xui.widget.dialog.materialdialog.MaterialDialog
import com.xuexiang.xui.widget.spinner.materialspinner.MaterialSpinner
import io.reactivex.SingleObserver
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import java.util.Date

@Page(name = "Bark")
@Suppress("PrivatePropertyName")
class BarkFragment : BaseFragment<FragmentSendersBarkBinding?>(), View.OnClickListener {

    private val TAG: String = BarkFragment::class.java.simpleName
    private var titleBar: TitleBar? = null
    private val viewModel by viewModels<SenderViewModel> { BaseViewModelFactory(context) }
    private var mCountDownHelper: CountDownButtonHelper? = null
    private var barkLevel: String = "active" //通知级别
    private var transformation: String = "none" //加密算法
    private var advancedExpanded = false

    @JvmField
    @AutoWired(name = KEY_SENDER_ID)
    var senderId: Long = 0

    @JvmField
    @AutoWired(name = KEY_SENDER_TYPE)
    var senderType: Int = 0

    @JvmField
    @AutoWired(name = KEY_SENDER_CLONE)
    var isClone: Boolean = false

    override fun initArgs() {
        XRouter.getInstance().inject(this)
    }

    override fun viewBindingInflate(
        inflater: LayoutInflater,
        container: ViewGroup,
    ): FragmentSendersBarkBinding {
        return FragmentSendersBarkBinding.inflate(inflater, container, false)
    }

    override fun initTitle(): TitleBar? {
        titleBar = super.initTitle()!!.setImmersive(false).setTitle(R.string.bark)
        return titleBar
    }

    /**
     * 初始化控件
     */
    override fun initViews() {
        //测试按钮增加倒计时，避免重复点击
        mCountDownHelper = CountDownButtonHelper(binding!!.btnTest, SettingUtils.requestTimeout)
        mCountDownHelper!!.setOnCountDownListener(object : OnCountDownListener {
            override fun onCountDown(time: Int) {
                binding!!.btnTest.text = getString(R.string.bark_test_sending_countdown, time)
            }

            override fun onFinished() {
                binding!!.btnTest.text = getString(R.string.bark_send_test)
            }
        })

        binding!!.spLevel.setItems(BARK_LEVEL_MAP.values.toList())
        binding!!.spLevel.setOnItemSelectedListener { _: MaterialSpinner?, _: Int, _: Long, item: Any ->
            BARK_LEVEL_MAP.forEach {
                if (it.value == item) barkLevel = it.key
            }
        }
        binding!!.spLevel.setOnNothingSelectedListener {
            binding!!.spLevel.selectedIndex = 0
            barkLevel = "active"
        }
        binding!!.spLevel.selectedIndex = 0

        binding!!.spEncryptionAlgorithm.setItems(BARK_ENCRYPTION_ALGORITHM_MAP.values.toList())
        binding!!.spEncryptionAlgorithm.setOnItemSelectedListener { _: MaterialSpinner?, _: Int, _: Long, item: Any ->
            BARK_ENCRYPTION_ALGORITHM_MAP.forEach {
                if (it.value == item) transformation = it.key
            }
        }
        binding!!.spEncryptionAlgorithm.setOnNothingSelectedListener {
            binding!!.spEncryptionAlgorithm.selectedIndex = 0
            transformation = "none"
        }
        binding!!.spEncryptionAlgorithm.selectedIndex = 0

        //创建标签按钮
        CommonUtils.createTagButtons(requireContext(), binding!!.glTitleTemplate, binding!!.etTitleTemplate)
        CommonUtils.createTagButtons(requireContext(), binding!!.glAutoCopyTemplate, binding!!.etAutoCopyTemplate)
        binding!!.configurationStatus.setText(
            if (senderId > 0) R.string.bark_status_configured else R.string.bark_status_not_configured
        )

        //新增
        if (senderId <= 0) {
            titleBar?.setSubTitle(getString(R.string.add_sender))
            binding!!.btnDel.setText(R.string.discard)
            return
        }

        //编辑
        binding!!.btnDel.setText(R.string.del)
        Core.sender.get(senderId).subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread()).subscribe(object : SingleObserver<Sender> {
            override fun onSubscribe(d: Disposable) {}

            override fun onError(e: Throwable) {
                Log.e(TAG, "Unable to load Bark sender: ${e.javaClass.simpleName}")
            }

            override fun onSuccess(sender: Sender) {
                if (isClone) {
                    titleBar?.setSubTitle(getString(R.string.clone_sender) + ": " + sender.name)
                    binding!!.btnDel.setText(R.string.discard)
                } else {
                    titleBar?.setSubTitle(getString(R.string.edit_sender) + ": " + sender.name)
                }
                binding!!.etName.setText(sender.name)
                binding!!.sbEnable.isChecked = sender.status == 1
                val settingVo = Gson().fromJson(sender.jsonSetting, BarkSetting::class.java)
                if (settingVo != null) {
                    binding!!.etServer.setText(settingVo.server)
                    updateEndpointWarning(settingVo.server)
                    binding!!.etGroup.setText(settingVo.group)
                    binding!!.etIcon.setText(settingVo.icon)
                    binding!!.sbCall.isChecked = settingVo.call == "1"
                    binding!!.etSound.setText(settingVo.sound)
                    binding!!.etBadge.setText(settingVo.badge)
                    binding!!.etUrl.setText(settingVo.url)
                    BARK_LEVEL_MAP.forEach {
                        if (it.key == settingVo.level) binding!!.spLevel.setSelectedItem(it.value)
                    }
                    binding!!.etTitleTemplate.setText(settingVo.title)
                    BARK_ENCRYPTION_ALGORITHM_MAP.forEach {
                        if (it.value == settingVo.transformation) {
                            transformation = it.value
                            binding!!.spEncryptionAlgorithm.setSelectedItem(it.value)
                        }
                    }
                    binding!!.etEncryptionKey.setText(settingVo.key)
                    binding!!.etEncryptionIv.setText(settingVo.iv)
                    binding!!.etAutoCopyTemplate.setText(settingVo.autoCopy)
                    binding!!.configurationStatus.setText(R.string.bark_status_configured)
                }
            }
        })

    }

    override fun initListeners() {
        binding!!.etServer.doAfterTextChanged { updateEndpointWarning(it?.toString().orEmpty()) }
        binding!!.buttonAdvanced.setOnClickListener { toggleAdvancedSettings() }
        binding!!.checkShowEndpoint.setOnCheckedChangeListener { _, checked ->
            binding!!.etServer.transformationMethod = if (checked) {
                HideReturnsTransformationMethod.getInstance()
            } else {
                PasswordTransformationMethod.getInstance()
            }
            binding!!.etServer.setSelection(binding!!.etServer.text?.length ?: 0)
        }
        binding!!.btnTest.setOnClickListener(this)
        binding!!.btnDel.setOnClickListener(this)
        binding!!.btnSave.setOnClickListener(this)
        LiveEventBus.get(KEY_SENDER_TEST, String::class.java).observe(this) { mCountDownHelper?.finish() }
    }

    @SingleClick
    override fun onClick(v: View) {
        try {
            when (v.id) {

                R.id.btn_test -> {
                    mCountDownHelper?.start()
                    val settingVo = checkSetting()
                    val name = binding!!.etName.text.toString().trim().takeIf { it.isNotEmpty() }
                        ?: getString(R.string.test_sender_name)
                    val msgInfo = MsgInfo(
                        "app",
                        requireContext().packageName,
                        String.format(getString(R.string.test_sender_sms), name),
                        Date(),
                        getString(R.string.app_name)
                    )
                    BarkUtils.sendMsg(settingVo, msgInfo, onResult = { result ->
                        activity?.runOnUiThread {
                            if (result.isSuccess) {
                                XToastUtils.success(R.string.bark_test_sent)
                            } else {
                                XToastUtils.error(
                                    when (result.outcome) {
                                        BarkSendOutcome.TIMEOUT -> R.string.bark_test_timeout
                                        BarkSendOutcome.NETWORK_FAILURE -> R.string.bark_test_network_failed
                                        else -> R.string.bark_test_rejected
                                    }
                                )
                            }
                            LiveEventBus.get(KEY_SENDER_TEST, String::class.java).post("finish")
                        }
                    })
                    return
                }

                R.id.btn_del -> {
                    if (senderId <= 0 || isClone) {
                        popToBack()
                        return
                    }

                    MaterialDialog.Builder(requireContext()).title(R.string.delete_sender_title).content(R.string.delete_sender_tips).positiveText(R.string.lab_yes).negativeText(R.string.lab_no).onPositive { _: MaterialDialog?, _: DialogAction? ->
                        viewModel.delete(senderId)
                        XToastUtils.success(R.string.delete_sender_toast)
                        popToBack()
                    }.show()
                    return
                }

                R.id.btn_save -> {
                    val name = binding!!.etName.text.toString().trim()
                    if (TextUtils.isEmpty(name)) {
                        throw Exception(getString(R.string.invalid_name))
                    }

                    val status = if (binding!!.sbEnable.isChecked) 1 else 0
                    val settingVo = checkSetting()
                    if (isClone) senderId = 0
                    val senderNew = Sender(senderId, senderType, name, Gson().toJson(settingVo), status)

                    viewModel.insertOrUpdate(senderNew)
                    XToastUtils.success(R.string.tipSaveSuccess)
                    popToBack()
                    return
                }
            }
        } catch (e: Exception) {
            if (v.id == R.id.btn_test) mCountDownHelper?.finish()
            XToastUtils.error(e.message.toString())
            Log.e(TAG, "Bark settings action failed: ${e.javaClass.simpleName}")
        }
    }

    private fun checkSetting(): BarkSetting {
        val server = binding!!.etServer.text.toString().trim()
        updateEndpointWarning(server)
        if (!CommonUtils.checkUrl(server, false)) {
            throw Exception(getString(R.string.invalid_bark_server))
        }
        val group = binding!!.etGroup.text.toString().trim()
        val icon = binding!!.etIcon.text.toString().trim()
        if (!CommonUtils.checkUrl(icon, true)) {
            throw Exception(getString(R.string.invalid_bark_icon))
        }
        val call = if (binding!!.sbCall.isChecked) "1" else "0"
        val sound = binding!!.etSound.text.toString().trim()
        val badge = binding!!.etBadge.text.toString().trim()
        val url = binding!!.etUrl.text.toString().trim()
        if (!TextUtils.isEmpty(url) && !url.contains("\\w+://".toRegex())) {
            throw Exception(getString(R.string.invalid_bark_url))
        }
        val title = binding!!.etTitleTemplate.text.toString().trim()
        val autoCopy = binding!!.etAutoCopyTemplate.text.toString().trim()
        val key = binding!!.etEncryptionKey.text.toString().trim()
        val iv = binding!!.etEncryptionIv.text.toString().trim()
        if (transformation.startsWith("AES128") && key.length != 16) {
            throw Exception(getString(R.string.bark_encryption_key_error1))
        } else if (transformation.startsWith("AES192") && key.length != 24) {
            throw Exception(getString(R.string.bark_encryption_key_error2))
        } else if (transformation.startsWith("AES256") && key.length != 32) {
            throw Exception(getString(R.string.bark_encryption_key_error3))
        }
        if (transformation.contains("CBC") && iv.isNotEmpty() && iv.length != 16) {
            throw Exception(getString(R.string.bark_encryption_key_error4))
        } else if (transformation.contains("GCM") && iv.isNotEmpty() && iv.length != 12) {
            throw Exception(getString(R.string.bark_encryption_key_error5))
        }

        return BarkSetting(server, group, icon, sound, badge, url, barkLevel, title, transformation, key, iv, call, autoCopy)
    }

    private fun toggleAdvancedSettings() {
        advancedExpanded = !advancedExpanded
        binding!!.layoutAdvanced.visibility = if (advancedExpanded) View.VISIBLE else View.GONE
        binding!!.buttonAdvanced.setText(
            if (advancedExpanded) R.string.advanced_settings_collapse else R.string.advanced_settings_expand
        )
    }

    private fun updateEndpointWarning(server: String) {
        binding?.tvServerSecurityWarning?.visibility =
            if (EndpointSecurity.classify(server) == EndpointTransport.HTTP_INSECURE) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        if (mCountDownHelper != null) mCountDownHelper!!.recycle()
        super.onDestroyView()
    }

}
