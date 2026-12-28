package com.osbin.butaca.data

import android.content.Context
import android.util.Log
import com.osbin.butaca.BuildConfig
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cliente HTTP único de la app (API + imágenes).
 *
 * InfinityFree responde a los clientes sin navegador con una página que carga /aes.js,
 * calcula la cookie "__test" (AES-128-CBC) y recarga la URL. Un navegador lo hace solo;
 * aquí lo hace [InfinityFreeInterceptor] en Kotlin puro, sin WebView.
 */
object Net {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    @Volatile private var instance: OkHttpClient? = null

    fun client(context: Context): OkHttpClient = instance ?: synchronized(this) {
        instance ?: build(context.applicationContext).also { instance = it }
    }

    private fun build(context: Context): OkHttpClient {
        val jar = PersistentCookieJar(PrefsCookieStore(context))
        return OkHttpClient.Builder()
            .cache(Cache(File(context.cacheDir, "http"), 30L * 1024 * 1024))
            .cookieJar(jar)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .build()
                )
            }
            .addInterceptor(InfinityFreeInterceptor(jar))
            .build()
    }
}

/* ----------------------------------------------------------------------------------------
 * Resolver del reto aes.js
 * -------------------------------------------------------------------------------------- */
object InfinityFreeSolver {
    data class Solved(val name: String, val value: String)

    private val numbers = Regex("""\b([abc])\s*=\s*toNumbers\(\s*"([0-9a-fA-F]+)"\s*\)""")
    private val cookieName = Regex("""document\.cookie\s*=\s*"([A-Za-z0-9_]+)=""")

    fun isChallenge(html: String): Boolean =
        html.contains("slowAES.decrypt") || (html.contains("aes.js") && html.contains("toNumbers("))

    /** Devuelve la cookie que calcularía el navegador, o null si la página no es el reto. */
    fun solve(html: String): Solved? {
        if (!isChallenge(html)) return null
        val v = numbers.findAll(html).associate { it.groupValues[1] to hex(it.groupValues[2]) }
        val key = v["a"] ?: return null
        val iv = v["b"] ?: return null
        val data = v["c"] ?: return null
        if (key.size != 16 || iv.size != 16 || data.isEmpty() || data.size % 16 != 0) return null
        // slowAES.decrypt(c, 2, a, b) = modo 2 (CBC), clave a, IV b, sin padding
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val plain = cipher.doFinal(data)
        val name = cookieName.find(html)?.groupValues?.get(1) ?: "__test"
        return Solved(name, plain.joinToString("") { "%02x".format(it) })
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

class InfinityFreeInterceptor(private val jar: PersistentCookieJar) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val first = chain.proceed(request)
        if (!looksLikeChallenge(first)) return first

        val html = first.peekBody(MAX_PEEK).string()
        val solved = InfinityFreeSolver.solve(html) ?: return first
        first.close()

        val url = request.url
        jar.put(url, solved.name, solved.value)
        if (BuildConfig.DEBUG) runCatching { Log.d(TAG, "Reto aes.js resuelto para ${url.host}") }

        // Segundo intento: el CookieJar ya manda la cookie
        val second = chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_NETWORK).build())
        if (!looksLikeChallenge(second)) return second

        second.close()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(503)
            .message("Bloqueado por el hosting")
            .body(
                "El hosting siguió pidiendo verificación después de resolver el reto."
                    .toResponseBody("text/plain".toMediaType())
            )
            .build()
    }

    private fun looksLikeChallenge(r: Response): Boolean {
        val type = r.header("Content-Type").orEmpty()
        if (!type.contains("text/html", ignoreCase = true)) return false
        // Solo leemos una copia del inicio del cuerpo; el original queda intacto
        return InfinityFreeSolver.isChallenge(r.peekBody(MAX_PEEK).string())
    }

    companion object {
        private const val TAG = "InfinityFree"
        private const val MAX_PEEK = 16L * 1024
    }
}

/* ----------------------------------------------------------------------------------------
 * Cookies persistentes (sobreviven al cerrar la app; la de InfinityFree dura horas)
 * -------------------------------------------------------------------------------------- */
interface CookieStore {
    fun load(): String
    fun save(data: String)
}

class PrefsCookieStore(context: Context) : CookieStore {
    private val prefs = context.getSharedPreferences("butaca_cookies", Context.MODE_PRIVATE)
    override fun load(): String = prefs.getString("cookies", "").orEmpty()
    override fun save(data: String) { prefs.edit().putString("cookies", data).apply() }
}

class PersistentCookieJar(private val store: CookieStore) : CookieJar {
    // host -> (nombre -> cookie)
    private val cookies = mutableMapOf<String, MutableMap<String, Cookie>>()

    init {
        store.load().lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val parts = line.split('\t', limit = 2)
            if (parts.size != 2) return@forEach
            val url = HttpUrl.Builder().scheme("https").host(parts[0]).build()
            Cookie.parse(url, parts[1])?.let { cookies.getOrPut(parts[0]) { mutableMapOf() }[it.name] = it }
        }
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val map = this.cookies.getOrPut(url.host) { mutableMapOf() }
        cookies.forEach { map[it.name] = it }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val map = cookies[url.host] ?: return emptyList()
        map.values.removeAll { it.expiresAt < now }
        return map.values.filter { it.matches(url) }
    }

    /** Guarda la cookie calculada para el reto (dura 6 horas, igual que en el navegador). */
    @Synchronized
    fun put(url: HttpUrl, name: String, value: String) {
        val cookie = Cookie.Builder()
            .name(name)
            .value(value)
            .domain(url.host)
            .path("/")
            .expiresAt(System.currentTimeMillis() + 6 * 60 * 60 * 1000L)
            .build()
        cookies.getOrPut(url.host) { mutableMapOf() }[name] = cookie
        persist()
    }

    private fun persist() {
        val now = System.currentTimeMillis()
        store.save(
            cookies.flatMap { (host, map) ->
                map.values.filter { it.persistent && it.expiresAt > now }.map { "$host\t$it" }
            }.joinToString("\n")
        )
    }
}
