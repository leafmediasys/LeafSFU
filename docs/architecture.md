# Leaf SFU architecture

## Overview

Leaf SFU is a Spring Boot service with an HTTP control/signaling API and separate media sockets. The media path is implemented in Java; it is not a wrapper around mediasoup. A browser negotiates media using SDP, ICE, DTLS and SRTP. The SFU terminates DTLS-SRTP associations, tracks published/subscribed RTP streams, and forwards packets to the appropriate receiving peers.

```mermaid
flowchart LR
    subgraph Clients["CLIENTS"]
        direction TB
        Meet["Meeting backend<br/>room lifecycle"]:::client
        Browsers["Browser peers<br/>publish and subscribe"]:::client
    end

    subgraph Signaling["CONTROL · HTTP :445"]
        direction TB
        API["RoomController<br/>REST API"]:::control
        SDP["BrowserSdpAdapterService<br/>SDP offer / answer"]:::control
        MediaControl["MediaControlService<br/>producer / consumer control"]:::control
        API --> SDP
        API --> MediaControl
    end

    subgraph Runtime["SFU CORE · process-local live state"]
        direction TB
        Rooms["RoomRegistry<br/>rooms and peers"]:::state
        ICE["IceSessionRegistry<br/>ICE sessions"]:::state
        Router["MediaRouter<br/>track routing"]:::media
        Producers["ProducerRegistry<br/>local or shared metadata"]:::state
        Consumers["Consumer state"]:::state
        Rooms --> Router
        Router --> Producers
        Router --> Consumers
    end

    subgraph Transport["MEDIA · UDP"]
        direction TB
        UDP["UdpSocketEndpoint<br/>STUN and datagrams"]:::media
        DTLS["DTLS-SRTP session manager<br/>handshake and packet protection"]:::media
        UDP --> DTLS
    end

    Recording["Recording session state<br/>in-memory only"]:::limited

    Meet -->|"create / join / leave"| API
    Browsers -->|"HTTP signaling and discovery"| API
    API --> Rooms
    API --> Recording
    SDP --> ICE
    SDP --> Producers
    MediaControl --> Producers
    MediaControl --> Consumers
    Browsers <-->|"ICE checks + encrypted media"| UDP
    DTLS --> Router

    classDef client fill:#e8f1ff,stroke:#3167a8,stroke-width:2px,color:#142b45;
    classDef control fill:#e9f7f2,stroke:#25836b,stroke-width:2px,color:#123d32;
    classDef state fill:#fff4db,stroke:#b77a12,stroke-width:1.5px,color:#49330d;
    classDef media fill:#f0eaff,stroke:#7952a8,stroke-width:2px,color:#302047;
    classDef limited fill:#fff0f0,stroke:#b84b4b,stroke-dasharray:5 4,color:#512525;
    style Clients fill:#f7faff,stroke:#3167a8,stroke-width:2px
    style Signaling fill:#f5fbf8,stroke:#25836b,stroke-width:2px
    style Runtime fill:#fffdf6,stroke:#b77a12,stroke-width:2px
    style Transport fill:#faf7ff,stroke:#7952a8,stroke-width:2px
```

## Components

### HTTP API

`api` controllers expose `/api/v1/health`, `/api/v1/nodes`, and `/api/v1/rooms/**`. The API creates rooms and peers, accepts SDP offers, lists producers, controls producer/consumer state, and exposes basic recording status. It is the control plane; media packets do not flow through HTTP.

### Room, peer, producer, and consumer state

- `RoomRegistry` stores live `Room` instances in a concurrent in-process map.
- A room owns its peer map; peers own producer and consumer state.
- `MediaControlService` creates and updates producers, consumers, and transports.
- `ProducerRegistry` can be local or Memcached-backed. Shared producer metadata identifies the node that owns a producer; it does not replicate the producer's live media state.
- Room/peer/transport lifecycle is currently process-local. A process restart loses its live rooms and transports.

### Signaling and ICE

`BrowserSdpAdapterService` parses browser SDP offers, validates required ICE and SHA-256 DTLS fingerprint attributes, and constructs an SDP answer. The server creates an ICE session for each WebRTC transport. `UdpSocketEndpoint` listens for STUN binding checks and passes DTLS datagrams to the session manager. The ICE registry nominates a remote address after valid connectivity checks.

The browser and server then establish DTLS. The server verifies the client fingerprint, exports SRTP keying material, and creates inbound/outbound SRTP contexts. RTP/RTCP packets are authenticated/decrypted, mapped to media tracks, and forwarded/encrypted for matching subscribers.

The current browser client config uses a public STUN server. Production deployments should review ICE/STUN/TURN requirements for their network and client environment.

### Media forwarding

The media router and DTLS-SRTP session manager forward tracks within a room to subscribed peers. The application currently processes media with its Java UDP/TCP transport implementation; measure CPU, packet rate, and latency under representative load before choosing capacity limits.

### Recording

Recording endpoints currently manage an in-memory recording session/status. The download API returns `501 Not Implemented`; this is not a complete server-side media recording pipeline. Do not treat the recording endpoints as production recording storage.

