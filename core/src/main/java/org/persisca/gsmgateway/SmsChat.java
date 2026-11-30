package org.persisca.gsmgateway;
import java.util.*;
interface SmsChat {
    final class Message{
        final long id,time;final String text,peer;final boolean outgoing;
        Message(long i,long t,String s,boolean o){this(i,t,s,o,SmsProtocol.BUDDY);}
        Message(long i,long t,String s,boolean o,String p){id=i;time=t;text=s;outgoing=o;peer=p;}
    }
    boolean bindOwner(String tenant)throws Exception;
    List<Message> unread()throws Exception;
    Map<String,String> contacts()throws Exception;
    String addRecipient(String raw)throws Exception;
    List<Message> history(String peer,int limit,long begin,long end,boolean asc)throws Exception;
    void read(long id)throws Exception;
    Message send(String peer,String encoded)throws Exception;
    boolean canSend();
}
