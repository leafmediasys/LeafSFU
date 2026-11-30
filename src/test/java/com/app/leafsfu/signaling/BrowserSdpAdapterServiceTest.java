package com.app.leafsfu.signaling;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.app.leafsfu.media.MediaControlService;
import com.app.leafsfu.producer.ProducerRegistry;
import com.app.leafsfu.room.RoomRegistry;
import com.app.leafsfu.router.MediaRouter;
import com.app.leafsfu.transport.DtlsSrtpIdentity;
import com.app.leafsfu.transport.DtlsSrtpSessionManager;
import com.app.leafsfu.transport.IceSessionRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BrowserSdpAdapterServiceTest {

    @Test
    void receiveOfferWithProducerRemovedAfterDiscoveryCreatesAnswerWithoutThatTrack() {
        UUID roomId = UUID.randomUUID();
        RoomRegistry rooms = new RoomRegistry();
        rooms.createRoom(roomId, null);
        MediaControlService media = new MediaControlService(
                rooms, mock(ProducerRegistry.class), new MediaRouter());
        BrowserSdpAdapterService adapter = new BrowserSdpAdapterService(
                "127.0.0.1",
                10000,
                new IceSessionRegistry(),
                new DtlsSrtpIdentity(),
                mock(DtlsSrtpSessionManager.class),
                media);
        String fingerprint = "00:".repeat(31) + "00";
        String offer = """
                v=0
                o=- 1 1 IN IP4 127.0.0.1
                s=-
                t=0 0
                a=ice-ufrag:remoteUfrag
                a=ice-pwd:remoteIcePassword123456789
                a=fingerprint:sha-256 %s
                m=video 9 UDP/TLS/RTP/SAVPF 96
                c=IN IP4 0.0.0.0
                a=mid:0
                a=recvonly
                a=rtcp-mux
                a=rtpmap:96 VP8/90000
                """.formatted(fingerprint);

        var response = adapter.handleOffer(
                roomId, "subscriber", offer, "receive", List.of(UUID.randomUUID()), null);

        assertTrue(response.answerSdp().contains("a=sendonly"));
        assertFalse(response.answerSdp().contains("a=ssrc:"));
    }
}
