import http.server,sys,os
port,fails,zipf=int(sys.argv[1]),int(sys.argv[2]),sys.argv[3]
n={}
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(s):
        n[s.path]=n.get(s.path,0)+1
        if n[s.path]<=fails: s.send_response(429); s.send_header('Content-Length','0'); s.end_headers(); return
        if s.path.endswith('.xml'): b=b'<metadata>\n<versioning>\n<latest>0.12.1</latest>\n</versioning>\n</metadata>\n'
        elif s.path.endswith('/jeka-core-0.12.1-distrib.zip'): b=open(zipf,'rb').read()
        else: s.send_response(404); s.send_header('Content-Length','0'); s.end_headers(); return
        s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def log_message(s,f,*a): sys.stderr.write((f%a)+'\n')
http.server.HTTPServer(('127.0.0.1',port),H).serve_forever()
