package com.app.leafsfu.transport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalLong;

final class RtcpCompoundPacket {
    private RtcpCompoundPacket() {
    }

    static List<byte[]> split(byte[] compound) {
        if (compound == null || compound.length == 0) {
            throw new IllegalArgumentException("RTCP packet is empty");
        }

        List<byte[]> packets = new ArrayList<>();
        int offset = 0;
        while (offset < compound.length) {
            if (compound.length - offset < 4 || (compound[offset] & 0xc0) != 0x80) {
                throw new IllegalArgumentException("Invalid RTCP compound packet");
            }
            int packetLength = (unsignedShort(compound, offset + 2) + 1) * 4;
            if (packetLength < 4 || packetLength > compound.length - offset) {
                throw new IllegalArgumentException("Truncated RTCP compound packet");
            }
            packets.add(Arrays.copyOfRange(compound, offset, offset + packetLength));
            offset += packetLength;
        }
        return List.copyOf(packets);
    }

    static OptionalLong feedbackMediaSsrc(byte[] packet) {
        if (packet == null || packet.length < 12) {
            return OptionalLong.empty();
        }
        int packetType = packet[1] & 0xff;
        if (packetType != 205 && packetType != 206) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(unsignedInt(packet, 8));
    }

    private static int unsignedShort(byte[] packet, int offset) {
        return ((packet[offset] & 0xff) << 8) | (packet[offset + 1] & 0xff);
    }

    private static long unsignedInt(byte[] packet, int offset) {
        return ((long) (packet[offset] & 0xff) << 24)
                | ((long) (packet[offset + 1] & 0xff) << 16)
                | ((long) (packet[offset + 2] & 0xff) << 8)
                | (packet[offset + 3] & 0xffL);
    }
}
