// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：学习数据上报（给守护 App com.family.screenlock 的显式有序广播，协议见 docs/SPEC.md §9）
package com.ichi2.anki.report

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * 一次学习会话的聚合计数，按 §9.3 只发聚合不发逐题。
 */
object WordReport {
    private const val TAG = "VikiWordReport"
    private const val PREFS = "viki_word_report"
    private const val KEY_QUEUE = "queue"
    private const val KEY_DAY = "day"
    private const val KEY_DAY_SEC = "day_sec"

    private const val ACTION = "com.family.screenlock.REPORT_WORD"
    private const val TARGET_PKG = "com.family.screenlock"
    private const val TARGET_CLS = "com.family.screenlock.WordReportReceiver"

    private const val MAX_QUEUE = 200
    private const val PREF_LIMIT_MIN = "viki_daily_limit_min"   // 0 = 不限
    private const val DEFAULT_LIMIT_MIN = 30
    private const val KEY_GOAL_NOTIFIED = "goal_notified_day"
    private const val GAP_CAP_MS = 120_000L
    private const val ACK_TIMEOUT_MS = 10_000L

    private var current: Session? = null

    private data class Session(
        val id: String,
        val type: String,
        val startedAt: Long,
        var lastTick: Long,
        var durationMs: Long = 0,
        var newCount: Int = 0,
        var reviewCount: Int = 0,
        var answerCount: Int = 0,
        var correctCount: Int = 0,
    )

    // ---------------------------------------------------------------- 会话

    fun begin(ctx: Context, type: String = "study") {
        val existing = current
        if (existing != null && existing.type == type) return
        close(ctx, "back")
        val now = System.currentTimeMillis()
        current = Session(id = newSessionId(now), type = type, startedAt = now, lastTick = now)
        Log.i(TAG, "session begin id=${current!!.id} type=$type")
    }

    /** 每题作答调用一次；isNew=首学卡，isCorrect=非「忘记」 */
    fun onAnswer(ctx: Context, isNew: Boolean, isCorrect: Boolean) {
        val s = current ?: return
        val now = System.currentTimeMillis()
        // 有效时长：两次作答间隔超过 2 分钟视为离开，只按 2 分钟计
        val gap = now - s.lastTick
        s.durationMs += if (gap > GAP_CAP_MS) GAP_CAP_MS else gap
        s.lastTick = now
        s.answerCount++
        s.correctCount += if (isCorrect) 1 else 0
        if (isNew) s.newCount++ else s.reviewCount++
    }

    /** 会话结束：正常返回 / 息屏 / 被杀前回调 */
    fun end(ctx: Context, exitReason: String) = close(ctx, exitReason)

    private fun close(ctx: Context, exitReason: String) {
        val s = current ?: return
        current = null
        val now = System.currentTimeMillis()
        val tail = now - s.lastTick
        s.durationMs += if (tail > GAP_CAP_MS) GAP_CAP_MS else tail
        if (s.answerCount == 0) {
            Log.i(TAG, "session ${s.id} 无作答，丢弃")
            return
        }
        val payload = buildPayload(ctx, s, exitReason)
        Log.i(TAG, "session ${s.id} end reason=$exitReason answers=${s.answerCount}")
        enqueue(ctx, s.id, payload)
        send(ctx, s.id, payload)
    }

    // ---------------------------------------------------------------- payload

    private fun buildPayload(ctx: Context, s: Session, exitReason: String): String {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = dayString(System.currentTimeMillis())
        if (prefs.getString(KEY_DAY, null) != today) {
            prefs.edit().putString(KEY_DAY, today).putLong(KEY_DAY_SEC, 0L).apply()
        }
        val usedSec = prefs.getLong(KEY_DAY_SEC, 0L)
        val limitSec = dailyLimitSec(ctx)
        val remaining = if (limitSec <= 0) Long.MAX_VALUE else (limitSec - usedSec).coerceAtLeast(0)
        val cappedMs = (s.durationMs / 1000).coerceAtMost(remaining).let { it * 1000 }
        prefs.edit().putLong(KEY_DAY_SEC, usedSec + cappedMs / 1000).apply()

        return JSONObject().apply {
            put("session_id", s.id)
            put("session_type", s.type)
            put("duration_ms", cappedMs)
            put("new_count", s.newCount)
            put("review_count", s.reviewCount)
            put("answer_count", s.answerCount)
            put("correct_count", s.correctCount)
            put("first_answer_count", s.answerCount)
            put("started_at", iso8601(s.startedAt))
            put("ended_at", iso8601(System.currentTimeMillis()))
            put("exit_reason", exitReason)
            put("idle_ms", 0)
            put("offline", true)
            put("suspicious", false)
        }.toString()
    }

    /** 每日计分时长上限（秒）；0 表示不限。只封顶计分，不锁使用 */
    fun dailyLimitSec(ctx: Context): Long {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val min = prefs.getInt(PREF_LIMIT_MIN, DEFAULT_LIMIT_MIN)
        return if (min <= 0) 0 else min.toLong() * 60
    }

    /** 当日已计分秒数（本地累计，含守护端回填值） */
    fun todayUsedSec(ctx: Context): Long {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = dayString(System.currentTimeMillis())
        if (prefs.getString(KEY_DAY, null) != today) return 0
        return prefs.getLong(KEY_DAY_SEC, 0L)
    }

