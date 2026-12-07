package com.upchiapas.komonbe.infrastructure.outbound.persistence

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExposedRouteRepositorySqlTest {

    @Test
    fun `searchNearbySql explicitly casts all timestamp parameters to TIMESTAMPTZ`() {
        val sql = ExposedRouteRepository.searchNearbySql()

        assertFalse(
            sql.contains("(? + INTERVAL"),
            "Untyped placeholder + INTERVAL causes PostgreSQL 'timestamp with time zone <= interval'",
        )
        val castMatches = Regex("CAST\\(\\? AS TIMESTAMPTZ\\)").findAll(sql).count()
        assertEquals(4, castMatches, "Expected 4 explicit CAST(? AS TIMESTAMPTZ) bindings")
        assertTrue(sql.contains("ROUND(ST_Length(ST_LineSubstring(r.route_line, c.frac_a, c.frac_b)::geography)::numeric)::INT"))
    }
}
