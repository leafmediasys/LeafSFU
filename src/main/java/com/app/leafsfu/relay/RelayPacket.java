package com.app.leafsfu.relay;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

public record RelayPacket(
        byte type,
        UUID roomId,
        UUID producerId,
        byte[] payload) {

    public static final byte AUTH_REQUEST = 1;
    public static final byte AUTH_RESPONSE = 2;
    public static final byte SUBSCRIBE = 3;
    public static final byte UNSUBSCRIBE = 4;
    public static final byte MEDIA = 5;

    public void writeTo(DataOutputStream out) throws IOException {
        out.writeByte(type);
        out.writeBoolean(roomId != null);
        if (roomId != null) {
            out.writeLong(roomId.getMostSignificantBits());
            out.writeLong(roomId.getLeastSignificantBits());
        }
        out.writeBoolean(producerId != null);
        if (producerId != null) {
            out.writeLong(producerId.getMostSignificantBits());
            out.writeLong(producerId.getLeastSignificantBits());
        }
        out.writeInt(payload == null ? 0 : payload.length);
        if (payload != null && payload.length > 0) {
            out.write(payload);
        }
        out.flush();
    }

    public static RelayPacket readFrom(DataInputStream in) throws IOException {
        byte type = in.readByte();
        UUID roomId = in.readBoolean()
                ? new UUID(in.readLong(), in.readLong()) : null;
        UUID producerId = in.readBoolean()
                ? new UUID(in.readLong(), in.readLong()) : null;
        int length = in.readInt();
        if (length < 0 || length > 8 * 1024 * 1024) {
            throw new IOException("Invalid relay packet length");
        }
        byte[] payload = new byte[length];
        in.readFully(payload);
        return new RelayPacket(type, roomId, producerId, payload);
    }
}
