package org.persisca.gsmgateway;

/** Media interface keeps SIP transport independent from Android and GSM audio. */
interface LabMedia {
    interface Result { void ready(String sdp); void failed(); }
    void offer(Result cb);
    void answer(String sdp,Result cb);
    void remoteAnswer(String sdp,Result cb);
    default void cellularActive(){}
    void close();
    interface Factory { LabMedia create(); }
}
