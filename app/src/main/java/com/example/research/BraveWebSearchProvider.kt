package com.example.research

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.concurrent.TimeUnit

/** Per-install Android Keystore encryption; never commit a web API key into an APK or logs. */
class BraveKeyVault(private val context: Context) {
    private val alias = "myai.brave.search.v1"
    private val prefs by lazy { context.getSharedPreferences("myai_web_search_secret", Context.MODE_PRIVATE) }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }
    fun save(token: String) {
        require(token.length in 16..512 && !token.contains(Regex("[\\s\\r\\n]"))) { "Invalid Search API token" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString("token", encoded).commit()) { "Unable to save encrypted API token" }
    }
    fun clear() { prefs.edit().remove("token").apply() }
    fun isConfigured(): Boolean = !prefs.getString("token", null).isNullOrEmpty()
    fun read(): String? {
        val stored = prefs.getString("token", null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.DEFAULT)
            require(bytes.size > 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0,12)))
            cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
        } catch (_: Exception) { null }
    }
}

/** Optional real-web provider. Wikipedia remains a keyless fallback when this is not configured. */
class BraveWebSearchProvider(private val vault: BraveKeyVault) : ResearchProvider {
    override val providerId: String = "brave_web"
    override val displayName: String = "Brave Web Search (opt-in API key)"
    private val http = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .build()
    override suspend fun search(sanitizedQuery: String, accessedTimeStr: String): Result<List<CitationSource>> =
        withContext(Dispatchers.IO) {
            try {
                val token = vault.read() ?: return@withContext Result.success(emptyList())
                val url = "https://api.search.brave.com/res/v1/web/search".toHttpUrlOrNull()!!
                    .newBuilder().addQueryParameter("q", sanitizedQuery.take(160))
                    .addQueryParameter("count", "5")
                    .addQueryParameter("safesearch", "moderate").build()
                val req = Request.Builder().url(url).header("Accept", "application/json")
                    .header("X-Subscription-Token", token).get().build()
                http.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Search provider HTTP ${response.code}")
                    val raw = response.body?.byteStream()?.use { stream ->
                        // Bounded read: remote data must never allocate arbitrary amounts of memory.
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (out.size() <= 1_048_576) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: throw IOException("Empty Search response")
                    if (raw.size > 1_048_576) throw IOException("Search response exceeds 1 MiB")
                    val array = JSONObject(String(raw, Charsets.UTF_8))
                        .optJSONObject("web")?.optJSONArray("results")
                        ?: return@withContext Result.success(emptyList())
                    val results = mutableListOf<CitationSource>()
                    for (i in 0 until minOf(array.length(), 5)) {
                        val item = array.optJSONObject(i) ?: continue
                        val page = item.optString("url").toHttpUrlOrNull() ?: continue
                        if (page.scheme != "https" || page.host.isBlank()) continue
                        val title = UntrustedWebContentSanitizer.sanitizeSnippet(item.optString("title"), 130)
                        val snippet = UntrustedWebContentSanitizer.sanitizeSnippet(item.optString("description"), 420)
                        if (title.isNotBlank() && snippet.isNotBlank()) {
                            results.add(CitationSource(title, page.toString(), snippet, accessedTimeStr,
                                isOfficialEncyclopedic = false, providerId = providerId))
                        }
                    }
                    Result.success(results)
                }
            } catch (e: Exception) { Result.failure(e) }
        }
}
