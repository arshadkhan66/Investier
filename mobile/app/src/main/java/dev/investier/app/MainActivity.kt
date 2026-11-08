package dev.investier.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val bg = Color.parseColor("#080A0F")
    private val panel = Color.parseColor("#10131C")
    private val line = Color.parseColor("#232838")
    private val ink = Color.parseColor("#E8ECF5")
    private val inkDim = Color.parseColor("#98A1B8")
    private val accent = Color.parseColor("#5EEAD4")
    private val accent2 = Color.parseColor("#818CF8")
    private val fail = Color.parseColor("#FF6B6B")
    private val warn = Color.parseColor("#FFC857")
    private val pass = Color.parseColor("#4ADE80")
    private val infoC = Color.parseColor("#7AA2FF")

    private lateinit var targetInput: EditText
    private lateinit var instrInput: EditText
    private lateinit var runBtn: Button
    private lateinit var resultsBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(18), dp(16), dp(16))
        }

        // Header
        val title = TextView(this).apply {
            text = "Investier"
            setTextColor(ink)
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "Universal test & diagnostic — runs on this phone"
            setTextColor(inkDim)
            textSize = 12f
            setPadding(0, dp(2), 0, dp(14))
        }
        root.addView(title)
        root.addView(subtitle)

        // Target input
        root.addView(label("TARGET (URL, API or GraphQL endpoint)"))
        targetInput = EditText(this).apply {
            hint = "https://example.com"
            setTextColor(ink)
            setHintTextColor(inkDim)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            background = box(panel)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(targetInput, matchWrap())

        // Instruction input
        root.addView(label("INSTRUCTION (plain English)"))
        instrInput = EditText(this).apply {
            hint = "test everything, especially security and the API"
            setTextColor(ink)
            setHintTextColor(inkDim)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            gravity = Gravity.TOP
            background = box(panel)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(instrInput, matchWrap())

        // Run button
        runBtn = Button(this).apply {
            text = "RUN DIAGNOSTIC"
            setTextColor(Color.parseColor("#08110F"))
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(accent, accent2)
            ).apply { cornerRadius = dp(12).toFloat() }
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { startRun() }
        }
        root.addView(runBtn, matchWrap(top = 16))

        // Results
        resultsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(resultsBox, matchWrap(top = 16))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            addView(root, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(scroll)
    }

    private fun startRun() {
        val target = targetInput.text.toString().trim()
        val instr = instrInput.text.toString().trim()
        if (target.isEmpty()) {
            Toast.makeText(this, "Enter a target first", Toast.LENGTH_SHORT).show()
            return
        }
        runBtn.isEnabled = false
        runBtn.text = "RUNNING…"
        resultsBox.removeAllViews()
        resultsBox.addView(note("Running read-only probes from this device…"))

        thread {
            val report = try {
                Engine.run(target, instr)
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                runBtn.isEnabled = true
                runBtn.text = "RUN DIAGNOSTIC"
                resultsBox.removeAllViews()
                if (report == null) {
                    resultsBox.addView(note("The run failed. Check the target and your connection."))
                } else {
                    render(report)
                }
            }
        }
    }

    private fun render(r: Report) {
        // Score card
        val scoreCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(panel)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val scoreRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scoreRow.addView(TextView(this).apply {
            text = r.score.toString()
            setTextColor(scoreColor(r.score))
            textSize = 44f
            setTypeface(typeface, Typeface.BOLD)
        })
        scoreRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = "/100  ${r.grade}"
                setTextColor(ink)
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = "${r.counts["pass"]} pass · ${r.counts["warn"]} warn · ${r.counts["fail"]} fail"
                setTextColor(inkDim)
                textSize = 12f
            })
        })
        scoreCard.addView(scoreRow)
        scoreCard.addView(TextView(this).apply {
            text = r.verdict
            setTextColor(verdictColor(r.verdict))
            textSize = 13f
            setPadding(0, dp(12), 0, 0)
        })
        resultsBox.addView(scoreCard, matchWrap())

        // Defects
        if (r.defects.isNotEmpty()) {
            resultsBox.addView(section("DEFECTS (${r.defects.size})"))
            r.defects.forEach { d ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = box(panel)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
                card.addView(TextView(this).apply {
                    text = "[${d.severity.uppercase()}]  ${d.name}"
                    setTextColor(sevColor(d.severity))
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                })
                card.addView(TextView(this).apply {
                    text = "${d.category} · ${d.detail}"
                    setTextColor(inkDim)
                    textSize = 12.5f
                    setPadding(0, dp(5), 0, 0)
                })
                if (d.evidence.isNotBlank()) card.addView(TextView(this).apply {
                    text = d.evidence
                    setTextColor(Color.parseColor("#616B83"))
                    textSize = 11f
                    setPadding(0, dp(4), 0, 0)
                })
                resultsBox.addView(card, matchWrap(top = 8))
            }
        }

        // Missing
        if (r.missing.isNotEmpty()) {
            resultsBox.addView(section("MISSING CAPABILITIES"))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = box(panel)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            r.missing.forEach { m ->
                card.addView(TextView(this).apply {
                    text = "• [${m.severity.uppercase()}] ${m.item}"
                    setTextColor(ink)
                    textSize = 13f
                    setPadding(0, dp(3), 0, dp(3))
                })
            }
            resultsBox.addView(card, matchWrap(top = 8))
        }

        // Risks
        if (r.risks.isNotEmpty()) {
            resultsBox.addView(section("PREDICTED RISK IF SHIPPED AS-IS"))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = box(panel)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            r.risks.forEach { risk ->
                card.addView(TextView(this).apply {
                    text = "[${risk.level.uppercase()}] ${risk.text}"
                    setTextColor(sevColor(risk.level))
                    textSize = 12.5f
                    setPadding(0, dp(5), 0, dp(5))
                })
            }
            resultsBox.addView(card, matchWrap(top = 8))
        }

        // Passed
        if (r.passed.isNotEmpty()) {
            resultsBox.addView(section("PASSED (${r.passed.size})"))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = box(panel)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            r.passed.forEach { p ->
                card.addView(TextView(this).apply {
                    text = "✓  ${p.name}"
                    setTextColor(inkDim)
                    textSize = 12.5f
                    setPadding(0, dp(3), 0, dp(3))
                })
            }
            resultsBox.addView(card, matchWrap(top = 8))
        }

        // Full report
        resultsBox.addView(section("FULL REPORT"))
        resultsBox.addView(TextView(this).apply {
            text = r.reportText
            setTextColor(Color.parseColor("#C3CBDD"))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            background = box(Color.parseColor("#070A0F"))
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }, matchWrap(top = 8))
    }

    // -- small helpers ---------------------------------------------------

    private fun label(t: String) = TextView(this).apply {
        text = t
        setTextColor(inkDim)
        textSize = 11f
        setPadding(0, dp(12), 0, dp(6))
    }

    private fun section(t: String) = TextView(this).apply {
        text = t
        setTextColor(ink)
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(2))
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        setTextColor(inkDim)
        textSize = 13f
    }

    private fun box(color: Int) = GradientDrawable().apply {
        setColor(color)
        setStroke(dp(1), line)
        cornerRadius = dp(12).toFloat()
    }

    private fun scoreColor(s: Int) = when {
        s >= 75 -> pass
        s >= 55 -> warn
        else -> fail
    }

    private fun sevColor(sev: String) = when (sev) {
        "critical" -> fail
        "high" -> Color.parseColor("#FF9F6B")
        "medium" -> warn
        "low" -> inkDim
        else -> infoC
    }

    private fun verdictColor(v: String) = when {
        v.startsWith("NOT READY") -> fail
        v.startsWith("SHIP WITH CAUTION") -> warn
        else -> pass
    }

    private fun matchWrap(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
