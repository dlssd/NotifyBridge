package cn.ppps.forwarder.utils.sender

import android.text.TextUtils
import android.util.Base64
import cn.ppps.forwarder.R
import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.entity.MsgInfo
import cn.ppps.forwarder.entity.setting.BarkSetting
import cn.ppps.forwarder.utils.AppUtils
import cn.ppps.forwarder.utils.CancellationHandle
import cn.ppps.forwarder.utils.EndpointSecurity
import cn.ppps.forwarder.utils.Log
import cn.ppps.forwarder.utils.RandomUtils
import cn.ppps.forwarder.utils.SendUtils
import cn.ppps.forwarder.utils.SettingUtils
import cn.ppps.forwarder.utils.awaitCallback
import cn.ppps.forwarder.utils.interceptor.BasicAuthInterceptor
import com.google.gson.Gson
import com.xuexiang.xhttp2.XHttp
import com.xuexiang.xhttp2.callback.SimpleCallBack
import com.xuexiang.xhttp2.exception.ApiException
import com.xuexiang.xutil.resource.ResUtils.getString
import io.reactivex.disposables.Disposable
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

@Suppress("RegExpRedundantEscape", "UselessCallOnNotNull", "CanUnescapeDollarLiteral")
class BarkUtils {
    companion object {

        private val TAG: String = BarkUtils::class.java.simpleName

        fun sendMsg(
            setting: BarkSetting,
            msgInfo: MsgInfo,
            rule: Rule? = null,
            senderIndex: Int = 0,
            logId: Long = 0L,
            msgId: Long = 0L,
            onResult: ((BarkSendResult) -> Unit)? = null,
        ): Disposable {
            val title: String
            val content: String
            if (msgInfo.type == "app") {
                val regexReplace = rule?.regexReplace.orEmpty()
                val ruleTitle = rule?.title.orEmpty()
                val display = NotificationDisplayFormatter.resolve(
                    source = NotificationDisplaySource(
                        appName = AppUtils.getAppDisplayName(msgInfo.from),
                        packageName = msgInfo.from,
                        uid = msgInfo.uid,
                        notificationTitle = msgInfo.simInfo,
                        text = msgInfo.content,
                    ),
                    fallbackAppName = getString(R.string.notification_default_app_name),
                    titleTemplate = setting.title,
                    ruleBodyTemplate = rule?.smsTemplate.orEmpty(),
                    globalBodyTemplateEnabled = SettingUtils.enableSmsTemplate,
                    globalBodyTemplate = SettingUtils.smsTemplate,
                    renderTitleTemplate = {
                        msgInfo.getTitleForSend(it, regexReplace, ruleTitle)
                    },
                    renderBodyTemplate = {
                        msgInfo.getContentForSend(it, regexReplace, ruleTitle)
                    },
                    transformDefaultTitle = {
                        if (regexReplace.isBlank()) it else msgInfo.getTitleForSend(it, regexReplace, ruleTitle)
                    },
                    transformDefaultBody = {
                        if (regexReplace.isBlank()) it else msgInfo.getContentForSend(it, regexReplace, ruleTitle)
                    },
                )
                title = display.title
                content = display.body
            } else {
                title = if (rule != null) {
                    msgInfo.getTitleForSend(setting.title, rule.regexReplace, rule.title)
                } else {
                    msgInfo.getTitleForSend(setting.title)
                }
                content = if (rule != null) {
                    msgInfo.getContentForSend(rule.smsTemplate, rule.regexReplace, rule.title)
                } else {
                    msgInfo.getContentForSend(SettingUtils.smsTemplate)
                }
            }

            val requestUrl: String = setting.server //推送地址
            val redactedEndpoint = EndpointSecurity.redact(requestUrl)
            Log.i(
                TAG,
                "Bark request started: endpoint=$redactedEndpoint transport=${EndpointSecurity.classify(requestUrl)}",
            )

            //支持HTTP基本认证(Basic Authentication)
            val regex = "^(https?://)([^:]+):([^@]+)@(.+)"
            val matches = Regex(regex, RegexOption.IGNORE_CASE).findAll(requestUrl).toList().flatMap(MatchResult::groupValues)
            val request = if (matches.isNotEmpty()) {
                XHttp.post(matches[1] + matches[4]).addInterceptor(BasicAuthInterceptor(matches[2], matches[3]))
            } else {
                XHttp.post(requestUrl)
            }

            val msgMap: MutableMap<String, Any> = mutableMapOf()
            msgMap["title"] = title
            msgMap["body"] = content
            msgMap["isArchive"] = 1
            if (!TextUtils.isEmpty(setting.group)) msgMap["group"] = setting.group
            if (!TextUtils.isEmpty(setting.icon)) msgMap["icon"] = setting.icon
            if (!TextUtils.isEmpty(setting.level)) msgMap["level"] = setting.level
            if (!TextUtils.isEmpty(setting.sound)) msgMap["sound"] = setting.sound
            if (!TextUtils.isEmpty(setting.badge)) msgMap["badge"] = setting.badge
            if (!TextUtils.isEmpty(setting.url)) {
                val replacedUrl = msgInfo.getContentForSend(setting.url, "", rule?.title ?: "")
                msgMap["url"] = replacedUrl
            }

            if (!TextUtils.isEmpty(setting.call)) msgMap["call"] = setting.call

            //自动复制
            if (TextUtils.isEmpty(setting.autoCopy)) {
                val pattern = Regex("(?<!回复)(验证码|授权码|校验码|检验码|确认码|激活码|动态码|安全码|(验证)?代码|校验代码|检验代码|激活代码|确认代码|动态代码|安全代码|登入码|认证码|识别码|短信口令|动态密码|交易码|上网密码|动态口令|随机码|驗證碼|授權碼|校驗碼|檢驗碼|確認碼|激活碼|動態碼|(驗證)?代碼|校驗代碼|檢驗代碼|確認代碼|激活代碼|動態代碼|登入碼|認證碼|識別碼|一次性密码|[Cc][Oo][Dd][Ee]|[Vv]erification)")
                if (pattern.containsMatchIn(content)) {
                    var code = content.replace("(.*)((代|授权|验证|动态|校验)码|[【\\[].*[】\\]]|[Cc][Oo][Dd][Ee]|[Vv]erification\\s?([Cc]ode)?)\\s?(G-|<#>)?([:：\\s是为]|[Ii][Ss]){0,3}[\\(（\\[【{「]?(([0-9\\s]{4,7})|([\\dA-Za-z]{5,6})(?!([Vv]erification)?([Cc][Oo][Dd][Ee])|:))[」}】\\]）\\)]?(?=([^0-9a-zA-Z]|\$))(.*)".toRegex(), "$7").trim()
                    code = code.replace("\\D*[\\(（\\[【{「]?([0-9]{3}\\s?[0-9]{1,3})[」}】\\]）\\)]?(?=.*((代|授权|验证|动态|校验)码|[【\\[].*[】\\]]|[Cc][Oo][Dd][Ee]|[Vv]erification\\s?([Cc]ode)?))(.*)".toRegex(), "$1").trim()
                    if (code.isNotEmpty()) {
                        msgMap["copy"] = code
                        msgMap["autoCopy"] = 1
                    }
                }
            } else {
                msgMap["copy"] = msgInfo.getContentForSend(setting.autoCopy, "", rule?.title ?: "")
                msgMap["autoCopy"] = 1
            }

            val requestMsg: String = Gson().toJson(msgMap)
            //推送加密
            if (setting.transformation.isNullOrBlank() || "none" == setting.transformation || setting.key.isNullOrBlank()) {
                request.upJson(requestMsg)
            } else {
                val transformation = setting.transformation.replace("AES128", "AES").replace("AES192", "AES").replace("AES256", "AES")
                if (setting.iv.isNullOrBlank()) {
                    // 留空则随机产生，GCM用12位，其他用16位
                    val ivLength = if (setting.transformation.contains("GCM")) 12 else 16
                    setting.iv = RandomUtils.getRandomNumbersAndLetters(ivLength).toString()
                    request.params("iv", URLEncoder.encode(setting.iv, "UTF-8"))
                }
                val ciphertext = encrypt(requestMsg, transformation, setting.key, setting.iv)
                request.params("ciphertext", ciphertext)
                request.headers("Content-Type", "application/x-www-form-urlencoded")
            }

            val timeoutMillis = requestTimeoutMillis()
            return request.keepJson(true)
                .timeOut(timeoutMillis)
                // Bark has no idempotency key. A timeout may mean the server accepted the
                // push but the response was lost, so automatic HTTP retries are unsafe.
                .retryCount(0)
                .timeStamp(true) //url自动追加时间戳，避免缓存
                .execute(object : SimpleCallBack<String>() {

                    override fun onError(e: ApiException) {
                        val result = classifyApiError(e)
                        Log.e(
                            TAG,
                            "Bark request failed: endpoint=$redactedEndpoint outcome=${result.outcome} apiCode=${e.code}",
                        )
                        deliverResult(
                            result,
                            msgInfo,
                            rule,
                            senderIndex,
                            logId,
                            msgId,
                            onResult,
                        )
                    }

                    override fun onSuccess(response: String) {
                        val result = BarkSendResult.fromResponse(response)
                        Log.i(
                            TAG,
                            "Bark response received: endpoint=$redactedEndpoint outcome=${result.outcome}",
                        )
                        deliverResult(
                            result,
                            msgInfo,
                            rule,
                            senderIndex,
                            logId,
                            msgId,
                            onResult,
                        )
                    }

                })

        }

        suspend fun sendMsgAwait(
            setting: BarkSetting,
            msgInfo: MsgInfo,
            rule: Rule,
            senderIndex: Int,
            logId: Long,
            msgId: Long,
        ): BarkSendResult {
            val timeoutMillis = requestTimeoutMillis()
            return try {
                withTimeout(timeoutMillis + REQUEST_COMPLETION_GRACE_MILLIS) {
                    awaitCallback { callback ->
                        val disposable = sendMsg(
                            setting = setting,
                            msgInfo = msgInfo,
                            rule = rule,
                            senderIndex = senderIndex,
                            logId = logId,
                            msgId = msgId,
                            onResult = { callback(Result.success(it)) },
                        )
                        CancellationHandle { disposable.dispose() }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                BarkSendResult.timeout("Bark request exceeded the overall timeout")
            }
        }

        private fun deliverResult(
            result: BarkSendResult,
            msgInfo: MsgInfo,
            rule: Rule?,
            senderIndex: Int,
            logId: Long,
            msgId: Long,
            onResult: ((BarkSendResult) -> Unit)?,
        ) {
            if (onResult != null) {
                onResult(result)
                return
            }
            SendUtils.updateLogs(logId, result.logStatus, result.detail)
            SendUtils.senderLogic(result.logStatus, msgInfo, rule, senderIndex, msgId)
        }

        private fun classifyApiError(exception: ApiException): BarkSendResult = when (exception.code) {
            ApiException.ERROR.TIMEOUT_ERROR -> BarkSendResult.timeout("Bark request timed out")
            ApiException.ERROR.REQUEST_CANCEL -> BarkSendResult.cancelled("Bark request was cancelled")
            ApiException.ERROR.PARSE_ERROR -> BarkSendResult.parseFailure("Bark response could not be parsed")
            else -> BarkSendResult.networkFailure("Bark network request failed")
        }

        private fun requestTimeoutMillis(): Long =
            SettingUtils.requestTimeout.toLong().coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS) * 1000L

        fun encrypt(plainText: String, transformation: String, key: String, iv: String): String {
            val cipher = Cipher.getInstance(transformation)
            val keySpec = SecretKeySpec(key.toByteArray(), "AES")
            if (transformation.contains("ECB")) {
                cipher.init(Cipher.ENCRYPT_MODE, keySpec)
            } else if (transformation.contains("CBC")) {
                val ivSpec = IvParameterSpec(iv.toByteArray())
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
            } else if (transformation.contains("GCM")) {
                val gcmSpec = GCMParameterSpec(128, iv.toByteArray())
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
            } else {
                throw IllegalArgumentException("Unsupported transformation: $transformation")
            }
            val encryptedBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            return Base64.encodeToString(encryptedBytes, Base64.NO_WRAP)
        }

        fun decrypt(encryptedText: String, transformation: String, key: String, iv: String): String {
            val cipher = Cipher.getInstance(transformation)
            val keySpec = SecretKeySpec(key.toByteArray(), "AES")
            if (transformation.contains("ECB")) {
                cipher.init(Cipher.DECRYPT_MODE, keySpec)
            } else if (transformation.contains("CBC")) {
                val ivSpec = IvParameterSpec(iv.toByteArray())
                cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
            } else if (transformation.contains("GCM")) {
                val gcmSpec = GCMParameterSpec(128, iv.toByteArray())
                cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
            } else {
                throw IllegalArgumentException("Unsupported transformation: $transformation")
            }
            val encryptedBytes = Base64.decode(encryptedText, Base64.NO_WRAP)
            val decryptedBytes = cipher.doFinal(encryptedBytes)
            return String(decryptedBytes, Charsets.UTF_8)
        }

        private const val MIN_TIMEOUT_SECONDS = 1L
        private const val MAX_TIMEOUT_SECONDS = 300L
        private const val REQUEST_COMPLETION_GRACE_MILLIS = 1_000L

    }
}
