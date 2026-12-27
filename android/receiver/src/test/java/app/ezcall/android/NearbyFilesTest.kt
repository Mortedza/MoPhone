package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class NearbyFilesTest {
    private val loopback = listOf(InetAddress.getByName("127.0.0.1") as Inet4Address)

    @Test fun transferBothWaysOverAuthenticatedSocket() {
        for (size in listOf(1, 16_384, 65_539, NearbyFiles.LIMIT)) {
            for (upload in listOf(true, false)) {
                val expected = ByteArray(size) { (it * 31 + 1).toByte() }
                val hosted = if (upload) ByteArray(size) else expected
                val downloaded = ByteArrayOutputStream()
                val server = checkNotNull(RecordingLanServer.file(hosted, upload, loopback))
                val offer = server.offer(UUID.randomUUID().toString())
                val client = RecordingLanClient(offer, upload = expected.takeIf { upload })
                val done = CountDownLatch(2)
                var sent = false
                var received = false
                server.start { sent = it; done.countDown() }
                client.startForTest({ Socket().apply { connect(offer.endpoints.single(), 3_000) } },
                    { downloaded.write(it) }, { received = it; done.countDown() })
                assertTrue(done.await(15, TimeUnit.SECONDS))
                assertTrue("size=$size upload=$upload", sent && received)
                assertArrayEquals(expected, if (upload) hosted else downloaded.toByteArray())
                assertTrue(server.key.all { it == 0.toByte() })
                assertTrue(offer.key.all { it == 0.toByte() })
            }
        }
    }

    @Test fun fileSizeAndNamesAreBounded() {
        for (size in listOf(0, NearbyFiles.LIMIT + 1)) {
            assertTrue(runCatching { RecordingLanServer.file(ByteArray(size), true, loopback) }
                .exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals("file", NearbyFiles.cleanName(" ../\\:..\t"))
        assertEquals("sample.txt", NearbyFiles.cleanName("../sample\u202e.txt"))
        assertEquals(100, NearbyFiles.cleanName("a".repeat(240)).length)
        assertFalse(NearbyFiles.validId("../file"))
        assertTrue(NearbyFiles.validId(UUID.randomUUID().toString()))
    }
}
