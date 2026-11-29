package org.persisca.gsmgateway;
/** Read the first audio media direction, respecting session defaults. Never rewrite SDP. */
final class AudioSdp {
    private static String directionLine(String line){switch(line){case "a=sendrecv":case "a=sendonly":case "a=recvonly":case "a=inactive":return line.substring(2);default:return null;}}
    static String direction(String sdp){
        String session="sendrecv", audio=null;boolean media=false, inAudio=false;
        for(String line:sdp.split("\\r?\\n")){
            if(line.startsWith("m=")){
                if(inAudio)break;
                media=true;inAudio=line.startsWith("m=audio ");
                if(inAudio){String[] p=line.split(" +");if(p.length<2||p[1].equals("0"))return "inactive";audio=session;}
            }else{
                String d=directionLine(line);if(d!=null){if(!media)session=d;else if(inAudio)audio=d;}
            }
        }
        return audio==null?"missing":audio;
    }
    static boolean bidirectional(String sdp){return "sendrecv".equals(direction(sdp));}
}
