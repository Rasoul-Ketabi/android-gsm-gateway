package org.persisca.gsmgateway;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import org.webrtc.*;
import org.webrtc.audio.JavaAudioDeviceModule;
import java.util.Collections;
import java.util.function.Consumer;

/** Foreground microphone/speaker test only. No GSM interception or cloud ICE. */
final class RtcLab implements LabMedia {
    private static boolean initialized;
    private final Context context;
    private final Consumer<String> log;
    private final Handler main=new Handler(Looper.getMainLooper());
    private PeerConnectionFactory factory;
    private JavaAudioDeviceModule adm;
    private PeerConnection pc;
    private AudioSource source;
    private AudioTrack track;
    private AudioManager am;
    private int oldMode; private boolean oldSpeaker,routeChanged,closed;
    private Result gathering;
    private final Runnable timeout=this::onGatheringTimeout;
    private void onGatheringTimeout(){if(gathering!=null){Result r=gathering;gathering=null;log.accept("WebRTC ICE gathering timeout");r.failed();}}
    RtcLab(Context c,Consumer<String> logger){context=c.getApplicationContext();log=logger;}
    private void prepare(){
        if(closed)throw new IllegalStateException();
        if(pc!=null)return;
        synchronized(RtcLab.class){if(!initialized){PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions());initialized=true;}}
        am=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        oldMode=am.getMode();oldSpeaker=am.isSpeakerphoneOn();routeChanged=true;am.setMode(AudioManager.MODE_IN_COMMUNICATION);am.setSpeakerphoneOn(true);
        adm=JavaAudioDeviceModule.builder(context).createAudioDeviceModule();
        factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm).createPeerConnectionFactory();
        PeerConnection.RTCConfiguration cfg=new PeerConnection.RTCConfiguration(Collections.emptyList());
        cfg.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
        cfg.iceTransportsType=PeerConnection.IceTransportsType.ALL;
        pc=factory.createPeerConnection(cfg,new PeerConnection.Observer(){
            public void onSignalingChange(PeerConnection.SignalingState s){}
            public void onIceConnectionChange(PeerConnection.IceConnectionState s){log.accept("WebRTC ICE: "+s);}
            public void onIceConnectionReceivingChange(boolean b){}
            public void onIceGatheringChange(PeerConnection.IceGatheringState s){if(s==PeerConnection.IceGatheringState.COMPLETE)main.post(()->finishGathering());}
            public void onIceCandidate(IceCandidate c){}
            public void onIceCandidatesRemoved(IceCandidate[] c){}
            public void onAddStream(MediaStream s){}
            public void onRemoveStream(MediaStream s){}
            public void onDataChannel(DataChannel d){d.close();}
            public void onRenegotiationNeeded(){}
            public void onAddTrack(RtpReceiver receiver,MediaStream[] streams){
                if(receiver.track() instanceof AudioTrack){receiver.track().setEnabled(true);log.accept("WebRTC remote audio track received");}
            }
            public void onConnectionChange(PeerConnection.PeerConnectionState s){log.accept("WebRTC connection: "+s);}
        });
        if(pc==null)throw new IllegalStateException("PeerConnection creation failed");
        source=factory.createAudioSource(new MediaConstraints());track=factory.createAudioTrack("lab-audio",source);track.setEnabled(true);
        pc.addTrack(track,Collections.singletonList("lab-stream"));
        log.accept("WebRTC audio engine initialized; local ICE only");
    }
    private static class Observer implements SdpObserver {
        public void onCreateSuccess(SessionDescription s){}
        public void onSetSuccess(){}
        public void onCreateFailure(String e){}
        public void onSetFailure(String e){}
    }
    private void fail(Result cb){main.post(()->{if(!closed){log.accept("WebRTC SDP operation failed");cb.failed();}});}
    private void local(SessionDescription desc,Result cb){
        main.post(()->{
            if(closed)return;
            gathering=cb;main.removeCallbacks(timeout);main.postDelayed(timeout,10000);
            pc.setLocalDescription(new Observer(){
                public void onSetSuccess(){main.post(()->finishGathering());}
                public void onSetFailure(String e){main.post(()->{if(gathering==cb){gathering=null;main.removeCallbacks(timeout);cb.failed();}});}
            },desc);
        });
    }
    private void finishGathering(){
        if(closed||pc==null||gathering==null||pc.iceGatheringState()!=PeerConnection.IceGatheringState.COMPLETE)return;
        SessionDescription d=pc.getLocalDescription();if(d==null)return;
        Result r=gathering;gathering=null;main.removeCallbacks(timeout);
        if(!d.description.contains("a=candidate:")){log.accept("No local ICE candidate");r.failed();return;}
        log.accept("WebRTC SDP ready (ICE gathered)");r.ready(d.description);
    }
    private void create(boolean answer,Result cb){
        Observer o=new Observer(){public void onCreateSuccess(SessionDescription d){local(d,cb);}public void onCreateFailure(String e){fail(cb);}};
        MediaConstraints c=new MediaConstraints();c.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio","true"));
        if(answer)pc.createAnswer(o,c);else pc.createOffer(o,c);
    }
    public void offer(Result cb){main.post(()->{try{prepare();create(false,cb);}catch(Throwable e){log.accept("WebRTC init failed: "+e.getClass().getSimpleName());cb.failed();}});}
    public void answer(String sdp,Result cb){main.post(()->{try{
        prepare();pc.setRemoteDescription(new Observer(){
            public void onSetSuccess(){main.post(()->{if(!closed)create(true,cb);});}
            public void onSetFailure(String e){fail(cb);}
        },new SessionDescription(SessionDescription.Type.OFFER,sdp));
    }catch(Throwable e){log.accept("WebRTC answer init failed: "+e.getClass().getSimpleName());cb.failed();}});}
    public void remoteAnswer(String sdp,Result cb){main.post(()->{if(closed||pc==null){cb.failed();return;}pc.setRemoteDescription(new Observer(){
        public void onSetSuccess(){main.post(()->{if(!closed)cb.ready("");});}
        public void onSetFailure(String e){fail(cb);}
    },new SessionDescription(SessionDescription.Type.ANSWER,sdp));});}
    public void close(){main.post(()->{
        if(closed)return;closed=true;gathering=null;main.removeCallbacks(timeout);
        try{if(pc!=null){pc.close();pc.dispose();}}catch(Exception ignored){}
        try{if(track!=null)track.dispose();if(source!=null)source.dispose();if(factory!=null)factory.dispose();if(adm!=null)adm.release();}catch(Exception ignored){}
        if(routeChanged){try{am.setSpeakerphoneOn(oldSpeaker);am.setMode(oldMode);}catch(Exception ignored){}}
        log.accept("WebRTC audio released");
    });}
}
