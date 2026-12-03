package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Window
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4TransportTest {
    private val day = LocalDate.parse("2026-01-01")
    private val now = Instant.parse("2026-01-02T00:00:00Z")
    private val window = M4Window(now.minusSeconds(86400), now)
    private val calls = mutableListOf<Connection>()
    private val responses = ArrayDeque<Pair<Int, String>>()
    private val api =
        M4CloudApi("synthetic-access") { url ->
            val (status, body) = responses.removeFirst()
            Connection(url, status, body).also(calls::add)
        }

    @Test
    fun completePagedReadAndNoRedirect() {
        responses.add(200 to """{"dataPoints":[{}],"nextPageToken":"next"}""")
        responses.add(200 to """{"dataPoints":[{}]}""")
        check(api.batch(M4Metric.OXYGEN, window, ZoneOffset.UTC).other == 2)
        check(calls.size == 2)
        check(
            calls
                .last()
                .url.query
                .contains("pageToken=next"),
        )
        check(calls.all { it.url.host == "health.googleapis.com" && !it.instanceFollowRedirects && it.closed })
        check(calls.all { it.requestMethod == "GET" && it.headers["Accept"] == "application/json" })
    }

    @Test
    fun rollupUsesReadOnlyPostAndDistinguishesEmpty() {
        responses.add(200 to "{}")
        check(api.steps(day, ZoneOffset.UTC, now).steps == null)
        val call = calls.single()
        check(call.requestMethod == "POST" && call.doOutput && call.closed)
        check(call.output.toString("UTF-8").contains("windowSizeDays"))
        check(call.headers["Content-Type"] == "application/json")
    }

    @Test
    fun statusAndMalformedResponsesCloseTransport() {
        for (status in listOf(302, 401, 403, 429, 500)) {
            responses.add(status to "{}")
            check(runCatching { api.batch(M4Metric.ENERGY, window, ZoneOffset.UTC) }.exceptionOrNull() is Hold)
            check(calls.last().closed)
        }
        responses.add(200 to "not json")
        check(runCatching { api.batch(M4Metric.ENERGY, window, ZoneOffset.UTC) }.isFailure)
        check(calls.last().closed)
    }

    @Test
    fun samsungReadOnlySourcePreview() {
        val source =
            """"dataSource":{"platform":"HEALTH_CONNECT","application":
            |{"packageName":"com.sec.android.app.shealth"}}
            """.trimMargin()
        responses.add(200 to """{"dataPoints":[{$source,"steps":{}},{"steps":{}}]}""")
        responses.add(200 to """{"dataPoints":[{$source,"dailyOxygenSaturation":{}}]}""")
        check(api.samsungPresence(window, ZoneOffset.UTC) == (1 to 1))
        check(calls.all { it.requestMethod == "GET" })
    }

    @Test
    fun boundedResponseAcceptsLimitAndRejectsOversize() {
        val limit = 8 * 1024 * 1024
        check(m4ReadBounded(ByteArrayInputStream(ByteArray(0))).isEmpty())
        check(m4ReadBounded(ByteArrayInputStream(ByteArray(limit))).size == limit)
        check(runCatching { m4ReadBounded(ByteArrayInputStream(ByteArray(limit + 1))) }.isFailure)
    }

    @Test
    fun nonEmptyRollupAndMalformedRollupAreDistinct() {
        val point =
            """{"civilStartTime":{"date":{"year":2026,"month":1,"day":1}},""" +
                """"civilEndTime":{"date":{"year":2026,"month":1,"day":2}},"steps":{"countSum":"42"}}"""
        responses.add(200 to """{"rollupDataPoints":[$point]}""")
        check(api.steps(day, ZoneOffset.UTC, now).steps == 42L)
        responses.add(200 to """{"rollupDataPoints":[$point,$point]}""")
        check(runCatching { api.steps(day, ZoneOffset.UTC, now) }.isFailure)
        responses.add(200 to """{"rollupDataPoints":[$point],"nextPageToken":"more"}""")
        check(runCatching { api.steps(day, ZoneOffset.UTC, now) }.isFailure)
        responses.add(200 to """{"rollupDataPoints":[${point.replace("\"42\"", "42")}]}""")
        check(runCatching { api.steps(day, ZoneOffset.UTC, now) }.isFailure)
        check(calls.all { it.closed })
    }

    @Test
    fun samsungPaginationAndForeignSourceAttribution() {
        val source = """"dataSource":{"platform":"HEALTH_CONNECT","application":{}},"steps":{}"""
        responses.add(200 to """{"dataPoints":[{$source}],"nextPageToken":"more"}""")
        responses.add(200 to """{"dataPoints":[{"steps":{}}]}""")
        responses.add(200 to """{"dataPoints":[{"dailyOxygenSaturation":{}}]}""")
        check(api.samsungPresence(window, ZoneOffset.UTC) == (0 to 0))
        check(calls[1].url.query.contains("pageToken=more"))
        responses.add(200 to """{"dataPoints":[{}]}""")
        check(runCatching { api.samsungPresence(window, ZoneOffset.UTC) }.isFailure)
    }

    private class Connection(
        url: String,
        private val status: Int,
        private val body: String,
    ) : HttpURLConnection(URL(url)) {
        var closed = false
        val output = ByteArrayOutputStream()
        val headers = mutableMapOf<String, String>()

        override fun connect() = Unit

        override fun disconnect() {
            closed = true
        }

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int = status

        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())

        override fun getOutputStream() = output

        override fun setRequestProperty(
            key: String,
            value: String,
        ) {
            headers[key] = value
        }
    }
}
