package org.persisca.gsmgateway;
/** Control-only cellular pilot. All Android operations are asynchronous. */
interface GsmControl {
    boolean place(String id,String number);
    void answer(String id);
    void end(String id,boolean rejectRinging);
    static boolean ordinaryNumber(String n){return n!=null&&n.matches("\\+?[0-9]{7,15}");}
}