    /**
     * 到达上限时返回 true（每天只提示一次），由复习页决定弹提示或不弹。
     * 默认只提示不阻断；"到点锁定"由家长开关控制（默认关）。
     */
    fun consumeGoalNotification(ctx: Context): Boolean {
        val limit = dailyLimitSec(ctx)
        if (limit <= 0) return false
        if (todayUsedSec(ctx) < limit) return false
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = dayString(System.currentTimeMillis())
        if (prefs.getString(KEY_GOAL_NOTIFIED, null) == today) return false
        prefs.edit().putString(KEY_GOAL_NOTIFIED, today).apply()
        return true
    }

    /** 家长开关：到点锁定（默认关，需要家长密码，UI 未落地前直接读 pref） */
    fun blockWhenGoalReached(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("viki_block_when_done", false)

    // ---------------------------------------------------------------- 队列

    private fun enqueue(ctx: Context, sid: String, payload: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY_QUEUE, "[]"))
        val entry = JSONObject().apply {
            put("session_id", sid)
            put("payload", payload)
            put("state", "pending")
            put("attempts", 0)
            put("ts", System.currentTimeMillis())
        }
        arr.put(entry)
        while (arr.length() > MAX_QUEUE) arr.remove(0)
        prefs.edit().putString(KEY_QUEUE, arr.toString()).apply()
    }

    private fun setState(ctx: Context, sid: String, state: String, detail: String? = null) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY_QUEUE, "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("session_id") == sid) {
                o.put("state", state)
                o.put("attempts", o.optInt("attempts") + 1)
                if (detail != null) o.put("detail", detail)
            }
        }
        // 终态条目保留最近 40 条，避免无限膨胀
        val keep = JSONArray()
        var done = 0
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.optJSONObject(i) ?: continue
            val terminal = o.optString("state") in setOf("accepted", "duplicate", "rejected")
            if (terminal) {
                if (done >= 40) continue
                done++
            }
            keep.put(o)
        }
        val ordered = JSONArray()
        for (i in keep.length() - 1 downTo 0) ordered.put(keep.opt(i))
        prefs.edit().putString(KEY_QUEUE, ordered.toString()).apply()
    }

    /** App 启动/回前台补发 */
    fun flushQueue(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY_QUEUE, "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val state = o.optString("state")
            if (state == "pending" || state == "unknown") {
                send(ctx, o.optString("session_id"), o.optString("payload"))
            }
        }
    }

    // ---------------------------------------------------------------- 发送

    /**
     * 显式有序广播 + 回执。判定必须同时看 resultCode 与 extras（§9.8）：
     * 无接收方或无权限时 resultCode 仍是初始值、extras 为空。
     */
    private fun send(ctx: Context, sid: String, payload: String) {
        val intent = Intent(ACTION).apply {
            setComponent(ComponentName(TARGET_PKG, TARGET_CLS))
            putExtra("payload", payload)
        }
        val appCtx = ctx.applicationContext
        val handler = Handler(Looper.getMainLooper())
        var settled = false
        val timeout = Runnable {
            if (!settled) {
                settled = true
                Log.w(TAG, "session $sid 回执超时 → unknown")
                setState(appCtx, sid, "unknown", "timeout")
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (settled) return
                settled = true
                handler.removeCallbacks(timeout)
                val extras = getResultExtras(false)
                val hasDay = extras?.containsKey("day") == true
                val sec = extras?.getInt("today_duration_sec", -1) ?: -1
                if (sec >= 0) {
                    appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putLong("last_today_sec", sec.toLong()).apply()
                }
                when {
                    resultCode == 0 && hasDay -> {
                        setState(appCtx, sid, "accepted")
                        Log.i(TAG, "session $sid accepted today_sec=$sec")
                    }
                    resultCode == 1 && hasDay -> {
                        setState(appCtx, sid, "duplicate")
                        Log.i(TAG, "session $sid duplicate")
                    }
                    resultCode == 2 -> {
                        setState(appCtx, sid, "rejected", resultData)
                        Log.w(TAG, "session $sid rejected: $resultData")
                    }
                    else -> {
                        setState(appCtx, sid, "unknown", "no_receiver")
                        Log.w(TAG, "session $sid 无回执（缺接收方/无权限）→ unknown")
                    }
                }
            }
        }
        handler.postDelayed(timeout, ACK_TIMEOUT_MS)
        try {
            appCtx.sendOrderedBroadcast(intent, null, receiver, handler, android.app.Activity.RESULT_CANCELED, null, null)
        } catch (e: Exception) {
            settled = true
            handler.removeCallbacks(timeout)
            Log.w(TAG, "session $sid 发送异常: ${e.message}")
            setState(appCtx, sid, "unknown", "exception")
        }
    }

    // ---------------------------------------------------------------- 工具

    private fun newSessionId(now: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        val rand = UUID.randomUUID().toString().replace("-", "").take(6)
        return "s-${fmt.format(Date(now))}-$rand"
    }

    private fun dayString(now: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

    private fun iso8601(ts: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(ts))
    }
}
