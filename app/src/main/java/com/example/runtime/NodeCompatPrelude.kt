package com.example.runtime

/**
 * Node.js-compatible standard module prelude for QuickJS.
 * Bridges console, timers, sandboxed fs/path, Buffer, EventEmitter, http, ws, and express
 * to the native Kotlin DualHttpWebSocketServer and isolated project directory.
 */
object NodeCompatPrelude {

    fun buildPreludeScript(preferredPort: Int, entryServerFile: String): String = """
        (function(global) {
          'use strict';

          global.global = global;

          // Console
          global.console = {
            log: function() { __lan.log('INFO', Array.prototype.slice.call(arguments).map(String).join(' ')); },
            info: function() { __lan.log('INFO', Array.prototype.slice.call(arguments).map(String).join(' ')); },
            warn: function() { __lan.log('WARN', Array.prototype.slice.call(arguments).map(String).join(' ')); },
            error: function() { __lan.log('ERROR', Array.prototype.slice.call(arguments).map(String).join(' ')); }
          };

          // Timers managed by Kotlin host
          const __timers = new Map();
          let __nextTimerId = 1;

          global.setTimeout = function(fn, delay) {
            const id = __nextTimerId++;
            const args = Array.prototype.slice.call(arguments, 2);
            __timers.set(id, { fn: fn, args: args, repeat: false });
            __lan.scheduleTimer(id, Math.max(0, Number(delay) || 0), false);
            return id;
          };

          global.clearTimeout = function(id) {
            __timers.delete(id);
            __lan.cancelTimer(Number(id) || 0);
          };

          global.setInterval = function(fn, delay) {
            const id = __nextTimerId++;
            const args = Array.prototype.slice.call(arguments, 2);
            __timers.set(id, { fn: fn, args: args, repeat: true });
            __lan.scheduleTimer(id, Math.max(10, Number(delay) || 10), true);
            return id;
          };

          global.clearInterval = function(id) {
            __timers.delete(id);
            __lan.cancelTimer(Number(id) || 0);
          };

          global.__lanDispatchTimer = function(id) {
            const entry = __timers.get(id);
            if (!entry) return;
            if (!entry.repeat) __timers.delete(id);
            try {
              entry.fn.apply(null, entry.args);
            } catch (e) {
              console.error('Timer callback error: ' + (e && e.stack ? e.stack : e));
            }
          };

          // Process & globals
          global.__dirname = '.';
          global.__filename = ${org.json.JSONObject.quote(entryServerFile)};
          global.process = {
            env: { PORT: ${if (preferredPort > 0) "'$preferredPort'" else "''"}, NODE_ENV: 'production' },
            argv: ['node', global.__filename],
            platform: 'android',
            version: 'v18.0.0-lan-discovered',
            cwd: function() { return '.'; },
            nextTick: function(fn) {
              const args = Array.prototype.slice.call(arguments, 1);
              Promise.resolve().then(function() { fn.apply(null, args); });
            }
          };

          // Minimal Buffer
          class LanBuffer extends Uint8Array {
            static from(input, encoding) {
              if (typeof input === 'string') {
                if (encoding === 'base64') {
                  const bin = __lan.base64Decode(input);
                  const arr = new LanBuffer(bin.length);
                  for (let i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i) & 0xff;
                  return arr;
                }
                const utf8 = unescape(encodeURIComponent(input));
                const arr = new LanBuffer(utf8.length);
                for (let i = 0; i < utf8.length; i++) arr[i] = utf8.charCodeAt(i);
                return arr;
              }
              if (Array.isArray(input) || input instanceof Uint8Array) {
                return new LanBuffer(input);
              }
              return new LanBuffer(0);
            }
            static alloc(size, fill) {
              const arr = new LanBuffer(size);
              if (fill !== undefined) arr.fill(Number(fill) || 0);
              return arr;
            }
            static isBuffer(obj) {
              return obj instanceof LanBuffer || obj instanceof Uint8Array;
            }
            static concat(list) {
              let total = 0;
              for (const b of list) total += b.length;
              const out = new LanBuffer(total);
              let offset = 0;
              for (const b of list) { out.set(b, offset); offset += b.length; }
              return out;
            }
            toString(encoding) {
              if (encoding === 'hex') {
                return Array.from(this).map(b => b.toString(16).padStart(2, '0')).join('');
              }
              let str = '';
              for (let i = 0; i < this.length; i++) str += String.fromCharCode(this[i]);
              if (encoding === 'base64') {
                return __lan.base64EncodeBytes(Array.from(this));
              }
              try {
                return decodeURIComponent(escape(str));
              } catch (_) {
                return str;
              }
            }
          }
          global.Buffer = LanBuffer;

          // EventEmitter
          class EventEmitter {
            constructor() { this._events = new Map(); }
            on(event, fn) {
              if (!this._events.has(event)) this._events.set(event, []);
              this._events.get(event).push(fn);
              return this;
            }
            addListener(event, fn) { return this.on(event, fn); }
            once(event, fn) {
              const wrapper = (...args) => { this.off(event, wrapper); fn.apply(this, args); };
              return this.on(event, wrapper);
            }
            off(event, fn) {
              const list = this._events.get(event);
              if (list) this._events.set(event, list.filter(f => f !== fn));
              return this;
            }
            removeListener(event, fn) { return this.off(event, fn); }
            removeAllListeners(event) {
              if (event) this._events.delete(event);
              else this._events.clear();
              return this;
            }
            emit(event, ...args) {
              const list = this._events.get(event);
              if (!list || list.length === 0) return false;
              for (const fn of list.slice()) fn.apply(this, args);
              return true;
            }
          }

          // path module
          const pathMod = {
            sep: '/',
            join: function() {
              const parts = Array.prototype.slice.call(arguments).filter(Boolean).join('/').split('/');
              const stack = [];
              for (const p of parts) {
                if (p === '' || p === '.') continue;
                if (p === '..') { if (stack.length > 0) stack.pop(); }
                else stack.push(p);
              }
              return stack.length === 0 ? '.' : stack.join('/');
            },
            resolve: function() { return pathMod.join.apply(null, arguments); },
            normalize: function(p) { return pathMod.join(p); },
            dirname: function(p) {
              const idx = String(p).lastIndexOf('/');
              return idx <= 0 ? '.' : String(p).slice(0, idx);
            },
            basename: function(p, ext) {
              const base = String(p).split('/').pop() || '';
              return (ext && base.endsWith(ext)) ? base.slice(0, -ext.length) : base;
            },
            extname: function(p) {
              const base = pathMod.basename(p);
              const idx = base.lastIndexOf('.');
              return idx <= 0 ? '' : base.slice(idx);
            }
          };

          // Sandboxed fs module
          const fsMod = {
            existsSync: function(p) { return __lan.fsExists(String(p)); },
            readFileSync: function(p, enc) {
              const content = __lan.fsReadText(String(p));
              if (content === null || content === undefined) {
                throw new Error('ENOENT: no such file in project sandbox: ' + p);
              }
              if (enc === 'utf8' || enc === 'utf-8' || (enc && enc.encoding)) return content;
              return LanBuffer.from(content);
            },
            readFile: function(p, encOrCb, maybeCb) {
              const cb = typeof encOrCb === 'function' ? encOrCb : maybeCb;
              const enc = typeof encOrCb === 'string' ? encOrCb : 'utf8';
              Promise.resolve().then(function() {
                try {
                  const data = fsMod.readFileSync(p, enc);
                  if (cb) cb(null, data);
                } catch (e) {
                  if (cb) cb(e);
                }
              });
            },
            writeFileSync: function(p, data) {
              const ok = __lan.fsWriteText(String(p), String(data));
              if (!ok) throw new Error('EACCES: cannot write outside project directory: ' + p);
            },
            writeFile: function(p, data, cb) {
              Promise.resolve().then(function() {
                try { fsMod.writeFileSync(p, data); if (cb) cb(null); }
                catch (e) { if (cb) cb(e); }
              });
            },
            readdirSync: function(p) {
              return JSON.parse(__lan.fsListDir(String(p || '.')));
            },
            statSync: function(p) {
              const exists = fsMod.existsSync(p);
              if (!exists) throw new Error('ENOENT: ' + p);
              const isDir = __lan.fsIsDir(String(p));
              return { isFile: () => !isDir, isDirectory: () => isDir, size: __lan.fsSize(String(p)) };
            }
          };

          // querystring & url
          const qsMod = {
            parse: function(str) {
              const out = {};
              String(str || '').replace(/^\?/, '').split('&').forEach(pair => {
                if (!pair) return;
                const eq = pair.indexOf('=');
                const k = decodeURIComponent(eq >= 0 ? pair.slice(0, eq) : pair);
                const v = decodeURIComponent(eq >= 0 ? pair.slice(eq + 1) : '');
                out[k] = v;
              });
              return out;
            },
            stringify: function(obj) {
              return Object.keys(obj || {}).map(k => encodeURIComponent(k) + '=' + encodeURIComponent(obj[k])).join('&');
            }
          };

          const urlMod = {
            parse: function(u) {
              const s = String(u || '/');
              const qIdx = s.indexOf('?');
              const pathname = qIdx >= 0 ? s.slice(0, qIdx) : s;
              const search = qIdx >= 0 ? s.slice(qIdx) : '';
              return { pathname: pathname, path: s, search: search, query: qsMod.parse(search) };
            }
          };

          // http & ws server registry
          const __httpServers = new Map();
          const __wsServers = new Map();
          const __wsSockets = new Map();
          const __httpPendingHandlers = new Map();

          class IncomingMessage extends EventEmitter {
            constructor(method, url, headers, body) {
              super();
              this.method = method;
              this.url = url;
              this.headers = headers || {};
              this._body = body || '';
            }
          }

          class ServerResponse extends EventEmitter {
            constructor(serverId, reqId) {
              super();
              this._serverId = serverId;
              this._reqId = reqId;
              this.statusCode = 200;
              this._headers = { 'Content-Type': 'text/plain; charset=utf-8' };
              this._chunks = [];
              this._ended = false;
            }
            setHeader(k, v) { this._headers[String(k)] = String(v); }
            getHeader(k) { return this._headers[String(k)]; }
            writeHead(status, headers) {
              this.statusCode = Number(status) || 200;
              if (headers && typeof headers === 'object') {
                for (const k of Object.keys(headers)) this._headers[k] = String(headers[k]);
              }
              return this;
            }
            write(chunk) {
              if (chunk !== undefined && chunk !== null) this._chunks.push(String(chunk));
              return true;
            }
            end(chunk) {
              if (this._ended) return;
              this._ended = true;
              if (chunk !== undefined && chunk !== null) this._chunks.push(String(chunk));
              const body = this._chunks.join('');
              __lan.completeHttp(this._serverId, this._reqId, this.statusCode, JSON.stringify(this._headers), body);
              this.emit('finish');
            }
          }

          class HttpServer extends EventEmitter {
            constructor(handler) {
              super();
              this._serverId = __lan.createServer();
              this._port = 0;
              this._host = '0.0.0.0';
              this._listening = false;
              __httpServers.set(this._serverId, this);
              if (typeof handler === 'function') this.on('request', handler);
            }
            listen(portOrOpts, hostOrCb, maybeCb) {
              let port = 0;
              let host = '0.0.0.0';
              let cb = null;
              if (typeof portOrOpts === 'object' && portOrOpts !== null) {
                port = Number(portOrOpts.port) || 0;
                host = portOrOpts.host || '0.0.0.0';
                cb = typeof hostOrCb === 'function' ? hostOrCb : null;
              } else if (typeof portOrOpts === 'function') {
                cb = portOrOpts;
              } else {
                port = Number(portOrOpts) || 0;
                if (typeof hostOrCb === 'function') cb = hostOrCb;
                else {
                  if (typeof hostOrCb === 'string') host = hostOrCb;
                  if (typeof maybeCb === 'function') cb = maybeCb;
                }
              }
              const actualPort = __lan.listenServer(this._serverId, port, host);
              this._port = actualPort;
              this._host = host;
              this._listening = true;
              if (cb) this.once('listening', cb);
              Promise.resolve().then(() => this.emit('listening'));
              return this;
            }
            address() {
              if (!this._listening) return null;
              return { address: this._host, family: 'IPv4', port: this._port };
            }
            close(cb) {
              this._listening = false;
              __lan.stopServer(this._serverId);
              if (cb) cb();
              this.emit('close');
            }
          }

          class LanWebSocket extends EventEmitter {
            constructor(serverId, wsId) {
              super();
              this._serverId = serverId;
              this._wsId = wsId;
              this.readyState = 1; // OPEN
            }
            send(data) {
              if (this.readyState !== 1) return;
              const text = (data instanceof LanBuffer || data instanceof Uint8Array)
                ? data.toString()
                : String(data);
              __lan.sendWs(this._serverId, this._wsId, text);
            }
            close() {
              if (this.readyState === 3) return;
              this.readyState = 3;
              __lan.closeWs(this._serverId, this._wsId);
            }
          }

          class LanWebSocketServer extends EventEmitter {
            constructor(options) {
              super();
              this.clients = new Set();
              const opts = options || {};
              if (opts.server && opts.server._serverId) {
                this._serverId = opts.server._serverId;
                this._ownsServer = false;
              } else {
                this._serverId = __lan.createServer();
                this._ownsServer = true;
                const p = Number(opts.port) || 0;
                const h = opts.host || '0.0.0.0';
                const actualPort = __lan.listenServer(this._serverId, p, h);
                this._port = actualPort;
                Promise.resolve().then(() => this.emit('listening'));
              }
              __wsServers.set(this._serverId, this);
            }
            address() {
              const httpSrv = __httpServers.get(this._serverId);
              if (httpSrv) return httpSrv.address();
              return { address: '0.0.0.0', family: 'IPv4', port: this._port || 0 };
            }
            close(cb) {
              for (const c of this.clients) c.close();
              if (this._ownsServer) __lan.stopServer(this._serverId);
              if (cb) cb();
              this.emit('close');
            }
          }
          LanWebSocket.Server = LanWebSocketServer;
          LanWebSocket.WebSocketServer = LanWebSocketServer;
          LanWebSocket.CONNECTING = 0;
          LanWebSocket.OPEN = 1;
          LanWebSocket.CLOSING = 2;
          LanWebSocket.CLOSED = 3;

          // Native -> JS dispatch hooks
          global.__lanOnHttpRequest = function(serverId, reqId, method, url, headersJson, body) {
            const srv = __httpServers.get(serverId);
            if (!srv) return;
            const req = new IncomingMessage(method, url, JSON.parse(headersJson || '{}'), body);
            const res = new ServerResponse(serverId, reqId);
            try {
              const handled = srv.emit('request', req, res);
              if (!handled && !res._ended) {
                res.writeHead(404, { 'Content-Type': 'text/plain' });
                res.end('Not Found');
              }
            } catch (e) {
              console.error('HTTP handler error: ' + (e && e.stack ? e.stack : e));
              if (!res._ended) {
                res.writeHead(500, { 'Content-Type': 'text/plain' });
                res.end('Internal Server Error');
              }
            }
          };

          global.__lanOnWsConnect = function(serverId, wsId, url, headersJson) {
            const wss = __wsServers.get(serverId);
            if (!wss) return;
            const ws = new LanWebSocket(serverId, wsId);
            wss.clients.add(ws);
            __wsSockets.set(wsId, { wss: wss, ws: ws });
            const req = new IncomingMessage('GET', url, JSON.parse(headersJson || '{}'), '');
            try {
              wss.emit('connection', ws, req);
            } catch (e) {
              console.error('WebSocket connection handler error: ' + (e && e.stack ? e.stack : e));
            }
          };

          global.__lanOnWsMessage = function(wsId, text) {
            const entry = __wsSockets.get(wsId);
            if (!entry) return;
            try {
              entry.ws.emit('message', text);
            } catch (e) {
              console.error('WebSocket message handler error: ' + (e && e.stack ? e.stack : e));
            }
          };

          global.__lanOnWsClose = function(wsId) {
            const entry = __wsSockets.get(wsId);
            if (!entry) return;
            entry.ws.readyState = 3;
            entry.wss.clients.delete(entry.ws);
            __wsSockets.delete(wsId);
            try {
              entry.ws.emit('close');
            } catch (e) {
              console.error('WebSocket close handler error: ' + (e && e.stack ? e.stack : e));
            }
          };

          // Lightweight Express-compatible router
          function createExpressApp() {
            const routes = [];
            const app = function(req, res) {
              let idx = 0;
              const parsed = urlMod.parse(req.url);
              req.path = parsed.pathname;
              req.query = parsed.query;
              if (!req.body && req._body) {
                try { req.body = JSON.parse(req._body); } catch (_) { req.body = req._body; }
              }
              res.status = function(code) { res.statusCode = code; return res; };
              res.set = function(k, v) { res.setHeader(k, v); return res; };
              res.json = function(obj) {
                res.setHeader('Content-Type', 'application/json; charset=utf-8');
                res.end(JSON.stringify(obj));
              };
              res.send = function(val) {
                if (typeof val === 'object' && val !== null) return res.json(val);
                if (!res.getHeader('Content-Type')) res.setHeader('Content-Type', 'text/html; charset=utf-8');
                res.end(String(val));
              };
              res.sendFile = function(filePath) {
                try {
                  const content = fsMod.readFileSync(filePath, 'utf8');
                  res.setHeader('Content-Type', __lan.mimeType(filePath));
                  res.end(content);
                } catch (e) {
                  res.status(404).send('File not found');
                }
              };
              function next() {
                while (idx < routes.length) {
                  const r = routes[idx++];
                  if ((r.method === 'USE' || r.method === req.method) &&
                      (r.path === '*' || req.path === r.path || (r.method === 'USE' && req.path.startsWith(r.path)))) {
                    return r.fn(req, res, next);
                  }
                }
                if (!res._ended) res.status(404).send('Not Found');
              }
              next();
            };
            app.use = function(pathOrFn, maybeFn) {
              if (typeof pathOrFn === 'function') routes.push({ method: 'USE', path: '/', fn: pathOrFn });
              else routes.push({ method: 'USE', path: pathOrFn, fn: maybeFn });
            };
            app.get = function(p, fn) { routes.push({ method: 'GET', path: p, fn: fn }); };
            app.post = function(p, fn) { routes.push({ method: 'POST', path: p, fn: fn }); };
            app.put = function(p, fn) { routes.push({ method: 'PUT', path: p, fn: fn }); };
            app.delete = function(p, fn) { routes.push({ method: 'DELETE', path: p, fn: fn }); };
            app.listen = function(port, host, cb) {
              const srv = new HttpServer(app);
              return srv.listen(port, host, cb);
            };
            return app;
          }
          createExpressApp.static = function(rootDir) {
            return function(req, res, next) {
              let rel = (req.path === '/' || !req.path) ? 'index.html' : req.path.replace(/^\/+/, '');
              const joined = pathMod.join(rootDir || '.', rel);
              if (fsMod.existsSync(joined)) {
                const stats = fsMod.statSync(joined);
                if (stats.isFile()) {
                  res.setHeader('Content-Type', __lan.mimeType(joined));
                  res.end(fsMod.readFileSync(joined, 'utf8'));
                  return;
                }
              }
              next();
            };
          };
          createExpressApp.json = function() {
            return function(req, res, next) {
              if (req._body && typeof req.body !== 'object') {
                try { req.body = JSON.parse(req._body); } catch (_) {}
              }
              next();
            };
          };

          const cryptoMod = {
            randomUUID: function() { return __lan.randomUuid(); },
            randomBytes: function(n) {
              const arr = LanBuffer.alloc(n);
              for (let i = 0; i < n; i++) arr[i] = Math.floor(Math.random() * 256);
              return arr;
            }
          };

          const utilMod = {
            format: function() { return Array.prototype.slice.call(arguments).map(String).join(' '); }
          };

          const builtins = {
            'http': { createServer: (h) => new HttpServer(h), Server: HttpServer },
            'node:http': { createServer: (h) => new HttpServer(h), Server: HttpServer },
            'ws': LanWebSocket,
            'express': createExpressApp,
            'fs': fsMod,
            'node:fs': fsMod,
            'path': pathMod,
            'node:path': pathMod,
            'url': urlMod,
            'node:url': urlMod,
            'events': { EventEmitter: EventEmitter },
            'node:events': { EventEmitter: EventEmitter },
            'querystring': qsMod,
            'node:querystring': qsMod,
            'buffer': { Buffer: LanBuffer },
            'node:buffer': { Buffer: LanBuffer },
            'crypto': cryptoMod,
            'node:crypto': cryptoMod,
            'util': utilMod,
            'node:util': utilMod
          };

          const moduleCache = {};
          global.require = function(modId) {
            if (builtins[modId]) return builtins[modId];
            if (moduleCache[modId]) return moduleCache[modId].exports;

            const resolved = __lan.resolveModule(String(modId));
            if (!resolved) {
              throw new Error("Cannot find module '" + modId + "'. Not a built-in LAN Discovered module and not found in project directory.");
            }
            if (resolved.endsWith('.json')) {
              const parsed = JSON.parse(__lan.fsReadText(resolved));
              moduleCache[modId] = { exports: parsed };
              return parsed;
            }
            const code = __lan.fsReadText(resolved);
            const mod = { exports: {} };
            moduleCache[modId] = mod;
            const fn = new Function('require', 'module', 'exports', '__filename', '__dirname', code);
            fn(global.require, mod, mod.exports, resolved, pathMod.dirname(resolved));
            return mod.exports;
          };
          global.require.cache = moduleCache;
        })(globalThis);
    """.trimIndent()
}
