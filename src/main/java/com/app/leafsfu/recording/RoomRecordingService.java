package com.app.leafsfu.recording;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class RoomRecordingService {
    private final Map<UUID, RoomRecordingSession> sessions = new ConcurrentHashMap<>();

    public String start(UUID roomId) {
        RoomRecordingSession session = new RoomRecordingSession(roomId);
        sessions.put(roomId, session);
        return session.id();
    }

    public void stop(UUID roomId) {
        RoomRecordingSession session = sessions.remove(roomId);
        if (session != null) {
            session.stop();
        }
    }

    public String status(UUID roomId) {
        RoomRecordingSession session = sessions.get(roomId);
        return session == null ? "STOPPED" : session.status();
    }
}
