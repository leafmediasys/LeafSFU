# SFU API

Base path: `/api/v1`. The HTTP API is used for control and WebRTC signaling; media travels separately over ICE/DTLS-SRTP sockets. Unless otherwise stated, identifiers in paths are UUIDs. `peerId` is an application-defined string (Leaf Meet uses the participant's user ID).

> The current API has no built-in authentication or authorization. Protect it at the network edge. See [deployment security](deployment.md#security-considerations).

## Health and node endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/health` | Service/node status, advertised endpoint, active peers, media transport, and Memcached-enabled flag. |
| `GET` | `/nodes` | List live nodes from the configured node registry. |
| `GET` | `/nodes/self` | Return this node's identity and capacity. |
| `POST` | `/nodes/heartbeat` | Refresh this node's registry entry. Normally node registration runs automatically. |

## Room and peer lifecycle

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/rooms` | Create a room; returns `201` and room metadata including `roomId`, `ownerNodeId`, and `ownerEndpoint`. |
| `GET` | `/rooms/{roomId}` | Read room metadata. |
| `DELETE` | `/rooms/{roomId}` | Close and remove a local room and its sessions; returns `204`. |
| `PUT` | `/rooms/{roomId}/peers/{peerId}` | Join/register a peer. May reject for capacity (`503`) or return a redirect response when another node owns the room. |
| `DELETE` | `/rooms/{roomId}/peers/{peerId}` | Remove peer media state and signaling transports. |
| `GET` | `/rooms/{roomId}/producers` | List producers currently visible in the room. |
| `GET` | `/rooms/{roomId}/webrtc-producers` | Alias used by the browser client for producer discovery. |

Room creation response includes `id`, `roomId`, `createdAt`, `ownerNodeId`, `ownerEndpoint`, and `peerIds`.

## WebRTC SDP signaling

### Create a send or receive transport

`POST /rooms/{roomId}/peers/{peerId}/webrtc-transports` returns `201`.

Request body:

```json
{
  "direction": "send",
  "sdp": "<browser-generated SDP offer>",
  "source": "camera"
}
```

For receive offers, provide the producer IDs that correspond to the receive transceivers:

```json
{
  "direction": "receive",
  "sdp": "<browser-generated SDP offer>",
  "producerIds": ["<producer-uuid>"]
}
```

`direction` is `send` or `receive`. Send offers may specify a source such as `camera` or `screen`. The response contains a `transportId`, `answerSdp` (also exposed as `sdp` for compatibility), producer information for send offers, and parsed media-section data. Apply the answer to the browser's `RTCPeerConnection`.

The SDP must include a SHA-256 DTLS fingerprint and ICE username fragment/password. ICE gathering should complete before the offer is submitted by clients following the current browser flow.

### Close a WebRTC transport

`DELETE /rooms/{roomId}/peers/{peerId}/webrtc-transports/{transportId}` closes the transport and removes producers created by it. Returns `204`.

## Producer and consumer control endpoints

| Method | Path | Request / effect |
|---|---|---|
| `POST` | `/rooms/{roomId}/peers/{peerId}/transports` | Create a generic transport with optional `direction`, `remoteHost`, and `remotePort`; returns `201`. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/transports/{transportId}/connect` | Compatibility endpoint that returns a `CONNECTED` response; it does not perform a full transport handshake. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/producers` | Create a producer from optional `rtpParameters` and `appData`; returns `201`. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/producers/{producerId}/pause` | Pause a producer. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/producers/{producerId}/resume` | Resume a producer. |
| `DELETE` | `/rooms/{roomId}/peers/{peerId}/producers/{producerId}` | Remove a producer; returns `204`. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/producers/{producerId}/request-keyframe` | Validate/find producer; currently does not generate a keyframe request. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/consumers` | Create a consumer with `producerId` and optional `rtpParameters`; returns `201`. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/consumers/{consumerId}/pause` | Pause a consumer. |
| `POST` | `/rooms/{roomId}/peers/{peerId}/consumers/{consumerId}/resume` | Resume a consumer. |
| `DELETE` | `/rooms/{roomId}/peers/{peerId}/consumers/{consumerId}` | Remove a consumer; returns `204`. |

Producer discovery returns entries with `id`, `producerId`, `peerId`, `kind`, `source`, `active`, and `state`. The browser's current SDP workflow uses the WebRTC offer endpoint for publishing/subscribing; the separate generic transport and producer/consumer REST endpoints are control APIs and are not the current browser's primary signaling flow.

## Recording endpoints

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/rooms/{roomId}/recordings/start` | Start an in-memory recording session and return an ID/status. |
| `POST` | `/rooms/{roomId}/recordings/stop` | Stop the session and return a summary. |
| `GET` | `/rooms/{roomId}/recordings/status` | Read `STARTED`/`STOPPED` status. |
| `GET` | `/rooms/{roomId}/recordings/download` | Currently returns `501 Not Implemented`. |

These are not a complete server-side recording implementation.

## Typical meeting application workflow

1. The meeting backend creates an SFU room using `POST /rooms` and stores `roomId` plus `ownerEndpoint` with its live meeting session.
2. When a participant is admitted, the meeting backend registers them with `PUT /rooms/{roomId}/peers/{peerId}`.
3. The browser creates a publisher `RTCPeerConnection`, gathers ICE candidates, and posts an SDP offer with `direction: "send"` and a media `source`.
4. The browser applies the returned SDP answer. ICE connectivity checks nominate a media address; DTLS establishes keys; SRTP media packets begin flowing.
5. The browser discovers other active producers with `GET /rooms/{roomId}/webrtc-producers`, excluding its own producer IDs.
6. For remote producers, the browser creates receive transceivers and posts a receive SDP offer with corresponding `producerIds`.
7. To stop sharing or leave, the browser closes its local peer connection and deletes its transport; the meeting backend deletes the peer from the room.
8. When the meeting ends, the meeting backend deletes the SFU room.

### Example requests

Create a room:

```http
POST /api/v1/rooms
```

Join a peer:

```http
PUT /api/v1/rooms/ROOM_UUID/peers/USER_ID
```

List producers:

```http
GET /api/v1/rooms/ROOM_UUID/webrtc-producers
```

Leave a peer:

```http
DELETE /api/v1/rooms/ROOM_UUID/peers/USER_ID
```

## Errors and redirects

- Unknown rooms generally return `404`.
- Capacity rejection returns `503`.
- Joining a room owned by another node may return `307` with a message naming the signaling endpoint. The current handler does not implement a complete load-balancer routing or inter-node relay protocol; see [architecture](architecture.md#multi-node-design-and-current-boundaries).
- Malformed request/SDP data is rejected by Spring or the signaling adapter.