## Connectivity

```mermaid
sequenceDiagram
    autonumber
    box rgb(235, 243, 255) APPLICATION
        actor Meet as Meeting backend
    end
    box rgb(233, 248, 242) CLIENTS
        participant Pub as Publisher
        participant Sub as Subscriber
    end
    box rgb(244, 238, 250) LEAF SFU
        participant API as HTTP signaling
        participant Media as UDP media
    end

    rect rgb(235, 243, 255)
        Note over Meet,Media: 01 · Provision and assign the room
        Meet->>API: POST /rooms
        API-->>Meet: roomId + ownerEndpoint
        Meet->>API: PUT /rooms/{roomId}/peers/{peerId}
        Meet-->>Pub: roomId + peerId + ownerEndpoint
        Meet-->>Sub: roomId + peerId + ownerEndpoint
    end

    rect rgb(233, 248, 242)
        Note over Pub,Media: 02 · Negotiate publisher and establish secure media
        Pub->>API: POST WebRTC offer (direction: send)
        API-->>Pub: SDP answer + transportId + producer IDs
        Pub->>Media: STUN connectivity checks
        Media-->>Pub: STUN response / nominated address
        Pub->>Media: DTLS handshake
        Media-->>Pub: DTLS-SRTP association ready
        Pub->>Media: Encrypted RTP / RTCP
    end

    rect rgb(250, 243, 230)
        Note over Sub,Media: 03 · Discover producers and subscribe
        Sub->>API: GET /rooms/{roomId}/webrtc-producers
        API-->>Sub: Active producer metadata
        Sub->>API: POST WebRTC offer (direction: receive, producerIds)
        API-->>Sub: SDP answer + transportId
        Sub->>Media: ICE / DTLS handshake
        Media-->>Sub: DTLS-SRTP association ready
        Media-->>Sub: Encrypted RTP / RTCP for subscribed tracks
    end

    rect rgb(244, 238, 250)
        Note over Meet,Media: 04 · Tear down participant and room
        Meet->>API: DELETE /rooms/{roomId}/peers/{peerId}
        Meet->>API: DELETE /rooms/{roomId}
    end
```

Control requests use the SFU HTTP endpoint (default port `445`). WebRTC media is carried separately:

- UDP media / ICE / DTLS-SRTP: `SFU_UDP_PORT` (default `10000`).
- TCP media listener: `SFU_MEDIA_TCP_PORT` (default `10001`) when TCP media mode is configured.
- TCP control listener: `SFU_TCP_PORT` (default `9445`).
- Inter-node relay listener: `SFU_RELAY_PORT` (default `9444`).

Advertise a media host reachable by clients in `SFU_MEDIA_HOST`; bind and firewall rules must agree with the selected transport. An HTTP reverse proxy alone does not proxy WebRTC UDP media.

## Multi-node design and current boundaries

```mermaid
flowchart TB
    Registry[("SHARED REGISTRY · MEMCACHED<br/>Node heartbeats · Room owners · Producer metadata")]:::registry

    subgraph Cluster["SFU CLUSTER · EACH NODE HAS ITS OWN LIVE STATE"]
        direction LR
        subgraph NodeA["SFU NODE A"]
            direction TB
            AController["Controller"]:::component
            ARooms["Node-local rooms"]:::room
            AMedia["Media transports"]:::media
            AController --> ARooms --> AMedia
        end

        subgraph NodeB["SFU NODE B"]
            direction TB
            BController["Controller"]:::component
            BRooms["Node-local rooms"]:::room
            BMedia["Media transports"]:::media
            BController --> BRooms --> BMedia
        end

        subgraph NodeC["SFU NODE C"]
            direction TB
            CController["Controller"]:::component
            CRooms["Node-local rooms"]:::room
            CMedia["Media transports"]:::media
            CController --> CRooms --> CMedia
        end
    end

    Registry <-->|"metadata only"| NodeA
    Registry <-->|"metadata only"| NodeB
    Registry <-->|"metadata only"| NodeC

    classDef component fill:#e9f7f2,stroke:#25836b,stroke-width:1.5px,color:#123d32;
    classDef room fill:#fff4db,stroke:#b77a12,stroke-width:1.5px,color:#49330d;
    classDef media fill:#f0eaff,stroke:#7952a8,stroke-width:1.5px,color:#302047;
    classDef registry fill:#e5f6fa,stroke:#25859a,stroke-width:2px,color:#103b45;
    style Cluster fill:#fbfaf7,stroke:#737373,stroke-width:2px
    style NodeA fill:#f5fbf8,stroke:#25836b,stroke-width:2px
    style NodeB fill:#f5fbf8,stroke:#25836b,stroke-width:2px
    style NodeC fill:#f5fbf8,stroke:#25836b,stroke-width:2px
```

Each SFU node has its own controller, rooms, and media state. Nodes share coordination metadata through the Memcached registry; inter-node relay is a separate capability and is not shown as a working connection here.

When Memcached is enabled:

