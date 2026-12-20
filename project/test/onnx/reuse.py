"""Loopback HTTPS test. Ephemeral TLS certificate only, no app signing files."""
import http.server, ssl, tempfile, subprocess, threading, sys, time
class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self,*args): pass
    def do_POST(self):
        assert self.headers["x-goog-api-key"]=="local-test"
        self.rfile.read(int(self.headers["Content-Length"]))
        if self.path=="/slow":
            time.sleep(9)
            return
        body=str(self.client_address[1]).encode()
        self.send_response(200)
        self.send_header("Content-Length",str(len(body)))
        self.end_headers()
        self.wfile.write(body)
with tempfile.TemporaryDirectory() as d:
    def run(*args):
        subprocess.run(args,cwd=d,check=True,stderr=subprocess.DEVNULL)
    run("openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost","-addext","subjectAltName=DNS:localhost","-keyout","local.key","-out","local.pem")
    run("keytool","-importcert","-noprompt","-alias","localhost","-file","local.pem","-keystore","local.trust","-storepass","loopback")
    with http.server.ThreadingHTTPServer(("127.0.0.1",0),Handler) as srv:
        ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(d+"/local.pem",d+"/local.key")
        srv.socket=ctx.wrap_socket(srv.socket,server_side=True)
        threading.Thread(target=srv.serve_forever,daemon=True).start()
        subprocess.run(["java","-Djavax.net.ssl.trustStore="+d+"/local.trust","-Djavax.net.ssl.trustStorePassword=loopback","-cp",sys.argv[1],"kr.moa.cine.ReuseTest",str(srv.server_port)],check=True,timeout=25)
        srv.shutdown()
