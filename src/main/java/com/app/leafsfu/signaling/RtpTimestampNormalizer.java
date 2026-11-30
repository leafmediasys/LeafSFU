package com.app.leafsfu.signaling;

public final class RtpTimestampNormalizer {
    public long normalize(long timestamp, long origin, long epoch) {
        long difference = timestamp - origin;
        if (difference < 0) {
            difference += 1L << 32;
        }
        return epoch + difference;
    }
}
