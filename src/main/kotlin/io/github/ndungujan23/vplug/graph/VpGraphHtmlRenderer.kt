package io.github.ndungujan23.vplug.graph

import io.github.ndungujan23.vplug.cli.VpJsonParser
import io.github.ndungujan23.vplug.models.VpTaskGraph
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

object VpGraphHtmlRenderer {

    @Serializable
    private data class JsGraphPayload(
        val workspaceRoot: String,
        val focusPackage: String?,
        val isDark: Boolean,
        val packages: List<JsPkgNode>,
        val packageEdges: List<JsEdge>,
        val tasks: List<JsTaskNode>,
        val taskEdges: List<JsEdge>,
    )

    @Serializable
    private data class JsPkgNode(
        val id: String,
        val label: String,
        val path: String,
        val taskSpecifiers: List<String>,
    )

    @Serializable
    private data class JsTaskNode(
        val id: String,
        val label: String,
        val packagePath: String,
        val command: String,
    )

    @Serializable
    private data class JsEdge(
        val from: String,
        val to: String,
        val kind: String,
    )

    fun renderHtml(
        graph: VpTaskGraph,
        focusPackage: String?,
        isDark: Boolean,
        bridgeJsInjection: String,
    ): String {
        val pkgNodes = graph.packages.keys.sorted().map { path ->
            JsPkgNode(
                id = path,
                label = graph.packageDisplayName(path),
                path = path,
                taskSpecifiers = graph.tasksForPackage(path).map { it.second.specifier },
            )
        }

        val pkgEdges = mutableListOf<JsEdge>()
        for ((path, pkg) in graph.packages) {
            for (dep in pkg.dependencies) if (graph.packages.containsKey(dep)) pkgEdges.add(JsEdge(path, dep, "dep"))
            for (dep in pkg.devDependencies) if (graph.packages.containsKey(dep)) pkgEdges.add(JsEdge(path, dep, "devDep"))
            for (dep in pkg.peerDependencies) if (graph.packages.containsKey(dep)) pkgEdges.add(JsEdge(path, dep, "peerDep"))
        }

        val taskNodes = graph.tasks.entries.sortedBy { it.key }.map { (_, task) ->
            JsTaskNode(
                id = task.specifier,
                label = task.specifier,
                packagePath = task.packagePath,
                command = task.commandDisplay,
            )
        }

        val rawIdToSpec = graph.tasks.mapValues { it.value.specifier }
        val taskEdges = mutableListOf<JsEdge>()
        for ((_, task) in graph.tasks) {
            val fromSpec = task.specifier
            for (depId in task.dependsOn) {
                val toSpec = rawIdToSpec[depId] ?: depId
                taskEdges.add(JsEdge(fromSpec, toSpec, "dependsOn"))
            }
        }

        val payloadJson = VpJsonParser.json.encodeToString(
            JsGraphPayload(
                workspaceRoot = graph.workspaceRoot,
                focusPackage = focusPackage,
                isDark = isDark,
                packages = pkgNodes,
                packageEdges = pkgEdges.distinct(),
                tasks = taskNodes,
                taskEdges = taskEdges.distinct(),
            )
        ).replace("</", "<\\/")

        val bg = if (isDark) "#1e1f22" else "#f7f8fa"
        val panelBg = if (isDark) "#2b2d30" else "#ffffff"
        val fg = if (isDark) "#dfe1e5" else "#1f2328"
        val muted = if (isDark) "#8c919a" else "#656d76"
        val border = if (isDark) "#393b40" else "#d0d7de"
        val accent = if (isDark) "#a855f7" else "#7c3aed"
        val accent2 = if (isDark) "#38bdf8" else "#0284c7"

        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"/>
<style>
  * { box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; }
  body { margin: 0; background: $bg; color: $fg; display: flex; flex-direction: column; height: 100vh; overflow: hidden; }
  header {
    display: flex; align-items: center; gap: 10px; padding: 8px 14px;
    background: $panelBg; border-bottom: 1px solid $border; flex-wrap: wrap;
  }
  .brand { font-weight: 700; font-size: 13px; color: $accent; margin-right: 6px; }
  select, input, button {
    background: $bg; color: $fg; border: 1px solid $border; border-radius: 6px;
    padding: 5px 9px; font-size: 12px; outline: none;
  }
  button { cursor: pointer; font-weight: 500; }
  button.active, button.primary { background: $accent; color: #fff; border-color: $accent; }
  button:hover { opacity: 0.92; }
  main { flex: 1; display: flex; overflow: hidden; position: relative; }
  #canvasWrap { flex: 1; position: relative; overflow: auto; cursor: grab; }
  #sidebar {
    width: 300px; background: $panelBg; border-left: 1px solid $border;
    padding: 14px; overflow-y: auto; display: flex; flex-direction: column; gap: 10px;
  }
  .meta { font-size: 11px; color: $muted; }
  .task-row {
    display: flex; align-items: center; justify-content: space-between; gap: 6px;
    padding: 6px 8px; border: 1px solid $border; border-radius: 6px; font-size: 12px;
  }
  .node-rect { rx: 8; ry: 8; stroke-width: 1.8; cursor: pointer; transition: opacity 0.15s; }
  .edge-path { fill: none; stroke-width: 1.6; opacity: 0.72; }
  .badge { font-size: 10px; padding: 2px 6px; border-radius: 99px; background: $bg; border: 1px solid $border; }
</style>
</head>
<body>
<header>
  <span class="brand">⚡ Vite+ Graph</span>
  <button id="btnPackages" class="active" onclick="setMode('packages')">Packages</button>
  <button id="btnTasks" onclick="setMode('tasks')">Task DAG</button>
  <input id="searchInput" type="text" placeholder="Filter package or task..." oninput="render()"/>
  <select id="focusSelect" onchange="onFocusChange()"></select>
  <button onclick="clearFocus()">Show All</button>
  <button onclick="zoomBy(1.15)">＋</button>
  <button onclick="zoomBy(0.87)">－</button>
  <button onclick="resetZoom()">Reset</button>
</header>
<main>
  <div id="canvasWrap">
    <svg id="graphSvg" width="1600" height="1000">
      <defs>
        <marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 0 L 10 5 L 0 10 z" fill="$accent2"/>
        </marker>
      </defs>
      <g id="viewport"></g>
    </svg>
  </div>
  <aside id="sidebar">
    <div id="inspectorContent">
      <h4 style="margin:0 0 6px 0;">Workspace Summary</h4>
      <div class="meta" id="summaryStats"></div>
      <p class="meta">Click any node in the graph to inspect dependencies, open its config in WebStorm, or run / dry-run its Vite+ tasks.</p>
    </div>
  </aside>
</main>
<script>
const DATA = $payloadJson;
function sendToIde(msg) {
  const payload = JSON.stringify(msg);
  $bridgeJsInjection
}

let mode = 'packages';
let focusId = DATA.focusPackage || '';
let zoom = 1.0;
let selectedId = null;

function init() {
  populateFocusDropdown();
  document.getElementById('summaryStats').textContent =
    DATA.packages.length + ' packages • ' + DATA.tasks.length + ' tasks';
  if (focusId) {
    selectedId = focusId;
  }
  render();
}

function populateFocusDropdown() {
  const sel = document.getElementById('focusSelect');
  sel.innerHTML = '<option value="">Focus: Entire Workspace</option>';
  const items = mode === 'packages' ? DATA.packages : DATA.tasks;
  for (const item of items) {
    const opt = document.createElement('option');
    opt.value = item.id;
    opt.textContent = item.label + (item.path && item.path !== item.label ? ' (' + item.path + ')' : '');
    if (item.id === focusId) opt.selected = true;
    sel.appendChild(opt);
  }
}

function setMode(nextMode) {
  mode = nextMode;
  focusId = '';
  selectedId = null;
  document.getElementById('btnPackages').classList.toggle('active', mode === 'packages');
  document.getElementById('btnTasks').classList.toggle('active', mode === 'tasks');
  populateFocusDropdown();
  render();
}

function onFocusChange() {
  focusId = document.getElementById('focusSelect').value;
  if (focusId) selectedId = focusId;
  render();
}

function clearFocus() {
  focusId = '';
  selectedId = null;
  document.getElementById('searchInput').value = '';
  document.getElementById('focusSelect').value = '';
  render();
}

function zoomBy(factor) {
  zoom = Math.max(0.35, Math.min(2.5, zoom * factor));
  applyZoom();
}
function resetZoom() { zoom = 1.0; applyZoom(); }
function applyZoom() {
  document.getElementById('viewport').setAttribute('transform', 'scale(' + zoom + ')');
}

function computeLayers(nodes, edges) {
  const idSet = new Set(nodes.map(n => n.id));
  const outMap = new Map();
  const inDegree = new Map();
  for (const n of nodes) { outMap.set(n.id, []); inDegree.set(n.id, 0); }
  for (const e of edges) {
    if (idSet.has(e.from) && idSet.has(e.to) && e.from !== e.to) {
      outMap.get(e.from).push(e.to);
      inDegree.set(e.to, (inDegree.get(e.to) || 0) + 1);
    }
  }
  const layer = new Map();
  const queue = [];
  for (const [id, deg] of inDegree.entries()) {
    if (deg === 0) { queue.push(id); layer.set(id, 0); }
  }
  while (queue.length > 0) {
    const cur = queue.shift();
    const curL = layer.get(cur) || 0;
    for (const nxt of (outMap.get(cur) || [])) {
      layer.set(nxt, Math.max(layer.get(nxt) || 0, curL + 1));
      inDegree.set(nxt, inDegree.get(nxt) - 1);
      if (inDegree.get(nxt) === 0) queue.push(nxt);
    }
  }
  for (const n of nodes) {
    if (!layer.has(n.id)) layer.set(n.id, 0);
  }
  return layer;
}

function collectConnected(rootId, edges) {
  const keep = new Set([rootId]);
  let changed = true;
  while (changed) {
    changed = false;
    for (const e of edges) {
      if (keep.has(e.from) && !keep.has(e.to)) { keep.add(e.to); changed = true; }
      if (keep.has(e.to) && !keep.has(e.from)) { keep.add(e.from); changed = true; }
    }
  }
  return keep;
}

function render() {
  const rawNodes = mode === 'packages' ? DATA.packages : DATA.tasks;
  const rawEdges = mode === 'packages' ? DATA.packageEdges : DATA.taskEdges;
  const q = document.getElementById('searchInput').value.trim().toLowerCase();

  let filteredNodes = rawNodes;
  if (focusId) {
    const connected = collectConnected(focusId, rawEdges);
    filteredNodes = filteredNodes.filter(n => connected.has(n.id));
  }
  if (q) {
    filteredNodes = filteredNodes.filter(n =>
      n.label.toLowerCase().includes(q) || (n.path && n.path.toLowerCase().includes(q))
    );
  }

  const keepIds = new Set(filteredNodes.map(n => n.id));
  const edges = rawEdges.filter(e => keepIds.has(e.from) && keepIds.has(e.to));
  const layers = computeLayers(filteredNodes, edges);

  const byLayer = new Map();
  let maxLayer = 0;
  for (const n of filteredNodes) {
    const l = layers.get(n.id) || 0;
    maxLayer = Math.max(maxLayer, l);
    if (!byLayer.has(l)) byLayer.set(l, []);
    byLayer.get(l).push(n);
  }

  const nodeW = 220, nodeH = 54, colGap = 110, rowGap = 26, padX = 50, padY = 50;
  const positions = new Map();
  let maxRows = 1;
  for (let l = 0; l <= maxLayer; l++) {
    const col = byLayer.get(l) || [];
    maxRows = Math.max(maxRows, col.length);
    col.forEach((n, idx) => {
      positions.set(n.id, {
        x: padX + l * (nodeW + colGap),
        y: padY + idx * (nodeH + rowGap)
      });
    });
  }

  const svg = document.getElementById('graphSvg');
  svg.setAttribute('width', Math.max(900, padX * 2 + (maxLayer + 1) * (nodeW + colGap)));
  svg.setAttribute('height', Math.max(600, padY * 2 + maxRows * (nodeH + rowGap)));

  const vp = document.getElementById('viewport');
  vp.innerHTML = '';

  for (const e of edges) {
    const p1 = positions.get(e.from);
    const p2 = positions.get(e.to);
    if (!p1 || !p2) continue;
    const x1 = p1.x + nodeW, y1 = p1.y + nodeH / 2;
    const x2 = p2.x, y2 = p2.y + nodeH / 2;
    const cx1 = x1 + 45, cx2 = x2 - 45;
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    path.setAttribute('d', 'M ' + x1 + ' ' + y1 + ' C ' + cx1 + ' ' + y1 + ', ' + cx2 + ' ' + y2 + ', ' + x2 + ' ' + y2);
    path.setAttribute('class', 'edge-path');
    const highlight = selectedId && (e.from === selectedId || e.to === selectedId);
    path.setAttribute('stroke', highlight ? '$accent' : '$accent2');
    path.setAttribute('stroke-width', highlight ? '2.6' : '1.6');
    path.setAttribute('marker-end', 'url(#arrow)');
    vp.appendChild(path);
  }

  for (const n of filteredNodes) {
    const pos = positions.get(n.id);
    const g = document.createElementNS('http://www.w3.org/2000/svg', 'g');
    g.setAttribute('transform', 'translate(' + pos.x + ',' + pos.y + ')');
    g.style.cursor = 'pointer';
    g.onclick = () => { selectedId = n.id; render(); renderSidebar(n, rawEdges); };

    const rect = document.createElementNS('http://www.w3.org/2000/svg', 'rect');
    rect.setAttribute('width', nodeW);
    rect.setAttribute('height', nodeH);
    rect.setAttribute('class', 'node-rect');
    rect.setAttribute('fill', '$panelBg');
    rect.setAttribute('stroke', selectedId === n.id ? '$accent' : '$border');
    if (selectedId === n.id) rect.setAttribute('stroke-width', '2.8');
    g.appendChild(rect);

    const title = document.createElementNS('http://www.w3.org/2000/svg', 'text');
    title.setAttribute('x', 12);
    title.setAttribute('y', 23);
    title.setAttribute('fill', '$fg');
    title.setAttribute('font-size', '12.5');
    title.setAttribute('font-weight', '600');
    title.textContent = n.label.length > 25 ? n.label.slice(0, 24) + '…' : n.label;
    g.appendChild(title);

    const sub = document.createElementNS('http://www.w3.org/2000/svg', 'text');
    sub.setAttribute('x', 12);
    sub.setAttribute('y', 41);
    sub.setAttribute('fill', '$muted');
    sub.setAttribute('font-size', '10.5');
    const subtitle = mode === 'packages'
      ? (n.path + ' • ' + n.taskSpecifiers.length + ' tasks')
      : (n.command || n.packagePath);
    sub.textContent = subtitle.length > 30 ? subtitle.slice(0, 29) + '…' : subtitle;
    g.appendChild(sub);

    vp.appendChild(g);
  }

  if (selectedId) {
    const found = filteredNodes.find(n => n.id === selectedId);
    if (found) renderSidebar(found, rawEdges);
  }
  applyZoom();
}

function renderSidebar(node, edges) {
  const box = document.getElementById('inspectorContent');
  const outgoing = edges.filter(e => e.from === node.id).map(e => e.to);
  const incoming = edges.filter(e => e.to === node.id).map(e => e.from);

  if (mode === 'packages') {
    let html = '<h4 style="margin:0;">' + escapeHtml(node.label) + '</h4>';
    html += '<div class="meta">Path: <code>' + escapeHtml(node.path) + '</code></div>';
    html += '<div style="display:flex;gap:6px;margin-top:6px;">' +
            '<button class="primary" onclick="openPkg(\'' + escapeJs(node.path) + '\')">Open Config</button>' +
            '<button onclick="focusPkg(\'' + escapeJs(node.id) + '\')">Isolate Subgraph</button>' +
            '</div>';
    html += '<div class="meta" style="margin-top:8px;"><b>Depends on (' + outgoing.length + '):</b> ' +
            (outgoing.length ? outgoing.map(escapeHtml).join(', ') : 'none') + '</div>';
    html += '<div class="meta"><b>Used by (' + incoming.length + '):</b> ' +
            (incoming.length ? incoming.map(escapeHtml).join(', ') : 'none') + '</div>';
    html += '<h5 style="margin:10px 0 4px 0;">Tasks (' + node.taskSpecifiers.length + ')</h5>';
    for (const spec of node.taskSpecifiers) {
      html += '<div class="task-row"><span>' + escapeHtml(spec) + '</span>' +
              '<span style="display:flex;gap:4px;">' +
              '<button onclick="runSpec(\'' + escapeJs(spec) + '\')">▶ Run</button>' +
              '<button onclick="drySpec(\'' + escapeJs(spec) + '\')" title="Inspect Cache Plan">Plan</button>' +
              '</span></div>';
    }
    box.innerHTML = html;
  } else {
    let html = '<h4 style="margin:0;">' + escapeHtml(node.label) + '</h4>';
    html += '<div class="meta">Command: <code>' + escapeHtml(node.command || '(built-in)') + '</code></div>';
    html += '<div style="display:flex;gap:6px;margin-top:8px;">' +
            '<button class="primary" onclick="runSpec(\'' + escapeJs(node.id) + '\')">▶ Run Task</button>' +
            '<button onclick="drySpec(\'' + escapeJs(node.id) + '\')">Inspect Cache Plan</button>' +
            '</div>';
    html += '<div class="meta" style="margin-top:8px;"><b>Depends on tasks (' + outgoing.length + '):</b> ' +
            (outgoing.length ? outgoing.map(escapeHtml).join(', ') : 'none') + '</div>';
    box.innerHTML = html;
  }
}

function openPkg(p) { sendToIde({ type: 'openConfig', packagePath: p }); }
function runSpec(s) { sendToIde({ type: 'runTask', specifier: s }); }
function drySpec(s) { sendToIde({ type: 'dryRunTask', specifier: s }); }
function focusPkg(id) {
  focusId = id;
  document.getElementById('focusSelect').value = id;
  render();
}
function escapeHtml(s) {
  return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
}
function escapeJs(s) {
  // Result is embedded in a double-quoted onclick="..." attribute, so HTML-escape after JS-escaping.
  return escapeHtml(String(s).replace(/\\/g, '\\\\').replace(/'/g, "\\'"));
}
init();
</script>
</body>
</html>
        """.trimIndent()
    }
}
