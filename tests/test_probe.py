"""Integration tests against JVM WSS implementation; not an Android/iOS device test."""
import os, pathlib, socket, ssl, subprocess, tempfile, time, unittest, json
import websocket
from contextlib import closing
ROOT = pathlib.Path(__file__).resolve().parents[1]
JAR = os.environ.get('WEBSOCKET_JAR','/usr/share/java/java_websocket.jar')
class ProbeTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp=tempfile.TemporaryDirectory(); d=pathlib.Path(cls.tmp.name)
        subprocess.run(['javac','-cp',JAR,'-d',str(d),str(ROOT/'core/src/main/java/org/persisca/gsmgateway/PalProbe.java'),str(ROOT/'tests/ProbeMain.java')],check=True)
        def openssl(*args): subprocess.run(['openssl',*args],cwd=d,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        openssl('req','-x509','-newkey','rsa:2048','-nodes','-keyout','ca.key','-out','ca.crt','-days','1','-subj','/CN=Probe test CA','-addext','basicConstraints=critical,CA:TRUE')
        openssl('req','-new','-newkey','rsa:2048','-nodes','-keyout','server.key','-out','server.csr','-subj','/CN=127.0.0.1')
        (d/'ext').write_text('subjectAltName=IP:127.0.0.1\nextendedKeyUsage=serverAuth\n')
        openssl('x509','-req','-in','server.csr','-CA','ca.crt','-CAkey','ca.key','-CAcreateserial','-out','server.crt','-days','1','-extfile','ext')
        openssl('pkcs12','-export','-inkey','server.key','-in','server.crt','-certfile','ca.crt','-out','server.p12','-passout','pass:test-cert-pass')
        with socket.socket() as s: s.bind(('127.0.0.1',0)); cls.port=s.getsockname()[1]
        cls.log=open(d/'server.log','w+'); cls.proc=subprocess.Popen(['java','-cp',str(d)+os.pathsep+JAR,'ProbeMain',str(d/'server.p12'),str(cls.port)],stdout=cls.log,stderr=subprocess.STDOUT)
        cls.ca=str(d/'ca.crt')
        for _ in range(80):
            if cls.proc.poll() is not None: raise RuntimeError('Server failed')
            if 'listener ready' in (d/'server.log').read_text(): break
            time.sleep(.1)
        else: raise RuntimeError('Timeout starting WSS')
    @classmethod
    def tearDownClass(cls):
        cls.proc.terminate(); cls.proc.wait(timeout=8); cls.log.seek(0); log=cls.log.read(); print('\nSanitized server log:\n'+log); cls.log.close(); cls.tmp.cleanup()
        assert 'test-long-password' not in log and 'secret-payload' not in log
    def connect(self, path, trusted=True):
        options={'cert_reqs':ssl.CERT_REQUIRED,'check_hostname':True}
        if trusted: options['ca_certs']=self.ca
        return websocket.create_connection(f'wss://127.0.0.1:{self.port}{path}',sslopt=options,timeout=3,http_proxy_host=None)
    def closed(self,path):
        with closing(self.connect(path)) as c:
            frame=c.recv_frame(); self.assertEqual(frame.opcode,websocket.ABNF.OPCODE_CLOSE)
    def test_correct_credentials_diagnostic_only(self):
        with closing(self.connect('/pbx/ws?login_user=1001&login_password=test-long-password')) as c:
            self.assertEqual(json.loads(c.recv())['error']['code'],-32601)
            c.send('{"jsonrpc":"2.0","id":1,"method":"getConfig","params":{"secret":"secret-payload"}}')
            self.assertEqual(json.loads(c.recv())['error']['code'],-32601)
    def test_wrong_credentials(self): self.closed('/pbx/ws?login_user=1001&login_password=wrong')
    def test_missing_password(self): self.closed('/pbx/ws?login_user=1001')
    def test_duplicate_credentials(self): self.closed('/pbx/ws?login_user=1001&login_password=test-long-password&login_password=other')
    def test_wrong_route(self): self.closed('/other?login_user=1001&login_password=test-long-password')
    def test_untrusted_certificate(self):
        with self.assertRaises(ssl.SSLCertVerificationError): self.connect('/pbx/ws',False)
if __name__=='__main__': unittest.main(verbosity=2)
