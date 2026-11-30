# Leaf SFU

Leaf SFU is a Java-based Selective Forwarding Unit (SFU) for real-time audio and video meetings. It accepts WebRTC signaling over HTTP, negotiates ICE and DTLS-SRTP sessions, and forwards RTP/RTCP media between participants in a room. A meeting application such as Leaf Meet can use it as its media service.

> **Project status:** This project is evolving. Read the deployment notes before exposing it to users. The current multi-node code shares coordination metadata through Memcached, but room/transport state is local to each process and inter-node media relay is not yet integrated into the media-forwarding path.

## What it provides

- Room and peer lifecycle APIs.
- SDP offer/answer signaling for browser WebRTC publishers and subscribers.
- ICE connectivity checks and DTLS-SRTP media transport over UDP.
- RTP/RTCP forwarding for active producers and subscribers.
- Producer discovery and producer/consumer control APIs.
- Optional Memcached-backed node, room-owner, and producer metadata.
- A TCP relay component intended for inter-SFU media distribution.

## Documentation

- [Architecture](docs/architecture.md) — components, signaling/media connectivity, and multi-node design.
- [API reference](docs/api.md) — endpoints and a meeting application's room/media workflow.
- [Deployment guide](docs/deployment.md) — single-node and multi-node examples, networking, and security considerations.

## Requirements

- Java 21.
- Memcached is optional for a single node; it is required for shared coordination metadata when enabling the current multi-node mode.
- Browsers/clients need network reachability to the SFU's advertised media address and UDP port.

## Build and test

From the project directory:

```powershell
.\mvnw.cmd test
```

To package the application:

```powershell
.\mvnw.cmd package
```

The executable archive is written under `target/`. Run it with:

```powershell
java -jar target\leaf-sfu-0.0.1-SNAPSHOT.jar
```

Or use the Spring Boot Maven plugin:

```powershell
.\mvnw.cmd spring-boot:run
```

## Configuration

Settings are defined in `src/main/resources/application.properties` and can be overridden with environment variables:

| Variable | Default | Purpose |
|---|---:|---|
| `SFU_PORT` | `445` | HTTP API port. |
| `SFU_NODE_ID` | `sfu-node-1` | Stable, unique node identifier in a cluster. |
| `SFU_NODE_ENDPOINT` | `http://127.0.0.1:445` | Reachable signaling/API endpoint advertised for this node. Set this for your network. |
| `SFU_MAX_PEERS` | `500` | Node's configured peer capacity. This is a configuration limit, not a capacity guarantee. |
| `SFU_MAX_RELAYS` | `100` | Configured relay capacity. |
| `SFU_MEMCACHED_ENABLED` | `false` | Select shared Memcached-backed coordination and producer metadata. |
| `MEMCACHED_HOST` | `127.0.0.1` | Memcached server used when enabled. |
| `MEMCACHED_PORT` | `11211` | Memcached port. |
| `SFU_MEDIA_TRANSPORT` | `UDP` | Media transport mode (`UDP` or `TCP` for the TCP media listener). |
| `SFU_UDP_PORT` | `10000` | UDP ICE/DTLS-SRTP media port. |
| `SFU_MEDIA_TCP_PORT` | `10001` | TCP media port when TCP media mode is enabled. |
| `SFU_MEDIA_HOST` | `127.0.0.1` | Reachable media address used in SDP answers. Set this to an address reachable by browsers outside the SFU host. |
| `SFU_TCP_PORT` | `9445` | TCP control listener. |
| `SFU_RELAY_PORT` | `9444` | Inter-SFU relay listener. |
| `SFU_RELAY_ENDPOINT` | `tcp://127.0.0.1:9444` | Reachable relay endpoint advertised to other nodes. |
| `SFU_RELAY_SECRET` | `sfu-cluster-secret` | Shared relay authentication secret; replace with a strong secret. |

Supply cluster secrets via a secret manager or protected environment, not source control. See [deployment and security](docs/deployment.md) for network requirements and limitations.

## Health and API

Check `GET /api/v1/health` on the configured HTTP port. The complete endpoint list and typical meeting workflow are in [docs/api.md](docs/api.md).

## Security

The current API does not provide application-level authentication or authorization, and its CORS configuration allows any origin. Do not expose it directly to the public internet without adding appropriate access controls and reviewing the guidance in [docs/deployment.md](docs/deployment.md).

## License

This project is licensed under the Apache License 2.0. See [LICENSE](LICENSE) for the full text.

## Author

**Dhivyananthan R**  
[GitHub](https://github.com/dhivyanand) · [Email](mailto:dhivianand998@gmail.com)
