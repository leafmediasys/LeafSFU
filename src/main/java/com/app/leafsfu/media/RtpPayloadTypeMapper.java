package com.app.leafsfu.media;

import com.app.leafsfu.transport.IceSessionRegistry.RtpCodec;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RtpPayloadTypeMapper {
    private static final Pattern APT_PATTERN = Pattern.compile("(?:^|;)\\s*apt=(\\d+)(?:;|$)");

    private RtpPayloadTypeMapper() {
    }

    public static Map<Integer, Integer> buildMap(
            List<RtpCodec> sourceCodecs,
            List<RtpCodec> receiverCodecs) {
        Map<Integer, Integer> mapping = new HashMap<>();
        List<RtpCodec> receiverPrimaryCodecs = receiverCodecs.stream()
                .filter(codec -> !isRtx(codec))
                .toList();

        Map<Integer, Integer> primaryMapping = new HashMap<>();
        for (RtpCodec source : sourceCodecs) {
            if (isRtx(source)) continue;
            RtpCodec receiver = receiverPrimaryCodecs.stream()
                    .filter(candidate -> compatible(source, candidate))
                    .findFirst()
                    .orElse(null);
            if (receiver != null) {
                mapping.put(source.payloadType(), receiver.payloadType());
                primaryMapping.put(source.payloadType(), receiver.payloadType());
            }
        }

        for (RtpCodec source : sourceCodecs) {
            if (!isRtx(source)) continue;
            Integer sourceApt = apt(source);
            if (sourceApt == null || !primaryMapping.containsKey(sourceApt)) continue;
            int receiverApt = primaryMapping.get(sourceApt);
            receiverCodecs.stream()
                    .filter(RtpPayloadTypeMapper::isRtx)
                    .filter(receiver -> Integer.valueOf(receiverApt).equals(apt(receiver)))
                    .findFirst()
                    .ifPresent(receiver -> mapping.put(source.payloadType(), receiver.payloadType()));
        }
        return Map.copyOf(mapping);
    }

    public static byte[] rewritePayloadType(byte[] packet, Map<Integer, Integer> mapping) {
        if (packet == null || packet.length < 2 || mapping == null || mapping.isEmpty()) {
            return packet;
        }
        int sourcePayloadType = packet[1] & 0x7f;
        Integer receiverPayloadType = mapping.get(sourcePayloadType);
        if (receiverPayloadType == null || receiverPayloadType == sourcePayloadType) {
            return packet;
        }
        byte[] rewritten = packet.clone();
        rewritten[1] = (byte) ((rewritten[1] & 0x80) | (receiverPayloadType & 0x7f));
        return rewritten;
    }

    private static boolean compatible(RtpCodec source, RtpCodec receiver) {
        if (!source.name().equalsIgnoreCase(receiver.name())
                || source.clockRate() != receiver.clockRate()
                || !java.util.Objects.equals(source.channels(), receiver.channels())) {
            return false;
        }

        String name = source.name().toLowerCase(Locale.ROOT);
        Map<String, String> sourceParameters = fmtpParameters(source.fmtp());
        Map<String, String> receiverParameters = fmtpParameters(receiver.fmtp());
        return switch (name) {
            case "vp8", "opus" -> true;
            case "vp9" -> parameter(sourceParameters, "profile-id", "0")
                    .equals(parameter(receiverParameters, "profile-id", "0"));
            case "h264" -> parameter(sourceParameters, "packetization-mode", "0")
                    .equals(parameter(receiverParameters, "packetization-mode", "0"))
                    && profile(sourceParameters).equals(profile(receiverParameters));
            case "av1" -> parameter(sourceParameters, "profile", "0")
                    .equals(parameter(receiverParameters, "profile", "0"));
            case "h265" -> parameter(sourceParameters, "profile-id", "1")
                    .equals(parameter(receiverParameters, "profile-id", "1"))
                    && parameter(sourceParameters, "tx-mode", "SRST")
                            .equals(parameter(receiverParameters, "tx-mode", "SRST"));
            default -> sourceParameters.equals(receiverParameters);
        };
    }

    private static Map<String, String> fmtpParameters(String fmtp) {
        Map<String, String> parameters = new TreeMap<>();
        if (fmtp == null || fmtp.isBlank()) return parameters;
        for (String item : fmtp.split(";")) {
            String[] parts = item.trim().split("=", 2);
            if (parts.length == 2) {
                parameters.put(parts[0].trim().toLowerCase(Locale.ROOT),
                        parts[1].trim().toLowerCase(Locale.ROOT));
            }
        }
        return parameters;
    }

    private static String parameter(Map<String, String> parameters, String name, String fallback) {
        return parameters.getOrDefault(name, fallback);
    }

    private static String profile(Map<String, String> parameters) {
        String profileLevelId = parameters.getOrDefault("profile-level-id", "42e01f");
        return profileLevelId.length() >= 4 ? profileLevelId.substring(0, 4) : profileLevelId;
    }

    private static boolean isRtx(RtpCodec codec) {
        return "rtx".equalsIgnoreCase(codec.name());
    }

    private static Integer apt(RtpCodec codec) {
        if (codec.fmtp() == null) return null;
        Matcher matcher = APT_PATTERN.matcher(codec.fmtp());
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }
}
