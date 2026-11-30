package com.app.leafsfu.media;

import java.nio.ByteBuffer;

public record RtpPacketInfo(
        int version,
        boolean padding,
        boolean extension,
        boolean marker,
        int payloadType,
        int sequenceNumber,
        long timestamp,
        long synchronizationSource) {

    public static RtpPacketInfo parse(byte[] packet) {
        if (packet == null || packet.length < 12) {
            throw new IllegalArgumentException("RTP packet header is required");
        }
        ByteBuffer buffer = ByteBuffer.wrap(packet);
        int first = buffer.get() & 0xff;
        int second = buffer.get() & 0xff;
        int sequence = buffer.getShort() & 0xffff;
        long timestamp = Integer.toUnsignedLong(buffer.getInt());
        long ssrc = Integer.toUnsignedLong(buffer.getInt());
        return new RtpPacketInfo(
                first >>> 6,
                (first & 0x20) != 0,
                (first & 0x10) != 0,
                (second & 0x80) != 0,
                second & 0x7f,
                sequence,
                timestamp,
                ssrc);
    }
}
