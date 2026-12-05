package com.example.project

import java.io.File

object SampleGameSeeder {

    const val SAMPLE_PROJECT_ID = "neon_pong_lan"
    const val SAMPLE_PROJECT_NAME = "Neon Pong LAN"

    fun seedIfNeeded(projectsRoot: File, repository: ProjectRepository) {
        val sampleDir = File(projectsRoot, SAMPLE_PROJECT_ID)
        val manifestFile = File(sampleDir, ProjectRepository.MANIFEST_FILENAME)
        if (sampleDir.exists() && manifestFile.exists()) return

        sampleDir.mkdirs()
        File(sampleDir, "package.json").writeText(SAMPLE_PACKAGE_JSON.trimIndent(), Charsets.UTF_8)
        File(sampleDir, "server.js").writeText(SAMPLE_SERVER_JS.trimIndent(), Charsets.UTF_8)
        File(sampleDir, "index.html").writeText(SAMPLE_INDEX_HTML.trimIndent(), Charsets.UTF_8)

        val serverHash = ProjectValidator.computeFileSha256(File(sampleDir, "server.js"))
        val now = System.currentTimeMillis()
        val manifest = ProjectManifest(
            id = SAMPLE_PROJECT_ID,
            name = SAMPLE_PROJECT_NAME,
            entryHtml = "index.html",
            serverJs = "server.js",
            hasPackageJson = true,
            protocol = "ws",
            preferredPort = 0,
            description = "Bundled 2-player real-time LAN Pong example using HTTP + WebSocket and AndroidLAN bridge.",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            trustedCodeHash = serverHash,
            isBundledExample = true
        )
        repository.writeManifest(sampleDir, manifest)
    }

    private val SAMPLE_PACKAGE_JSON = """
        {
          "name": "neon-pong-lan",
          "version": "1.0.0",
          "description": "Real-time 2-player LAN Pong demo for LAN Discovered",
          "main": "server.js",
          "dependencies": {
            "ws": "^8.18.0"
          }
        }
    """

    private val SAMPLE_SERVER_JS = """
        const http = require('http');
        const fs = require('fs');
        const path = require('path');
        const WebSocket = require('ws');

        const server = http.createServer((req, res) => {
          if (req.url === '/health') {
            res.writeHead(200, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({ status: 'ok', game: 'Neon Pong LAN' }));
            return;
          }
          const htmlPath = path.join(__dirname, 'index.html');
          if (fs.existsSync(htmlPath)) {
            const html = fs.readFileSync(htmlPath, 'utf8');
            res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
            res.end(html);
          } else {
            res.writeHead(404, { 'Content-Type': 'text/plain' });
            res.end('index.html not found');
          }
        });

        const wss = new WebSocket.Server({ server });

        const state = {
          paddles: { 1: 0.5, 2: 0.5 },
          ball: { x: 0.5, y: 0.5, vx: 0.011, vy: 0.008 },
          scores: { 1: 0, 2: 0 },
          players: 0
        };

        const clients = new Map();

        function assignSlot() {
          const used = new Set(clients.values());
          if (!used.has(1)) return 1;
          if (!used.has(2)) return 2;
          return 0; // spectator
        }

        function resetBall(dir) {
          state.ball.x = 0.5;
          state.ball.y = 0.5;
          state.ball.vx = 0.011 * dir;
          state.ball.vy = (Math.random() > 0.5 ? 1 : -1) * 0.008;
        }

        wss.on('connection', (ws) => {
          const slot = assignSlot();
          clients.set(ws, slot);
          state.players = Array.from(clients.values()).filter(s => s > 0).length;
          console.log('Player connected -> slot ' + slot + ' (active players: ' + state.players + ')');

          ws.send(JSON.stringify({ type: 'welcome', slot: slot, players: state.players }));

          ws.on('message', (raw) => {
            try {
              const msg = JSON.parse(String(raw));
              if (msg.type === 'ping') {
                ws.send(JSON.stringify({ type: 'pong', ts: msg.ts }));
              } else if (msg.type === 'paddle' && (slot === 1 || slot === 2)) {
                const clamped = Math.max(0.1, Math.min(0.9, Number(msg.y) || 0.5));
                state.paddles[slot] = clamped;
              } else if (msg.type === 'reset' && (slot === 1 || slot === 2)) {
                state.scores[1] = 0;
                state.scores[2] = 0;
                resetBall(1);
              }
            } catch (e) {
              console.warn('Invalid client packet: ' + e.message);
            }
          });

          ws.on('close', () => {
            clients.delete(ws);
            state.players = Array.from(clients.values()).filter(s => s > 0).length;
            console.log('Client disconnected (active players: ' + state.players + ')');
          });
        });

        setInterval(() => {
          if (clients.size === 0) return;

          if (state.players >= 1) {
            state.ball.x += state.ball.vx;
            state.ball.y += state.ball.vy;

            if (state.ball.y <= 0.04 || state.ball.y >= 0.96) {
              state.ball.vy *= -1;
            }
            // Left paddle (slot 1)
            if (state.ball.x <= 0.06 && state.ball.vx < 0) {
              if (Math.abs(state.ball.y - state.paddles[1]) < 0.14) {
                state.ball.vx = Math.abs(state.ball.vx) * 1.03;
              } else if (state.ball.x <= 0.01) {
                state.scores[2] += 1;
                resetBall(1);
              }
            }
            // Right paddle (slot 2)
            if (state.ball.x >= 0.94 && state.ball.vx > 0) {
              if (Math.abs(state.ball.y - state.paddles[2]) < 0.14) {
                state.ball.vx = -Math.abs(state.ball.vx) * 1.03;
              } else if (state.ball.x >= 0.99) {
                state.scores[1] += 1;
                resetBall(-1);
              }
            }
          }

          const payload = JSON.stringify({
            type: 'state',
            paddles: state.paddles,
            ball: state.ball,
            scores: state.scores,
            players: state.players
          });

          wss.clients.forEach((client) => {
            if (client.readyState === WebSocket.OPEN) {
              client.send(payload);
            }
          });
        }, 33);

        const listenPort = Number(process.env.PORT || 0);
        server.listen(listenPort, '0.0.0.0', () => {
          const addr = server.address();
          console.log('Neon Pong LAN server listening on 0.0.0.0:' + addr.port);
        });
    """

