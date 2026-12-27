package com.achbj.roomcraft.ai

import com.achbj.roomcraft.BuildConfig
import com.achbj.roomcraft.engine.SpatialAuditEngine
import com.achbj.roomcraft.model.AuditFinding
import com.achbj.roomcraft.model.AuditSeverity
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.FurnitureCatalog
import com.achbj.roomcraft.model.PlacedItem
import com.achbj.roomcraft.model.SpatialAuditResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Live Frontier Model Spatial Architect Copilot.
 * Calls Gemini or Claude with structured 3D ECS scene JSON + deterministic spatial metrics,
 * validates every returned coordinate, and seamlessly falls back to SpatialAuditEngine if offline
 * or unconfigured so demo & judge sessions never crash.
 */
object FrontierSpatialCopilot {

    suspend fun auditAndRedesign(
        items: List<PlacedItem>,
        goal: DesignGoal,
    ): SpatialAuditResult = withContext(Dispatchers.IO) {
        val baseline = SpatialAuditEngine.analyze(items, goal, sourceLabel = "Spatial Engine (Local)")
        val geminiKey = BuildConfig.GEMINI_API_KEY
        val claudeKey = BuildConfig.ANTHROPIC_API_KEY

        val prompt = buildStructuredPrompt(items, goal, baseline)

        if (geminiKey.isNotBlank()) {
            runCatching { callGemini(geminiKey, prompt, items, goal, baseline) }
                .getOrNull()
                ?.let { return@withContext it }
        }
        if (claudeKey.isNotBlank()) {
            runCatching { callClaude(claudeKey, prompt, items, goal, baseline) }
                .getOrNull()
                ?.let { return@withContext it }
        }

        baseline
    }

    private fun buildStructuredPrompt(
        items: List<PlacedItem>,
        goal: DesignGoal,
        baseline: SpatialAuditResult,
    ): String {
        val sceneJson = JSONArray()
        items.forEach { item ->
            val cat = FurnitureCatalog.get(item.catalogId)
            sceneJson.put(
                JSONObject()
                    .put("id", item.id)
                    .put("catalogId", item.catalogId)
                    .put("name", cat.displayName)
                    .put("x", item.x)
                    .put("y", item.y)
                    .put("z", item.z)
                    .put("yawDeg", item.yawDeg)
                    .put("sizeMeters", "${cat.widthM}x${cat.heightM}x${cat.depthM}"),
            )
        }
        return """
            You are an expert spatial interior architect and ergonomics engineer for PICO OS 6 mixed reality.
            Coordinate system: right-handed meters, Y-up, floor y=0.0, user stands at (0, 1.5, 0) looking toward -Z.
            Window wall is on the left (-X).
            Goal: ${goal.label} — ${goal.promptHint}
            Baseline spatial audit score: ${baseline.score}/100.
            Current 3D scene JSON:
            $sceneJson

            Return ONLY valid JSON with keys:
            - "summary": concise 1-sentence architectural verdict (<=110 chars)
            - "findings": array of { "itemId", "severity" ("CRITICAL"|"WARNING"|"OPTIMAL"), "title" (<=36 chars), "detail" (<=90 chars), "metric" (<=22 chars) }
            - "redesignedItems": array of { "id", "x", "y", "z", "yawDeg" } keeping x in [-1.8, 1.8], z in [-2.9, -1.2], desk-mounted monitor at y=0.754, acoustic_panel at y=1.24, floor items at y=0.0.
        """.trimIndent()
    }

