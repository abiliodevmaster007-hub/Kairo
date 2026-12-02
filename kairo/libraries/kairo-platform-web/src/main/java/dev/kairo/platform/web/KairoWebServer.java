package dev.kairo.platform.web;

import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.resources.ResourceManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pure Java 17 raw ServerSocket HTTP/1.1 + RFC-6455 WebSocket server hosting Kairo Web applications.
 * Uses direct Socket streams instead of com.sun.net.httpserver.HttpServer so 101 Switching Protocols
 * stays open for bidirectional RenderPatch and UIEvent streaming.
 */
public final class KairoWebServer {
    private static final String INDEX_HTML = """
            <!DOCTYPE html>
            <html lang="pt" class="dark">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>Kairo Web — UI Declarativa Java</title>
                <style>
                    * { box-sizing: border-box; }
                    html, body {
                        background-color: #09090B;
                        color: #F4F4F5;
                        font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                        margin: 0;
                        padding: 0;
                        width: 100%;
                        height: 100%;
                        overflow: hidden;
                    }
                    #kairo-root {
                        position: relative;
                        width: 100%;
                        height: 100%;
                        height: 100dvh;
                        overflow: hidden;
                        background-color: #09090B;
                    }
                    .k-node {
                        position: absolute;
                        box-sizing: border-box;
                    }
                    div.k-clickable {
                        cursor: pointer;
                    }
                    input.k-node, textarea.k-node, select.k-node {
                        outline: none;
                        font-family: inherit;
                        font-size: 14px;
                        background-color: #18181F;
                        color: #F4F4F5;
                        border: 1px solid #3F3F52;
                        border-radius: 10px;
                        padding: 10px 12px;
                    }
                    input.k-node:focus, textarea.k-node:focus, select.k-node:focus {
                        border-color: #6366F1 !important;
                    }
                    button.k-node {
                        cursor: pointer;
                        border: 1px solid transparent;
                        font-family: inherit;
                        line-height: 1.25;
                        white-space: nowrap;
                        overflow: hidden;
                        text-overflow: ellipsis;
                        display: flex;
                        align-items: center;
                        justify-content: center;
                    }
                    button.k-node:disabled {
                        opacity: 0.48;
                        cursor: not-allowed;
                    }
                    label.k-check-wrap {
                        display: flex;
                        align-items: center;
                        gap: 8px;
                        cursor: pointer;
                        color: #F4F4F5;
                        font-size: 13px;
                        white-space: nowrap;
                        overflow: hidden;
                    }
                    label.k-check-wrap input[type="checkbox"] {
                        flex-shrink: 0;
                        width: 16px;
                        height: 16px;
                        margin: 0;
                        accent-color: #4F46E5;
                    }
                    label.k-check-wrap span {
                        overflow: hidden;
                        text-overflow: ellipsis;
                    }
                </style>
            </head>
            <body>
                <div id="kairo-root"></div>
                <script>
                    const wsProtocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
                    const wsUrl = wsProtocol + '//' + window.location.host + '/ws?path=' + encodeURIComponent(window.location.pathname);
                    const ws = new WebSocket(wsUrl);

                    const root = document.getElementById('kairo-root');
                    const domNodes = new Map();
                    const nodeMeta = new Map();
                    const nodeParent = new Map();
                    const nodeBounds = new Map();
                    const nodeChildren = new Map();
                    const inputTimers = new Map();
                    const pendingInputValues = new Map();
                    const pendingEchoes = new Map();
                    let lastSentW = 0;
                    let lastSentH = 0;

                    ws.onopen = () => {
                        lastSentW = Math.max(320, Math.round(window.innerWidth));
                        lastSentH = Math.max(320, Math.round(window.innerHeight));
                        ws.send(JSON.stringify({
                            type: 'hello',
                            width: lastSentW,
                            height: lastSentH
                        }));
                    };

                    ws.onmessage = (event) => {
                        try {
                            const msg = JSON.parse(event.data);
                            if (msg.type === 'patchBatch' && Array.isArray(msg.patches)) {
                                for (const patch of msg.patches) {
                                    applyPatch(patch);
                                }
                            } else if (msg.type === 'routeSync') {
                                if (msg.path && window.location.pathname !== msg.path) {
                                    window.history.pushState({}, '', msg.path);
                                }
                            }
                        } catch (err) {
                            console.error('Kairo WS Error:', err);
                        }
                    };

                    ws.onerror = (err) => {
                        console.error('Kairo WebSocket transport error:', err);
                    };

                    let resizeTimer = null;
                    window.addEventListener('resize', () => {
                        if (resizeTimer) clearTimeout(resizeTimer);
                        resizeTimer = setTimeout(() => {
                            if (ws.readyState !== WebSocket.OPEN) return;
                            const w = Math.max(320, Math.round(window.innerWidth));
                            const h = Math.max(320, Math.round(window.innerHeight));
                            if (w === lastSentW && h === lastSentH) return;
                            const active = document.activeElement;
                            const isEditing = active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA' || active.tagName === 'SELECT');
                            if (isEditing && w === lastSentW && h < lastSentH) return;
                            lastSentW = w;
                            lastSentH = h;
                            ws.send(JSON.stringify({
                                type: 'viewportResize',
                                width: w,
                                height: h
                            }));
                        }, 150);
                    });

                    window.addEventListener('popstate', () => {
                        if (ws.readyState === WebSocket.OPEN) {
                            ws.send(JSON.stringify({ type: 'historyPop', path: window.location.pathname }));
                        }
                    });

                    function recordPendingEcho(id, value) {
                        let list = pendingEchoes.get(id);
                        if (!list) {
                            list = [];
                            pendingEchoes.set(id, list);
                        }
                        list.push(value);
                        if (list.length > 20) list.shift();
                    }

                    function scheduleInputEvent(id, value) {
                        const str = String(value);
                        pendingInputValues.set(id, str);
                        if (inputTimers.has(id)) clearTimeout(inputTimers.get(id));
                        inputTimers.set(id, setTimeout(() => {
                            inputTimers.delete(id);
                            const latest = pendingInputValues.get(id);
                            if (latest !== undefined) {
                                pendingInputValues.delete(id);
                                recordPendingEcho(id, latest);
                                sendRawEvent('input', id, latest);
                            }
                        }, 40));
                    }

                    function flushPendingInputs() {
                        for (const [id, timer] of inputTimers.entries()) {
                            clearTimeout(timer);
                            inputTimers.delete(id);
                            const latest = pendingInputValues.get(id);
                            if (latest !== undefined) {
                                pendingInputValues.delete(id);
                                recordPendingEcho(id, latest);
                                sendRawEvent('input', id, latest);
                            }
                        }
                    }

                    function sendRawEvent(eventType, targetId, value) {
                        if (ws.readyState !== WebSocket.OPEN) return;
                        const payload = { eventType, targetId };
                        if (value !== undefined) payload.value = String(value);
                        ws.send(JSON.stringify(payload));
                    }

                    function sendEvent(eventType, targetId, value) {
                        if (eventType !== 'input') {
                            flushPendingInputs();
                        }
                        sendRawEvent(eventType, targetId, value);
                    }

                    function applyRelativeBounds(id) {
                        const el = domNodes.get(id);
                        const b = nodeBounds.get(id);
                        if (!el || !b) return;
                        const parentId = nodeParent.get(id);
                        const pb = parentId ? nodeBounds.get(parentId) : null;
                        const relX = pb ? (b.x - pb.x) : b.x;
                        const relY = pb ? (b.y - pb.y) : b.y;
                        el.style.left = relX + 'px';
                        el.style.top = relY + 'px';
                        el.style.width = Math.max(0, b.width) + 'px';
                        el.style.height = Math.max(0, b.height) + 'px';
                    }

                    function cleanupNodeMaps(id) {
                        const children = nodeChildren.get(id);
                        if (children) {
                            for (const childId of Array.from(children)) {
                                cleanupNodeMaps(childId);
                            }
                        }
                        domNodes.delete(id);
                        nodeMeta.delete(id);
                        nodeParent.delete(id);
                        nodeBounds.delete(id);
                        nodeChildren.delete(id);
                        if (inputTimers.has(id)) {
                            clearTimeout(inputTimers.get(id));
                            inputTimers.delete(id);
                        }
                        pendingInputValues.delete(id);
                        pendingEchoes.delete(id);
                    }

                    function applyPatch(patch) {
                        if (patch.op === 'create') {
                            if (patch.componentType === 'Screen') {
                                for (const t of inputTimers.values()) clearTimeout(t);
                                inputTimers.clear();
                                pendingInputValues.clear();
                                pendingEchoes.clear();
                                domNodes.clear();
                                nodeMeta.clear();
                                nodeParent.clear();
                                nodeBounds.clear();
                                nodeChildren.clear();
                                root.innerHTML = '';
                            }
                            const el = createDomElement(patch.id, patch.componentType);
                            domNodes.set(patch.id, el);
                            nodeMeta.set(patch.id, { type: patch.componentType, props: Object.assign({}, patch.props || {}), style: Object.assign({}, patch.style || {}) });
                            if (patch.props) {
                                for (const [k, v] of Object.entries(patch.props)) {
                                    applyProp(patch.id, el, k, v);
                                }
                            }
                            if (patch.style) {
                                applyStyleMap(patch.id, el, patch.componentType, patch.style);
                            }
                            if (patch.componentType === 'Screen') {
                                root.appendChild(el);
                            }
                        } else if (patch.op === 'updateBounds') {
                            nodeBounds.set(patch.id, { x: patch.x, y: patch.y, width: patch.width, height: patch.height });
                            applyRelativeBounds(patch.id);
                            const children = nodeChildren.get(patch.id);
                            if (children) {
                                for (const childId of children) {
                                    applyRelativeBounds(childId);
                                }
                            }
                        } else if (patch.op === 'updateProp') {
                            const el = domNodes.get(patch.id);
                            const meta = nodeMeta.get(patch.id);
                            if (el) {
                                if (meta) {
                                    if (patch.value === null) delete meta.props[patch.property];
                                    else meta.props[patch.property] = patch.value;
                                }
                                applyProp(patch.id, el, patch.property, patch.value);
                            }
                        } else if (patch.op === 'updateStyle') {
                            const el = domNodes.get(patch.id);
                            const meta = nodeMeta.get(patch.id);
                            if (el && patch.style) {
                                if (meta) meta.style = Object.assign({}, patch.style);
                                applyStyleMap(patch.id, el, meta ? meta.type : '', patch.style);
                            }
                        } else if (patch.op === 'insertChild') {
                            const parent = domNodes.get(patch.parentId);
                            const child = domNodes.get(patch.childId);
                            if (parent && child) {
                                const prevParent = nodeParent.get(patch.childId);
                                if (prevParent && nodeChildren.has(prevParent)) {
                                    nodeChildren.get(prevParent).delete(patch.childId);
                                }
                                nodeParent.set(patch.childId, patch.parentId);
                                if (!nodeChildren.has(patch.parentId)) nodeChildren.set(patch.parentId, new Set());
                                nodeChildren.get(patch.parentId).add(patch.childId);
                                const idx = Math.max(0, Math.min(patch.index || 0, parent.children.length));
                                const refNode = parent.children[idx] || null;
                                parent.insertBefore(child, refNode);
                                applyRelativeBounds(patch.childId);
                            }
                        } else if (patch.op === 'moveChild') {
                            const parent = domNodes.get(patch.parentId);
                            const child = domNodes.get(patch.childId);
                            if (parent && child) {
                                nodeParent.set(patch.childId, patch.parentId);
                                if (!nodeChildren.has(patch.parentId)) nodeChildren.set(patch.parentId, new Set());
                                nodeChildren.get(patch.parentId).add(patch.childId);
                                const idx = Math.max(0, Math.min(patch.toIndex || 0, parent.children.length));
                                const refNode = parent.children[idx] || null;
                                parent.insertBefore(child, refNode);
                                applyRelativeBounds(patch.childId);
                            }
                        } else if (patch.op === 'removeNode') {
                            const el = domNodes.get(patch.id);
                            if (el) {
                                el.remove();
                            }
                            const prevParent = nodeParent.get(patch.id);
                            if (prevParent && nodeChildren.has(prevParent)) {
                                nodeChildren.get(prevParent).delete(patch.id);
                            }
                            cleanupNodeMaps(patch.id);
                        }
                    }

                    function createDomElement(id, type) {
                        let el;
                        if (type === 'Input') {
                            el = document.createElement('input');
                            el.type = 'text';
                            el.addEventListener('click', (e) => e.stopPropagation());
                            el.addEventListener('input', () => scheduleInputEvent(id, el.value));
                            el.addEventListener('keydown', (e) => {
                                if (e.key === 'Enter') sendEvent('submit', id);
                            });
                        } else if (type === 'TextArea') {
                            el = document.createElement('textarea');
                            el.addEventListener('click', (e) => e.stopPropagation());
                            el.addEventListener('input', () => scheduleInputEvent(id, el.value));
                        } else if (type === 'Checkbox' || type === 'Switch') {
                            el = document.createElement('label');
                            el.className = 'k-check-wrap';
                            const input = document.createElement('input');
                            input.type = 'checkbox';
                            const span = document.createElement('span');
                            el.appendChild(input);
                            el.appendChild(span);
                            el.addEventListener('click', (e) => e.stopPropagation());
                            input.addEventListener('change', () => sendEvent('change', id, input.checked));
                        } else if (type === 'Select') {
                            el = document.createElement('select');
                            el.addEventListener('click', (e) => e.stopPropagation());
                            el.addEventListener('change', () => sendEvent('input', id, el.value));
                        } else if (type === 'Button'
                                || type === 'TopBarAction'
                                || type === 'TopBarBack'
                                || type === 'NavItem'
                                || type === 'DrawerItem'
                                || type === 'DrawerSubItem'
                                || type === 'FloatActionButton') {
                            el = document.createElement('button');
                            el.type = 'button';
                            if (type === 'FloatActionButton') {
                                el.style.zIndex = '10';
                            }
                            el.addEventListener('click', (e) => {
                                e.stopPropagation();
                                if (!el.disabled) sendEvent('click', id);
                            });
                        } else if (type === 'Image' || type === 'TopBarLogo') {
                            el = document.createElement('img');
                            el.style.objectFit = 'contain';
                        } else {
                            el = document.createElement('div');
                            if (type === 'Scroll') {
                                el.style.overflowY = 'auto';
                                el.style.overflowX = 'hidden';
                            } else if (type === 'Divider' || type === 'DrawerDivider') {
                                el.style.backgroundColor = '#27272A';
                            } else if (type === 'Drawer') {
                                el.style.zIndex = '40';
                            }
                            if (type === 'Card' || type === 'Box') {
                                el.classList.add('k-clickable');
                                el.addEventListener('click', (e) => {
                                    e.stopPropagation();
                                    sendEvent('click', id);
                                });
                            }
                        }
                        el.id = 'k_' + id;
                        el.classList.add('k-node');
                        return el;
                    }

                    function renderProgress(el, meta) {
                        const props = meta && meta.props ? meta.props : {};
                        const styleMap = meta && meta.style ? meta.style : {};
                        let ratio = 0;
                        if (props.progressRatio !== undefined && props.progressRatio !== '') {
                            ratio = Number(props.progressRatio);
                        } else {
                            const max = Number(props.max !== undefined && props.max !== '' ? props.max : 1);
                            const v = Number(props.value !== undefined && props.value !== '' ? props.value : 0);
                            ratio = max > 0 ? v / max : 0;
                        }
                        if (!Number.isFinite(ratio)) ratio = 0;
                        ratio = Math.max(0, Math.min(1, ratio));
                        const fill = normalizeColor(styleMap['color'] || '#4F46E5');
                        const track = normalizeColor(styleMap['background'] || styleMap['background-color'] || '#27272A');
                        el.style.background = 'linear-gradient(90deg, ' + fill + ' ' + Math.round(ratio * 100) + '%, ' + track + ' 0%)';
                    }

                    function applyProp(id, el, prop, value) {
                        const meta = nodeMeta.get(id);
                        const type = meta ? meta.type : '';
                        const val = value === null || value === undefined ? '' : String(value);
                        if (prop === 'text' || prop === 'value') {
                            if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
                                if (pendingInputValues.has(id)) {
                                    return;
                                }
                                const echoList = pendingEchoes.get(id);
                                if (echoList && echoList.length > 0) {
                                    const echoIdx = echoList.indexOf(val);
                                    if (echoIdx >= 0) {
                                        echoList.splice(0, echoIdx + 1);
                                        if (val !== el.value) {
                                            return;
                                        }
                                    } else {
                                        echoList.length = 0;
                                    }
                                }
                                if (el.value !== val) el.value = val;
                            } else if (el.tagName === 'SELECT') {
                                if (el.value !== val) el.value = val;
                            } else if (type === 'Progress') {
                                renderProgress(el, meta);
                            } else if (type === 'Checkbox' || type === 'Switch') {
                                const span = el.querySelector('span');
                                if (span) span.textContent = val;
                            } else if (el.childElementCount === 0) {
                                el.textContent = val;
                            }
                        } else if (prop === 'label') {
                            if (type === 'Checkbox' || type === 'Switch') {
                                const span = el.querySelector('span');
                                if (span) span.textContent = val;
                            }
                        } else if (prop === 'checked') {
                            const input = el.querySelector('input[type="checkbox"]');
                            if (input) input.checked = (val === 'true');
                        } else if (prop === 'placeholder' || prop === 'hint') {
                            if (meta) meta.props[prop] = val;
                            if ('placeholder' in el) {
                                const effective = (meta && meta.props.hint) ? meta.props.hint : ((meta && meta.props.placeholder) ? meta.props.placeholder : val);
                                el.placeholder = effective || '';
                            }
                        } else if (prop === 'type' && el.tagName === 'INPUT') {
                            el.type = (val === 'password' || val === 'email' || val === 'number') ? val : 'text';
                        } else if (prop === 'disabled') {
                            const isDisabled = val === 'true';
                            if ('disabled' in el) el.disabled = isDisabled;
                            const input = el.querySelector('input');
                            if (input) input.disabled = isDisabled;
                        } else if (prop === 'enabled') {
                            const isDisabled = val === 'false';
                            if ('disabled' in el) el.disabled = isDisabled;
                            const input = el.querySelector('input');
                            if (input) input.disabled = isDisabled;
                        } else if (prop === 'src' && el.tagName === 'IMG') {
                            el.src = val.startsWith('/') || val.startsWith('http') ? val : '/assets/' + val;
                        } else if (prop === 'options' && el.tagName === 'SELECT') {
                            const desiredVal = (meta && meta.props && meta.props.value !== undefined) ? String(meta.props.value) : el.value;
                            el.innerHTML = '';
                            for (const optText of val.split(',').map(s => s.trim()).filter(Boolean)) {
                                const opt = document.createElement('option');
                                opt.value = optText;
                                opt.textContent = optText;
                                el.appendChild(opt);
                            }
                            if (desiredVal) el.value = desiredVal;
                        } else if ((prop === 'progressRatio' || prop === 'max' || prop === 'indeterminate') && type === 'Progress') {
                            renderProgress(el, meta);
                        }
                    }

                    function applyStyleMap(id, el, type, styleMap) {
                        if (!styleMap) return;
                        const bg = styleMap['background'] || styleMap['background-color'];
                        if (type === 'Progress') {
                            renderProgress(el, nodeMeta.get(id));
                        } else if (type === 'Divider' || type === 'DrawerDivider') {
                            el.style.backgroundColor = bg ? normalizeColor(bg) : '#27272A';
                        } else {
                            el.style.backgroundColor = bg ? normalizeColor(bg) : '';
                        }
                        el.style.color = styleMap['color'] ? normalizeColor(styleMap['color']) : '';
                        el.style.fontSize = styleMap['font-size'] ? normalizeUnit(styleMap['font-size']) : '';
                        el.style.fontWeight = styleMap['font-weight'] ? styleMap['font-weight'] : '';
                        el.style.textAlign = styleMap['text-align'] ? styleMap['text-align'] : '';
                        el.style.borderRadius = styleMap['border-radius'] ? normalizeUnit(styleMap['border-radius']) : '';

                        const bw = styleMap['border-width'];
                        if (bw && parseFloat(bw) > 0) {
                            el.style.borderStyle = 'solid';
                            el.style.borderWidth = normalizeUnit(bw);
                            el.style.borderColor = styleMap['border-color'] ? normalizeColor(styleMap['border-color']) : '';
                        } else {
                            el.style.borderStyle = '';
                            el.style.borderWidth = '';
                            el.style.borderColor = '';
                        }

                        el.style.opacity = styleMap['opacity'] ? styleMap['opacity'] : '';

                        const elev = styleMap['elevation'] ? Number(styleMap['elevation']) : 0;
                        if (elev > 0) {
                            el.style.boxShadow = '0 ' + Math.round(elev * 1.5) + 'px ' + Math.round(elev * 4) + 'px rgba(0, 0, 0, 0.35)';
                        } else {
                            el.style.boxShadow = '';
                        }

                        if (el.tagName === 'BUTTON'
                                || el.tagName === 'INPUT'
                                || el.tagName === 'TEXTAREA'
                                || el.tagName === 'SELECT'
                                || type === 'Text'
                                || type === 'TopBarTitle'
                                || type === 'DrawerBadge') {
                            el.style.padding = styleMap['padding'] ? normalizeSpacing(styleMap['padding']) : '';
                        }

                        if (type === 'Text' || type === 'TopBarTitle' || type === 'DrawerBadge') {
                            el.style.display = 'flex';
                            el.style.alignItems = 'center';
                            el.style.whiteSpace = 'pre-wrap';
                            el.style.overflow = 'hidden';
                        }
                        if (el.tagName === 'BUTTON' || type === 'Text' || type === 'TopBarTitle' || type === 'DrawerBadge') {
                            const ta = (styleMap['text-align'] || '').toLowerCase();
                            if (ta === 'left' || ta === 'start') el.style.justifyContent = 'flex-start';
                            else if (ta === 'right' || ta === 'end') el.style.justifyContent = 'flex-end';
                            else if (ta === 'center' || el.tagName === 'BUTTON' || type === 'DrawerBadge') el.style.justifyContent = 'center';
                            else el.style.justifyContent = 'flex-start';
                        }
                    }

                    function normalizeColor(v) {
                        if (!v) return '';
                        const s = String(v).trim();
                        if (s.length === 9 && s.charAt(0) === '#') {
                            const a = parseInt(s.slice(1, 3), 16);
                            const r = parseInt(s.slice(3, 5), 16);
                            const g = parseInt(s.slice(5, 7), 16);
                            const b = parseInt(s.slice(7, 9), 16);
                            if (!Number.isNaN(a) && !Number.isNaN(r) && !Number.isNaN(g) && !Number.isNaN(b)) {
                                return 'rgba(' + r + ', ' + g + ', ' + b + ', ' + (a / 255).toFixed(3) + ')';
                            }
                        }
                        return s;
                    }

                    function normalizeSpacing(v) {
                        return String(v).trim().split(' ').filter(Boolean).map(normalizeUnit).join(' ');
                    }

                    function normalizeUnit(v) {
                        const s = String(v).trim();
                        if (/^-?[0-9]+([.][0-9]+)?$/.test(s)) return s + 'px';
                        return s;
                    }
                </script>
            </body>
            </html>
            """;

