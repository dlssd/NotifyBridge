package cn.ppps.forwarder.core

import android.content.Intent
import android.os.Bundle
import androidx.viewbinding.ViewBinding
import cn.ppps.forwarder.activity.MainActivity

/**
 * 保留旧类名用于兼容，但不再提供按 pageName 打开任意 XPage 的路由能力。
 */
class XPageTransferActivity : BaseActivity<ViewBinding?>() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        finish()
    }
}
