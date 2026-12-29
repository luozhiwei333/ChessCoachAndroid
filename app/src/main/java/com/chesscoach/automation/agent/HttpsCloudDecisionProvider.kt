package com.chesscoach.automation.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

fun interface CloudSessionTokenProvider {
    suspend fun accessToken(): String?
}

/**
 * HTTPS adapter for the project's own cloud gateway. Provider/model credentials stay
 * on that server; the Android app receives only a short-lived user session token.
 * The gateway must implement POST /v1/agent/decide and return the documented JSON shape.
 */
class HttpsCloudDecisionProvider(
    private val baseUrl: String,
    private val tokenProvider: CloudSessionTokenProvider,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 20_000
) : CloudDecisionProvider {
    init {
        require(baseUrl.startsWith("https://", ignoreCase = true)) { "cloud_gateway_requires_https" }
        require(connectTimeoutMs in 1_000..30_000)
        require(readTimeoutMs in 1_000..60_000)
    }

    override suspend fun decide(request: CloudDecisionRequest): CloudDecisionResponse = withContext(Dispatchers.IO) {
        val token = tokenProvider.accessToken()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("cloud_session_token_missing")
        val url = URL(baseUrl.trimEnd('/') + "/v1/agent/decide")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val body = encodeRequest(request).toString().toByteArray(Charsets.UTF_8)
            require(body.size <= 16_000_000) { "cloud_request_too_large" }
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.use { input ->
                val bytes = input.readBytes()
                require(bytes.size <= 1_000_000) { "cloud_response_too_large" }
                bytes.toString(Charsets.UTF_8)
            } ?: ""
            if (status !in 200..299) throw IllegalStateException("cloud_http_$status:${responseText.take(500)}")
            decodeResponse(JSONObject(responseText))
        } finally {
            connection.disconnect()
        }
    }

    private fun encodeRequest(request: CloudDecisionRequest): JSONObject = JSONObject().apply {
        put("requestId", request.requestId)
        put("productId", request.productId)
        put("region", request.region)
        put("setId", request.setId)
        put("gamePatch", request.gamePatch)
        put("locale", request.locale)
        put("screenState", request.screenState.name)
        put("frame", JSONObject().apply {
            put("frameId", request.frame.frameId)
            put("width", request.frame.width)
            put("height", request.frame.height)
            put("rotationDegrees", request.frame.rotationDegrees)
            put("capturedAtEpochMs", request.frame.capturedAtEpochMs)
            put("mimeType", request.frameImage.mimeType)
            put("imageBase64", request.frameImage.base64Data)
        })
        put("observation", encodeObservation(request.observation))
        put("allowedActions", JSONArray(request.allowedActions.map { it.name }))
        put("recentMemory", JSONArray().apply {
            request.recentMemory.forEach { memory ->
                put(JSONObject().apply {
                    putNullable("stage", memory.stage)
                    putNullable("gold", memory.gold)
                    putNullable("level", memory.level)
                    put("chosenAugments", JSONArray(memory.chosenAugments))
                    put("ownedChampionIds", JSONArray(memory.ownedChampionIds))
                    put("lastConfirmedActions", JSONArray(memory.lastConfirmedActions))
                })
            }
        })
    }

    private fun encodeObservation(observation: GameObservation) = JSONObject().apply {
        put("frameId", observation.frame.frameId)
        put("screenState", observation.screenState.name)
        putRecognized("stage", observation.stage)
        putRecognized("gold", observation.gold)
        putRecognized("health", observation.health)
        putRecognized("level", observation.level)
        putRecognized("experience", observation.experience)
        put("shop", JSONArray().apply {
            observation.shop.forEach { slot ->
                put(JSONObject().apply {
                    put("slot", slot.slot)
                    putRecognized("championId", slot.championId)
                    putRecognized("cost", slot.cost)
                })
            }
        })
        put("boardEvidenceComplete", observation.boardEvidenceComplete)
        put("board", JSONArray().apply {
            observation.board.forEach { unit ->
                put(JSONObject().apply {
                    putRecognized("championId", unit.championId)
                    putRecognized("starLevel", unit.starLevel)
                    putNullable("benchIndex", unit.benchIndex)
                    put("boardPosition", unit.boardPosition?.let { point ->
                        JSONObject().put("x", point.x).put("y", point.y)
                    } ?: JSONObject.NULL)
                })
            }
        })
        put("augmentChoices", JSONArray().apply {
            observation.augmentChoices.forEach { putRecognized("choice", it) }
        })
    }

    private fun JSONObject.putRecognized(key: String, value: RecognizedValue<*>?) {
        put(key, value?.let {
            JSONObject().apply {
                putNullable("value", it.value)
                put("confidence", it.confidence)
                put("source", it.source)
                put("frameId", it.frameId)
            }
        } ?: JSONObject.NULL)
    }

    private fun JSONObject.putNullable(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    private fun decodeResponse(json: JSONObject): CloudDecisionResponse {
        val actionJson = json.getJSONObject("action")
        val type = GameActionType.valueOf(actionJson.getString("type"))
        fun point(key: String): NormalizedPoint? {
            val item = actionJson.optJSONObject(key) ?: return null
            return NormalizedPoint(item.getDouble("x").toFloat(), item.getDouble("y").toFloat())
        }
        val target = if (actionJson.has("targetIndex") && !actionJson.isNull("targetIndex")) actionJson.getInt("targetIndex") else null
        val action = PlannedGameAction(
            actionId = actionJson.getString("actionId"),
            type = type,
            targetIndex = target,
            from = point("from"),
            to = point("to"),
            rationale = actionJson.optString("rationale", "cloud decision"),
            basedOnFrameId = actionJson.getString("basedOnFrameId")
        )
        val uncertaintyJson = json.optJSONArray("uncertainty") ?: JSONArray()
        val uncertainty = (0 until uncertaintyJson.length()).map { uncertaintyJson.getString(it) }
        return CloudDecisionResponse(
            requestId = json.getString("requestId"),
            action = action,
            strategicSummary = json.optString("strategicSummary", ""),
            uncertainty = uncertainty,
            requiresFreshObservation = json.optBoolean("requiresFreshObservation", false)
        )
    }
}