    private val SAMPLE_INDEX_HTML = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <title>Neon Pong LAN</title>
          <style>
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body {
              background: #070d19;
              color: #f1f5f9;
              font-family: system-ui, -apple-system, sans-serif;
              display: flex;
              flex-direction: column;
              height: 100vh;
              overflow: hidden;
              touch-action: none;
            }
            header {
              display: flex;
              justify-content: space-between;
              align-items: center;
              padding: 10px 14px;
              background: #0f172a;
              border-bottom: 1px solid #1e293b;
              font-size: 13px;
            }
            .badge {
              padding: 4px 10px;
              border-radius: 999px;
              font-weight: 600;
              font-size: 12px;
              background: #17223b;
              color: #00e5ff;
            }
            .score {
              font-size: 20px;
              font-weight: 800;
              letter-spacing: 2px;
            }
            main {
              flex: 1;
              position: relative;
              display: flex;
              align-items: center;
              justify-content: center;
              padding: 10px;
            }
            canvas {
              width: 100%;
              height: 100%;
              max-width: 820px;
              max-height: 480px;
              background: radial-gradient(circle at center, #0e1a33 0%, #060b16 100%);
              border: 2px solid #1e3a5f;
              border-radius: 14px;
              box-shadow: 0 0 32px rgba(0, 229, 255, 0.14);
            }
            footer {
              padding: 8px 14px;
              background: #0f172a;
              border-top: 1px solid #1e293b;
              display: flex;
              justify-content: space-between;
              align-items: center;
              font-size: 12px;
              color: #94a3b8;
            }
            button {
              background: #00e5ff;
              color: #070d19;
              border: none;
              border-radius: 8px;
              padding: 6px 12px;
              font-weight: 700;
              cursor: pointer;
            }
          </style>
        </head>
        <body>
          <header>
            <span class="badge" id="roleBadge">Connecting...</span>
            <div class="score"><span id="s1">0</span> : <span id="s2">0</span></div>
            <span class="badge" id="pingBadge">-- ms</span>
          </header>
          <main>
            <canvas id="arena" width="800" height="460"></canvas>
          </main>
          <footer>
            <span id="statusText">Reading AndroidLAN bridge...</span>
            <button id="resetBtn">Reset Score</button>
          </footer>

          <script>
            const canvas = document.getElementById('arena');
            const ctx = canvas.getContext('2d');
            const roleBadge = document.getElementById('roleBadge');
            const pingBadge = document.getElementById('pingBadge');
            const statusText = document.getElementById('statusText');
            const s1El = document.getElementById('s1');
            const s2El = document.getElementById('s2');

            let mySlot = 0;
            let state = {
              paddles: { 1: 0.5, 2: 0.5 },
              ball: { x: 0.5, y: 0.5 },
              scores: { 1: 0, 2: 0 },
              players: 0
            };

            function resolveWsUrl() {
              if (window.AndroidLAN && typeof window.AndroidLAN.getConnectionInfo === 'function') {
                const info = JSON.parse(window.AndroidLAN.getConnectionInfo());
                statusText.textContent = (info.isHost ? 'Hosting' : 'Joined') + ' -> ' + info.host + ':' + info.port;
                return info.wsUrl || ('ws://' + info.host + ':' + info.port);
              }
              statusText.textContent = 'Browser fallback: ' + window.location.host;
              return 'ws://' + window.location.host;
            }

            const ws = new WebSocket(resolveWsUrl());

            ws.onopen = () => {
              setInterval(() => {
                if (ws.readyState === WebSocket.OPEN) {
                  ws.send(JSON.stringify({ type: 'ping', ts: Date.now() }));
                }
              }, 2000);
            };

            ws.onmessage = (event) => {
              const msg = JSON.parse(event.data);
              if (msg.type === 'welcome') {
                mySlot = msg.slot;
                roleBadge.textContent = mySlot === 1 ? 'P1 (Cyan)' : mySlot === 2 ? 'P2 (Mint)' : 'Spectator';
                roleBadge.style.color = mySlot === 2 ? '#10b981' : '#00e5ff';
              } else if (msg.type === 'pong') {
                pingBadge.textContent = (Date.now() - msg.ts) + ' ms';
              } else if (msg.type === 'state') {
                state = msg;
                s1El.textContent = state.scores[1];
                s2El.textContent = state.scores[2];
                statusText.textContent = 'Live LAN Match • ' + state.players + ' player(s) online';
              }
            };

            ws.onerror = () => {
              roleBadge.textContent = 'Error';
              statusText.textContent = 'WebSocket connection error';
            };

            ws.onclose = () => {
              roleBadge.textContent = 'Disconnected';
              statusText.textContent = 'Disconnected from host server';
            };

            function sendPaddle(clientY) {
              if (ws.readyState !== WebSocket.OPEN || (mySlot !== 1 && mySlot !== 2)) return;
              const rect = canvas.getBoundingClientRect();
              const normY = (clientY - rect.top) / rect.height;
              ws.send(JSON.stringify({ type: 'paddle', y: normY }));
            }

            canvas.addEventListener('pointerdown', (e) => sendPaddle(e.clientY));
            canvas.addEventListener('pointermove', (e) => {
              if (e.buttons > 0 || e.pointerType === 'touch') sendPaddle(e.clientY);
            });
            document.getElementById('resetBtn').addEventListener('click', () => {
              if (ws.readyState === WebSocket.OPEN) {
                ws.send(JSON.stringify({ type: 'reset' }));
              }
            });

            function draw() {
              const w = canvas.width;
              const h = canvas.height;
              ctx.clearRect(0, 0, w, h);

              // Center dashed line
              ctx.strokeStyle = 'rgba(148, 163, 184, 0.25)';
              ctx.setLineDash([10, 10]);
              ctx.lineWidth = 3;
              ctx.beginPath();
              ctx.moveTo(w / 2, 16);
              ctx.lineTo(w / 2, h - 16);
              ctx.stroke();
              ctx.setLineDash([]);

              // Paddles
              const padH = h * 0.22;
              const padW = 14;
              ctx.fillStyle = '#00e5ff';
              ctx.fillRect(24, state.paddles[1] * h - padH / 2, padW, padH);

              ctx.fillStyle = '#10b981';
              ctx.fillRect(w - 24 - padW, state.paddles[2] * h - padH / 2, padW, padH);

              // Ball
              ctx.fillStyle = '#f8fafc';
              ctx.beginPath();
              ctx.arc(state.ball.x * w, state.ball.y * h, 10, 0, Math.PI * 2);
              ctx.fill();

              requestAnimationFrame(draw);
            }
            requestAnimationFrame(draw);
          </script>
        </body>
        </html>
    """
}
