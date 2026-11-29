package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class RootProbeRunnerTest {
 @Test public void fixedCommandQuotesApk(){String cmd=RootProbeRunner.command("/data/app/x'y/base.apk",false);assertTrue(cmd.contains("CLASSPATH='/data/app/x'\"'\"'y/base.apk'"));assertTrue(cmd.endsWith("PrivilegedAudioProbe mic"));assertTrue(cmd.contains("test \"$(id -u)\" = 0"));}
 @Test public void gsmModeIsExplicit(){assertTrue(RootProbeRunner.command("/data/app/base.apk",true).endsWith("PrivilegedAudioProbe gsm"));}
}
