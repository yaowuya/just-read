import http from 'node:http';
import { watch } from 'node:fs';
import { readFile } from 'node:fs/promises';
import { resolve, join, relative, isAbsolute, sep, extname } from 'node:path';
import { build, projectRoot } from './build.mjs';

const args = process.argv.slice(2);
if (args.includes('--help')) {
  console.log('Usage: npm run dev -- [--port 5173]');
  process.exit(0);
}
const portIndex = args.indexOf('--port');
const port = portIndex < 0 ? 5173 : Number(args[portIndex + 1]);
if (!Number.isInteger(port) || port < 1 || port > 65535) {
  console.error('Choose a port between 1 and 65535.');
  process.exit(1);
}
await build();
const dist = join(projectRoot, 'dist');
const mime = { '.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg' };

const server = http.createServer(async (request, response) => {
  const reply = (status, message) => { response.writeHead(status, { 'Content-Type': 'text/plain; charset=utf-8' }); response.end(message); };
  if (!['GET', 'HEAD'].includes(request.method)) { reply(405, 'Method not allowed'); return; }
  let pathname;
  try { pathname = decodeURIComponent(new URL(request.url, 'http://127.0.0.1').pathname); }
  catch { reply(400, 'Invalid path'); return; }
  if (pathname.includes('\0') || pathname.includes('\\')) { reply(400, 'Invalid path'); return; }
  const file = resolve(dist, '.' + (pathname.endsWith('/') ? pathname + 'index.html' : pathname));
  const rel = relative(dist, file);
  if (rel === '..' || rel.startsWith('..' + sep) || isAbsolute(rel)) { reply(403, 'Outside preview directory'); return; }
  try {
    const content = await readFile(file);
    response.writeHead(200, { 'Content-Type': mime[extname(file).toLowerCase()] || 'application/octet-stream', 'Content-Length': content.length, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' });
    response.end(request.method === 'HEAD' ? undefined : content);
  } catch (error) {
    reply(error.code === 'ENOENT' || error.code === 'EISDIR' ? 404 : 500, 'File unavailable');
  }
});

let timer;
let building = false;
let queued = false;
const watchers = [];
async function rebuild() {
  if (building) { queued = true; return; }
  building = true;
  do {
    queued = false;
    try { await build(); console.log('Rebuilt. Refresh the browser to see changes.'); }
    catch (error) { console.error(`Build failed; previous preview retained: ${error.message}`); }
  } while (queued);
  building = false;
}
const schedule = () => { clearTimeout(timer); timer = setTimeout(rebuild, 160); };
server.on('error', error => {
  console.error(error.code === 'EADDRINUSE' ? `Port ${port} is busy. Try: npm run dev -- --port 5174` : error.message);
  watchers.forEach(w => w.close());
  process.exitCode = 1;
});
server.listen(port, '127.0.0.1', () => {
  console.log(`Preview: http://127.0.0.1:${port}`);
  console.log('Watching src/ and template.html. Press Ctrl+C to stop.');
  for (const path of [join(projectRoot, 'src'), join(projectRoot, 'template.html')]) {
    try { const watcher = watch(path, schedule); watcher.on('error', error => console.warn(`Watch stopped: ${error.message}. Run npm run build manually.`)); watchers.push(watcher); }
    catch (error) { console.warn(`Watch unavailable: ${error.message}. Run npm run build manually.`); }
  }
});
function stop() { clearTimeout(timer); watchers.forEach(w => w.close()); server.close(); }
process.on('SIGINT', stop);
process.on('SIGTERM', stop);
