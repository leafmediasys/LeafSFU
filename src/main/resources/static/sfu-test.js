const status = document.querySelector("#status");
const roomInput = document.querySelector("#roomId");
const peerInput = document.querySelector("#peerId");
const localVideo = document.querySelector("#localVideo");
let peerConnection;
let localStream;
let receiverConnection;
let producerId;
let producerPolling;
let stopPolling;
const tabId = createTabId();
const channel = "BroadcastChannel" in window
  ? new BroadcastChannel("meet-sfu-cross-tab-test")
  : null;
const senderConnections = new Map();

function createTabId() {
  const secureCrypto = window.crypto || window.msCrypto;
  if (secureCrypto?.getRandomValues) {
    const bytes = new Uint8Array(16);
    secureCrypto.getRandomValues(bytes);
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    const hex = [...bytes].map(value => value.toString(16).padStart(2, "0"));
    return `${hex.slice(0, 4).join("")}-${hex.slice(4, 6).join("")}-${hex.slice(6, 8).join("")}-${hex.slice(8, 10).join("")}-${hex.slice(10).join("")}`;
  }
  return `tab-${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

async function loadConfig() {
  try {
    const health = await api("/api/v1/health");
    log({
      transport: health.mediaTransport,
      memcached: health.memcachedEnabled ? "enabled" : "disabled (in-memory fallback)",
      nodeId: health.nodeId
    });
  } catch (error) {
    log(error.message);
  }
}

loadConfig();

function log(message) {
  status.textContent = typeof message === "string"
    ? message
    : JSON.stringify(message, null, 2);
}

async function requestLocalMedia() {
  if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
    throw new Error(
      "Camera and microphone access requires a secure context. Open this page on localhost or serve it over HTTPS.");
  }
  return navigator.mediaDevices.getUserMedia({
    audio: true,
    video: { width: 640, height: 360 }
  });
}

async function api(path, options = {}) {
  const response = await fetch(new URL(path, window.location.origin), {
    ...options,
    headers: { "Content-Type": "application/json", ...(options.headers || {}) }
  });
  if (!response.ok) {
    throw new Error(`${response.status} ${await response.text()}`);
  }
  if (response.status === 204) {
    return null;
  }
  return response.json();
}

document.querySelector("#createRoom").addEventListener("click", async () => {
  try {
    const room = await api("/api/v1/rooms", { method: "POST" });
    roomInput.value = room.id;
    log(room);
  } catch (error) {
    log(error.message);
  }
});

document.querySelector("#joinRoom").addEventListener("click", async () => {
  try {
    if (!roomInput.value) throw new Error("Create or enter a room ID");
    const room = await api(
      `/api/v1/rooms/${roomInput.value}/peers/${encodeURIComponent(peerInput.value)}`,
      { method: "PUT" });
    log(room);
  } catch (error) {
    log(error.message);
  }
});

document.querySelector("#start").addEventListener("click", async () => {
  try {
    localStream = await requestLocalMedia();
    localVideo.srcObject = localStream;
    document.querySelector("#connect").disabled = false;
    document.querySelector("#stop").disabled = false;
    log("Microphone and camera ready");
  } catch (error) {
    log(error.message);
  }
});

document.querySelector("#connect").addEventListener("click", async () => {
  try {
    if (!roomInput.value) throw new Error("Create or enter a room ID");
    peerConnection = new RTCPeerConnection({
      iceServers: [],
      bundlePolicy: "max-bundle",
      rtcpMuxPolicy: "require"
    });

    localStream.getTracks().forEach(track =>
      peerConnection.addTrack(track, localStream));

    peerConnection.onicecandidate = event => {
      if (event.candidate) {
        log(`ICE candidate: ${event.candidate.candidate}`);
      }
    };
    peerConnection.oniceconnectionstatechange = () =>
      log(`ICE state: ${peerConnection.iceConnectionState}`);
    peerConnection.onconnectionstatechange = () =>
      log(`Connection state: ${peerConnection.connectionState}`);

    const offer = await peerConnection.createOffer();
    await peerConnection.setLocalDescription(offer);

    const answer = await api(
      `/api/v1/rooms/${roomInput.value}/peers/${encodeURIComponent(peerInput.value)}/webrtc-transports`,
      {
        method: "POST",
        body: JSON.stringify({ sdp: peerConnection.localDescription.sdp })
      });

    await peerConnection.setRemoteDescription({
      type: "answer",
      sdp: answer.sdp
    });
    log(answer);
  } catch (error) {
    log(error.message);
  }
});

document.querySelector("#receiverTest").addEventListener("click", async () => {
  try {
    if (!localStream) {
      throw new Error("Start microphone/camera before running the receiver test");
    }

    const sender = new RTCPeerConnection({ iceServers: [] });
    receiverConnection = new RTCPeerConnection({ iceServers: [] });
    const remoteVideo = document.querySelector("#remoteVideo");

    localStream.getTracks().forEach(track => sender.addTrack(track, localStream));
    receiverConnection.ontrack = event => {
      remoteVideo.srcObject = event.streams[0] || new MediaStream([event.track]);
    };

    sender.onicecandidate = event => {
      if (event.candidate) {
        receiverConnection.addIceCandidate(event.candidate).catch(() => {});
      }
    };
    receiverConnection.onicecandidate = event => {
      if (event.candidate) {
        sender.addIceCandidate(event.candidate).catch(() => {});
      }
    };

    const offer = await sender.createOffer();
    await sender.setLocalDescription(offer);
    await receiverConnection.setRemoteDescription(offer);

    const answer = await receiverConnection.createAnswer();
    await receiverConnection.setLocalDescription(answer);
    await sender.setRemoteDescription(answer);

    log("Loopback receiver test started. Local media is visible in the receiver panel.");
  } catch (error) {
    log(error.message);
  }
});

async function ensureRoomAndPeer() {
  if (!roomInput.value) {
    throw new Error("Create or enter a room ID");
  }
  await api(
    `/api/v1/rooms/${roomInput.value}/peers/${encodeURIComponent(peerInput.value)}`,
    { method: "PUT" });
}

async function startCameraIfNeeded() {
  if (localStream) {
    return;
  }
  localStream = await requestLocalMedia();
  localVideo.srcObject = localStream;
  document.querySelector("#stop").disabled = false;
}

async function refreshProducers() {
  if (!roomInput.value) {
    return;
  }
  try {
    const producers = await api(`/api/v1/rooms/${roomInput.value}/webrtc-producers`);
    const select = document.querySelector("#producerSelect");
    const selected = select.value;
    select.replaceChildren(new Option("Select a participant producer", ""));
    producers.forEach(item => {
      if (item.peerId === peerInput.value && item.id === producerId) {
        return;
      }
      const label = `${item.peerId} - ${item.kind.toLowerCase()} (${item.id})`;
      select.add(new Option(label, item.id));
    });
    if ([...select.options].some(option => option.value === selected)) {
      select.value = selected;
    }
    updateReceiveButton();
  } catch (error) {
    log(error.message);
  }
}

function updateReceiveButton() {
  const selectedProducerId =
    document.querySelector("#producerSelect").value;
  document.querySelector("#receiveProducer").disabled =
    selectedProducerId.length === 0;
}

document.querySelector("#producerSelect").addEventListener("change", () => {
  updateReceiveButton();
});

document.querySelector("#registerSender").addEventListener("click", async () => {
  try {
    await ensureRoomAndPeer();
    await startCameraIfNeeded();
    if (producerId) {
      log(`Already registered as producer ${producerId}`);
      return;
    }

    const kind = localStream.getVideoTracks().length ? "video" : "audio";
    const producer = await api(
      `/api/v1/rooms/${roomInput.value}/peers/${encodeURIComponent(peerInput.value)}/producers`,
      {
        method: "POST",
        body: JSON.stringify({
          rtpParameters: {},
          appData: { kind }
        })
      });
    producerId = producer.id;
      await refreshProducers();
    document.querySelector("#stop").disabled = false;
    channel?.postMessage({
      type: "producer-announced",
      roomId: roomInput.value,
      peerId: peerInput.value,
      tabId,
      producerId
    });
    log(`Registered producer ${producerId} for peer ${peerInput.value}`);
  } catch (error) {
    log(error.message);
  }
});

document.querySelector("#receiveProducer").addEventListener("click", async () => {
  try {
    const selectedProducerId = document.querySelector("#producerSelect").value;
    if (!selectedProducerId) {
      throw new Error("Select a participant producer");
    }
    await ensureRoomAndPeer();
    receiverConnection = new RTCPeerConnection({ iceServers: [] });
    const remoteVideo = document.querySelector("#remoteVideo");

    receiverConnection.ontrack = event => {
      remoteVideo.srcObject = event.streams[0]
        || new MediaStream([event.track]);
    };
    receiverConnection.onicecandidate = event => {
      if (event.candidate) {
        channel?.postMessage({
          type: "receiver-ice",
          producerId: selectedProducerId,
          receiverId: tabId,
          candidate: event.candidate.toJSON()
        });
      }
    };

    channel?.postMessage({
      type: "receiver-request",
      roomId: roomInput.value,
      producerId: selectedProducerId,
      receiverId: tabId
    });
    log(`Requesting media for producer ${selectedProducerId}`);
  } catch (error) {
    log(error.message);
  }
});

if (channel) {
  channel.onmessage = async event => {
    const message = event.data;
    if (!message || message.roomId && roomInput.value && message.roomId !== roomInput.value) {
      return;
    }

    if (message.type === "producer-announced") {
      await refreshProducers();
      return;
    }

    if (message.type === "producer-stopped") {
      await refreshProducers();
      return;
    }

    if (message.type === "receiver-request"
        && message.producerId === producerId) {
      const senderConnection = new RTCPeerConnection({ iceServers: [] });
      senderConnections.set(message.receiverId, senderConnection);
      localStream?.getTracks().forEach(track =>
        senderConnection.addTrack(track, localStream));

      senderConnection.onicecandidate = iceEvent => {
        if (iceEvent.candidate) {
          channel.postMessage({
            type: "sender-ice",
            producerId: producerId,
            receiverId: message.receiverId,
            candidate: iceEvent.candidate.toJSON()
          });
        }
      };

      const offer = await senderConnection.createOffer();
      await senderConnection.setLocalDescription(offer);
      channel.postMessage({
        type: "sender-offer",
        producerId,
        receiverId: message.receiverId,
        sdp: offer.sdp
      });
      return;
    }

    if (message.type === "sender-offer"
        && message.receiverId === tabId
        && receiverConnection) {
      await receiverConnection.setRemoteDescription({
        type: "offer",
        sdp: message.sdp
      });
      const answer = await receiverConnection.createAnswer();
      await receiverConnection.setLocalDescription(answer);
      channel.postMessage({
        type: "receiver-answer",
        producerId: message.producerId,
        receiverId: tabId,
        sdp: answer.sdp
      });
      return;
    }

    if (message.type === "receiver-answer"
        && message.producerId === producerId) {
      const senderConnection = senderConnections.get(message.receiverId);
      if (senderConnection) {
        await senderConnection.setRemoteDescription({
          type: "answer",
          sdp: message.sdp
        });
      }
      return;
    }

    if (message.type === "sender-ice"
        && message.receiverId === tabId
        && receiverConnection) {
      await receiverConnection.addIceCandidate(message.candidate).catch(() => {});
      return;
    }

    if (message.type === "receiver-ice"
        && message.producerId === producerId) {
      const senderConnection = senderConnections.get(message.receiverId);
      if (senderConnection) {
        await senderConnection.addIceCandidate(message.candidate).catch(() => {});
      }
    }
  };
}

document.querySelector("#stop").addEventListener("click", async () => {
  clearInterval(producerPolling);
  clearInterval(stopPolling);
  if (producerId && roomInput.value) {
    try {
      await api(
        `/api/v1/rooms/${roomInput.value}/peers/${encodeURIComponent(peerInput.value)}/producers/${producerId}`,
        { method: "DELETE" });
    } catch (error) {
      log(error.message);
    }
  }

  channel?.postMessage({
    type: "producer-stopped",
    roomId: roomInput.value,
    peerId: peerInput.value,
    producerId
  });
  senderConnections.forEach(connection => connection.close());
  senderConnections.clear();
  peerConnection?.close();
  receiverConnection?.close();
  localStream?.getTracks().forEach(track => track.stop());
  localStream = null;
  producerId = null;
  peerConnection = null;
  receiverConnection = null;
  localVideo.srcObject = null;
  document.querySelector("#remoteVideo").srcObject = null;
  document.querySelector("#connect").disabled = true;
  document.querySelector("#receiveProducer").disabled = true;
  document.querySelector("#stop").disabled = true;
  log("Stopped media, peer connections, and producer registration");
});

producerPolling = setInterval(refreshProducers, 3000);
