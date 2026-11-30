package com.app.leafsfu.transport;

public record RtcpPliPacket(
        int senderSsrc,
        int mediaSsrc) {

    public byte[] encode() {
        byte[] packet = new byte[12];
        packet[0] = (byte) 0x80;
        packet[1] = (byte) 206;
        packet[2] = 0;
        packet[3] = 2;
        writeInt(packet, 4, senderSsrc);
        writeInt(packet, 8, mediaSsrc);
        return packet;
    }

    private static void writeInt(byte[] packet, int offset, int value) {
        packet[offset] = (byte) (value >>> 24);
        packet[offset + 1] = (byte) (value >>> 16);
        packet[offset + 2] = (byte) (value >>> 8);
        packet[offset + 3] = (byte) value;
    }
}
