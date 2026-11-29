package org.persisca.gsmgateway;
import java.util.*;
interface SmsChat {
    final class Message{
        final long id,time;final String text;final boolean outgoing;
        Message(long i,long t,String s,boolean o){id=i;time=t;text=s;outgoing=o;}
    }
    boolean bindOwner(String tenant)throws Exception;
    List<Message> unread()throws Exception;
    List<Message> history(int limit,long begin,long end,boolean asc)throws Exception;
    void read(long id)throws Exception;
    Message send(String encoded)throws Exception;
    boolean canSend();
}
