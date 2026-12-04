// Serves the built web UI and mimics the app's /net proxy, so the TV interface
// can be tried in a desktop browser:  node tools/devserver.js [port]
const http = require('http'), fs = require('fs'), path = require('path');
const root = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'web');
const port = +process.argv[2] || 8790;
const types = { '.html': 'text/html', '.js': 'application/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.png': 'image/png' };
http.createServer(async (req, res) => {
  const u = new URL(req.url, 'http://x');
  if (u.pathname === '/net') {
    const t = u.searchParams.get('u') || '';
    if (!/^https?:\/\//.test(t)) { res.writeHead(400); return res.end('Bad URL'); }
    try {
      const r = await fetch(t, { headers: { 'User-Agent': 'BananaIPTV/dev' } });
      res.writeHead(r.status, { 'Content-Type': r.headers.get('content-type') || 'text/plain' });
      return res.end(Buffer.from(await r.arrayBuffer()));
    } catch (e) { res.writeHead(502); return res.end('Network error'); }
  }
  const f = path.join(root, path.normalize(u.pathname === '/' ? '/index.html' : u.pathname));
  if (!f.startsWith(root) || !fs.existsSync(f)) { res.writeHead(404); return res.end('Not found'); }
  res.writeHead(200, { 'Content-Type': types[path.extname(f)] || 'application/octet-stream' });
  fs.createReadStream(f).pipe(res);
// Local only: this dev server also proxies web requests, so it must not be reachable from the network.
}).listen(port, '127.0.0.1', () => console.log('Banana TV UI on http://localhost:' + port));
