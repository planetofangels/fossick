// WebRTC shows sites the VPN's inner address and can go around a proxy
for (const k of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'RTCDataChannel']) { try { delete window[k]; } catch (e) { window[k] = undefined; } }
