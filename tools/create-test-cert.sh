#!/usr/bin/env bash
set -euo pipefail
umask 077
HOST=${1:?Usage: create-test-cert.sh PRIVATE_IPV4_OR_HOME_ARPA_NAME NEW_OUTPUT_DIRECTORY}
OUT=${2:?Specify a new output directory}
SAN=$(python3 - "$HOST" <<'PY'
import ipaddress,sys,re
h=sys.argv[1]
try:
    ip=ipaddress.IPv4Address(h)
except ValueError:
    if not re.fullmatch(r'[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*\.home\.arpa',h) or len(h)>253:
        raise SystemExit('Use a configured LAN DNS name under home.arpa')
    print('DNS:'+h)
else:
    if not(ip.is_loopback or any(ip in ipaddress.IPv4Network(n) for n in ['10.0.0.0/8','172.16.0.0/12','192.168.0.0/16'])):
        raise SystemExit('private address only')
    print('IP:'+str(ip))
PY
)
mkdir "$OUT"; cd "$OUT"
openssl req -x509 -newkey rsa:2048 -nodes -keyout ca.key -out ca.crt -days 365 -subj '/CN=GSM Gateway Lab CA' -addext 'basicConstraints=critical,CA:TRUE,pathlen:0' -addext 'keyUsage=critical,keyCertSign,cRLSign'
openssl req -new -newkey rsa:2048 -nodes -keyout server.key -out server.csr -subj "/CN=$HOST"
printf 'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\nsubjectAltName=%s\n' "$SAN" > server.ext
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial -out server.crt -days 365 -sha256 -extfile server.ext
openssl pkcs12 -export -inkey server.key -in server.crt -certfile ca.crt -out server.p12
openssl x509 -in ca.crt -outform DER -out lab-ca.cer
printf 'SPKI SHA256 (Base64): ';openssl x509 -in server.crt -pubkey -noout | openssl pkey -pubin -outform DER | openssl dgst -sha256 -binary | openssl base64
printf 'Copy server.p12 to Android; lab-ca.cer to iPhone. Never transfer CA private key. Remove CA trust after testing.\n'
