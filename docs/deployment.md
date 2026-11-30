# Deployment guide

This guide covers a development/single-node setup and the current multi-node coordination design. Multi-node behavior has important implementation limitations; read the warning below before deploying a cluster.

## Single-node deployment

Run one SFU process with a stable ID and an address that browsers and the meeting backend can reach. The HTTP API and WebRTC media socket must both be reachable. For a UDP setup:

```powershell
$env:SFU_NODE_ID = "sfu-1"
$env:SFU_PORT = "445"
$env:SFU_NODE_ENDPOINT = "http://127.0.0.1:445"
$env:SFU_MEDIA_HOST = "203.0.113.10"
$env:SFU_UDP_PORT = "10000"
$env:SFU_MEMCACHED_ENABLED = "false"
.\mvnw.cmd spring-boot:run
```

The example endpoint/address are placeholders. Configure DNS, TLS termination, and firewall rules for your environment. The backend's `SFU_NODE_ENDPOINT` must match the endpoint it uses to call the SFU; the browser needs the advertised signaling URL and the media address from `SFU_MEDIA_HOST`.

Typical ports (all configurable):

| Port | Protocol | Purpose |
|---:|---|---|
| `445` | TCP/HTTP(S) | REST API and SDP signaling (`SFU_PORT`). |
| `10000` | UDP | ICE, DTLS-SRTP, and media (`SFU_UDP_PORT`). |
| `10001` | TCP | Optional TCP media listener (`SFU_MEDIA_TCP_PORT`). |
| `9445` | TCP | Control listener (`SFU_TCP_PORT`). |
| `9444` | TCP | Relay listener (`SFU_RELAY_PORT`). |

Open only the ports and transports used by your deployment. Do not assume HTTP ingress allows UDP media. For networks where direct UDP is unavailable, the current project does not provide a complete TURN fallback; test your clients and network path before production.

## Multi-node configuration example

The coordination mode uses a shared Memcached service. Each node needs a distinct stable ID, its own externally reachable API/media addresses, and access to the same trusted Memcached and relay network:

```text
# Shared across nodes
SFU_MEMCACHED_ENABLED=true
MEMCACHED_HOST=memcached.internal
MEMCACHED_PORT=11211
SFU_RELAY_SECRET=<inject-from-secret-manager>

# Node A
SFU_NODE_ID=sfu-a
SFU_NODE_ENDPOINT=https://sfu-a.example.com
SFU_MEDIA_HOST=203.0.113.20
SFU_RELAY_ENDPOINT=tcp://sfu-a.internal:9444

# Node B
SFU_NODE_ID=sfu-b
SFU_NODE_ENDPOINT=https://sfu-b.example.com
SFU_MEDIA_HOST=203.0.113.21
SFU_RELAY_ENDPOINT=tcp://sfu-b.internal:9444
```

Run the same application artifact on each node, with node-specific environment values and the same Memcached namespace. Put API routing behind an internal-aware load balancer or route requests to the room owner. Use separate media ingress/addressing per node.

### Multi-node limitations

This is currently a coordination prototype, not a fully fault-tolerant distributed SFU:

- Live rooms, peers, transports, ICE sessions, and DTLS-SRTP state are held in process memory. A restart loses this state.
- Memcached shares node records, room-owner metadata, and producer metadata, but does not migrate active sessions or media state.
- Node records expire after 30 seconds; registration refreshes them every 10 seconds. Room-owner records have a 24-hour TTL.
- The relay server/client components exist, but media forwarding is not yet wired to publish/consume through the relay.
- A room-owner redirect/relay decision is not equivalent to a working cross-node media path. Do not round-robin room-specific signaling requests between nodes without owner-aware routing.
- The `/nodes/heartbeat` endpoint is not a substitute for monitoring node health, and a healthy node registry entry does not prove its media path is reachable.

Before using a cluster for real meetings, implement and test owner-aware routing, relay media integration, ownership expiry/recovery, state cleanup, and failure handling.

## Security considerations

The current defaults are development-oriented. Review all of the following before exposing an instance:

1. **No API authentication/authorization:** room, peer, producer, consumer, node, and recording routes are not protected by an application auth layer. Restrict access to trusted services/network segments and add authenticated authorization before public use.
2. **Permissive CORS:** the API allows any origin. Configure an explicit allowlist for the meeting application and do not treat CORS as access control.
3. **TLS:** protect HTTP signaling with HTTPS. If TLS terminates at a reverse proxy, secure the proxy-to-SFU hop and prevent direct public access to the backend port.
4. **Media encryption and identity:** DTLS-SRTP protects media transport, but applications still need to authorize who may join a room and publish/subscribe. Validate SDP/fingerprints and threat-model the identity binding.
5. **Relay secret:** the relay uses a shared secret over raw TCP. The default is weak and must be replaced. Keep relay traffic on a private trusted network; the protocol does not provide TLS. Add transport encryption and stronger authentication before untrusted-network use.
6. **Memcached:** this client does not configure Memcached authentication or TLS. Bind it to a private network, firewall it to SFU nodes, and never expose it publicly.
7. **Network exposure:** expose only required API and media ports. UDP media must reach the advertised `SFU_MEDIA_HOST`; source-filter and rate-limit at the edge where practical.
8. **Capacity and abuse controls:** configured peer limits are not resource guarantees. Add admission controls, request limits, monitoring, and load tests before accepting untrusted traffic.
9. **Recording:** server-side download is not implemented. Do not advertise recording as durable or production-ready based on the current endpoints.
10. **Secrets and data:** inject secrets via environment/secret management; do not commit credentials, private endpoint details, keys, or meeting data.

## Operational checks

- Verify `GET /api/v1/health` responds with the expected node ID and advertised endpoint.
- Verify API and UDP media reachability separately from a client network.
- Monitor JVM memory/CPU, active peers, packet loss, ICE/DTLS failures, and Memcached connectivity.
- Test browser connectivity behind the NATs, firewalls, VPNs, and proxies expected in production.
- Run controlled load tests; tune capacity based on measured media workload, not just `SFU_MAX_PEERS`.
