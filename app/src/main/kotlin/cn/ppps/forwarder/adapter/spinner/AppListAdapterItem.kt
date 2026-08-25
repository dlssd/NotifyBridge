package cn.ppps.forwarder.adapter.spinner

import android.graphics.drawable.Drawable

@Suppress("unused")
class AppListAdapterItem(
    var name: String = "",
    var icon: Drawable? = null,
    var packageName: String? = null,
    var uid: Int = -1,
) {

    // 注意：自定义实体需要重写对象的 toString 方法
    override fun toString(): String {
        return if (uid >= 0) "$name · UID $uid" else name
    }

    companion object {
        fun of(name: String): AppListAdapterItem {
            return AppListAdapterItem(name)
        }

        fun arrayOf(vararg titles: String): Array<AppListAdapterItem> {
            return titles.map { AppListAdapterItem(it) }.toTypedArray()
        }
    }
}