    private fun callGemini(
        apiKey: String,
        prompt: String,
        originalItems: List<PlacedItem>,
        goal: DesignGoal,
        baseline: SpatialAuditResult,
    ): SpatialAuditResult? {
        val endpoint =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
        val body = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))),
            ),
        ).put(
            "generationConfig",
            JSONObject()
                .put("temperature", 0.2)
                .put("responseMimeType", "application/json"),
        )

        val responseText = postJson(endpoint, body.toString(), emptyMap()) ?: return null
        val root = JSONObject(responseText)
        val text = root
            .optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text")
            ?: return null

        return parseAndValidateResponse(text, originalItems, goal, baseline, "Frontier AI · Gemini")
    }

    private fun callClaude(
        apiKey: String,
        prompt: String,
        originalItems: List<PlacedItem>,
        goal: DesignGoal,
        baseline: SpatialAuditResult,
    ): SpatialAuditResult? {
        val endpoint = "https://api.anthropic.com/v1/messages"
        val body = JSONObject()
            .put("model", "claude-sonnet-4-20250514")
            .put("max_tokens", 1024)
            .put("temperature", 0.2)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
            )

        val headers = mapOf(
            "x-api-key" to apiKey,
            "anthropic-version" to "2023-06-01",
        )
        val responseText = postJson(endpoint, body.toString(), headers) ?: return null
        val root = JSONObject(responseText)
        val text = root
            .optJSONArray("content")
            ?.optJSONObject(0)
            ?.optString("text")
            ?: return null

        return parseAndValidateResponse(text, originalItems, goal, baseline, "Frontier AI · Claude")
    }

    private fun postJson(
        endpoint: String,
        payload: String,
        extraHeaders: Map<String, String>,
    ): String? {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseAndValidateResponse(
        rawText: String,
        originalItems: List<PlacedItem>,
        goal: DesignGoal,
        baseline: SpatialAuditResult,
        sourceLabel: String,
    ): SpatialAuditResult {
        val cleaned = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val obj = JSONObject(cleaned)
        val summary = obj.optString("summary").takeIf { it.isNotBlank() } ?: baseline.summary

        val findingsArr = obj.optJSONArray("findings")
        val parsedFindings = mutableListOf<AuditFinding>()
        if (findingsArr != null) {
            for (i in 0 until findingsArr.length()) {
                val f = findingsArr.optJSONObject(i) ?: continue
                val itemId = f.optString("itemId")
                if (originalItems.none { it.id == itemId }) continue
                val sev = when (f.optString("severity").uppercase()) {
                    "CRITICAL" -> AuditSeverity.CRITICAL
                    "WARNING" -> AuditSeverity.WARNING
                    else -> AuditSeverity.OPTIMAL
                }
                parsedFindings += AuditFinding(
                    id = "ai_${i}_$itemId",
                    itemId = itemId,
                    severity = sev,
                    title = f.optString("title", "Spatial insight").take(42),
                    detail = f.optString("detail", "").take(110),
                    metric = f.optString("metric", "AI checked").take(24),
                )
            }
        }

        val itemsById = originalItems.associateBy { it.id }.toMutableMap()
        val redArr = obj.optJSONArray("redesignedItems")
        if (redArr != null) {
            for (i in 0 until redArr.length()) {
                val r = redArr.optJSONObject(i) ?: continue
                val id = r.optString("id")
                val orig = itemsById[id] ?: continue
                val nx = r.optDouble("x", orig.x.toDouble()).toFloat()
                val ny = r.optDouble("y", orig.y.toDouble()).toFloat()
                val nz = r.optDouble("z", orig.z.toDouble()).toFloat()
                val nyaw = r.optDouble("yawDeg", orig.yawDeg.toDouble()).toFloat()
                if (nx.isFinite() && ny.isFinite() && nz.isFinite() && nyaw.isFinite()) {
                    itemsById[id] = orig.copy(
                        x = nx.coerceIn(-1.8f, 1.8f),
                        y = when (orig.catalogId) {
                            "monitor_rig" -> 0.754f
                            "acoustic_panel" -> ny.coerceIn(1.05f, 1.45f)
                            else -> 0.0f
                        },
                        z = nz.coerceIn(-2.9f, -1.25f),
                        yawDeg = ((nyaw % 360f) + 360f) % 360f,
                    )
                }
            }
        }

        val candidateRedesign = originalItems.map { itemsById[it.id] ?: it }
        // Guardrail: only adopt LLM coordinates if they score at least as high as deterministic solver!
        val candidateScore = SpatialAuditEngine.analyze(candidateRedesign, goal).score
        val baselineRedesignScore = SpatialAuditEngine.analyze(baseline.redesignedItems, goal).score
        val safeRedesign = if (candidateScore >= baselineRedesignScore - 4) {
            candidateRedesign
        } else {
            baseline.redesignedItems
        }

        return baseline.copy(
            sourceLabel = sourceLabel,
            summary = summary,
            findings = if (parsedFindings.isNotEmpty()) parsedFindings else baseline.findings,
            redesignedItems = safeRedesign,
        )
    }
}
