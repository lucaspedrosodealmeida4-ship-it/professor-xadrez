package com.professor.xadrez

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class ChessAnalysisResult(
    val fen: String,
    val bestMove: String,
    val explanation: String,
    val threatMove: String?
)

object ChessVisionClient {

    fun analyzeBoard(
        apiKey: String,
        boardBitmap: Bitmap,
        isFlipped: Boolean,
        teacherMode: Boolean
    ): Result<ChessAnalysisResult> {
        if (apiKey.isBlank()) {
            return Result.failure(IllegalArgumentException("API Key do Gemini não configurada"))
        }

        return try {
            val stream = ByteArrayOutputStream()
            boardBitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            val base64Image = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)

            val orientation = if (isFlipped) "Pretas na parte de baixo" else "Brancas na parte de baixo"
            val prompt = """
                Você é um professor de xadrez especialista em visão computacional.
                Analise esta imagem de um tabuleiro de xadrez ($orientation).
                1. Identifique todas as peças e corrija inconsistências visuais óbvias (reis duplicados/ausentes, peões na 1a/8a fileira).
                2. Monte o FEN mais provável da posição.
                3. Sugira o melhor lance em notação UCI (ex: e2e4, g1f3).
                4. Se houver ameaça direta do oponente, informe em UCI (ex: d8h4) ou null.
                5. ${if (teacherMode) "Explique em 1 frase curta em português o motivo didático do lance." else "Retorne explicação vazia."}
                Responda APENAS JSON válido no formato:
                {"fen":"...","bestMove":"e2e4","threatMove":null,"explanation":"..."}
            """.trimIndent()

            val payload = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", prompt) })
                            put(JSONObject().apply {
                                put("inline_data", JSONObject().apply {
                                    put("mime_type", "image/jpeg")
                                    put("data", base64Image)
                                })
                            })
                        })
                    })
                })
            }

            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 15000
                readTimeout = 20000
            }

            OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }

            val responseText = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONObject(responseText)
            val candidates = root.optJSONArray("candidates") ?: return Result.failure(Exception("Sem resposta da IA"))
            val text = candidates.getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .replace("```json", "")
                .replace("```", "")
                .trim()

            val json = JSONObject(text)
            val rawFen = json.optString("fen", "startpos")
            val correctedFen = sanitizeFen(rawFen)
            val bestMove = json.optString("bestMove", "").trim().lowercase()
            val threat = json.optString("threatMove", "").takeIf { it.isNotBlank() && it != "null" }?.lowercase()
            val explanation = json.optString("explanation", "")

            Result.success(ChessAnalysisResult(correctedFen, bestMove, explanation, threat))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Correção básica de FEN para evitar linhas inválidas ou peças impossíveis na 1a/8a fileira
    fun sanitizeFen(fen: String): String {
        val parts = fen.trim().split(" ")
        val ranks = parts.firstOrNull()?.split("/") ?: return fen
        if (ranks.size != 8) return fen

        val fixedRanks = ranks.mapIndexed { idx, rank ->
            if (idx == 0 || idx == 7) {
                rank.replace("P", "1").replace("p", "1")
            } else {
                rank
            }
        }
        val boardPart = fixedRanks.joinToString("/")
        val rest = if (parts.size > 1) " " + parts.drop(1).joinToString(" ") else " w - - 0 1"
        return boardPart + rest
    }
}