    private final int port;
    private final ResourceManager resourceManager;
    private final WebSessionManager sessionManager;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private ExecutorService executor;
    private Thread acceptThread;

    public KairoWebServer(int port, ResourceManager resourceManager) {
        this.port = port;
        this.resourceManager = resourceManager;
        this.sessionManager = new WebSessionManager(resourceManager);
    }

    public void start() throws IOException {
        if (running) {
            return;
        }
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(port));
        executor = Executors.newCachedThreadPool();
        running = true;

        acceptThread = new Thread(this::acceptLoop, "kairo-web-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        logInfo("HTTP/WebSocket server listening on port " + serverSocket.getLocalPort());
    }

    public void stop() {
        running = false;
        logInfo("Stopping HTTP/WebSocket server on port " + port);
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {}
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    public int port() {
        return serverSocket != null ? serverSocket.getLocalPort() : port;
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                executor.submit(() -> handleClient(client));
            } catch (IOException ex) {
                if (running) {
                    logError("ServerSocket accept error", ex);
                }
            }
        }
    }

    private void handleClient(Socket socket) {
        try (socket) {
            socket.setTcpNoDelay(true);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            HttpRequest request = readHttpRequest(in);
            if (request == null) {
                return;
            }

            String pathOnly = request.target;
            String query = null;
            int qIdx = request.target.indexOf('?');
            if (qIdx >= 0) {
                pathOnly = request.target.substring(0, qIdx);
                query = request.target.substring(qIdx + 1);
            }

            String upgrade = request.headers.get("upgrade");
            if ("websocket".equalsIgnoreCase(upgrade) && "/ws".equals(pathOnly)) {
                handleWebSocket(socket, in, out, request, query);
                return;
            }

            if ("GET".equalsIgnoreCase(request.method) || "HEAD".equalsIgnoreCase(request.method)) {
                if ("/favicon.ico".equals(pathOnly)) {
                    writeHttpResponse(out, 204, "No Content", "text/plain", new byte[0], true);
                    return;
                }
                if (pathOnly.startsWith("/assets/")) {
                    handleAssetRequest(out, request.method, pathOnly);
                    return;
                }
                byte[] htmlBytes = INDEX_HTML.getBytes(StandardCharsets.UTF_8);
                logInfo("HTTP " + request.method + " " + request.target + " -> 200 (index.html)");
                boolean headOnly = "HEAD".equalsIgnoreCase(request.method);
                writeHttpResponse(out, 200, "OK", "text/html; charset=UTF-8", htmlBytes, headOnly);
            } else {
                writeHttpResponse(out, 405, "Method Not Allowed", "text/plain; charset=UTF-8",
                        "Method Not Allowed".getBytes(StandardCharsets.UTF_8), false);
            }
        } catch (Throwable ex) {
            logError("Client connection error", ex);
        }
    }

    private void handleAssetRequest(OutputStream out, String method, String uri) throws IOException {
        String path = uri.startsWith("/assets/") ? uri.substring(8) : uri;
        Optional<ResourceManager.LocalResource> res = resourceManager.resolve(path);
        if (!res.isPresent()) {
            res = resourceManager.resolve("kairo/" + path);
        }
        if (res.isPresent()) {
            byte[] data = res.get().copyBytes();
            String mime = path.endsWith(".svg") ? "image/svg+xml"
                    : (path.endsWith(".png") ? "image/png"
                    : (path.endsWith(".css") ? "text/css; charset=UTF-8" : "application/octet-stream"));
            logInfo("HTTP " + method + " " + uri + " -> 200 (" + data.length + " bytes, " + mime + ")");
            writeHttpResponse(out, 200, "OK", mime, data, "HEAD".equalsIgnoreCase(method));
        } else {
            logWarn("HTTP " + method + " " + uri + " -> 404 (asset not found)");
            writeHttpResponse(out, 404, "Not Found", "text/plain; charset=UTF-8",
                    "Not Found".getBytes(StandardCharsets.UTF_8), "HEAD".equalsIgnoreCase(method));
        }
    }

    private void handleWebSocket(Socket socket, InputStream in, OutputStream out, HttpRequest request, String query)
            throws IOException {
        String key = request.headers.get("sec-websocket-key");
        if (key == null || key.isBlank()) {
            logWarn("WS handshake rejected -> 400 (missing Sec-WebSocket-Key)");
            writeHttpResponse(out, 400, "Bad Request", "text/plain; charset=UTF-8",
                    "Missing Sec-WebSocket-Key".getBytes(StandardCharsets.UTF_8), false);
            return;
        }

        String acceptKey = computeWebSocketAccept(key.trim());
        String handshake = "HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + acceptKey + "\r\n\r\n";
        out.write(handshake.getBytes(StandardCharsets.US_ASCII));
        out.flush();

        String path = "/";
        if (query != null && query.contains("path=")) {
            path = URLDecoder.decode(query.split("path=")[1].split("&")[0], StandardCharsets.UTF_8);
        }
        logInfo("WS upgraded -> 101 (path=" + path + ", remote=" + socket.getRemoteSocketAddress() + ")");

        final Object writeLock = new Object();
        WebSessionManager.Session session = null;
        try {
            session = sessionManager.createSession(path, 1280, 800);
            final WebSessionManager.Session activeSession = session;

            activeSession.renderer().setPatchListener(patches -> {
                try {
                    String json = WebServerProtocol.encodePatchBatch(activeSession.sessionId(), activeSession.nextSeq(), patches);
                    sendWebSocketFrame(out, writeLock, 0x1, json.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    logError("WS failed sending patch batch for session " + activeSession.sessionId(), ex);
                }
            });

            String welcome = WebServerProtocol.encodeWelcome(activeSession.sessionId(), activeSession.reconnectToken(), "web-dom");
            sendWebSocketFrame(out, writeLock, 0x1, welcome.getBytes(StandardCharsets.UTF_8));

            List<RenderPatch> initialPatches = activeSession.renderer().drainPendingPatches();
            logInfo("WS session " + activeSession.sessionId() + " sending initial patches=" + initialPatches.size());
            if (!initialPatches.isEmpty()) {
                String batchJson = WebServerProtocol.encodePatchBatch(activeSession.sessionId(), activeSession.nextSeq(), initialPatches);
                sendWebSocketFrame(out, writeLock, 0x1, batchJson.getBytes(StandardCharsets.UTF_8));
            }

            while (!socket.isClosed()) {
                int b1 = in.read();
                if (b1 == -1) break;
                int b2 = in.read();
                if (b2 == -1) break;

                int opcode = b1 & 0x0F;
                boolean masked = (b2 & 0x80) != 0;
                long payloadLength = b2 & 0x7F;
                if (payloadLength == 126) {
                    int hi = in.read();
                    int lo = in.read();
                    if (hi == -1 || lo == -1) break;
                    payloadLength = ((hi & 0xFF) << 8) | (lo & 0xFF);
                } else if (payloadLength == 127) {
                    payloadLength = 0;
                    for (int i = 0; i < 8; i++) {
                        int b = in.read();
                        if (b == -1) {
                            payloadLength = -1;
                            break;
                        }
                        payloadLength = (payloadLength << 8) | (b & 0xFF);
                    }
                }
                if (payloadLength < 0 || payloadLength > 10_485_760L) {
                    logWarn("WS rejected invalid frame length (" + payloadLength + ") on session " + activeSession.sessionId());
                    break;
                }

                byte[] masks = new byte[4];
                if (masked) {
                    for (int i = 0; i < 4; i++) {
                        int m = in.read();
                        if (m == -1) return;
                        masks[i] = (byte) m;
                    }
                }

                byte[] payload = new byte[(int) payloadLength];
                int read = 0;
                while (read < payloadLength) {
                    int r = in.read(payload, read, (int) payloadLength - read);
                    if (r == -1) break;
                    read += r;
                }
                if (read < payloadLength) {
                    break;
                }

                if (masked) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] = (byte) (payload[i] ^ masks[i % 4]);
                    }
                }

                if (opcode == 0x8) {
                    logInfo("WS close frame received for session " + activeSession.sessionId());
                    sendWebSocketFrame(out, writeLock, 0x8, new byte[0]);
                    break;
                }
                if (opcode == 0x9) {
                    sendWebSocketFrame(out, writeLock, 0xA, payload);
                    continue;
                }
                if (opcode == 0xA) {
                    continue;
                }

                String text = new String(payload, StandardCharsets.UTF_8);
                String msgType = WebServerProtocol.extractJsonField(text, "type");
                if ("hello".equals(msgType) || "viewportResize".equals(msgType)) {
                    try {
                        String wStr = WebServerProtocol.extractJsonField(text, "width");
                        String hStr = WebServerProtocol.extractJsonField(text, "height");
                        if (wStr != null && hStr != null) {
                            int w = Math.max(320, Integer.parseInt(wStr));
                            int h = Math.max(320, Integer.parseInt(hStr));
                            activeSession.runtime().updateViewport(LayoutConstraints.fixed(w, h));
                            logInfo("WS session " + activeSession.sessionId() + " viewport -> " + w + "x" + h);
                        }
                    } catch (Throwable ex) {
                        logError("WS viewport update error on session " + activeSession.sessionId(), ex);
                    }
                } else if ("historyPop".equals(msgType)) {
                    try {
                        String nextPath = WebServerProtocol.extractJsonField(text, "path");
                        if (nextPath != null && !nextPath.isBlank()) {
                            boolean ok = activeSession.runtime().navigation().to(nextPath);
                            logInfo("WS session " + activeSession.sessionId() + " historyPop -> " + nextPath + " (" + ok + ")");
                        }
                    } catch (Throwable ex) {
                        logError("WS historyPop error on session " + activeSession.sessionId(), ex);
                    }
                } else {
                    try {
                        UIEvent event = WebServerProtocol.parseUiEvent(text);
                        if (event != null) {
                            activeSession.renderer().dispatchEvent(event);
                        } else {
                            logWarn("WS session " + activeSession.sessionId() + " unhandled message: " + text);
                        }
                    } catch (Throwable ex) {
                        logError("WS event dispatch error on session " + activeSession.sessionId(), ex);
                    }
                }
            }
        } catch (Throwable ex) {
            logError("WS connection error" + (session != null ? " (session=" + session.sessionId() + ")" : ""), ex);
        } finally {
            if (session != null) {
                sessionManager.removeSession(session.sessionId());
            }
        }
    }

    private static void sendWebSocketFrame(OutputStream out, Object lock, int opcode, byte[] data) throws IOException {
        synchronized (lock) {
            out.write(0x80 | (opcode & 0x0F));
            if (data.length <= 125) {
                out.write(data.length);
            } else if (data.length <= 65535) {
                out.write(126);
                out.write((data.length >> 8) & 0xFF);
                out.write(data.length & 0xFF);
            } else {
                out.write(127);
                for (int i = 7; i >= 0; i--) {
                    out.write((data.length >> (8 * i)) & 0xFF);
                }
            }
            if (data.length > 0) {
                out.write(data);
            }
            out.flush();
        }
    }

    private static void writeHttpResponse(
            OutputStream out,
            int status,
            String reason,
            String contentType,
            byte[] body,
            boolean headOnly) throws IOException {
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        if (!headOnly && body.length > 0) {
            out.write(body);
        }
        out.flush();
    }

    private static HttpRequest readHttpRequest(InputStream in) throws IOException {
        String requestLine = readAsciiLine(in);
        if (requestLine == null || requestLine.isEmpty()) {
            return null;
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            return null;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String v = line.substring(colon + 1).trim();
                headers.put(k, v);
            }
        }
        return new HttpRequest(parts[0], parts[1], headers);
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                buf.write(b);
            }
            if (buf.size() > 16_384) {
                throw new IOException("HTTP header line too long");
            }
        }
        if (b == -1 && buf.size() == 0) {
            return null;
        }
        return new String(buf.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static String computeWebSocketAccept(String key) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] hash = md.digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    private record HttpRequest(String method, String target, Map<String, String> headers) {}

    private static void logInfo(String message) {
        System.out.println(Instant.now() + " [KairoWeb] [INFO] " + message);
    }

    private static void logWarn(String message) {
        System.err.println(Instant.now() + " [KairoWeb] [WARN] " + message);
    }

    private static void logError(String message, Throwable ex) {
        System.err.println(Instant.now() + " [KairoWeb] [ERROR] " + message + ": " + ex.getMessage());
        ex.printStackTrace(System.err);
    }
}
