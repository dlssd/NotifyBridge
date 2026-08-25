package cn.ppps.forwarder.utils

import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.text.TextUtils
import cn.ppps.forwarder.App
import cn.ppps.forwarder.R
import cn.ppps.forwarder.core.Core
import cn.ppps.forwarder.entity.ContactInfo
import com.xuexiang.xutil.XUtil
import com.xuexiang.xutil.resource.ResUtils.getString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.min

@Suppress("DEPRECATION")
class PhoneUtils private constructor() {

    companion object {
        const val TAG = "PhoneUtils"

        //获取设备名称
        fun getDeviceName(): String {
            return try {
                Settings.Secure.getString(XUtil.getContentResolver(), "bluetooth_name")
            } catch (e: Exception) {
                e.printStackTrace()
                Log.e(TAG, "getDeviceName:", e)
                Build.BRAND + " " + Build.MODEL
            }
        }

        //获取联系人列表
        fun getContactInfoList(
            limit: Int, offset: Int, phoneNumber: String?, name: String?, isFuzzy: Boolean = true
        ): MutableList<ContactInfo> {
            val contactInfoList: MutableList<ContactInfo> = mutableListOf()

            try {
                var selection = "1=1"
                val selectionArgs = ArrayList<String>()
                if (!TextUtils.isEmpty(phoneNumber)) {
                    selection += " and replace(replace(" + ContactsContract.CommonDataKinds.Phone.NUMBER + ",' ',''),'-','') like ?"
                    if (isFuzzy) {
                        selectionArgs.add("%$phoneNumber%")
                    } else {
                        selectionArgs.add("%$phoneNumber")
                    }
                }
                if (!TextUtils.isEmpty(name)) {
                    selection += " and " + ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " like ?"
                    selectionArgs.add("%$name%")
                }
                Log.d(TAG, "selection = $selection")
                Log.d(TAG, "selectionArgs = $selectionArgs")

                val cursor = Core.app.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, null, selection, selectionArgs.toTypedArray(), ContactsContract.CommonDataKinds.Phone.SORT_KEY_PRIMARY
                ) ?: return contactInfoList
                Log.i(TAG, "cursor count:" + cursor.count)

                // 避免超过总数后循环取出
                if (cursor.count == 0 || offset >= cursor.count) {
                    cursor.close()
                    return contactInfoList
                }

                if (cursor.moveToFirst()) {
                    val displayNameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val mobileNoIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    do {
                        val contactInfo = ContactInfo(
                            cursor.getString(displayNameIndex),  //姓名
                            cursor.getString(mobileNoIndex),  //号码
                        )
                        Log.d(TAG, contactInfo.toString())
                        contactInfoList.add(contactInfo)
                        if (limit == 1) {
                            cursor.close()
                            return contactInfoList
                        }
                    } while (cursor.moveToNext())
                    if (!cursor.isClosed) cursor.close()
                }
            } catch (e: java.lang.Exception) {
                Log.e(TAG, "getContactInfoList:", e)
            }

            return contactInfoList
        }

        // 获取号码归属地
        fun getPhoneArea(phoneNumber: String): String {
            val client = OkHttpClient()
            val url = "https://cx.shouji.360.cn/phonearea.php?number=$phoneNumber"
            val request = Request.Builder().url(url).build()

            var result = getString(R.string.unknown_area) // 默认值

            // 使用协程来执行网络请求
            runBlocking {
                val job = CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val response = client.newCall(request).execute()
                        if (response.isSuccessful) {
                            val responseData = response.body()?.string()
                            Log.i(TAG, "getPhoneArea: $responseData")
                            if (responseData != null) {
                                val jsonObject = JSONObject(responseData)
                                val data = jsonObject.getJSONObject("data")
                                val province = data.getString("province")
                                val city = data.getString("city")
                                val sp = data.getString("sp")
                                result = "$province $city $sp"
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                job.join() // 等待协程执行完毕
            }

            return result
        }

        //获取联系人姓名
        fun getContactByNumber(phoneNumber: String?): MutableList<ContactInfo> {
            val contactInfoList = mutableListOf<ContactInfo>()
            if (TextUtils.isEmpty(phoneNumber)) return contactInfoList

            // 去除国际区号、空格、括号、横线等字符
            val normalizedInputNumber = if (phoneNumber!!.startsWith("+") && phoneNumber.length > 4) {
                phoneNumber.substring(4).replace("[^0-9]".toRegex(), "")
            } else {
                phoneNumber.replace("[^0-9]".toRegex(), "")
            }

            contactInfoList.addAll(getContactInfoList(99, 0, normalizedInputNumber, null, false))
            if (contactInfoList.isEmpty() || contactInfoList.size == 1) {
                return contactInfoList
            }

            // 计算每个联系人的匹配长度和优先级
            val scoredContacts = contactInfoList.map { contact ->
                //去除空格、括号、横线等字符
                val normalizedContactNumber = contact.phoneNumber.replace("[^0-9]".toRegex(), "")
                val matchLength = calculateMatchLength(normalizedInputNumber, normalizedContactNumber)
                // 优先级规则：
                // 1. 完全匹配（输入手机号与联系人手机号完全一致）：优先级 2
                // 2. 匹配长度等于输入手机号长度：优先级 1
                // 3. 其他情况：优先级 0
                val priority = when {
                    normalizedInputNumber == normalizedContactNumber -> 2
                    matchLength == normalizedInputNumber.length -> 1
                    else -> 0
                }
                contact to Pair(matchLength, priority)
            }.sortedWith(compareByDescending<Pair<ContactInfo, Pair<Int, Int>>> { it.second.first } // 按匹配长度降序
                .thenByDescending { it.second.second }) // 按优先级降序

            // 返回匹配长度最长且优先级最高的联系人列表
            val maxMatchLength = scoredContacts.first().second.first
            val maxPriority = scoredContacts.first().second.second
            return scoredContacts
                .filter { it.second.first == maxMatchLength && it.second.second == maxPriority }
                .map { it.first }
                .toMutableList()
        }

        // 计算从右向左的匹配长度
        private fun calculateMatchLength(number1: String, number2: String): Int {
            var matchLength = 0
            val minLength = min(number1.length, number2.length)

            // 从右向左逐位比较
            for (i in 1..minLength) {
                if (number1[number1.length - i] == number2[number2.length - i]) {
                    matchLength++
                } else {
                    break // 遇到不匹配的字符，停止比较
                }
            }

            return matchLength
        }

    }

    init {
        throw UnsupportedOperationException("u can't instantiate me...")
    }
}
