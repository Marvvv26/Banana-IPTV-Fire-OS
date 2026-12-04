// Shares the Banana IPTV APK on your home network so the Fire TV can download it.
//
//   1. Put this file and the .apk in the same folder on your PC.
//   2. In that folder run:   node serve-apk.js
//   3. On the Fire TV, open the Downloader app and type the address it prints.
//   4. Press Ctrl+C here when the Fire TV has finished downloading.
//
// Only the one APK file is shared, read-only, and only while this window is open.
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');

const dir = __dirname;
const apk = fs.readdirSync(dir).filter((f) => /^BananaIPTV-FireTV-.*\.apk$/i.test(f)).sort().pop();
if (!apk) {
  console.log('No BananaIPTV-FireTV-*.apk found next to this script.');
  process.exit(1);
}
const file = path.join(dir, apk);
const port = Number(process.argv[2]) || 8080;

const server = http.createServer((req, res) => {
  const url = req.url.split('?')[0];
  if (url === '/' || url === '/banana.apk' || url === '/' + encodeURIComponent(apk)) {
    const size = fs.statSync(file).size;
    res.writeHead(200, {
      'Content-Type': 'application/vnd.android.package-archive',
      'Content-Length': size,
      'Content-Disposition': 'attachment; filename="' + apk + '"',
    });
    fs.createReadStream(file).pipe(res);
    console.log(new Date().toLocaleTimeString() + '  sending ' + apk + ' to ' + req.socket.remoteAddress);
    return;
  }
  res.writeHead(404);
  res.end('Not found');
});

server.listen(port, '0.0.0.0', () => {
  // Skip virtual adapters (VirtualBox, VMware, Hyper-V, WSL, Docker, VPNs): the Fire TV can't reach those.
  const virtual = /virtualbox|vmware|vethernet|hyper-v|wsl|docker|loopback|vpn|tap|tun|zerotier|tailscale|hamachi/i;
  const ips = [];
  Object.entries(os.networkInterfaces()).forEach(([name, list]) => (list || []).forEach((a) => {
    if (a.family !== 'IPv4' && a.family !== 4) return;
    if (a.internal || virtual.test(name) || /^192\.168\.56\./.test(a.address) || /^169\.254\./.test(a.address)) return;
    ips.push(a.address);
  }));
  if (!ips.length) console.log('No home-network address found. Is the PC connected to Wi-Fi or Ethernet?');
  console.log('\nSharing ' + apk + '\n');
  console.log('On the Fire TV, open Downloader and type one of these:');
  ips.forEach((ip) => console.log('   http://' + ip + ':' + port + '/banana.apk'));
  console.log('\nIf Windows asks, allow access on private networks.');
  console.log('Press Ctrl+C to stop sharing.\n');
});
