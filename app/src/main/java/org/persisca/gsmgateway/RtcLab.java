package org.persisca.gsmgateway;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import org.webrtc.*;
import org.webrtc.audio.JavaAudioDeviceModule;
import java.util.Collections;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Foreground microphone/speaker test only. No GSM interception or cloud ICE. */
final class RtcLab implements LabMedia {
    private static boolean initialized;
    private final Context context;
    private String hotspotAddress="";private LanPolicy lanPolicy;
    RtcLab onLan(java.net.InetAddress address,boolean hotspot){if(hotspot)hotspotAddress=address.getHostAddress();return this;}
    RtcLab restrictLan(LanPolicy policy){lanPolicy=policy;return this;}
    private final Consumer<String> log;
    private final CrashTrace trace;
    private final int inputSource,forcedRate;
    private final boolean controlOnly,rootMode;
    private final RootPcmBridge rootPcm;
    private int selectedSource,selectedRate;
    private void startWithProfile(boolean offerer,Result cb,Runnable next,AudioInputProbe.Choice choice){
        if(closed)return;
        selectedSource=choice==null?inputSource:choice.source;selectedRate=choice==null?forcedRate:choice.rate;
        log.accept(rootMode?"GSM external PCM: no handset microphone or speaker":controlOnly?"GSM control-only: no input probe or PCM bridge":choice==null?"Audio input preflight failed; continuing lab call with requested source and "+(selectedRate==0?"platform default rate":selectedRate+" Hz")+"; TX may be unavailable":"Selected audio input source="+selectedSource+" rate="+selectedRate);
        try{prepare(offerer);next.run();}catch(Throwable e){log.accept("Audio setup failed: "+e.getClass().getSimpleName());cb.failed();}
    }
    private final java.util.concurrent.ExecutorService inputWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final AtomicLong capturedSamples=new AtomicLong(),capturePeak=new AtomicLong();
    private long previousTx,previousRx,previousSamples,previousTxBytes,previousRxBytes,previousQualityMs;
    private final Runnable statsTask=this::pollStats;
    private volatile boolean closed;
    private void reportDirection(String name,String sdp){log.accept("SDP "+name+" audio="+AudioSdp.direction(sdp));}
    private void attachAnswerTrack(){
        step("bind local track to offered audio transceiver");
        RtpTransceiver selected=null;
        for(RtpTransceiver t:pc.getTransceivers()){
            if(t.getMediaType()==MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO&&t.getMid()!=null&&!t.isStopped()){
                if(selected!=null)throw new IllegalStateException("Multiple offered audio transceivers");
                selected=t;
            }
        }
        if(selected==null)throw new IllegalStateException("No offered audio transceiver");
        if(!selected.getSender().setTrack(track,false))throw new IllegalStateException("Audio sender binding failed");
        selected.getSender().setStreams(Collections.singletonList("lab-stream"));
        if(!selected.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV))throw new IllegalStateException("Audio direction failed");
        log.accept("Remote-offer audio sender attached; direction="+selected.getDirection());
    }
    private static long number(Map<String,Object> m,String k){Object v=m.get(k);return v instanceof Number?((Number)v).longValue():0;}
    private static double decimal(Map<String,Object> m,String k){Object v=m.get(k);return v instanceof Number?((Number)v).doubleValue():0;}
    private static String codecName(Map<String,RTCStats> stats,Map<String,Object> rtp){
        RTCStats s=stats.get(String.valueOf(rtp.get("codecId")));if(s==null)return "unknown";
        Map<String,Object> m=s.getMembers();String mime=String.valueOf(m.get("mimeType"));if(!mime.matches("audio/[A-Za-z0-9._-]{1,24}"))return "unknown";
        return mime+"/"+number(m,"clockRate");
    }
    private void pollStats(){if(closed||pc==null)return;try{pc.getStats(report->{long tx=0,rx=0,txBytes=0,rxBytes=0,lost=0,concealed=0;double level=0,rxLevel=0,jitter=0;String txCodec="unknown",rxCodec="unknown";for(RTCStats stat:report.getStatsMap().values()){Map<String,Object> m=stat.getMembers();String type=stat.getType();if(!"audio".equals(m.get("kind"))&&!"audio".equals(m.get("mediaType")))continue;if("outbound-rtp".equals(type)){tx+=number(m,"packetsSent");txBytes+=number(m,"bytesSent");txCodec=codecName(report.getStatsMap(),m);}if("inbound-rtp".equals(type)){rx+=number(m,"packetsReceived");rxBytes+=number(m,"bytesReceived");lost+=number(m,"packetsLost");concealed+=number(m,"concealedSamples");jitter=Math.max(jitter,decimal(m,"jitter"));rxCodec=codecName(report.getStatsMap(),m);rxLevel=Math.max(rxLevel,decimal(m,"audioLevel"));}if("media-source".equals(type))level=Math.max(level,decimal(m,"audioLevel"));}final long sent=tx,received=rx,sentBytes=txBytes,receivedBytes=rxBytes,loss=lost,conceal=concealed;final double jitterMs=jitter*1000;final String sendCodec=txCodec,receiveCodec=rxCodec;final double mic=level,remote=rxLevel;main.post(()->{if(closed)return;long samples=capturedSamples.get(),peak=capturePeak.getAndSet(0);log.accept(String.format(Locale.ROOT,"Audio RTP TX +%d RX +%d | mic samples +%d peak %d | level %.4f remote %.4f",Math.max(0,sent-previousTx),Math.max(0,received-previousRx),Math.max(0,samples-previousSamples),peak,mic,remote));long now=android.os.SystemClock.elapsedRealtime();if(previousQualityMs>0&&now>previousQualityMs){double dt=now-previousQualityMs;log.accept(String.format(Locale.ROOT,"RTP quality TX %s %.1f kbps RX %s %.1f kbps | RX jitter %.2f ms lost(total) %d concealed(total) %d",sendCodec,Math.max(0,sentBytes-previousTxBytes)*8/dt,receiveCodec,Math.max(0,receivedBytes-previousRxBytes)*8/dt,jitterMs,loss,conceal));}if(rootPcm!=null)log.accept(rootPcm.stats());previousQualityMs=now;previousTxBytes=sentBytes;previousRxBytes=receivedBytes;previousTx=sent;previousRx=received;previousSamples=samples;});});}catch(Throwable e){log.accept("RTC stats unavailable: "+e.getClass().getSimpleName());}main.postDelayed(statsTask,5000);}
    private void step(String label){trace.stage(label);log.accept("RTC step: "+label);android.util.Log.i("GsmGatewayRTC",label);}
    private final Handler main=new Handler(Looper.getMainLooper());
    private PeerConnectionFactory factory;
    private JavaAudioDeviceModule adm;
    private PeerConnection pc;
    private AudioSource source;
    private AudioTrack track;
    private AudioManager am;
    private int oldMode; private boolean oldSpeaker,routeChanged;
    private Result gathering;
    private final Runnable timeout=this::onGatheringTimeout;
    private void onGatheringTimeout(){if(gathering!=null){Result r=gathering;gathering=null;log.accept("WebRTC ICE gathering timeout");r.failed();}}
    RtcLab(Context c,Consumer<String> logger,int input,int rate){this(c,logger,input,rate,false);}
    RtcLab(Context c,Consumer<String> logger,int input,int rate,boolean control){this(c,logger,input,rate,control,false);}
    RtcLab(Context c,Consumer<String> logger,int input,int rate,boolean control,boolean root){this(c,logger,input,rate,control,root,false);}
    RtcLab(Context c,Consumer<String> logger,int input,int rate,boolean control,boolean root,boolean exynos){context=c.getApplicationContext();log=logger;trace=new CrashTrace(context);inputSource=input;forcedRate=rate;controlOnly=control;rootMode=control&&root;rootPcm=rootMode?new RootPcmBridge(context,log,exynos):null;}
    @Override public void cellularActive(){if(rootPcm!=null&&!closed)rootPcm.start();}
    private void configureRoute(){
        if(closed)throw new IllegalStateException();
        if(routeChanged)return;
        am=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        oldMode=am.getMode();oldSpeaker=am.isSpeakerphoneOn();routeChanged=true;am.setMode(AudioManager.MODE_IN_COMMUNICATION);am.setSpeakerphoneOn(true);
    }
    private void probeThen(boolean offerer,Result cb,Runnable next){
        main.post(()->{try{
            if(controlOnly){log.accept(rootMode?"GSM Root PCM selected; waiting for active cellular call":"GSM control-only: microphone and playout disabled");startWithProfile(offerer,cb,next,null);return;}
            configureRoute();step("probe compatible input rate");
            inputWorker.execute(()->{try{
                AudioInputProbe.Choice choice=AudioInputProbe.choose(inputSource,forcedRate,log);
                main.post(()->startWithProfile(offerer,cb,next,choice));
            }catch(Exception e){main.post(()->{if(!closed){log.accept("Audio input preflight error: "+e.getClass().getSimpleName());startWithProfile(offerer,cb,next,null);}});}});
        }catch(Throwable e){if(!closed)cb.failed();}});
    }
    private void prepare(boolean offerer){
        if(closed)throw new IllegalStateException();
        if(pc!=null)return;
        step("initialize native WebRTC");
        synchronized(RtcLab.class){if(!initialized){PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions());initialized=true;}}
        step("configure Android audio route");
        if(!controlOnly)configureRoute();
        step("create Java audio device module");
        JavaAudioDeviceModule.Builder builder=JavaAudioDeviceModule.builder(context).setAudioSource(selectedSource);
        if(rootMode){builder.setSampleRate(48000).setUseStereoInput(false).setUseStereoOutput(false).setAudioBufferCallback(rootPcm::capture).setPlaybackSamplesReadyCallback(rootPcm);}else if(selectedRate>0)builder.setInputSampleRate(selectedRate);
        adm=builder
            .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .setSamplesReadyCallback(samples->{
                byte[] b=samples.getData();long peak=0;for(int i=0;i+1<b.length;i+=2){int sample=(short)((b[i]&255)|(b[i+1]<<8));peak=Math.max(peak,Math.abs(sample));}
                if(!rootMode)capturedSamples.addAndGet(b.length/2);final long max=peak;capturePeak.getAndUpdate(x->Math.max(x,max));
            })
            .setAudioRecordStateCallback(new JavaAudioDeviceModule.AudioRecordStateCallback(){
                public void onWebRtcAudioRecordStart(){log.accept(rootMode?"External PCM record clock STARTED":"Android microphone STARTED source="+selectedSource+" rate="+(selectedRate==0?"platform default":Integer.toString(selectedRate)));}
                public void onWebRtcAudioRecordStop(){log.accept("Android microphone STOPPED");}
            })
            .setAudioTrackStateCallback(new JavaAudioDeviceModule.AudioTrackStateCallback(){
                public void onWebRtcAudioTrackStart(){log.accept(rootMode?"External PCM playout STARTED (no speaker)":"Android speaker playback STARTED");}
                public void onWebRtcAudioTrackStop(){log.accept("Android speaker playback STOPPED");}
            })
            .setAudioRecordErrorCallback(new JavaAudioDeviceModule.AudioRecordErrorCallback(){
                public void onWebRtcAudioRecordInitError(String e){log.accept("Android microphone INIT ERROR: "+DiagnosticJournal.safeLine(e==null?"unknown":e));}
                public void onWebRtcAudioRecordStartError(JavaAudioDeviceModule.AudioRecordStartErrorCode c,String e){log.accept("Android microphone START ERROR "+c+": "+DiagnosticJournal.safeLine(e==null?"unknown":e));}
                public void onWebRtcAudioRecordError(String e){log.accept("Android microphone RUNTIME ERROR: "+DiagnosticJournal.safeLine(e==null?"unknown":e));}
            })
            .createAudioDeviceModule();
        if(rootMode)adm.setAudioRecordEnabled(false);
        adm.setMicrophoneMute(controlOnly&&!rootMode);adm.setSpeakerMute(controlOnly&&!rootMode);
        step("create peer connection factory");
        PeerConnectionFactory.Builder fb=PeerConnectionFactory.builder().setAudioDeviceModule(adm);
        if(lanPolicy!=null||!hotspotAddress.isEmpty()){
            PeerConnectionFactory.Options options=new PeerConnectionFactory.Options();
            // SoftAP may not be represented by an Android ConnectivityManager Network.
            options.disableNetworkMonitor=!hotspotAddress.isEmpty();
            options.networkIgnoreMask=(1<<2)|(1<<3)|(1<<4)|64|128|256|512|1024;
            fb.setOptions(options);if(!hotspotAddress.isEmpty())log.accept("WebRTC SoftAP interface discovery enabled");
        }
        factory=fb.createPeerConnectionFactory();
        PeerConnection.RTCConfiguration cfg=new PeerConnection.RTCConfiguration(Collections.emptyList());
        cfg.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
        cfg.iceTransportsType=PeerConnection.IceTransportsType.ALL;
        step("create peer connection");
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
                log.accept("WebRTC remote track received");
            }
            public void onConnectionChange(PeerConnection.PeerConnectionState s){log.accept("WebRTC connection: "+s);}
        });
        if(pc==null)throw new IllegalStateException("PeerConnection creation failed");
        step("create audio source and track");
        source=factory.createAudioSource(new MediaConstraints());track=factory.createAudioTrack("lab-audio",source);track.setEnabled(!controlOnly||rootMode);
        step("attach local audio track");
        if(offerer)pc.addTransceiver(track,new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV,Collections.singletonList("lab-stream")));
        pc.setAudioRecording(!controlOnly||rootMode);pc.setAudioPlayout(!controlOnly||rootMode);
        main.postDelayed(statsTask,5000);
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
            step("set local SDP");
            try{pc.setLocalDescription(new Observer(){
                public void onSetSuccess(){main.post(()->finishGathering());}
                public void onSetFailure(String e){main.post(()->{if(gathering==cb){gathering=null;main.removeCallbacks(timeout);cb.failed();}});}
            },desc);}catch(Throwable e){gathering=null;main.removeCallbacks(timeout);log.accept("Set local SDP failed: "+e.getClass().getSimpleName());cb.failed();}
        });
    }
    private void finishGathering(){
        if(closed||pc==null||gathering==null||pc.iceGatheringState()!=PeerConnection.IceGatheringState.COMPLETE)return;
        SessionDescription d=pc.getLocalDescription();if(d==null)return;
        Result r=gathering;gathering=null;main.removeCallbacks(timeout);
        String selected=lanPolicy==null?hotspotAddress:lanPolicy.address;
        String sdp=selected.isEmpty()?d.description:LanIce.forAddress(d.description,selected);
        if(!sdp.contains("a=candidate:")){log.accept("No local ICE candidate"+(hotspotAddress.isEmpty()?"":" for SoftAP interface"));r.failed();return;}
        reportDirection("local",sdp);if(!AudioSdp.bidirectional(sdp)){log.accept("Local SDP not bidirectional; refusing one-way lab call");r.failed();return;}step("ICE gathered; SDP ready");log.accept("WebRTC SDP ready (ICE gathered)");r.ready(sdp);
    }
    private void create(boolean answer,Result cb){
        Observer o=new Observer(){public void onCreateSuccess(SessionDescription d){local(d,cb);}public void onCreateFailure(String e){fail(cb);}};
        MediaConstraints c=new MediaConstraints();c.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio","true"));
        step(answer?"create SDP answer":"create SDP offer");
        try{if(answer)pc.createAnswer(o,c);else pc.createOffer(o,c);}catch(Throwable e){log.accept("Create SDP failed: "+e.getClass().getSimpleName());cb.failed();}
    }
    public void offer(Result cb){probeThen(true,cb,()->create(false,cb));}
    private String checkedRemote(String sdp,Result cb){
        try{return lanPolicy==null?sdp:lanPolicy.remote(sdp);}catch(IllegalArgumentException e){log.accept("LAN security: remote SDP rejected");cb.failed();return null;}
    }
    public void answer(String raw,Result cb){
        String sdp=checkedRemote(raw,cb);if(sdp==null)return;
        if(!AudioSdp.bidirectional(sdp)){log.accept("Remote offer is not bidirectional audio");cb.failed();return;}
        probeThen(false,cb,()->{try{reportDirection("remote offer",sdp);step("apply remote SDP offer");pc.setRemoteDescription(new Observer(){
            public void onSetSuccess(){main.post(()->{if(!closed){try{attachAnswerTrack();create(true,cb);}catch(Throwable e){log.accept("Offered audio binding failed: "+e.getClass().getSimpleName());cb.failed();}}});}
            public void onSetFailure(String e){fail(cb);}
        },new SessionDescription(SessionDescription.Type.OFFER,sdp));
    }catch(Throwable e){log.accept("WebRTC answer init failed: "+e.getClass().getSimpleName());cb.failed();}});}
    public void remoteAnswer(String raw,Result cb){main.post(()->{if(closed||pc==null){cb.failed();return;}String sdp=checkedRemote(raw,cb);if(sdp==null)return;reportDirection("remote answer",sdp);if(!AudioSdp.bidirectional(sdp)){log.accept("Remote answer not bidirectional");cb.failed();return;}step("apply remote SDP answer");try{pc.setRemoteDescription(new Observer(){
        public void onSetSuccess(){main.post(()->{if(!closed)cb.ready("");});}
        public void onSetFailure(String e){fail(cb);}
    },new SessionDescription(SessionDescription.Type.ANSWER,sdp));}catch(Throwable e){log.accept("Remote SDP answer failed: "+e.getClass().getSimpleName());cb.failed();}});}
    public void close(){if(rootPcm!=null)rootPcm.close();main.post(()->{
        if(closed)return;closed=true;inputWorker.shutdownNow();main.removeCallbacks(statsTask);step("release native audio");gathering=null;main.removeCallbacks(timeout);
        try{if(pc!=null){pc.close();pc.dispose();}}catch(Exception ignored){}
        try{if(track!=null)track.dispose();if(source!=null)source.dispose();if(factory!=null)factory.dispose();if(adm!=null)adm.release();}catch(Exception ignored){}
        if(routeChanged){try{am.setSpeakerphoneOn(oldSpeaker);am.setMode(oldMode);}catch(Exception ignored){}}
        trace.clear();log.accept("WebRTC audio released");
    });}
}
