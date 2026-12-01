package org.persisca.gsmgateway;
/** Keep only host candidates matching the selected SoftAP IPv4. No synthesized addresses. */
final class LanIce {
    static String forAddress(String sdp,String address){
        StringBuilder out=new StringBuilder();
        for(String line:sdp.split("\\r?\\n")){
            if(line.startsWith("a=candidate:")){
                String[] parts=line.split("\\s+");
                if(parts.length<8||!address.equals(parts[4])||!"typ".equals(parts[6])||!"host".equals(parts[7]))continue;
            }
            if(line.startsWith("c=")&&!line.equals("c=IN IP4 "+address)&&!line.equals("c=IN IP4 0.0.0.0"))line="c=IN IP4 0.0.0.0";
            if(line.startsWith("a=rtcp:")){
                String[] parts=line.split("\\s+");if(parts.length>1&&!address.equals(parts[parts.length-1])&&!"0.0.0.0".equals(parts[parts.length-1]))continue;
            }
            out.append(line).append("\r\n");
        }
        return out.toString();
    }
}
