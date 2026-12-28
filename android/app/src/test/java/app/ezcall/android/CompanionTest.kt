package app.ezcall.android

import android.app.Notification
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CompanionTest {
    @Test fun secretLocalAndCallNotificationsStayLocal() {
        assertTrue(SharedAlerts.shareable(0, Notification.VISIBILITY_PRIVATE, Notification.CATEGORY_MESSAGE))
        assertFalse(SharedAlerts.shareable(0, Notification.VISIBILITY_SECRET, null))
        assertFalse(SharedAlerts.shareable(0, Notification.VISIBILITY_PUBLIC, Notification.CATEGORY_CALL))
        for (flag in listOf(Notification.FLAG_LOCAL_ONLY, Notification.FLAG_GROUP_SUMMARY,
            Notification.FLAG_FOREGROUND_SERVICE, Notification.FLAG_ONGOING_EVENT)) {
            assertFalse(SharedAlerts.shareable(flag, Notification.VISIBILITY_PRIVATE, null))
        }
        assertTrue(SharedAlerts.excluded("app.ezcall.receiver"))
        assertTrue(SharedAlerts.excluded("com.mortedza.mophone.sender"))
    }

    @Test fun greetingRequiresAudibleSpeechAndFinishesWithATone() {
        assertTrue(runCatching { MailboxPrompt.build(ByteArray(16_000), 8_000) }.isFailure)
        assertTrue(runCatching { MailboxPrompt.build(ByteArray(16_001), 8_000) }.isFailure)
        val samples = ByteBuffer.allocate(16_000).order(ByteOrder.LITTLE_ENDIAN)
        repeat(8_000) { samples.putShort(1_000) }
        val pcm = MailboxPrompt.build(samples.array(), 8_000)
        assertEquals(0, pcm.size % AudioBridge.FRAME_BYTES)
        val output = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(0, output.get(9_599).toInt())
        assertEquals(1000, output.get(9_600).toInt())
        assertEquals(1000, output.get(57_599).toInt())
        assertEquals(0, output.get(57_600).toInt())
        assertTrue((67_200 until 79_200).any { output.get(it) > 6_000 })
        assertEquals(0, output.get(output.limit() - 1).toInt())
    }
}
