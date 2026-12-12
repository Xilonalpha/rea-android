import http from 'node:http';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const appRoot = dirname(fileURLToPath(import.meta.url));
process.chdir(appRoot);
process.env.HOME ||= appRoot;
process.env.TMPDIR ||= join(appRoot, 'tmp');
process.env.XDG_CACHE_HOME ||= join(appRoot, '.cache');

const { createCli } = await import('./dist/cli-runtime/cli.js');

const HOST = '127.0.0.1';
const PORT = Number(process.env.REA_ANDROID_PORT || 43821);
const MAX_BODY = 1024 * 1024;
const MAX_OUTPUT = 2 * 1024 * 1024;
let busy = false;

function send(res, status, body) {
  const data = Buffer.from(JSON.stringify(body));
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': data.length,
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
  });
  res.end(data);
}

function readJson(req) {
  return new Promise((resolve, reject) => {
    let raw = '';
    req.setEncoding('utf8');
    req.on('data', (chunk) => {
      raw += chunk;
      if (Buffer.byteLength(raw) > MAX_BODY) {
        reject(new Error('Cererea depășește limita de 1 MB.'));
        req.destroy();
      }
    });
    req.on('end', () => {
      try { resolve(JSON.parse(raw || '{}')); }
      catch { reject(new Error('Corpul cererii nu este JSON valid.')); }
    });
    req.on('error', reject);
  });
}

const server = http.createServer(async (req, res) => {
  if (req.method === 'GET' && req.url === '/health') {
    return send(res, 200, { ok: true, engine: 'REA', runtime: process.version, platform: process.platform, mobile: process.versions.mobile || null });
  }
  if (req.method !== 'POST' || req.url !== '/run') return send(res, 404, { ok: false, error: 'Not found' });
  if (busy) return send(res, 409, { ok: false, error: 'Motorul procesează deja o comandă. Așteaptă finalizarea.' });
  let body;
  try { body = await readJson(req); }
  catch (error) { return send(res, 400, { ok: false, error: error.message }); }
  if (!Array.isArray(body.args) || body.args.length === 0 || body.args.length > 80 || !body.args.every((arg) => typeof arg === 'string' && arg.length <= 8192)) {
    return send(res, 400, { ok: false, error: 'Trimite args ca listă nevidă de șiruri de caractere.' });
  }
  busy = true;
  let output = '';
  let exitCode = 0;
  try {
    await createCli(process.env).serve(body.args, {
      stdout: (chunk) => {
        if (output.length < MAX_OUTPUT) output += String(chunk).slice(0, MAX_OUTPUT - output.length);
      },
      exit: (code) => { exitCode = Number.isInteger(code) ? code : 0; },
    });
    send(res, 200, { ok: exitCode === 0, exitCode, output, truncated: output.length >= MAX_OUTPUT });
  } catch (error) {
    send(res, 500, { ok: false, exitCode: 1, output, error: error?.stack || String(error) });
  } finally {
    busy = false;
  }
});

server.on('clientError', (_error, socket) => socket.end('HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n'));
server.listen(PORT, HOST, () => console.log(`REA Android engine bridge listening on ${HOST}:${PORT}; Node ${process.version}`));
