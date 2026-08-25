package cn.ppps.forwarder.fragment

import android.view.LayoutInflater
import android.view.ViewGroup
import cn.ppps.forwarder.R
import cn.ppps.forwarder.core.BaseFragment
import cn.ppps.forwarder.core.webview.AgentWebActivity
import cn.ppps.forwarder.databinding.FragmentAboutBinding
import cn.ppps.forwarder.utils.AppUtils
import cn.ppps.forwarder.utils.CommonUtils.Companion.gotoProtocol
import com.xuexiang.xpage.annotation.Page
import com.xuexiang.xui.widget.actionbar.TitleBar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Page(name = "关于 NotifyBridge")
class AboutFragment : BaseFragment<FragmentAboutBinding?>() {

    override fun viewBindingInflate(
        inflater: LayoutInflater,
        container: ViewGroup,
    ): FragmentAboutBinding = FragmentAboutBinding.inflate(inflater, container, false)

    override fun initTitle(): TitleBar? {
        return super.initTitle()!!.setImmersive(false).apply {
            setTitle(R.string.menu_about)
        }
    }

    override fun initViews() {
        binding!!.version.text = String.format(
            getString(R.string.about_app_version),
            AppUtils.getAppVersionName(),
        )
        val currentYear = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
        binding!!.copyright.text = String.format(
            getString(R.string.about_copyright),
            currentYear,
        )
    }

    override fun initListeners() {
        binding!!.btnGithub.setOnClickListener {
            AgentWebActivity.goWeb(context, getString(R.string.url_project_github))
        }
        binding!!.btnGitee.setOnClickListener {
            AgentWebActivity.goWeb(context, getString(R.string.url_project_gitee))
        }
        binding!!.btnUserProtocol.setOnClickListener {
            gotoProtocol(this, isPrivacy = false, isImmersive = false)
        }
        binding!!.btnPrivacyProtocol.setOnClickListener {
            gotoProtocol(this, isPrivacy = true, isImmersive = false)
        }
    }
}
