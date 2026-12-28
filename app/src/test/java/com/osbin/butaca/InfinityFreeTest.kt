package com.osbin.butaca

import com.osbin.butaca.data.CookieStore
import com.osbin.butaca.data.InfinityFreeInterceptor
import com.osbin.butaca.data.InfinityFreeSolver
import com.osbin.butaca.data.PersistentCookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InfinityFreeTest {
    // Página real devuelta por appcinefi.ct.ws (15/12/2026)
    private val challenge = """<html><body><script type="text/javascript" src="/aes.js" ></script><script>function toNumbers(d){var e=[];d.replace(/(..)/g,function(d){e.push(parseInt(d,16))});return e}function toHex(){for(var d=[],d=1==arguments.length&&arguments[0].constructor==Array?arguments[0]:arguments,e="",f=0;f<d.length;f++)e+=(16>d[f]?"0":"")+d[f].toString(16);return e.toLowerCase()}var a=toNumbers("f655ba9d09a112d4968c63579db590b4"),b=toNumbers("98344c2eee86c3994890592585b49f80"),c=toNumbers("7f9d0afdf22da7c89cd09a2738df554d");document.cookie="__test="+toHex(slowAES.decrypt(c,2,a,b))+"; max-age=21600; expires=Thu, 31-Dec-37 23:55:55 GMT; path=/"; location.href="https://appcinefi.ct.ws/appcinefi.ct.ws/wp-json/butaca/v1/home?i=1";</script><noscript>This site requires Javascript to work, please enable Javascript in your browser or use a browser with Javascript support</noscript></body></html>"""
    private val expected = "db98d8297afbb1388e2668108eaa2740"

    @Test fun solvesRealChallenge() {
        val s = InfinityFreeSolver.solve(challenge)!!
        assertEquals("__test", s.name)
        assertEquals(expected, s.value)
    }

    @Test fun ignoresJson() {
        assertNull(InfinityFreeSolver.solve("""{"hero":[]}"""))
    }

    private class MemStore : CookieStore {
        var data = ""
        override fun load() = data
        override fun save(data: String) { this.data = data }
    }

    @Test fun interceptorRetriesWithCookie() {
        val server = MockWebServer()
        var hits = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                hits++
                val cookie = request.getHeader("Cookie").orEmpty()
                return if (cookie.contains("__test=$expected"))
                    MockResponse().setHeader("Content-Type", "application/json").setBody("""{"ok":true}""")
                else
                    MockResponse().setHeader("Content-Type", "text/html").setBody(challenge)
            }
        }
        server.start()
        val store = MemStore()
        val jar = PersistentCookieJar(store)
        val client = OkHttpClient.Builder().cookieJar(jar).addInterceptor(InfinityFreeInterceptor(jar)).build()

        val url = server.url("/wp-json/butaca/v1/home")
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            assertEquals(200, r.code)
            assertEquals("""{"ok":true}""", r.body!!.string())
        }
        assertEquals(2, hits)

        // La cookie quedó guardada: la siguiente petición ya no pasa por el reto
        client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals("""{"ok":true}""", it.body!!.string()) }
        assertEquals(3, hits)

        // Y sobrevive a "reiniciar la app"
        assertTrue(store.data.contains(expected))
        val jar2 = PersistentCookieJar(store)
        assertEquals(expected, jar2.loadForRequest(url).first { it.name == "__test" }.value)
        server.shutdown()
    }

    @Test fun givesUpIfStillBlocked() {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                MockResponse().setHeader("Content-Type", "text/html").setBody(challenge)
        }
        server.start()
        val jar = PersistentCookieJar(MemStore())
        val client = OkHttpClient.Builder().cookieJar(jar).addInterceptor(InfinityFreeInterceptor(jar)).build()
        client.newCall(Request.Builder().url(server.url("/x")).build()).execute().use { assertEquals(503, it.code) }
        server.shutdown()
    }
}
