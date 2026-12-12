package sh.kettu.kit.model

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class UsageTypesTest {

    private val utcZone = ZoneId.of("UTC")
    private val calendar = UsageCalendar(zoneId = utcZone)

    @Test
    fun sixSegmentRangesMatchMobileHiFiOrder() {
        assertEquals(
            listOf(
                UsageRange.Days(1),
                UsageRange.Days(7),
                UsageRange.Days(30),
                UsageRange.Days(90),
                UsageRange.Days(365),
                UsageRange.All,
            ),
            UsageRange.segments,
        )
    }

    @Test
    fun tokenPartsSupportSixtyFourBitTotalsForLongRanges() {
        val raw = """
            {
              "input": 1800000000,
              "output": 900000000,
              "reasoning": 150000000,
              "cacheRead": 2500000000,
              "cacheWrite": 300000000,
              "requests": 42000,
              "turns": 18000,
              "cost": 1234.56,
              "unpricedTokens": 500000000,
              "cacheSaved": 420.25
            }
        """.trimIndent()
        val decoded = Json.decodeFromString(TokenParts.serializer(), raw)
        assertEquals(5_650_000_000L, decoded.total)
        assertTrue(decoded.total > Int.MAX_VALUE.toLong())

        val doubled = decoded + decoded
        assertEquals(11_300_000_000L, doubled.total)
        assertEquals(84_000L, doubled.requests)
        assertEquals(1_000_000_000L, doubled.unpricedTokens)
    }

    @Test
    fun calendarPresetsCoverAllSixTimeRangeSheetOptions() {
        val todayMs = LocalDate.of(2026, 6, 17).atStartOfDay(utcZone).toInstant().toEpochMilli().toDouble()
        val presets = calendar.presets(todayMs)
        assertEquals(
            listOf(
                UsagePreset.Period.YESTERDAY,
                UsagePreset.Period.THIS_WEEK,
                UsagePreset.Period.LAST_WEEK,
                UsagePreset.Period.THIS_MONTH,
                UsagePreset.Period.LAST_MONTH,
                UsagePreset.Period.THIS_YEAR,
            ),
            presets.map { it.period },
        )
        assertTrue(presets.all { it.from <= it.to })
    }

    @Test
    fun ninetyDayYearAndAllRangesComputeExactSpans() {
        val today = LocalDate.of(2026, 6, 17)
        val todayMs = today.atStartOfDay(utcZone).toInstant().toEpochMilli().toDouble()
        val firstMs = LocalDate.of(2024, 3, 10).atStartOfDay(utcZone).toInstant().toEpochMilli().toDouble()

        val r90 = calendar.range(UsageRange.Days(90), todayMs, firstMs)
        assertEquals(90, calendar.days(r90.from, r90.to))

        val r365 = calendar.range(UsageRange.Days(365), todayMs, firstMs)
        assertEquals(365, calendar.days(r365.from, r365.to))

        val rAll = calendar.range(UsageRange.All, todayMs, firstMs)
        assertEquals(firstMs, rAll.from)
        assertTrue(calendar.days(rAll.from, rAll.to) > 800)
    }

    @Test
    fun offlineCachedUsagePageDefaultsTodayToSevenDaysAndSlicesLongRanges() {
        val today = LocalDate.of(2026, 6, 17)
        val todayMs = today.atStartOfDay(utcZone).toInstant().toEpochMilli().toDouble()
        val yearAgoMs = today.minusDays(364).atStartOfDay(utcZone).toInstant().toEpochMilli().toDouble()
        val fullRange = DayRange(from = yearAgoMs, to = calendar.addDays(1, todayMs))
        val starts = calendar.dayStarts(fullRange)

        val saved = UsagePageSnapshot(
            calendar = calendar,
            todayMs = todayMs,
            starts = starts,
            range = fullRange,
            summary = UsageSummary(
                days = listOf(
                    DayUsage(day = starts.lastIndex - 1, agentId = "claude", parts = TokenParts(input = 1000L)),
                    DayUsage(day = starts.lastIndex - 40, agentId = "claude", parts = TokenParts(input = 5000L)),
                ),
                first = yearAgoMs,
                agents = listOf("claude"),
            ),
            hourly = HourlyUsageSnapshot(starts = listOf(todayMs, calendar.addDays(1, todayMs)), summary = UsageSummary()),
        )

        // Switching to Today offline falls back cleanly to 7d and drops stale hourly data.
        val offlineToday = offlineCachedUsagePage(saved, UsageRange.Days(1))
        assertEquals(7, calendar.days(offlineToday.range.from, offlineToday.range.to))
        assertNull(offlineToday.hourly)

        val offline90 = offlineCachedUsagePage(saved, UsageRange.Days(90))
        assertEquals(90, calendar.days(offline90.range.from, offline90.range.to))

        val offline1y = offlineCachedUsagePage(saved, UsageRange.Days(365))
        assertEquals(365, calendar.days(offline1y.range.from, offline1y.range.to))

        val offlineAll = offlineCachedUsagePage(saved, UsageRange.All)
        assertEquals(yearAgoMs, offlineAll.range.from)
    }

    @Test
    fun mergeUsagePageSnapshotsAlignsDifferentHistorySpansByTimestamp() {
        val today = LocalDate.of(2026, 6, 17)
        val todayMs = today.atStartOfDay(utcZone).toInstant().toEpochMilli().toDouble()
        val endMs = calendar.addDays(1, todayMs)

        // Host A has 10 days of history; Host B has only 3 days of history.
        val rangeA = DayRange(from = calendar.addDays(-9, todayMs), to = endMs)
        val startsA = calendar.dayStarts(rangeA)
        val pageA = UsagePageSnapshot(
            calendar = calendar,
            todayMs = todayMs,
            starts = startsA,
            range = rangeA,
            summary = UsageSummary(
                days = listOf(
                    DayUsage(day = 0, agentId = "claude", parts = TokenParts(input = 100L)),
                    DayUsage(day = 9, agentId = "claude", parts = TokenParts(input = 400L)),
                ),
                first = rangeA.from,
                agents = listOf("claude"),
            ),
        )

        val rangeB = DayRange(from = calendar.addDays(-2, todayMs), to = endMs)
        val startsB = calendar.dayStarts(rangeB)
        val pageB = UsagePageSnapshot(
            calendar = calendar,
            todayMs = todayMs,
            starts = startsB,
            range = rangeB,
            summary = UsageSummary(
                days = listOf(
                    DayUsage(day = 2, agentId = "claude", parts = TokenParts(input = 600L)),
                ),
                first = rangeB.from,
                agents = listOf("claude"),
            ),
        )

        val merged = mergeUsagePageSnapshots(listOf(pageA, pageB), calendar)
        assertNotNull(merged)
        val totals = merged!!.dayTotals(agent = null)
        // Day 0 (9 days ago) should keep Host A's 100 tokens untouched.
        assertEquals(100L, totals.first().total)
        // Today (last day) should sum Host A (400) + Host B (600) = 1000, aligned by timestamp.
        assertEquals(1000L, totals.last().total)
        assertEquals(rangeA.from, merged.summary.first)
    }
}
