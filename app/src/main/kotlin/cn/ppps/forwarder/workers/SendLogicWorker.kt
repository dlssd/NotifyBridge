package cn.ppps.forwarder.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.gson.Gson
import cn.ppps.forwarder.core.Core
import cn.ppps.forwarder.database.entity.Logs
import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.entity.MsgInfo
import cn.ppps.forwarder.utils.Log
import cn.ppps.forwarder.utils.SendUtils
import cn.ppps.forwarder.utils.Worker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SendLogicWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {

        var logId = inputData.getLong(Worker.LOG_ID, 0L)
        try {
            val msgInfoJson = inputData.getString(Worker.SEND_MSG_INFO)
            val msgInfo = Gson().fromJson(msgInfoJson, MsgInfo::class.java) ?: return@withContext Result.failure()
            val ruleJson = inputData.getString(Worker.RULE)
            val senderIndex = inputData.getInt(Worker.SENDER_INDEX, 0)
            val msgId = inputData.getLong(Worker.MSG_ID, 0L)
            Log.d("SendLogicWorker", "continue send: package=${msgInfo.from} uid=${msgInfo.uid} senderIndex=$senderIndex msgId=$msgId")

            val rule = Gson().fromJson(ruleJson, Rule::class.java) ?: return@withContext Result.failure()
            if (senderIndex !in rule.senderList.indices) return@withContext Result.failure()
            val sender = rule.senderList[senderIndex]
            if (logId > 0L) {
                Core.logs.updateStatus(logId, 1, "Manual retry started")
            } else if (msgId > 0 && rule.id > 0) {
                val log = Logs(0, rule.type, msgId, rule.id, sender.id)
                logId = Core.logs.insert(log)
            } else if (msgId == -1L) {
                //自动任务的不需要吐司或者更新日志，特殊处理 logId = -1，msgId = -1
                logId = -1L
            }

            val result = SendUtils.sendMsgSenderAwait(msgInfo, rule, senderIndex, logId, msgId)
            return@withContext if (result.isSuccess) Result.success() else Result.failure()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (logId > 0L) {
                Core.logs.updateStatus(logId, 0, "SendLogicWorker failed before Bark completion")
            }
            Log.e("SendLogicWorker", "SendLogicWorker failed: ${exception.javaClass.simpleName}: ${exception.message}")
            return@withContext Result.failure()
        }
    }

}
