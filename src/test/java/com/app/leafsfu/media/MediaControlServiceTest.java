package com.app.leafsfu.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.app.leafsfu.producer.MediaKind;
import com.app.leafsfu.producer.Producer;
import com.app.leafsfu.producer.ProducerRegistry;
import com.app.leafsfu.room.Room;
import com.app.leafsfu.room.RoomRegistry;
import com.app.leafsfu.router.MediaRouter;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MediaControlServiceTest {

    @Test
    void removingScreenTransportRemovesOnlyItsProducers() {
        RoomRegistry rooms = new RoomRegistry();
        UUID roomId = UUID.randomUUID();
        Room room = rooms.createRoom(roomId, null);
        ProducerRegistry producerRegistry = mock(ProducerRegistry.class);
        MediaRouter router = new MediaRouter();
        MediaControlService media = new MediaControlService(
                rooms, producerRegistry, router);
        String peerId = "peer";
        UUID screenTransportId = UUID.randomUUID();
        Producer screenVideo = media.createWebRtcProducer(
                roomId, peerId, screenTransportId, MediaKind.VIDEO, 1001, "screen");
        Producer cameraVideo = media.createWebRtcProducer(
                roomId, peerId, UUID.randomUUID(), MediaKind.VIDEO, 1002, "camera");

        media.removeProducersForTransport(roomId, peerId, screenTransportId);

        assertFalse(room.peers().get(peerId).producers().containsKey(screenVideo.id()));
        assertEquals("CLOSED", screenVideo.state().name());
        assertSame(cameraVideo, room.peers().get(peerId).producers().get(cameraVideo.id()));
        verify(producerRegistry).remove(screenVideo.id());
        verify(producerRegistry, never()).remove(cameraVideo.id());
    }

    @Test
    void pausingOneProducerDoesNotPauseAnotherProducerForTheSamePeer() {
        RoomRegistry rooms = new RoomRegistry();
        UUID roomId = UUID.randomUUID();
        rooms.createRoom(roomId, null);
        MediaRouter router = new MediaRouter();
        MediaControlService media = new MediaControlService(
                rooms, mock(ProducerRegistry.class), router);
        String peerId = "peer";
        Producer cameraVideo = media.createWebRtcProducer(
                roomId, peerId, UUID.randomUUID(), MediaKind.VIDEO, 2001, "camera");
        Producer screenVideo = media.createWebRtcProducer(
                roomId, peerId, UUID.randomUUID(), MediaKind.VIDEO, 2002, "screen");

        cameraVideo.pause();

        assertFalse(router.isProducerActive(cameraVideo.id()));
        assertTrue(router.isProducerActive(screenVideo.id()));

        cameraVideo.resume();

        assertTrue(router.isProducerActive(cameraVideo.id()));
        assertTrue(router.isProducerActive(screenVideo.id()));
    }

    @Test
    void removingPeerClearsProducerFromRoomRouterAndRegistry() {
        RoomRegistry rooms = new RoomRegistry();
        UUID roomId = UUID.randomUUID();
        Room room = rooms.createRoom(roomId, null);
        ProducerRegistry producerRegistry = mock(ProducerRegistry.class);
        MediaRouter router = new MediaRouter();
        MediaControlService media = new MediaControlService(rooms, producerRegistry, router);
        String peerId = "peer";
        Producer producer = media.createWebRtcProducer(
                roomId, peerId, UUID.randomUUID(), MediaKind.VIDEO, 3001, "camera");

        assertTrue(media.removePeer(roomId, peerId));

        assertFalse(room.peers().containsKey(peerId));
        assertFalse(router.isProducerActive(producer.id()));
        assertEquals("CLOSED", producer.state().name());
        verify(producerRegistry).remove(producer.id());
    }
}
