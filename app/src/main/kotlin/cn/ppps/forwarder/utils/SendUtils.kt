package cn.ppps.forwarder.utils

import android.annotation.SuppressLint
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import cn.ppps.forwarder.R
import cn.ppps.forwarder.core.Core
import cn.ppps.forwarder.database.entity.MsgAndLogs
import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.entity.MsgInfo
import cn.ppps.forwarder.entity.result.SendResponse
import cn.ppps.forwarder.entity.setting.BarkSetting
import cn.ppps.forwarder.utils.sender.BarkUtils
import cn.ppps.forwarder.utils.sender.BarkSendResult
import cn.ppps.forwarder.workers.SendLogicWorker
import cn.ppps.forwarder.workers.SendWorker
import cn.ppps.forwarder.workers.UpdateLogsWorker
import com.google.gson.Gson
import com.jeremyliao.liveeventbus.LiveEventBus
import com.xuexiang.xutil.XUtil
import com.xuexiang.xutil.data.DateUtils
import com.xuexiang.xutil.resource.ResUtils.getString
import java.util.Calendar
import java.util.Locale
import java.text.SimpleDateFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object SendUtils {
    private const val TAG = "SendUtils"

    //重新匹配规则并发送消息
    fun rematchSendMsg(item: MsgAndLogs) {
        val msgInfo = item.msg.toMsgInfo()
        Log.d(TAG, "rematch: package=${msgInfo.from} uid=${msgInfo.uid}")

        val request = OneTimeWorkRequestBuilder<SendWorker>().setInputData(
            workDataOf(
                Worker.SEND_MSG_INFO to Gson().toJson(msgInfo)
            )
        ).build()
        WorkManager.getInstance(XUtil.getContext()).enqueue(request)
    }

    //重试发送消息
    fun retrySendMsg(logId: Long) {
        val item = Core.logs.getOne(logId)
        val msgInfo = item.msg.toMsgInfo()
        Log.d(TAG, "retry: package=${msgInfo.from} uid=${msgInfo.uid}")

        val sender = item.rule.senderList.firstOrNull { it.id == item.logs.senderId && it.type == TYPE_BARK }
        if (sender == null) {
            Log.w(TAG, "Ignoring retry for removed legacy sender ${item.logs.senderId}")
            updateLogs(logId, 0, "legacy non-Bark sender is disabled")
            return
        }

        val rule = item.rule
        rule.senderList = rule.senderList.filter { it.type == TYPE_BARK }.toMutableList()
        val senderIndex = rule.senderList.indexOfFirst { it.id == sender.id }
        rule.senderLogic = SENDER_LOGIC_RETRY
        val request = OneTimeWorkRequestBuilder<SendLogicWorker>().setInputData(
            workDataOf(
                Worker.SEND_MSG_INFO to Gson().toJson(msgInfo),
                Worker.RULE to Gson().toJson(rule),
                Worker.SENDER_INDEX to senderIndex,
                Worker.MSG_ID to item.msg.id,
                Worker.LOG_ID to logId,
            )
        ).build()
        WorkManager.getInstance(XUtil.getContext()).enqueue(request)
    }

    //匹配发送通道发送消息
    @SuppressLint("SimpleDateFormat")
    fun sendMsgSender(msgInfo: MsgInfo, rule: Rule, senderIndex: Int = 0, logId: Long = 0L, msgId: Long = 0L) {
        if (msgInfo.type == "sms" || msgInfo.type == "call") {
            Log.w(TAG, "Legacy SMS/Call forwarding is disabled: ${msgInfo.type}")
            updateLogs(logId, 0, "legacy SMS/Call forwarding is disabled")
            return
        }

        // Sender type IDs and historical rows remain in Room for compatibility, but only
        // Bark entries may enter the runtime chain. Removed senders are ignored in memory
        // so they cannot execute or block a later Bark sender under UntilFail semantics.
        rule.senderList = rule.senderList.filter { it.type == TYPE_BARK }.toMutableList()
        if (senderIndex !in rule.senderList.indices) {
            Log.w(TAG, "Rule ${rule.id} has no executable Bark sender")
            updateLogs(logId, 0, "no executable Bark sender")
            return
        }

        try {
            val sender = rule.senderList[senderIndex]
            if (sender.status != 1) {
                Log.d(TAG, "sender = $sender is disabled")
                updateLogs(logId, 0, getString(R.string.sender_disabled))
                senderLogic(0, msgInfo, rule, senderIndex, msgId)
                return
            }

            //免打扰(禁用转发)：日期段 与 时间段 为「与」关系，且至少配置一项才生效
            //未配置星期视为「不限星期」，未配置时段视为「不限时段」，二者都命中才拦截
            Log.d(TAG, "silentDayOfWeek = ${rule.silentDayOfWeek}, silentPeriodStart = ${rule.silentPeriodStart}, silentPeriodEnd = ${rule.silentPeriodEnd}")
            val silentDayOfWeek = rule.silentDayOfWeek.split(",").mapNotNull { it.trim().toIntOrNull() }
            val dayConfigured = silentDayOfWeek.isNotEmpty()
            val periodConfigured = rule.silentPeriodStart != rule.silentPeriodEnd
            if (dayConfigured || periodConfigured) {
                val dayMatched = !dayConfigured || silentDayOfWeek.contains(Calendar.getInstance().get(Calendar.DAY_OF_WEEK))
                val periodMatched = !periodConfigured || DataProvider.isCurrentTimeInPeriod(rule.silentPeriodStart, rule.silentPeriodEnd)
                if (dayMatched && periodMatched) {
                    Log.d(TAG, "免打扰(禁用转发)时间段")
                    updateLogs(logId, 0, getString(R.string.silent_time_period))
                    senderLogic(0, msgInfo, rule, senderIndex, msgId)
                    return
                }
            }

            val settingVo = Gson().fromJson(sender.jsonSetting, BarkSetting::class.java)
            BarkUtils.sendMsg(settingVo, msgInfo, rule, senderIndex, logId, msgId)
        } catch (e: Exception) {
            e.printStackTrace()
            Log.e(TAG, "sendMsgSender: ${e.message}")
            updateLogs(logId, 0, e.message.toString())
            senderLogic(0, msgInfo, rule, senderIndex, msgId)
        }
    }

    /**
     * Worker-only Bark dispatch. It does not return until the HTTP callback has produced
     * a final result and that result has been written to Logs.
     */
    suspend fun sendMsgSenderAwait(
        msgInfo: MsgInfo,
        rule: Rule,
        senderIndex: Int = 0,
        logId: Long = 0L,
        msgId: Long = 0L,
    ): BarkSendResult {
        val result = try {
            performBarkAttempt(msgInfo, rule, senderIndex, logId, msgId)
        } catch (exception: CancellationException) {
            val cancelled = BarkSendResult.cancelled("Bark worker was cancelled")
            try {
                withContext(NonCancellable) {
                    updateLogsFinal(logId, cancelled)
                }
            } catch (logException: Exception) {
                Log.e(TAG, "Unable to record Bark cancellation: ${logException.javaClass.simpleName}")
            }
            throw exception
        } catch (exception: Exception) {
            Log.e(TAG, "sendMsgSenderAwait: ${exception.javaClass.simpleName}: ${exception.message}")
            BarkSendResult.configurationFailure(
                "Bark request setup failed: ${exception.javaClass.simpleName}",
            )
        }
        return finishAwait(result, msgInfo, rule, senderIndex, logId, msgId)
    }

    private suspend fun performBarkAttempt(
        msgInfo: MsgInfo,
        rule: Rule,
        senderIndex: Int,
        logId: Long,
        msgId: Long,
    ): BarkSendResult {
        if (msgInfo.type == "sms" || msgInfo.type == "call") {
            return BarkSendResult.configurationFailure("legacy SMS/Call forwarding is disabled")
        }

        rule.senderList = rule.senderList.filter { it.type == TYPE_BARK }.toMutableList()
        if (senderIndex !in rule.senderList.indices) {
            return BarkSendResult.configurationFailure("no executable Bark sender")
        }

        val sender = rule.senderList[senderIndex]
        if (sender.status != 1) {
            return BarkSendResult.configurationFailure(getString(R.string.sender_disabled))
        }

        val silentDayOfWeek = rule.silentDayOfWeek.split(",").mapNotNull { it.trim().toIntOrNull() }
        val dayConfigured = silentDayOfWeek.isNotEmpty()
        val periodConfigured = rule.silentPeriodStart != rule.silentPeriodEnd
        if (dayConfigured || periodConfigured) {
            val dayMatched = !dayConfigured || silentDayOfWeek.contains(Calendar.getInstance().get(Calendar.DAY_OF_WEEK))
            val periodMatched = !periodConfigured || DataProvider.isCurrentTimeInPeriod(rule.silentPeriodStart, rule.silentPeriodEnd)
            if (dayMatched && periodMatched) {
                return BarkSendResult.configurationFailure(getString(R.string.silent_time_period))
            }
        }

        val setting = Gson().fromJson(sender.jsonSetting, BarkSetting::class.java)
        return BarkUtils.sendMsgAwait(setting, msgInfo, rule, senderIndex, logId, msgId)
    }

    private suspend fun finishAwait(
        result: BarkSendResult,
        msgInfo: MsgInfo,
        rule: Rule,
        senderIndex: Int,
        logId: Long,
        msgId: Long,
    ): BarkSendResult {
        updateLogsFinal(logId, result)
        senderLogic(result.logStatus, msgInfo, rule, senderIndex, msgId)
        return result
    }

    private suspend fun updateLogsFinal(logId: Long?, result: BarkSendResult) {
        if (logId == -1L) return
        if (logId == null || logId == 0L) {
            if (result.isSuccess) {
                LiveEventBus.get(EVENT_TOAST_SUCCESS, String::class.java).post(getString(R.string.request_succeeded))
            } else {
                LiveEventBus.get(EVENT_TOAST_ERROR, String::class.java)
                    .post(getString(R.string.request_failed) + result.detail)
            }
            return
        }

        withContext(Dispatchers.IO) {
            val response = result.detail + "\nAt " + DateUtils.getNowString(
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            )
            val updatedRows = Core.logs.updateStatus(logId, result.logStatus, response)
            check(updatedRows == 1) { "Unable to update Bark log $logId" }
        }
    }

    //发送通道执行逻辑：ALL=全部执行, UntilFail=失败即终止, UntilSuccess=成功即终止, Retry=重试发送
    fun senderLogic(status: Int, msgInfo: MsgInfo, rule: Rule?, senderIndex: Int = 0, msgId: Long = 0L) {
        if (rule == null || rule.senderLogic == SENDER_LOGIC_RETRY) return

        if (senderIndex < rule.senderList.count() - 1 && (rule.senderLogic == SENDER_LOGIC_ALL || (status == 2 && rule.senderLogic == SENDER_LOGIC_UNTIL_FAIL) || (status == 0 && rule.senderLogic == SENDER_LOGIC_UNTIL_SUCCESS))) {
            val request = OneTimeWorkRequestBuilder<SendLogicWorker>().setInputData(
                workDataOf(
                    Worker.SEND_MSG_INFO to Gson().toJson(msgInfo),
                    //Worker.ruleId to rule.id,
                    Worker.RULE to Gson().toJson(rule),
                    Worker.SENDER_INDEX to senderIndex + 1,
                    Worker.MSG_ID to msgId,
                )
            ).build()
            WorkManager.getInstance(XUtil.getContext()).enqueue(request)
        }
    }

    //更新转发日志状态
    fun updateLogs(logId: Long?, status: Int, response: String) {

        //自动任务的不需要吐司或者更新日志
        if (logId == -1L) return

        //测试的没有记录ID，这里取巧了
        if (logId == null || logId == 0L) {
            if (status == 2) {
                LiveEventBus.get(EVENT_TOAST_SUCCESS, String::class.java).post(getString(R.string.request_succeeded))
            } else if (status == 0) {
                LiveEventBus.get(EVENT_TOAST_ERROR, String::class.java).post(getString(R.string.request_failed) + response)
            }
            return
        }

        val sendResponse = SendResponse(logId, status, response)
        val request = OneTimeWorkRequestBuilder<UpdateLogsWorker>().setInputData(
            workDataOf(
                Worker.UPDATE_LOGS to Gson().toJson(sendResponse)
            )
        ).build()
        WorkManager.getInstance(XUtil.getContext()).enqueue(request)
    }

    private fun cn.ppps.forwarder.database.entity.Msg.toMsgInfo() = MsgInfo(
        type = type,
        from = from,
        content = content,
        date = time,
        simInfo = simInfo,
        simSlot = simSlot,
        subId = subId,
        callType = callType,
        uid = appUid,
    )

}
