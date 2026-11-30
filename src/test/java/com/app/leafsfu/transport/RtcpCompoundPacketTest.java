package com.app.leafsfu.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.util.List;
import org.junit.jupiter.api.Test;

class RtcpCompoundPacketTest {

    @Test
    void splitsReceiverReportAndPliSoFeedbackCanBeRoutedByMediaSsrc() {
        byte[] compound = ByteBuffer.allocate(20)
                .put(new byte[] {
                    (byte) 0x80, (byte) 201, 0, 1,
                    0, 0, 0, 9,
                    (byte) 0x81, (byte) 206, 0, 2,
                    0, 0, 0, 9,
                    0x12, 0x34, 0x56, 0x78
                })
                .array();

        List<byte[]> packets = RtcpCompoundPacket.split(compound);

        assertEquals(2, packets.size());
        assertEquals(201, packets.get(0)[1] & 0xff);
        assertEquals(206, packets.get(1)[1] & 0xff);
        assertEquals(0x12345678L,
                RtcpCompoundPacket.feedbackMediaSsrc(packets.get(1)).orElseThrow());
    }

    @Test
    void rejectsTruncatedCompoundPackets() {
        assertThrows(IllegalArgumentException.class,
                () -> RtcpCompoundPacket.split(new byte[] {
                    (byte) 0x80, (byte) 206, 0, 2, 0, 0, 0, 0
                }));
    }
}
