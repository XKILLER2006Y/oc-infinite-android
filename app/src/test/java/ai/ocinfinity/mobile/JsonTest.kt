package ai.ocinfinity.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `str` used to collapse an empty string into null, which made a deliberately
 * blank title indistinguishable from a missing field.
 */
class JsonTest {
    @Test
    fun `an empty string is a value and a missing key is null`() {
        val o = JSONObject().put("blank", "").put("text", "x")
        assertEquals("", o.str("blank"))
        assertEquals("", o.orEmpty("blank"))
        assertNull(o.str("missing"))
    }

    @Test
    fun `an explicit json null is still null`() {
        val o = JSONObject().put("gone", JSONObject.NULL)
        assertNull(o.str("gone"))
    }
}
