package dev.easyexe.service

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object Releases {
    private const val REPO = "MigguelGG/EasyExe"
    private const val LIMIT = 256 * 1024
    private val tagPattern = Regex("v(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})")

    data class Result(val message: String, val page: String? = null)
    data class Response(val status: Int, val json: String = "")

    private fun fetch(): Response {
        val connection = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpsURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "EasyExe-Android")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val status = connection.responseCode
            if (status == 200) Response(status, connection.inputStream.use(::readBounded))
            else Response(status)
        } finally {
            connection.disconnect()
        }
    }

    internal fun readBounded(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return bytes.toString("UTF-8")
            if (bytes.size() + n > LIMIT) throw IOException("Resposta grande demais.")
            bytes.write(buffer, 0, n)
        }
    }

    private fun version(tag: String) = tagPattern.matchEntire(tag)?.groupValues?.drop(1)?.map(String::toInt)

    fun check(current: String, request: () -> Response = ::fetch): Result {
        val invalid = Result("Release inválida ou incompatível.")
        return try {
            val response = request()
            when (response.status) {
                404 -> Result("Nenhuma Release pública disponível. O repositório pode estar privado.")
                403, 429 -> Result("Acesso limitado pelo GitHub. Tente novamente mais tarde.")
                200 -> {
                    val release = JSONObject(response.json)
                    if (release.getBoolean("draft") || release.getBoolean("prerelease")) return invalid
                    val tag = release.getString("tag_name")
                    val next = version(tag) ?: return invalid
                    val installed = version("v$current") ?: return invalid
                    val newer = next.zip(installed).firstOrNull { it.first != it.second }
                        ?.let { it.first > it.second } == true
                    // Never launch a URL returned by the network.
                    if (newer) Result("Nova versão disponível · $tag", "https://github.com/$REPO/releases/tag/$tag")
                    else Result("Nenhuma versão mais recente. Última Release · $tag")
                }
                else -> Result("Falha ao consultar o GitHub (HTTP ${response.status}).")
            }
        } catch (_: JSONException) {
            invalid
        } catch (_: SocketTimeoutException) {
            Result("O GitHub demorou para responder. Tente novamente.")
        } catch (_: IOException) {
            Result("Falha ao consultar a Release. Confira a conexão e tente novamente.")
        }
    }
}
