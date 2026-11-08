package dev.investier.app

data class Missing(val item: String, val severity: String, val reason: String)
data class Risk(val level: String, val text: String)

data class Report(
    val target: String,
    val score: Int,
    val grade: String,
    val summary: String,
    val verdict: String,
    val counts: Map<String, Int>,
    val defects: List<Engine.Check>,
    val passed: List<Engine.Check>,
    val info: List<Engine.Check>,
    val missing: List<Missing>,
    val risks: List<Risk>,
    val reportText: String,
    val durationS: Double
)
