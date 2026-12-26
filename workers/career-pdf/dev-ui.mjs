import { createServer, request as proxyRequest } from 'node:http';
import { createReadStream } from 'node:fs';
import { stat } from 'node:fs/promises';
import { extname, isAbsolute, relative, resolve } from 'node:path';

const [build, uiPort, apiPort] = process.argv.slice(2);
const root = resolve(build);
const validPort = port => /^[1-9]\d{3,4}$/.test(port) && Number(port) <= 65535;
if (!validPort(uiPort) || !validPort(apiPort)) throw new Error('Use dedicated loopback ports.');
const types = { '.html':'text/html', '.js':'text/javascript', '.css':'text/css', '.json':'application/json',
  '.svg':'image/svg+xml', '.png':'image/png', '.webp':'image/webp', '.woff2':'font/woff2' };

createServer(async (request, response) => {
  const url = new URL(request.url, 'http://127.0.0.1');
  if (url.pathname.startsWith('/profilev2rest/')) {
    const upstream = proxyRequest({hostname:'127.0.0.1', port:apiPort, method:request.method,
      path:url.pathname.slice('/profilev2rest'.length) + url.search,
      headers:{...request.headers, host:'127.0.0.1:' + apiPort}}, incoming => {
      response.writeHead(incoming.statusCode, incoming.headers);
      incoming.pipe(response);
    });
    upstream.setTimeout(90_000, () => upstream.destroy());
    upstream.on('error', () => response.writeHead(502).end());
    request.pipe(upstream);
    return;
  }
  try {
    const path = url.pathname === '/' ? '/index.html' : decodeURIComponent(url.pathname);
    const file = resolve(root, '.' + path);
    const short = relative(root, file);
    if (short.startsWith('..') || isAbsolute(short) || !(await stat(file)).isFile()) {
      response.writeHead(404).end();
      return;
    }
    response.setHeader('Content-Type', types[extname(file)] || 'application/octet-stream');
    const stream = createReadStream(file);
    stream.on('error', () => response.destroy());
    stream.pipe(response);
  } catch {
    response.writeHead(404).end();
  }
}).listen(Number(uiPort), '127.0.0.1');
