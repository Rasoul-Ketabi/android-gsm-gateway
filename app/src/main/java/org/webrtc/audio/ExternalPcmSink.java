package org.webrtc.audio;
/** Marker for explicit PCM output: do not open handset AudioTrack. */
public interface ExternalPcmSink extends JavaAudioDeviceModule.PlaybackSamplesReadyCallback {}
