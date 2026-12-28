package com.osbin.butaca

import android.content.ContextWrapper
import com.osbin.butaca.data.sources.extractor.CookieBridge
import com.osbin.butaca.data.sources.extractor.DirectStreamStrategy
import com.osbin.butaca.data.sources.extractor.DomainExtractionRule
import com.osbin.butaca.data.sources.extractor.DomainRuleStrategy
import com.osbin.butaca.data.sources.extractor.ExpectedResponseType
import com.osbin.butaca.data.sources.extractor.ExtractionContext
import com.osbin.butaca.data.sources.extractor.ExtractionPipeline
import com.osbin.butaca.data.sources.extractor.ExtractionStepResult
import com.osbin.butaca.data.sources.extractor.ExtractionStrategy
import com.osbin.butaca.data.sources.extractor.HeadlessWebViewStrategy
import com.osbin.butaca.data.sources.extractor.HttpGetHtmlJsonStrategy
import com.osbin.butaca.data.sources.extractor.PipelineOutcome
import com.osbin.butaca.data.sources.extractor.RuleHttpMethod
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionPipelineTest {
    private val ctx = ContextWrapper(null)

    private fun testVerifier(expectedStreamUrl: String): (String, String, String, Map<String, String>, List<String>) -> IframeStreamExtractor.ExtractedStream? =
        { url, ref, ua, hdrs, subs ->
            if (url == expectedStreamUrl) {
                IframeStreamExtractor.ExtractedStream(
                    url = url,
                    headers = hdrs + mapOf("Referer" to ref, "User-Agent" to ua),
                    subtitles = subs,
                    mimeType = IframeStreamExtractor.inferMimeType(url),
                )
            } else null
        }

    @Test fun httpGetExtractsFromHtmlAndFollowsIntermediateIframe() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val innerEmbed = server.url("/inner/player").toString()
            val streamUrl = server.url("/cdn/video.m3u8").toString()
            val subUrl = server.url("/subs/es.vtt").toString()

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/html")
                    .setHeader("Set-Cookie", "session=abc123; Path=/; HttpOnly")
                    .setBody("""<html><body><iframe src="$innerEmbed"></iframe></body></html>"""),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/html")
                    .setBody("""<html><video src="$streamUrl"></video><track src="$subUrl"></html>"""),
            )

            val pipeline = ExtractionPipeline(
                strategies = listOf(
                    DirectStreamStrategy(verifier = testVerifier(streamUrl)),
                    HttpGetHtmlJsonStrategy(
                        httpClient = OkHttpClient(),
                        streamVerifier = testVerifier(streamUrl),
                    ),
                ),
            )
            val outcome = pipeline.run(
                ExtractionContext(
                    appContext = ctx,
                    originalUrl = server.url("/embed/1").toString(),
                    providerId = "wp",
                    contentId = "10",
                )
            )
            assertTrue(outcome is PipelineOutcome.StreamReady)
            val ready = outcome as PipelineOutcome.StreamReady
            assertEquals(streamUrl, ready.stream.url)
            assertTrue(ready.timings.isNotEmpty())
            assertTrue(ready.totalDurationMs >= 0L)
            assertTrue(ready.stream.subtitles.contains(subUrl))
            assertEquals(innerEmbed, ready.stream.headers["Referer"])
            assertTrue(ready.stream.headers["Cookie"]?.contains("session=abc123") == true)
        } finally {
            server.shutdown()
        }
    }

    @Test fun httpPostRuleParsesJsonAndPreservesHeaders() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val streamUrl = server.url("/hls/master.m3u8").toString()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"success":true,"data":{"file":"$streamUrl"}}"""),
            )

            val rule = DomainExtractionRule(
                id = "test_post_rule",
                hostPatterns = listOf(Regex("127\\.0\\.0\\.1|localhost")),
                method = RuleHttpMethod.POST_FORM,
                targetUrlBuilder = { server.url("/api/source/123").toString() },
                formParamsBuilder = { mapOf("r" to "https://site.test/", "d" to "localhost") },
                headers = mapOf("X-Requested-With" to "XMLHttpRequest"),
                expectedResponse = ExpectedResponseType.JSON,
                requireVerifiedStream = false,
            )
            val pipeline = ExtractionPipeline(
                strategies = listOf(
                    DomainRuleStrategy(rulesProvider = { listOf(rule) }, httpClient = OkHttpClient()),
                ),
            )
            val outcome = pipeline.run(
                ExtractionContext(
                    appContext = ctx,
                    originalUrl = server.url("/v/123").toString(),
                    providerId = "gnula",
                    contentId = "99",
                )
            )
            assertTrue(outcome is PipelineOutcome.StreamReady)
            val ready = outcome as PipelineOutcome.StreamReady
            assertEquals(streamUrl, ready.stream.url)
            assertTrue(ready.timings.isNotEmpty())
            assertTrue(ready.totalDurationMs >= 0L)
            assertEquals("XMLHttpRequest", ready.stream.headers["X-Requested-With"])

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertTrue(recorded.body.readUtf8().contains("r=https"))
        } finally {
            server.shutdown()
        }
    }

    @Test fun cookieBridgeRestrictsByDomainPathSecureAndExpiration() {
        val now = 1_700_000_000_000L
        val cookies = CookieBridge.parseSetCookieHeaders(
            requestUrl = "https://sub.player.example/e/123",
            setCookieHeaders = listOf(
                "tok=valid; Domain=player.example; Path=/; Secure",
                "evil=bad; Domain=other.com; Path=/",
                "expired=old; Max-Age=0",
            ),
            nowMs = now,
        )
        assertEquals(1, cookies.size)
        assertEquals("tok", cookies.first().name)

        val sameHostHeader = CookieBridge.buildCookieHeaderForUrl("https://cdn.player.example/hls/a.m3u8", cookies, nowMs = now)
        assertTrue(sameHostHeader.contains("tok=valid"))

        val insecureHeader = CookieBridge.buildCookieHeaderForUrl("http://cdn.player.example/hls/a.m3u8", cookies, nowMs = now)
        assertFalse(insecureHeader.contains("tok=valid"))

        val crossDomainHeader = CookieBridge.buildCookieHeaderForUrl("https://attacker.org/hls/a.m3u8", cookies, nowMs = now)
        assertEquals("", crossDomainHeader)
    }

    @Test fun pipelineFallsBackToRequiresWebViewAndPropagatesCancellation() = runBlocking {
        val slowStrategy = object : ExtractionStrategy {
            override val name = "Slow"
            override val priority = 10
            override fun supports(context: ExtractionContext) = true
            override suspend fun execute(context: ExtractionContext): ExtractionStepResult {
                delay(5_000L)
                return ExtractionStepResult.NoMatch("never")
            }
        }
        val pipelineCancel = ExtractionPipeline(strategies = listOf(slowStrategy))
        val job = async {
            pipelineCancel.run(ExtractionContext(appContext = ctx, originalUrl = "https://embed.test/e/1"))
        }
        delay(50L)
        job.cancel()
        var cancelled = false
        try {
            job.await()
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)

        val emptyPipeline = ExtractionPipeline(
            strategies = listOf(
                HeadlessWebViewStrategy { IframeStreamExtractor.HeadlessOutcome.NotFound },
            ),
        )
        val outcome = emptyPipeline.run(ExtractionContext(appContext = ctx, originalUrl = "https://embed.test/e/2"))
        assertTrue(outcome is PipelineOutcome.RequiresWebView)
    }

    @Test fun antibotChallengeIsDistinguishedFromServerDownAndPlain403() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            // 1. Página con Turnstile/CAPTCHA -> HumanVerificationRequired
            server.enqueue(
                MockResponse()
                    .setResponseCode(403)
                    .setHeader("Content-Type", "text/html")
                    .setBody("""<html><body><div class="cf-turnstile"></div><p>Verify you are human</p></body></html>"""),
            )
            val pipeline = ExtractionPipeline(
                strategies = listOf(HttpGetHtmlJsonStrategy(httpClient = OkHttpClient())),
            )
            val challengeOutcome = pipeline.run(
                ExtractionContext(appContext = ctx, originalUrl = server.url("/e/voe").toString())
            )
            assertTrue(challengeOutcome is PipelineOutcome.HumanVerificationRequired)

            // 2. Error 403 genérico sin señales de CAPTCHA -> NO se clasifica como CAPTCHA
            server.enqueue(
                MockResponse()
                    .setResponseCode(403)
                    .setHeader("Content-Type", "text/html")
                    .setBody("""<html><body>Forbidden</body></html>"""),
            )
            val plain403Outcome = pipeline.run(
                ExtractionContext(appContext = ctx, originalUrl = server.url("/e/plain403").toString())
            )
            assertTrue(plain403Outcome is PipelineOutcome.RequiresWebView)

            // 3. Error 404 -> Unavailable
            server.enqueue(MockResponse().setResponseCode(404).setBody("Not found"))
            val downOutcome = pipeline.run(
                ExtractionContext(appContext = ctx, originalUrl = server.url("/e/missing").toString())
            )
            assertTrue(downOutcome is PipelineOutcome.Unavailable)
        } finally {
            server.shutdown()
        }
    }

    @Test fun headlessMuteScriptTargetsMediaAndAudioContext() {
        val js = IframeStreamExtractor.HEADLESS_MUTE_JS
        assertTrue(js.contains("el.muted = true"))
        assertTrue(js.contains("el.volume = 0"))
        assertTrue(js.contains("AudioContext"))
        assertTrue(js.contains("HTMLMediaElement"))
    }
}
