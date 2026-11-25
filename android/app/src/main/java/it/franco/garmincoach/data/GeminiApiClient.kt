package it.franco.garmincoach.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiApiClient(private val context: Context) {

    data class AiResponse(
        val message: String,
        val proposalJson: String? = null
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val backendUrl = "https://garmin-ai-workout-bot.vercel.app/api/ai_chat"

    suspend fun analyzeWorkout(
        apiKey: String,
        imageBitmap: Bitmap?,
        userText: String,
        chatHistory: List<Pair<String, String>> = emptyList()
    ): Result<AiResponse> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext callBackendAi(imageBitmap, userText, chatHistory)
        }

        try {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey"

            val contents = JSONArray()

            // Storico precedente della conversazione
            for ((role, text) in chatHistory) {
                val turn = JSONObject()
                turn.put("role", if (role == "user") "user" else "model")
                val parts = JSONArray()
                val partObj = JSONObject().put("text", text)
                parts.put(partObj)
                turn.put("parts", parts)
                contents.put(turn)
            }

            // Turno attuale
            val currentTurn = JSONObject().put("role", "user")
            val currentParts = JSONArray()

            if (imageBitmap != null) {
                val stream = ByteArrayOutputStream()
                imageBitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                val base64Img = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                val imgPart = JSONObject()
                val inlineData = JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", base64Img)
                imgPart.put("inlineData", inlineData)
                currentParts.put(imgPart)
            }

            val promptText = if (userText.isNotBlank()) userText else "Estrai e struttura questo allenamento per Garmin Connect rispettando le regole."
            currentParts.put(JSONObject().put("text", promptText))
            currentTurn.put("parts", currentParts)
            contents.put(currentTurn)

            val payload = JSONObject()
            payload.put("contents", contents)

            val systemInstruction = JSONObject()
            val sysParts = JSONArray().put(
                JSONObject().put(
                    "text",
                    """Sei l'Assistente Personale Garmin per gli allenamenti di Francesco.
                    Regole fisse:
                    1. Riscaldamento in palestra: Cyclette a tempo (5 min), Mobilità Generale e Specifica SEMPRE con Tasto LAP (use_lap_button=true, duration=0).
                    2. Corsa: dopo il riscaldamento continuo (10 min), inserisci sempre 'Tecnica di corsa e attivazione' con Tasto LAP prima delle ripetute.
                    3. Z2 cardiaca -> imposta Zona 2 Garmin (mappatura diretta 1:1 tra zona richiesta e zona Garmin).
                    4. Rispondi in italiano con tono chiaro, incoraggiante e preciso."""
                )
            )
            systemInstruction.put("parts", sysParts)
            payload.put("systemInstruction", systemInstruction)

            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            val resp = httpClient.newCall(req).execute()
            val respBody = resp.body?.string().orEmpty()

            if (!resp.isSuccessful) {
                // Fallback sul backend Vercel se l'API key locale dà errore
                return@withContext callBackendAi(imageBitmap, userText, chatHistory)
            }

            val jsonResp = JSONObject(respBody)
            val candidates = jsonResp.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                return@withContext callBackendAi(imageBitmap, userText, chatHistory)
            }
            val textOutput = candidates.getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")

            Result.success(AiResponse(message = textOutput, proposalJson = null))
        } catch (e: Exception) {
            // Fallback sul backend Vercel
            callBackendAi(imageBitmap, userText, chatHistory)
        }
    }

    suspend fun analyzeWorkoutSheet(
        apiKey: String,
        imageBitmap: Bitmap?,
        userText: String,
        chatHistory: List<Pair<String, String>> = emptyList()
    ): Result<String> {
        val res = analyzeWorkout(apiKey, imageBitmap, userText, chatHistory)
        return if (res.isSuccess) {
            Result.success(res.getOrThrow().message)
        } else {
            Result.failure(res.exceptionOrNull() ?: Exception("Errore sconosciuto"))
        }
    }

    private suspend fun callBackendAi(
        imageBitmap: Bitmap?,
        userText: String,
        chatHistory: List<Pair<String, String>>
    ): Result<AiResponse> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
            payload.put("prompt", if (userText.isNotBlank()) userText else "Estrai e struttura questo allenamento per Garmin Connect rispettando le regole.")

            if (imageBitmap != null) {
                val stream = ByteArrayOutputStream()
                imageBitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                val base64Img = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                payload.put("image_base64", base64Img)
            }

            val histArr = JSONArray()
            for ((role, text) in chatHistory) {
                val item = JSONObject().put("role", role).put("text", text)
                histArr.put(item)
            }
            payload.put("chat_history", histArr)

            val req = Request.Builder()
                .url(backendUrl)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            val resp = httpClient.newCall(req).execute()
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore Cloud AI: $respBody"))
            }

            val json = JSONObject(respBody)
            val textOutput = json.optString("response", "Elaborazione completata.")
            val proposalObj = json.optJSONObject("proposal")
            val proposalJson = proposalObj?.toString()

            Result.success(AiResponse(message = textOutput, proposalJson = proposalJson))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
