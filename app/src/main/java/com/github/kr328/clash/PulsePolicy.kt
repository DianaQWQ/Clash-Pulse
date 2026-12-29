package com.github.kr328.clash

internal object PulsePolicy {
    fun updateDue(now: Long, success: Long, attempt: Long, failures: Int): Boolean {
        val wait = when (failures) {
            0 -> 24 * 60
            1 -> 15
            2 -> 60
            else -> 360
        } * 60_000L
        val last = if (failures == 0) success else attempt
        return last <= 0 || now < last || now - last >= wait
    }

    fun interval(baseSeconds: Int, details: Boolean, failures: Int): Long {
        val base = if (details) 5 else baseSeconds.coerceIn(10, 60)
        return (base * 1000L shl (failures - 2).coerceIn(0, 3)).coerceAtMost(120_000L)
    }

    fun route(direct: Boolean, group: String) = if (direct || group.isEmpty()) "DIRECT" else group

    fun accepts(expected: String, observed: String, changed: Boolean) =
        !changed && (observed.isEmpty() || observed == expected)

    fun status(code: Int) = when (code) {
        in 200..299 -> "正常响应"
        in 300..399 -> "重定向"
        403 -> "拒绝访问"
        405 -> "不支持 HEAD"
        429 -> "请求受限"
        in 500..599 -> "服务端异常"
        else -> "HTTP $code"
    }
}

internal class QualityWindow {
    private val samples = ArrayList<Int>(12)
    val points: List<Int> get() = samples
    var summary = listOf("—", "—", "—")
        private set
    var percentiles = "等待成功样本"
        private set

    val trend: String
        get() {
            if (samples.size < 12) return "满 12 次后比较前后两组样本"
            fun group(values: List<Int>): String {
                val valid = values.filter { it >= 0 }
                val mean = if (valid.isEmpty()) "—" else valid.average().toInt().toString() + " ms"
                return "$mean（成功 " + valid.size + "/6）"
            }
            return "前 6 次均值 " + group(samples.take(6)) + "\n后 6 次均值 " + group(samples.takeLast(6))
        }

    fun clear() {
        samples.clear()
        summary = listOf("—", "—", "—")
        percentiles = "等待成功样本"
    }

    fun add(ms: Int) {
        if (samples.size == 12) samples.removeAt(0)
        samples.add(ms)
        val valid = samples.filter { it >= 0 }.sorted()
        val jitter = series(1).filter { it >= 0 }
        summary = listOf(
            if (ms < 0) "失败" else "$ms ms",
            if (jitter.isEmpty()) "—" else jitter.average().toInt().toString() + " ms",
            ((samples.size - valid.size) * 100 / samples.size).toString() + "%"
        )
        fun rank(p: Int) = valid[(valid.size * p + 99) / 100 - 1]
        percentiles = if (valid.isEmpty()) "暂无成功样本" else
            "P50 " + rank(50) + " ms   ·   P95 " + rank(95) + " ms   ·   成功 " + valid.size + "/" + samples.size
    }

    fun series(metric: Int): List<Int> {
        var failed = 0
        return samples.mapIndexed { i, ms ->
            if (ms < 0) failed++
            when (metric) {
                1 -> if (i == 0 || ms < 0 || samples[i-1] < 0) -1 else kotlin.math.abs(ms - samples[i-1])
                2 -> failed * 100 / (i + 1)
                else -> ms
            }
        }
    }
}
