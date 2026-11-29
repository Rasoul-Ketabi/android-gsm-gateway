package org.persisca.gsmgateway;

import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.*;
import javax.net.ssl.*;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.DefaultSSLWebSocketServerFactory;
import org.java_websocket.server.WebSocketServer;

/** Diagnostic only: no PBX feature, no SIP registrar, no vendor licence impersonation. */
public final class PalProbe extends WebSocketServer {
    private final byte[] password;
    private final String user;
    private final Consumer<String> log;
    private final Set<WebSocket> authenticated = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Set<String> KNOWN = new HashSet<>(Arrays.asList("login", "getProductInfo", "getConfig", "getExtension", "getExtensionProperties", "updatePhoneIndex", "createSIPAccessToken", "pnmanage", "pnmanageNew", "status"));
    private static final Pattern METHOD = Pattern.compile("\"method\"\\s*:\\s*\"([A-Za-z][A-Za-z0-9_]{0,63})\"");

    public PalProbe(InetSocketAddress bind, SSLContext tls, String user, String password, Consumer<String> log) {
        super(bind, 2, Collections.singletonList(new Draft_6455(Collections.emptyList(), 65536)));
        if (bind.getAddress() == null || !(bind.getAddress().isSiteLocalAddress() || bind.getAddress().isLoopbackAddress())) throw new IllegalArgumentException("Private IPv4 address required");
        if (!(bind.getAddress() instanceof Inet4Address) || user.isEmpty() || password.length() < 12) throw new IllegalArgumentException("IPv4, user and 12+ character password required");
        this.user = user; this.password = password.getBytes(StandardCharsets.UTF_8); this.log = log;
        setWebSocketFactory(new DefaultSSLWebSocketServerFactory(tls));
        setConnectionLostTimeout(30); setMaxPendingConnections(8);
    }
    public static SSLContext tls(InputStream in, char[] pass) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12"); ks.load(in, pass);
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); km.init(ks, pass);
        SSLContext ctx = SSLContext.getInstance("TLSv1.2"); ctx.init(km.getKeyManagers(), null, new SecureRandom()); return ctx;
    }
    private static Map<String,String> query(String target) throws Exception {
        int pos = target.indexOf('?'); Map<String,String> result = new HashMap<>();
        if (pos < 0) return result;
        for (String part: target.substring(pos+1).split("&")) {
            String[] p = part.split("=",2); String k=URLDecoder.decode(p[0],"UTF-8");
            if (p.length == 2 && (k.equals("login_user") || k.equals("login_password"))) {
                if (result.containsKey(k)) throw new IllegalArgumentException("Duplicate login field");
                result.put(k,URLDecoder.decode(p[1],"UTF-8"));
            }
        }
        return result;
    }
    @Override public void onStart() { log.accept("WSS listener ready"); }
    @Override public void onOpen(WebSocket c, ClientHandshake h) {
        if (getConnections().size() > 4) { c.close(1013,"Busy"); return; }
        if (!h.getResourceDescriptor().split("\\?",2)[0].equals("/pbx/ws")) { log.accept("Rejected: unsupported path"); c.close(1008,"Unsupported path"); return; }
        log.accept("PAL WebSocket connected (TLS established)");
        try {
            Map<String,String> q = query(h.getResourceDescriptor());
            if (!q.containsKey("login_password")) { log.accept("Client requests nonce login: not implemented in probe"); c.close(1008,"Nonce login not implemented"); return; }
            boolean pass = MessageDigest.isEqual(password,q.get("login_password").getBytes(StandardCharsets.UTF_8));
            if (!user.equals(q.get("login_user")) || !pass) { log.accept("PAL authentication rejected"); c.close(1008,"Authentication failed"); return; }
            authenticated.add(c); log.accept("PAL URL credentials verified locally (NOT full PAL login)");
            // A full PAL server emits product-specific login notifications here.
            // Do not fabricate a successful response; report the explicit limitation.
            c.send("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32601,\"message\":\"Diagnostic only: PAL login notifications not implemented\"}}");
        } catch(Exception e) { log.accept("Malformed login request"); c.close(1008,"Malformed login"); }
    }
    @Override public void onMessage(WebSocket c,String s) {
        if (!authenticated.contains(c)) { c.close(1008,"Not authenticated"); return; }
        Matcher m = METHOD.matcher(s); String name = m.find() ? m.group(1) : "";
        log.accept("PAL RPC: " + (KNOWN.contains(name) ? name : "unknown/unparsed"));
        c.send("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32601,\"message\":\"Diagnostic only: method not implemented\"}}");
    }
    @Override public void onMessage(WebSocket c,java.nio.ByteBuffer b) { c.close(1003,"Text only"); }
    @Override public void onClose(WebSocket c,int code,String reason,boolean remote) { authenticated.remove(c); log.accept("WebSocket closed: "+code); }
    @Override public void onError(WebSocket c,Exception e) { log.accept("Transport error: "+e.getClass().getSimpleName()); if(e instanceof java.net.BindException)log.accept("Bind failed: verify current LAN IPv4 and choose an unused port, e.g. 8444."); }
}
