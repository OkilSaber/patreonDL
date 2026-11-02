package com.patreondl.app

import com.patreondl.app.api.HttpStatusException
import com.patreondl.app.api.PatreonApi
import com.patreondl.app.api.PatreonHttp
import com.patreondl.app.api.SessionExpiredException
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpTest {
    private val server = MockWebServer()
    private val cdn = MockWebServer()
    private lateinit var http: PatreonHttp
    private lateinit var api: PatreonApi

    @Before
    fun setUp() {
        server.start()
        cdn.start()
        http = PatreonHttp("http://localhost:${server.port}", "test-agent", { "session_id=secret" }, 0, 1)
        api = PatreonApi(http)
    }

    @After
    fun tearDown() {
        server.shutdown()
        cdn.shutdown()
    }

    private fun cdnUrl(path: String) = "http://127.0.0.1:${cdn.port}$path"

    @Test
    fun cookieGoesToPatreonButNotThroughRedirectsToTheCdn() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdnUrl("/file.bin")))
        cdn.enqueue(MockResponse().setBody("data"))
        val body = http.open(Request.Builder().url(http.base.resolve("/file")!!).build()).use { it.body!!.string() }
        assertEquals("data", body)
        assertEquals("session_id=secret", server.takeRequest().getHeader("Cookie"))
        val cdnRequest = cdn.takeRequest()
        assertNull(cdnRequest.getHeader("Cookie"))
        assertEquals("test-agent", cdnRequest.getHeader("User-Agent"))
    }

    @Test
    fun cookieIsNeverSentDirectlyToAnotherHost() = runBlocking {
        cdn.enqueue(MockResponse().setBody("x"))
        http.open(Request.Builder().url(cdnUrl("/a.png")).build()).close()
        assertNull(cdn.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun tooManyRequestsAndServerErrorsAreRetried() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        val page = api.posts("1")
        assertTrue(page.items.isEmpty())
        assertEquals(3, server.requestCount)
    }

    @Test
    fun unauthorizedApiCallMeansExpiredSession() {
        server.enqueue(MockResponse().setResponseCode(401))
        assertThrows(SessionExpiredException::class.java) { runBlocking { api.posts("1") } }
    }

    @Test
    fun forbiddenOnCurrentUserMeansExpiredSession() {
        server.enqueue(MockResponse().setResponseCode(403))
        assertThrows(SessionExpiredException::class.java) { runBlocking { api.creators() } }
    }

    @Test
    fun forbiddenOnPostsIsAnOrdinaryError() {
        server.enqueue(MockResponse().setResponseCode(403))
        val error = assertThrows(HttpStatusException::class.java) { runBlocking { api.posts("1") } }
        assertEquals(403, error.code)
    }

    @Test
    fun loginCheckNeedsARealUser() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":{"id":"5","type":"user"}}"""))
        assertTrue(api.isLoggedIn())
        server.enqueue(MockResponse().setResponseCode(401))
        assertFalse(api.isLoggedIn())
        server.enqueue(MockResponse().setBody("""{"data":null}"""))
        assertFalse(api.isLoggedIn())
    }

    @Test
    fun postsRequestFiltersOnCampaign() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        api.posts("77")
        val url = server.takeRequest().requestUrl!!
        assertEquals("/api/posts", url.encodedPath)
        assertEquals("77", url.queryParameter("filter[campaign_id]"))
        assertEquals("-published_at", url.queryParameter("sort"))
    }

    @Test
    fun paginationLinkCannotLeaveTheSite() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { api.posts("1", "https://evil.example/api/posts") }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun relativePaginationLinkIsResolved() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        api.posts("1", "/api/posts?page=2")
        assertEquals("/api/posts?page=2", server.takeRequest().path)
    }
}
