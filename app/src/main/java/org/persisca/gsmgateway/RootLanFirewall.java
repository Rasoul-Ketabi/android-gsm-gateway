package org.persisca.gsmgateway;
import java.util.concurrent.TimeUnit;
/** Optional UID-only OUTPUT guard; never alters global policies. */
final class RootLanFirewall {
    private final int uid=android.os.Process.myUid();
    private final String chain="GSMGW_"+uid;
    private static void run(String script)throws Exception{
        Process p=new ProcessBuilder("su","-c","PATH=/system/bin:/system/xbin; export PATH; { "+script+"; } >/dev/null 2>&1").redirectErrorStream(true).start();
        try{if(!p.waitFor(15,TimeUnit.SECONDS)){p.destroyForcibly();throw new java.io.IOException("Root firewall timeout");}if(p.exitValue()!=0)throw new java.io.IOException("Root firewall unavailable");}finally{p.destroy();}
    }
    private String cmd(String tool){return tool+" -w 2 ";}
    private String match(){return "-m owner --uid-owner "+uid;}
    private String temp(){return match()+" -m comment --comment GSMGW_TEMP_"+uid+" -j REJECT";}
    private String jump(){return match()+" -j "+chain;}
    private String delete(String c,String rule){return "while "+c+"-C OUTPUT "+rule+" 2>/dev/null; do "+c+"-D OUTPUT "+rule+" || exit 1; done; ";}
    private String allow(String c,LanPolicy p){return c+"-A "+chain+" -o "+p.iface+" -d "+p.cidr+" -j RETURN; "+c+"-A "+chain+" -o "+p.iface+" -d 224.0.0.251/32 -p udp --dport 5353 -j RETURN; ";}
    private String update(String tool,LanPolicy p){
        String c=cmd(tool),s=c+"-I OUTPUT 1 "+temp()+"; "+c+"-N "+chain+" 2>/dev/null || "+c+"-S "+chain+" >/dev/null; "+c+"-F "+chain+"; ";
        if(p!=null)s+=allow(c,p);
        return s+c+"-A "+chain+" -j REJECT; "+delete(c,jump())+c+"-I OUTPUT 1 "+jump()+"; "+delete(c,temp());
    }
    synchronized void apply(LanPolicy p)throws Exception{run("set -e; "+update("ip6tables",null)+update("iptables",p)+"true");}
    synchronized void verify(LanPolicy p)throws Exception{
        String v4=cmd("iptables"),v6=cmd("ip6tables");
        String s="set -e; "+v4+"-C OUTPUT "+jump()+"; "+v6+"-C OUTPUT "+jump()+"; "+v4+"-C "+chain+" -j REJECT; "+v6+"-C "+chain+" -j REJECT; ";
        if(p!=null)s+=v4+"-C "+chain+" -o "+p.iface+" -d "+p.cidr+" -j RETURN; "+v4+"-C "+chain+" -o "+p.iface+" -d 224.0.0.251/32 -p udp --dport 5353 -j RETURN; ";
        // Detect extra chain rules and a preceding OUTPUT bypass. No claim that a privileged attacker cannot change rules later.
        s+="test \"$("+v4+"-S "+chain+" | grep -c '^-A ')\" = \""+(p==null?1:3)+"\"; ";
        s+="test \"$("+v6+"-S "+chain+" | grep -c '^-A ')\" = \"1\"; ";
        for(String tool:new String[]{"iptables","ip6tables"})s+=cmd(tool)+"-S OUTPUT | grep '^-A OUTPUT ' | head -n 1 | grep -q ' -j "+chain+"
    }
    synchronized void remove()throws Exception{
        String s="set -e; ";for(String tool:new String[]{"iptables","ip6tables"}){String c=cmd(tool);s+=delete(c,jump())+delete(c,temp())+"if "+c+"-S "+chain+" >/dev/null 2>&1; then "+c+"-F "+chain+"; "+c+"-X "+chain+"; fi; ";}run(s+"true");
    }
}
; ";
        run(s+"true");
    }
    synchronized void remove()throws Exception{
        String s="set -e; ";for(String tool:new String[]{"iptables","ip6tables"}){String c=cmd(tool);s+=delete(c,jump())+delete(c,temp())+"if "+c+"-S "+chain+" >/dev/null 2>&1; then "+c+"-F "+chain+"; "+c+"-X "+chain+"; fi; ";}run(s+"true");
    }
}
