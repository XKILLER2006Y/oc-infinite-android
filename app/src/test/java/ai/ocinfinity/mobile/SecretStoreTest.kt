package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class FramedCrypto : SecretCrypto {
    override fun seal(plain: ByteArray): ByteArray = byteArrayOf(9, 9) + plain

    override fun open(blob: ByteArray): ByteArray {
        require(blob.size >= 2 && blob[0] == 9.toByte() && blob[1] == 9.toByte()) { "bad frame" }
        return blob.copyOfRange(2, blob.size)
    }
}

class SecretStoreTest {
    private val store = SecretStore(FramedCrypto())

    @Test
    fun roundTripsText() {
        val sealed = store.seal("sk-live-123")
        assertEquals("sk-live-123", store.open(sealed))
    }

    @Test
    fun aTamperedBlobIsRejected() {
        val sealed = store.seal("sk-live-123")
        val bytes = java.util.Base64.getDecoder().decode(sealed)
        bytes[0] = 0
        val broken = java.util.Base64.getEncoder().encodeToString(bytes)
        assertNull(store.open(broken))
    }

    @Test
    fun garbageIsRejected() {
        assertNull(store.open("not base64 at all"))
        assertNull(store.open(""))
    }

    @Test
    fun emptySecretsStillSeal() {
        assertEquals("", store.open(store.seal("")))
    }
}
