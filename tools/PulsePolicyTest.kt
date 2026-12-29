package com.github.kr328.clash

// Compile alongside PulsePolicy.kt and run with the Kotlin standard library.
fun main() {
    val start = 1_000_000L
    listOf(1440, 15, 60, 360, 360).forEachIndexed { failures, minutes ->
        val due = start + minutes * 60_000L
        check(!PulsePolicy.updateDue(due - 1, start, start, failures))
        check(PulsePolicy.updateDue(due, start, start, failures))
    }
    check(PulsePolicy.updateDue(0, start, start, 1))
    check(PulsePolicy.updateDue(start, 0, 0, 0))
    check(PulsePolicy.interval(10, true, 0) == 5000L)
    check(PulsePolicy.interval(30, false, 3) == 60000L)
    check(PulsePolicy.interval(60, false, 5) == 120000L)
    check(PulsePolicy.route(true, "auto") == "DIRECT")
    check(PulsePolicy.route(false, "") == "DIRECT")
    check(PulsePolicy.route(false, "auto") == "auto")
    check(!PulsePolicy.accepts("A", "B", false))
    check(!PulsePolicy.accepts("A", "A", true))
    check(PulsePolicy.accepts("A", "A", false))
    check(PulsePolicy.status(302) == "重定向")
    check(PulsePolicy.status(405) == "不支持 HEAD")
    val window = QualityWindow()
    listOf(10, 30, -1, 100).forEach(window::add)
    check(window.summary == listOf("100 ms", "20 ms", "25%"))
    check(window.series(1) == listOf(-1, 20, -1, -1))
    check(window.series(2) == listOf(0, 0, 33, 25))
    check(window.percentiles == "P50 30 ms   ·   P95 100 ms   ·   成功 3/4")
    repeat(12) { window.add(-1) }
    check(window.points.size == 12 && window.summary == listOf("失败", "—", "100%"))
    check(window.trend.contains("成功 0/6"))
    repeat(6) { window.add(50) }
    check(window.trend.contains("后 6 次均值 50 ms"))
    window.clear()
    check(window.points.isEmpty() && window.summary.all { it == "—" })
    println("PASS: retry, cadence, route identity, status and rolling metrics")
}
