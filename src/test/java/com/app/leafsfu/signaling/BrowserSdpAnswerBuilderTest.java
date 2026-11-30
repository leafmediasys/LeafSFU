package com.app.leafsfu.signaling;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.app.leafsfu.transport.IceSessionRegistry.IceSession;
import org.junit.jupiter.api.Test;

class BrowserSdpAnswerBuilderTest {

    private final BrowserSdpAnswerBuilder builder =
            new BrowserSdpAnswerBuilder("127.0.0.1", 10000, "AA:BB:CC");
    private final IceSession iceSession =
            new com.app.leafsfu.transport.IceSessionRegistry().create(
                    java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "peer",
                    "AA:BB", "sendonly", "browserufrag");

    @Test
    void answerMirrorsOfferedMediaAndVideoCodecs() {
        String offer = """
                v=0
                o=- 1 2 IN IP4 127.0.0.1
                s=-
                t=0 0
                a=group:BUNDLE 0 1
                m=audio 9 UDP/TLS/RTP/SAVPF 111
                a=mid:0
                a=sendonly
                a=rtcp-mux
                a=rtpmap:111 opus/48000/2
                m=video 9 UDP/TLS/RTP/SAVPF 96 97 102
                a=mid:1
                a=recvonly
                a=rtcp-mux
                a=rtpmap:96 VP8/90000
                a=rtcp-fb:96 nack pli
                a=rtpmap:97 rtx/90000
                a=fmtp:97 apt=96
                a=rtpmap:102 H264/90000
                a=fmtp:102 profile-level-id=42e01f;packetization-mode=1
                """;

        String answer = builder.buildAnswer(offer, iceSession, java.util.List.of(
                new com.app.leafsfu.transport.IceSessionRegistry.MediaTrack(
                        java.util.UUID.randomUUID(), 1001, "audio", "microphone", "stream-a", "track-a"),
                new com.app.leafsfu.transport.IceSessionRegistry.MediaTrack(
                        java.util.UUID.randomUUID(), 1002, "video", "camera", "stream-v", "track-v")));

        assertTrue(answer.contains("a=group:BUNDLE 0 1"));
        assertTrue(answer.contains("m=audio 10000 UDP/TLS/RTP/SAVPF 111"));
        assertTrue(answer.contains("m=video 10000 UDP/TLS/RTP/SAVPF 96 97 102"));
        assertTrue(answer.contains("a=rtpmap:96 VP8/90000"));
        assertTrue(answer.contains("a=rtcp-fb:96 nack pli"));
        assertTrue(answer.contains("a=fmtp:97 apt=96"));
        assertTrue(answer.contains("a=fmtp:102 profile-level-id=42e01f;packetization-mode=1"));
        assertTrue(answer.contains("a=mid:1\r\na=ice-ufrag:"));
        assertTrue(answer.contains("a=ice-lite"));
        assertTrue(answer.contains("a=ice-ufrag:" + iceSession.ufrag()));
        assertTrue(answer.contains("a=ice-pwd:" + iceSession.password()));
        assertTrue(answer.contains("a=candidate:1 1 UDP"));
        assertTrue(answer.contains("a=recvonly"));
        assertTrue(answer.contains("a=ssrc:1002 msid:stream-v track-v"));
        assertTrue(answer.contains("o=- 0 0 IN IP4 127.0.0.1\r\n"));
        assertTrue(answer.contains("c=IN IP4 127.0.0.1\r\n"));
    }