1. Nodes register their identity and heartbeat on a 10-second schedule. Node records expire after 30 seconds.
2. Creating a room selects a healthy node with the lowest reported load factor and claims a room-owner record in Memcached (24-hour TTL).
3. Producer metadata and room producer indexes can be shared, allowing discovery to identify which node registered a producer.
4. On join, the orchestrator can choose local acceptance, redirect to an owner, use a relay decision, or reject for capacity.

Each SFU process owns its live rooms. For example, a room assigned to Node A has its peers, transports, ICE/DTLS sessions, and active media state in Node A's memory; Node B does not get a live copy of that room. Memcached is a shared lookup and coordination registry, not a room server: it stores node heartbeats, room-to-owner assignments, and producer metadata so nodes can discover ownership. It does not carry media or replicate live room state.

```mermaid
flowchart LR
    subgraph NodeA["SFU NODE A · unique ID: sfu-a"]
        direction TB
        AController["Node Controller<br/>HTTP API · signaling<br/>room placement · lifecycle"]:::control
        ARoomManager["Room Manager<br/>local room lookup / ownership"]:::component
        subgraph ARooms["NODE A · LIVE ROOMS (process memory)"]
            direction TB
            ARoom1["Room A-101<br/>peers · producers · consumers"]:::room
            ARoom2["Room A-102<br/>peers · producers · consumers"]:::room
        end
        AMedia["Media Transports<br/>ICE · DTLS-SRTP<br/>UDP / optional TCP"]:::media
        ARelay["Inter-SFU Relay Endpoint<br/>TCP :9444"]:::relay
        AController --> ARoomManager --> ARooms
        ARooms --> AMedia
        ARoomManager -.->|"relay request / producer lookup"| ARelay
    end

    Registry[("CENTRALIZED SHARED REGISTRY<br/>Memcached<br/><br/>Node heartbeats / capacity<br/>Room ID → owner node<br/>Producer metadata / indexes")]:::registry

    subgraph NodeB["SFU NODE B · unique ID: sfu-b"]
        direction TB
        BController["Node Controller<br/>HTTP API · signaling<br/>room placement · lifecycle"]:::control
        BRoomManager["Room Manager<br/>local room lookup / ownership"]:::component
        subgraph BRooms["NODE B · LIVE ROOMS (process memory)"]
            direction TB
            BRoom1["Room B-201<br/>peers · producers · consumers"]:::room
            BRoom2["Room B-202<br/>peers · producers · consumers"]:::room
        end
        BMedia["Media Transports<br/>ICE · DTLS-SRTP<br/>UDP / optional TCP"]:::media
        BRelay["Inter-SFU Relay Endpoint<br/>TCP :9444"]:::relay
        BController --> BRoomManager --> BRooms
        BRooms --> BMedia
        BRoomManager -.->|"relay request / producer lookup"| BRelay
    end

    AController <-->|"register / discover<br/>metadata only"| Registry
    BController <-->|"register / discover<br/>metadata only"| Registry
    ARelay -.->|"intended inter-SFU TCP relay<br/>media forwarding not integrated"| BRelay

    classDef control fill:#e9f7f2,stroke:#25836b,stroke-width:2px,color:#123d32;
    classDef component fill:#e8f1ff,stroke:#3167a8,stroke-width:1.5px,color:#142b45;
    classDef room fill:#fff4db,stroke:#b77a12,stroke-width:1.5px,color:#49330d;
    classDef media fill:#f0eaff,stroke:#7952a8,stroke-width:1.5px,color:#302047;
    classDef relay fill:#fff0f0,stroke:#b84b4b,stroke-width:1.5px,color:#512525;
    classDef registry fill:#e5f6fa,stroke:#25859a,stroke-width:2.5px,color:#103b45;
    style NodeA fill:#f5fbf8,stroke:#25836b,stroke-width:2px
    style NodeB fill:#f5fbf8,stroke:#25836b,stroke-width:2px
    style ARooms fill:#fffaf0,stroke:#b77a12,stroke-width:1px
    style BRooms fill:#fffaf0,stroke:#b77a12,stroke-width:1px
```

Each tall node container represents one complete SFU process. Every node has the same controller, room manager, local rooms, media transports, and relay endpoint, but a distinct node ID and independent in-memory room state. The central Memcached registry is the shared source for node heartbeats, room-owner mapping, and producer metadata; it does not store the rooms' live peers, transports, or media. The relay endpoints connect directly node-to-node in the intended design, separate from the registry lookup path. The current relay components are not yet integrated with media forwarding.

**Important:** this is not yet a complete horizontally scalable production deployment. Room and transport state is local; Memcached only shares selected metadata. The join controller handles redirects and capacity rejection, but owner-aware routing and the relay-serving decision are not connected to a complete cross-node signaling/media flow. A load balancer must not send requests for an existing room to arbitrary nodes unless it can route them to the owner. Validate behavior in a controlled environment and implement/fail over these paths before using multiple nodes for real meetings.

The default local registries are process memory and are suitable only for single-node development. Enabling Memcached does not make live sessions recoverable after a node failure.
