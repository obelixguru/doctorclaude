package com.drclaude.ai

import android.util.Log
import com.drclaude.data.CredentialsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class ChatLine(
    val mine: Boolean, val text: String,
    /** Written by the setting that thinks longer. */
    val deep: Boolean = false,
    /** The assistant recognised an emergency: the numbers are one tap away under this answer. */
    val urgent: Boolean = false,
)

enum class ChatProblem { NO_ANSWER, DAY_FULL }

data class ChatState(
    val lines: List<ChatLine> = emptyList(),
    val waitingSinceMs: Long? = null,
    /** Asked to think longer from the start. */
    val deep: Boolean = false,
    val problem: ChatProblem? = null,
)

/**
 * Any question, answered by the `mechabetics-chat` function. The talk lives on this phone only (encrypted prefs),
 * one per person. It has its own scope: an answer on its way arrives even if the page was left meanwhile.
 */
class ChatService(private val store: CredentialsStore, private val api: FamilyApi) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()
    private var person: String? = null
    private var job: Job? = null

    /** Shows this person's talk. Another person's answer still on its way is given up. */
    @Synchronized
    fun open(patientId: String) {
        if (person == patientId) return
        job?.cancel()
        person = patientId
        _state.value = ChatState(ChatCodec.decode(store.chatMemory(FamilyApi.memoryKey(patientId))))
    }

    /** Is the assistant open to this person? The last answer is kept, so that the entry does not blink offline. */
    suspend fun allowed(patientId: String): Boolean {
        val key = FamilyApi.memoryKey(patientId)
        try {
            val r = api.post(FUNCTION, patientId, JSONObject().put("ping", true), 20)
            if (r?.ok == true) store.setChatAllowed(key, r.json?.optBoolean("allowed") == true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "not reached: ${e.javaClass.simpleName}")
        }
        return store.chatAllowed(key)
    }

    @Synchronized
    fun ask(question: String, lang: String) {
        if (question.isBlank() || _state.value.waitingSinceMs != null) return
        send(_state.value.lines + ChatLine(true, question.trim()), lang, think = false)
    }

    /** The last question once more: after a failure, or with a longer thought, whose answer takes the place of the first. */
    @Synchronized
    fun again(lang: String, think: Boolean) {
        val lines = _state.value.lines.dropLastWhile { !it.mine }
        if (lines.isNotEmpty() && _state.value.waitingSinceMs == null) send(lines, lang, think)
    }

    @Synchronized
    fun clear() {
        val pid = person ?: return
        job?.cancel()
        store.setChatMemory(FamilyApi.memoryKey(pid), null)
        _state.value = ChatState()
    }

    private fun send(lines: List<ChatLine>, lang: String, think: Boolean) {
        val pid = person ?: return
        val before = _state.value.lines
        keep(pid, lines)
        _state.value = ChatState(lines, System.currentTimeMillis(), think)
        job = scope.launch {
            val (answer, problem) = try {
                val body = JSONObject().put("lang", lang).put("think", think).put("today", LocalDate.now().toString())
                    .put("messages", ChatCodec.messages(lines.takeLast(SENT)))
                val r = api.post(FUNCTION, pid, body, ANSWER_S)
                val text = r?.json?.optString("text").orEmpty()
                when {
                    r?.ok == true && text.isNotBlank() ->
                        ChatLine(false, text, r.json!!.optBoolean("deep"), r.json.optBoolean("urgent")) to null
                    r?.error == "day_full" -> null to ChatProblem.DAY_FULL
                    else -> null to ChatProblem.NO_ANSWER
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "no answer: ${e.javaClass.simpleName}")
                null to ChatProblem.NO_ANSWER
            }
            settle(pid, when {
                answer != null -> lines + answer
                think -> before // the first answer is better than none
                else -> lines
            }, problem)
        }
    }

    @Synchronized
    private fun settle(pid: String, lines: List<ChatLine>, problem: ChatProblem?) {
        if (person != pid) return
        keep(pid, lines)
        _state.value = ChatState(lines, problem = problem)
    }

    private fun keep(pid: String, lines: List<ChatLine>) =
        store.setChatMemory(FamilyApi.memoryKey(pid), ChatCodec.encode(lines.takeLast(KEPT)))

    private companion object {
        const val TAG = "Chat"
        const val FUNCTION = "mechabetics-chat"
        /** A little more than the server gives itself. */
        const val ANSWER_S = 140L
        const val SENT = 12
        const val KEPT = 80
    }
}

object ChatCodec {
    fun encode(lines: List<ChatLine>): String = JSONArray().apply {
        for (l in lines) put(JSONObject().put("m", l.mine).put("t", l.text).put("d", l.deep).put("u", l.urgent))
    }.toString()

    fun decode(s: String?): List<ChatLine> {
        val a = runCatching { JSONArray(s.orEmpty()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            o.optString("t").takeIf { it.isNotBlank() }?.let { ChatLine(o.optBoolean("m"), it, o.optBoolean("d"), o.optBoolean("u")) }
        }
    }

    /** What the server reads: who said what, nothing else. */
    fun messages(lines: List<ChatLine>): JSONArray = JSONArray().apply {
        for (l in lines) put(JSONObject().put("who", if (l.mine) "me" else "ai").put("text", l.text))
    }
}