    @Test
    void ipv6HostAddressUsesIp6ConnectionDataAndUnbracketedCandidate() {
        String ipv6Address = "2409:4072:2ecb:ad4c:652c:64f7:2046:a2b3";
        BrowserSdpAnswerBuilder ipv6Builder =
                new BrowserSdpAnswerBuilder("[" + ipv6Address + "]", 10000, "AA:BB:CC");
        String offer = """
                v=0
                o=- 1 2 IN IP4 127.0.0.1
                s=-
                t=0 0
                m=video 9 UDP/TLS/RTP/SAVPF 96
                a=mid:0
                a=rtcp-mux
                a=rtpmap:96 VP8/90000
                """;

        String answer = ipv6Builder.buildAnswer(offer, iceSession, java.util.List.of());

        assertTrue(answer.contains("o=- 0 0 IN IP6 " + ipv6Address + "\r\n"));
        assertTrue(answer.contains("c=IN IP6 " + ipv6Address + "\r\n"));
        assertTrue(answer.contains("a=candidate:1 1 UDP 2122260223 "
                + ipv6Address + " 10000 typ host\r\n"));
        assertTrue(!answer.contains("IP4 " + ipv6Address));
        assertTrue(!answer.contains("[" + ipv6Address + "]"));
    }

    @Test
    void answerRejectsUnsupportedMediaSectionWithoutChangingItsPosition() {
        String offer = """
                v=0
                o=- 1 2 IN IP4 127.0.0.1
                s=-
                t=0 0
                a=group:BUNDLE 0 1
                m=audio 9 UDP/TLS/RTP/SAVPF 111
                a=mid:0
                a=rtcp-mux
                a=rtpmap:111 opus/48000/2
                m=application 9 UDP/DTLS/SCTP webrtc-datachannel
                a=mid:1
                """;

        String answer = builder.buildAnswer(offer, iceSession, java.util.List.of());

        assertTrue(answer.contains("m=audio 10000 UDP/TLS/RTP/SAVPF 111"));
        assertTrue(answer.contains("m=application 0 UDP/DTLS/SCTP webrtc-datachannel"));
        assertTrue(answer.contains("a=mid:1\r\na=inactive"));
        assertTrue(answer.contains("a=group:BUNDLE 0"));
    }

    @Test
    void publisherAnswerIsReceiveOnlyForSendReceiveOffer() {
        String offer = """
                v=0
                o=- 1 2 IN IP4 127.0.0.1
                s=-
                t=0 0
                m=video 9 UDP/TLS/RTP/SAVPF 96
                a=mid:0
                a=sendrecv
                a=rtcp-mux
                a=rtpmap:96 VP8/90000
                """;

        String answer = builder.buildAnswer(offer, iceSession, java.util.List.of(), "send");

        assertTrue(answer.contains("a=recvonly"));
        assertTrue(!answer.contains("a=sendrecv"));
    }

    @Test
    void subscriberAnswerIsSendOnlyForReceiveOnlyOffer() {
        String offer = """
                v=0
                o=- 1 2 IN IP4 127.0.0.1
                s=-
                t=0 0
                m=video 9 UDP/TLS/RTP/SAVPF 96
                a=mid:0
                a=recvonly
                a=rtcp-mux
                a=rtpmap:96 VP8/90000
                """;

        String answer = builder.buildAnswer(offer, iceSession, java.util.List.of(
                new com.app.leafsfu.transport.IceSessionRegistry.MediaTrack(
                        java.util.UUID.randomUUID(), 1002, "video", "camera", "stream-v", "track-v")),
                "receive");

        assertTrue(answer.contains("a=sendonly"));
        assertTrue(answer.contains("a=ssrc:1002 msid:stream-v track-v"));
    }

    @Test
    void actpassOfferGetsPassiveAnswerForSfuDtlsServer() {
        String offer = """
                v=0
                o=- 1 2 IN IP4 127.0.0.1
                s=-
                t=0 0
                m=video 9 UDP/TLS/RTP/SAVPF 96
                a=mid:0
                a=sendonly
                a=setup:actpass
                a=rtcp-mux
                a=rtpmap:96 VP8/90000
                """;

        String answer = builder.buildAnswer(offer, iceSession, java.util.List.of(), "send");

        assertTrue(answer.contains("a=setup:passive"));
        assertTrue(!answer.contains("a=setup:active"));
    }
}
