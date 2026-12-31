package dev.kairo.platform.web;

import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.resources.ResourceManager;
import dev.kairo.xml.XmlDirectoryWatcher;
import dev.kairo.xml.XmlHotReloader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
                <meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover">
                <title>Kairo Web — UI Declarativa Java</title>
                <style>
                    * { box-sizing: border-box; }
                    html, body {
                        background-color: #09090B;
                        color: #F4F4F5;
                        font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                        -webkit-text-size-adjust: 100%;
                        margin: 0;
                        padding: 0;
                        width: 100%;
                        height: 100%;
                        overflow: auto;
                    }
                    #kairo-root {
                        position: relative;
                        width: 100%;
                        height: 100%;
                        height: 100dvh;
                        overflow-y: auto;
                        overflow-x: auto;
                        -webkit-overflow-scrolling: touch;
                        background-color: #09090B;
                        color: #F4F4F5;
                    }
                    .k-node {
                        position: absolute;
                        box-sizing: border-box;
                    }
                    div.k-node {
                        pointer-events: none;
                    }
                    div.k-scrollable,
                    div.k-selectable {
                        pointer-events: auto;
                    }
                    div.k-scrollable {
                        -webkit-overflow-scrolling: touch;
                        overscroll-behavior: contain;
                    }
                    div.k-clickable {
                        cursor: pointer;
                        pointer-events: auto;
                    }
                    input.k-node, textarea.k-node, select.k-node {
                        pointer-events: auto;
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
                        pointer-events: auto;
                        cursor: pointer;
                        background-color: #1E293B;
                        color: #F8FAFC;
                        border: 1px solid #334155;
                        border-radius: 8px;
                        padding: 8px 14px;
                        font-family: inherit;
                        font-size: 13px;
                        font-weight: 500;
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
                        pointer-events: auto;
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
                    const wsBaseUrl = wsProtocol + '//' + window.location.host + '/ws?path=' + encodeURIComponent(window.location.pathname);
                    const offlineStorageKey = 'kairo_offline_events:' + window.location.pathname;
                    let ws = null;
                    let reconnectAttempts = 0;
                    let reconnectTimer = null;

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

                    function loadOfflineEvents() {
                        try {
                            const raw = window.localStorage.getItem(offlineStorageKey);
                            const parsed = raw ? JSON.parse(raw) : [];
                            return Array.isArray(parsed) ? parsed : [];
                        } catch (_) {
                            return [];
                        }
                    }

                    function saveOfflineEvents(events) {
                        try {
                            if (!events || events.length === 0) {
                                window.localStorage.removeItem(offlineStorageKey);
                            } else {
                                window.localStorage.setItem(offlineStorageKey, JSON.stringify(events));
                            }
                        } catch (_) {}
                    }

                    const offlineEventQueue = loadOfflineEvents();

                    function queueOfflineEvent(payload) {
                        if (payload && payload.eventType === 'input' && payload.targetId) {
                            for (let i = offlineEventQueue.length - 1; i >= 0; i--) {
                                if (offlineEventQueue[i].eventType === 'input' && offlineEventQueue[i].targetId === payload.targetId) {
                                    offlineEventQueue[i] = payload;
                                    saveOfflineEvents(offlineEventQueue);
                                    return;
                                }
                            }
                        }
                        offlineEventQueue.push(payload);
                        if (offlineEventQueue.length > 500) {
                            offlineEventQueue.shift();
                        }
                        saveOfflineEvents(offlineEventQueue);
                    }

                    function flushOfflineEvents() {
                        if (!ws || ws.readyState !== WebSocket.OPEN || !navigator.onLine) return;
                        while (offlineEventQueue.length > 0 && ws.readyState === WebSocket.OPEN) {
                            const next = offlineEventQueue.shift();
                            try {
                                ws.send(JSON.stringify(next));
                            } catch (_) {
                                offlineEventQueue.unshift(next);
                                break;
                            }
                        }
                        saveOfflineEvents(offlineEventQueue);
                    }

                    function sendConnectivityState() {
                        if (!ws || ws.readyState !== WebSocket.OPEN) return;
                        ws.send(JSON.stringify({ type: 'connectivity', online: navigator.onLine !== false }));
                    }

                    function scheduleReconnect() {
                        if (reconnectTimer) return;
                        const delay = Math.min(10000, 300 * Math.pow(2, Math.min(reconnectAttempts, 5)));
                        reconnectAttempts++;
                        reconnectTimer = setTimeout(() => {
                            reconnectTimer = null;
                            connectWebSocket();
                        }, delay);
                    }

                    function connectWebSocket() {
                        if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) {
                            return;
                        }
                        const initW = Math.max(320, Math.round(window.innerWidth));
                        const initH = Math.max(320, Math.round(window.innerHeight));
                        const wsUrl = wsBaseUrl + '&w=' + initW + '&h=' + initH;
                        ws = new WebSocket(wsUrl);
                        ws.onopen = () => {
                            reconnectAttempts = 0;
                            lastSentW = Math.max(320, Math.round(window.innerWidth));
                            lastSentH = Math.max(320, Math.round(window.innerHeight));
                            ws.send(JSON.stringify({
                                type: 'hello',
                                width: lastSentW,
                                height: lastSentH
                            }));
                            sendConnectivityState();
                            flushOfflineEvents();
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

                        ws.onclose = () => {
                            scheduleReconnect();
                        };
                    }

                    connectWebSocket();

                    window.addEventListener('online', () => {
                        if (ws && ws.readyState === WebSocket.OPEN) {
                            sendConnectivityState();
                            flushOfflineEvents();
                        } else {
                            connectWebSocket();
                        }
                    });

                    window.addEventListener('offline', () => {
                        sendConnectivityState();
                    });

                    function sendViewportResize() {
                        if (!ws || ws.readyState !== WebSocket.OPEN) return;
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
                    }

                    let resizeTimer = null;
                    window.addEventListener('resize', () => {
                        if (resizeTimer) clearTimeout(resizeTimer);
                        resizeTimer = setTimeout(sendViewportResize, 150);
                    });

                    window.addEventListener('orientationchange', () => {
                        if (resizeTimer) clearTimeout(resizeTimer);
                        resizeTimer = setTimeout(sendViewportResize, 120);
                    });

                    window.addEventListener('popstate', () => {
                        if (ws && ws.readyState === WebSocket.OPEN) {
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
                        const payload = { eventType, targetId };
                        if (value !== undefined) payload.value = String(value);
                        if (!ws || ws.readyState !== WebSocket.OPEN || navigator.onLine === false) {
                            queueOfflineEvent(payload);
                            return;
                        }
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
                                el.classList.add('k-scrollable');
                                el.style.overflowY = 'auto';
                                el.style.overflowX = 'hidden';
                            } else if (type === 'Divider' || type === 'DrawerDivider') {
                                el.style.backgroundColor = '#27272A';
                            } else if (type === 'Drawer') {
                                el.style.zIndex = '40';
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
                        } else if (prop === '__hasClick' && el.tagName === 'DIV') {
                            const isClickable = val === 'true';
                            el.dataset.clickable = isClickable ? 'true' : 'false';
                            el.classList.toggle('k-clickable', isClickable);
                            if (isClickable && !el.dataset.clickBound) {
                                el.dataset.clickBound = '1';
                                el.addEventListener('click', (e) => {
                                    if (el.dataset.clickable === 'true') {
                                        e.stopPropagation();
                                        const m = nodeMeta.get(id);
                                        const p = m && m.props ? m.props : {};
                                        if (p.disabled !== 'true' && p.enabled !== 'false') {
                                            sendEvent('click', id);
                                        }
                                    }
                                });
                            }
                        } else if (prop === 'selectable' && el.tagName === 'DIV') {
                            el.classList.toggle('k-selectable', val === 'true');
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

    private static final String DEVTOOLS_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>Kairo DevTools — Real-Time State & Tree Inspector</title>
                <style>
                    * { box-sizing: border-box; }
                    html, body {
                        margin: 0;
                        padding: 0;
                        width: 100%;
                        height: 100%;
                        background: #0B0D12;
                        color: #E4E4E7;
                        font-family: ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
                        font-size: 13px;
                    }
                    .shell {
                        display: grid;
                        grid-template-rows: 48px 1fr;
                        height: 100vh;
                    }
                    header {
                        display: flex;
                        align-items: center;
                        justify-content: space-between;
                        gap: 12px;
                        padding: 0 16px;
                        background: #12151E;
                        border-bottom: 1px solid #232838;
                    }
                    .brand {
                        display: flex;
                        align-items: center;
                        gap: 10px;
                        font-weight: 600;
                        letter-spacing: 0.01em;
                        color: #F4F4F5;
                    }
                    .controls {
                        display: flex;
                        align-items: center;
                        gap: 8px;
                    }
                    select, button {
                        background: #1A1F2E;
                        color: #E4E4E7;
                        border: 1px solid #2E354A;
                        border-radius: 6px;
                        padding: 6px 10px;
                        font-size: 12px;
                        cursor: pointer;
                    }
                    button:hover {
                        border-color: #6366F1;
                    }
                    main {
                        display: grid;
                        grid-template-columns: 360px 1fr 380px;
                        min-height: 0;
                    }
                    section {
                        border-right: 1px solid #232838;
                        display: flex;
                        flex-direction: column;
                        min-height: 0;
                    }
                    section:last-child {
                        border-right: none;
                    }
                    .panel-head {
                        padding: 10px 14px;
                        background: #10131C;
                        border-bottom: 1px solid #232838;
                        font-size: 11px;
                        font-weight: 600;
                        text-transform: uppercase;
                        letter-spacing: 0.06em;
                        color: #9CA3AF;
                        display: flex;
                        justify-content: space-between;
                        align-items: center;
                    }
                    .panel-body {
                        padding: 12px;
                        overflow: auto;
                        flex: 1;
                    }
                    .kv-grid {
                        display: grid;
                        grid-template-columns: repeat(2, minmax(0, 1fr));
                        gap: 8px;
                        margin-bottom: 12px;
                    }
                    .metric-card {
                        background: #141824;
                        border: 1px solid #232838;
                        border-radius: 8px;
                        padding: 8px 10px;
                    }
                    .metric-label {
                        font-size: 11px;
                        color: #9CA3AF;
                        margin-bottom: 2px;
                    }
                    .metric-value {
                        font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
                        font-size: 13px;
                        color: #F4F4F5;
                    }
                    table {
                        width: 100%;
                        border-collapse: collapse;
                        font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
                        font-size: 12px;
                    }
                    th, td {
                        text-align: left;
                        padding: 6px 8px;
                        border-bottom: 1px solid #1E2333;
                        vertical-align: top;
                        word-break: break-word;
                    }
                    th {
                        color: #9CA3AF;
                        font-weight: 600;
                    }
                    .tree-node {
                        padding: 4px 6px;
                        border-radius: 4px;
                        cursor: pointer;
                        font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
                        font-size: 12px;
                        white-space: nowrap;
                    }
                    .tree-node:hover {
                        background: #1B2133;
                    }
                    .tree-node.selected {
                        background: #273052;
                        color: #C7D2FE;
                    }
                    .node-tag {
                        color: #818CF8;
                    }
                    .node-id {
                        color: #34D399;
                    }
                    .node-bounds {
                        color: #71717A;
                        margin-left: 6px;
                    }
                    pre {
                        margin: 0;
                        padding: 10px;
                        background: #141824;
                        border: 1px solid #232838;
                        border-radius: 6px;
                        font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
                        font-size: 11.5px;
                        overflow: auto;
                        white-space: pre-wrap;
                        word-break: break-word;
                    }
                    .subhead {
                        margin: 12px 0 6px;
                        font-size: 11px;
                        font-weight: 600;
                        text-transform: uppercase;
                        letter-spacing: 0.05em;
                        color: #9CA3AF;
                    }
                </style>
            </head>
            <body>
                <div class="shell">
                    <header>
                        <div class="brand">
                            <span>Kairo DevTools</span>
                            <span id="connStatus" style="font-size:12px;color:#9CA3AF;">Connecting...</span>
                        </div>
                        <div class="controls">
                            <select id="sessionSelect"></select>
                            <button id="refreshBtn" type="button">Refresh Snapshot</button>
                        </div>
                    </header>
                    <main>
                        <section>
                            <div class="panel-head">
                                <span>State &amp; Performance</span>
                                <span id="routeBadge">-</span>
                            </div>
                            <div class="panel-body">
                                <div id="summaryGrid" class="kv-grid"></div>
                                <div class="subhead">Model &amp; Binding State</div>
                                <table>
                                    <thead>
                                        <tr><th>Scope</th><th>Name</th><th>Kind</th><th>Value</th></tr>
                                    </thead>
                                    <tbody id="stateRows"></tbody>
                                </table>
                            </div>
                        </section>
                        <section>
                            <div class="panel-head">
                                <span>Virtual Tree</span>
                                <span id="treeStats">0 nodes</span>
                            </div>
                            <div id="treeContainer" class="panel-body"></div>
                        </section>
                        <section>
                            <div class="panel-head">
                                <span>Node Inspector &amp; Style Trace</span>
                                <span id="selectedLogical">-</span>
                            </div>
                            <div class="panel-body">
                                <div class="subhead">Properties &amp; Computed Style</div>
                                <pre id="nodeDetails">Select a node in the tree.</pre>
                                <div class="subhead">Style Resolution Trace</div>
                                <pre id="styleTraceOut">Click a node with a logicalId to inspect CSS cascade rules.</pre>
                            </div>
                        </section>
                    </main>
                </div>
                <script>
                    const wsProto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
                    const querySession = new URLSearchParams(window.location.search).get('sessionId') || '';
                    const wsUrl = wsProto + '//' + window.location.host + '/devtools'
                        + (querySession ? ('?sessionId=' + encodeURIComponent(querySession)) : '');

                    let ws = null;
                    let latestSnapshot = null;
                    let selectedNodeId = null;
                    let selectedLogicalId = null;

                    const connStatus = document.getElementById('connStatus');
                    const sessionSelect = document.getElementById('sessionSelect');
                    const refreshBtn = document.getElementById('refreshBtn');
                    const routeBadge = document.getElementById('routeBadge');
                    const summaryGrid = document.getElementById('summaryGrid');
                    const stateRows = document.getElementById('stateRows');
                    const treeStats = document.getElementById('treeStats');
                    const treeContainer = document.getElementById('treeContainer');
                    const selectedLogical = document.getElementById('selectedLogical');
                    const nodeDetails = document.getElementById('nodeDetails');
                    const styleTraceOut = document.getElementById('styleTraceOut');

                    function sendMsg(payload) {
                        if (ws && ws.readyState === WebSocket.OPEN) {
                            ws.send(JSON.stringify(payload));
                        }
                    }

                    function connect() {
                        ws = new WebSocket(wsUrl);
                        ws.onopen = () => {
                            connStatus.textContent = 'Live';
                            sendMsg({ type: 'inspectSnapshot' });
                        };
                        ws.onclose = () => {
                            connStatus.textContent = 'Reconnecting...';
                            setTimeout(connect, 1000);
                        };
                        ws.onmessage = (evt) => {
                            try {
                                const msg = JSON.parse(evt.data);
                                if (msg.type === 'devtoolsSessions') {
                                    renderSessions(msg.sessions || [], msg.selectedSessionId || '');
                                } else if (msg.type === 'inspectorSnapshot') {
                                    latestSnapshot = msg;
                                    renderSnapshot(msg);
                                } else if (msg.type === 'styleTrace') {
                                    styleTraceOut.textContent = JSON.stringify(msg, null, 2);
                                }
                            } catch (err) {
                                console.error('DevTools parse error:', err);
                            }
                        };
                    }

                    function renderSessions(list, selectedId) {
                        sessionSelect.innerHTML = '';
                        if (list.length === 0) {
                            const opt = document.createElement('option');
                            opt.value = '';
                            opt.textContent = 'No active sessions';
                            sessionSelect.appendChild(opt);
                            return;
                        }
                        for (const sid of list) {
                            const opt = document.createElement('option');
                            opt.value = sid;
                            opt.textContent = sid;
                            if (sid === selectedId) opt.selected = true;
                            sessionSelect.appendChild(opt);
                        }
                    }

                    function addCard(label, value) {
                        const card = document.createElement('div');
                        card.className = 'metric-card';
                        const l = document.createElement('div');
                        l.className = 'metric-label';
                        l.textContent = label;
                        const v = document.createElement('div');
                        v.className = 'metric-value';
                        v.textContent = value;
                        card.appendChild(l);
                        card.appendChild(v);
                        summaryGrid.appendChild(card);
                    }

                    function renderSnapshot(snap) {
                        routeBadge.textContent = snap.routeName ? (snap.routeName + ' (' + (snap.routePath || '') + ')') : '-';
                        summaryGrid.innerHTML = '';
                        if (snap.active === false) {
                            addCard('Status', 'No active session');
                            stateRows.innerHTML = '';
                            treeContainer.textContent = 'Open "/" in another tab to start a Kairo Web session.';
                            treeStats.textContent = '0 nodes';
                            return;
                        }
                        const perf = snap.performance || {};
                        const sync = snap.offlineSync || {};
                        addCard('Runtime', (snap.runtimeState || '-') + (snap.consistent ? ' (OK)' : ' (DRIFT)'));
                        addCard('Theme / Locale', (snap.theme || '-') + ' / ' + (snap.locale || '-'));
                        addCard('Total / p95 Frame', (perf.totalMillis || 0) + ' / ' + (perf.p95TotalMillis || 0) + ' ms');
                        addCard('Patches / Nodes', (snap.totalPatches || 0) + ' / ' + (snap.mountedNodes || 0));
                        addCard('Style / Layout', (perf.styleResolutionMillis || 0) + ' / ' + (perf.layoutMillis || 0) + ' ms');
                        addCard('Leaf Measurer', (perf.leafMeasureMillis || 0) + ' ms (' + (perf.leafMeasureCalls || 0) + ' calls)');
                        addCard('Offline Queue', (sync.online === false ? 'OFFLINE' : (sync.status || 'IDLE')) + ' (' + (sync.pendingCount || 0) + ' pending)');

                        stateRows.innerHTML = '';
                        for (const entry of (snap.stateEntries || [])) {
                            const tr = document.createElement('tr');
                            for (const field of [entry.scope, entry.name, entry.kind, entry.value]) {
                                const td = document.createElement('td');
                                td.textContent = field == null ? 'null' : String(field);
                                tr.appendChild(td);
                            }
                            stateRows.appendChild(tr);
                        }

                        treeContainer.innerHTML = '';
                        let count = 0;
                        function walk(node, depth) {
                            if (!node) return;
                            count++;
                            const row = document.createElement('div');
                            row.className = 'tree-node' + (node.id === selectedNodeId ? ' selected' : '');
                            row.style.paddingLeft = (6 + depth * 14) + 'px';

                            const tag = document.createElement('span');
                            tag.className = 'node-tag';
                            tag.textContent = node.componentType;
                            row.appendChild(tag);

                            if (node.logicalId) {
                                const lid = document.createElement('span');
                                lid.className = 'node-id';
                                lid.textContent = '#' + node.logicalId;
                                row.appendChild(lid);
                            }

                            const b = node.bounds || {};
                            const bounds = document.createElement('span');
                            bounds.className = 'node-bounds';
                            bounds.textContent = '[' + b.x + ',' + b.y + ' ' + b.width + 'x' + b.height + ']';
                            row.appendChild(bounds);

                            row.onclick = () => selectNode(node);
                            treeContainer.appendChild(row);
                            if (node.id === selectedNodeId) {
                                showNodeDetails(node);
                            }
                            for (const child of (node.children || [])) {
                                walk(child, depth + 1);
                            }
                        }
                        if (snap.tree) {
                            walk(snap.tree, 0);
                        }
                        treeStats.textContent = count + ' nodes';
                    }

                    function showNodeDetails(node) {
                        selectedLogical.textContent = node.logicalId ? ('#' + node.logicalId) : node.id;
                        nodeDetails.textContent = JSON.stringify({
                            id: node.id,
                            componentType: node.componentType,
                            logicalId: node.logicalId,
                            stableKey: node.stableKey,
                            bounds: node.bounds,
                            overflowPolicy: node.overflowPolicy,
                            visualStates: node.visualStates,
                            props: node.props,
                            style: node.style,
                            virtualListWindow: node.virtualListWindow
                        }, null, 2);
                    }

                    function selectNode(node) {
                        selectedNodeId = node.id;
                        selectedLogicalId = node.logicalId;
                        showNodeDetails(node);
                        if (latestSnapshot) renderSnapshot(latestSnapshot);
                        if (node.logicalId) {
                            sendMsg({
                                type: 'inspectStyleTrace',
                                sessionId: latestSnapshot ? latestSnapshot.sessionId : '',
                                logicalId: node.logicalId
                            });
                        } else {
                            styleTraceOut.textContent = 'Node has no logicalId.';
                        }
                    }

                    sessionSelect.addEventListener('change', () => {
                        selectedNodeId = null;
                        selectedLogicalId = null;
                        sendMsg({ type: 'selectSession', sessionId: sessionSelect.value });
                    });
                    refreshBtn.addEventListener('click', () => {
                        sendMsg({ type: 'inspectSnapshot' });
                    });

                    connect();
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
    private XmlDirectoryWatcher hotReloadWatcher;

    public KairoWebServer(int port, ResourceManager resourceManager) {
        this(port, resourceManager, null);
    }

    public KairoWebServer(int port, ResourceManager resourceManager, Path offlineStoreDir) {
        this.port = port;
        this.resourceManager = resourceManager;
        this.sessionManager = new WebSessionManager(resourceManager, offlineStoreDir);
    }

    public WebSessionManager sessionManager() {
        return sessionManager;
    }

    public XmlHotReloader hotReloader() {
        return sessionManager.hotReloader();
    }

    public void enableHotReload(Path watchDir) throws IOException {
        if (watchDir == null || !java.nio.file.Files.isDirectory(watchDir)) {
            return;
        }
        if (hotReloadWatcher != null) {
            hotReloadWatcher.close();
        }
        hotReloadWatcher = new XmlDirectoryWatcher(watchDir, sessionManager.hotReloader());
        int tracked = hotReloadWatcher.primeBaseline();
        hotReloadWatcher.start();
        logInfo("XML Hot Reload active on " + watchDir.toAbsolutePath().normalize() + " (" + tracked + " tracked files)");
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
        if (hotReloadWatcher != null) {
            hotReloadWatcher.close();
            hotReloadWatcher = null;
        }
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
            if ("websocket".equalsIgnoreCase(upgrade) && "/devtools".equals(pathOnly)) {
                handleDevToolsWebSocket(socket, in, out, request, query);
                return;
            }

            if ("GET".equalsIgnoreCase(request.method) || "HEAD".equalsIgnoreCase(request.method)) {
                if ("/favicon.ico".equals(pathOnly)) {
                    writeHttpResponse(out, 204, "No Content", "text/plain", new byte[0], true);
                    return;
                }
                if ("/devtools".equals(pathOnly) || "/devtools/".equals(pathOnly)) {
                    byte[] devtoolsBytes = DEVTOOLS_HTML.getBytes(StandardCharsets.UTF_8);
                    logInfo("HTTP " + request.method + " " + request.target + " -> 200 (devtools.html)");
                    writeHttpResponse(out, 200, "OK", "text/html; charset=UTF-8", devtoolsBytes, "HEAD".equalsIgnoreCase(request.method));
                    return;
                }
                if ("/devtools/snapshot.json".equals(pathOnly)) {
                    String requestedSessionId = extractQueryParam(query, "sessionId");
                    String snapshotJson = sessionManager.inspectSessionSnapshotJson(requestedSessionId);
                    byte[] body = snapshotJson.getBytes(StandardCharsets.UTF_8);
                    writeHttpResponse(out, 200, "OK", "application/json; charset=UTF-8", body, "HEAD".equalsIgnoreCase(request.method));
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

        String path = extractQueryParam(query, "path");
        if (path == null || path.isBlank()) {
            path = "/";
        }
        int initW = 1280;
        int initH = 800;
        try {
            String wParam = extractQueryParam(query, "w");
            String hParam = extractQueryParam(query, "h");
            if (wParam != null) {
                initW = Math.max(320, Math.min(7680, Integer.parseInt(wParam.trim())));
            }
            if (hParam != null) {
                initH = Math.max(320, Math.min(4320, Integer.parseInt(hParam.trim())));
            }
        } catch (NumberFormatException ignored) {
            initW = 1280;
            initH = 800;
        }
        logInfo("WS upgraded -> 101 (path=" + path + ", viewport=" + initW + "x" + initH + ", remote=" + socket.getRemoteSocketAddress() + ")");

        final Object writeLock = new Object();
        WebSessionManager.Session session = null;
        Disposable syncSubscription = null;
        try {
            session = sessionManager.createSession(path, initW, initH);
            final WebSessionManager.Session activeSession = session;

            activeSession.renderer().setPatchListener(patches -> {
                try {
                    String json = WebServerProtocol.encodePatchBatch(activeSession.sessionId(), activeSession.nextSeq(), patches);
                    sendWebSocketFrame(out, writeLock, 0x1, json.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    logError("WS failed sending patch batch for session " + activeSession.sessionId(), ex);
                }
            });

            syncSubscription = activeSession.runtime().offlineQueue().addListener(snap -> {
                try {
                    String syncJson = WebServerProtocol.encodeSyncStatus(activeSession.sessionId(), snap);
                    sendWebSocketFrame(out, writeLock, 0x1, syncJson.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    logError("WS failed sending syncStatus for session " + activeSession.sessionId(), ex);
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
            String initialSync = WebServerProtocol.encodeSyncStatus(
                    activeSession.sessionId(),
                    activeSession.runtime().offlineQueue().snapshot()
            );
            sendWebSocketFrame(out, writeLock, 0x1, initialSync.getBytes(StandardCharsets.UTF_8));

            while (!socket.isClosed()) {
                WsFrame frame = readWebSocketFrame(in);
                if (frame == null) {
                    break;
                }
                if (frame.opcode == 0x8) {
                    logInfo("WS close frame received for session " + activeSession.sessionId());
                    sendWebSocketFrame(out, writeLock, 0x8, new byte[0]);
                    break;
                }
                if (frame.opcode == 0x9) {
                    sendWebSocketFrame(out, writeLock, 0xA, frame.payload);
                    continue;
                }
                if (frame.opcode == 0xA) {
                    continue;
                }

                String text = new String(frame.payload, StandardCharsets.UTF_8);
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
                } else if ("connectivity".equals(msgType)) {
                    try {
                        Boolean onlineFlag = WebServerProtocol.parseConnectivityOnline(text);
                        if (onlineFlag != null) {
                            activeSession.runtime().setOnline(onlineFlag);
                            logInfo("WS session " + activeSession.sessionId() + " connectivity -> " + onlineFlag);
                        }
                    } catch (Throwable ex) {
                        logError("WS connectivity update error on session " + activeSession.sessionId(), ex);
                    }
                } else if ("offlineSyncFlush".equals(msgType)) {
                    try {
                        activeSession.runtime().offlineQueue().flushAsync();
                    } catch (Throwable ex) {
                        logError("WS offlineSyncFlush error on session " + activeSession.sessionId(), ex);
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
            if (syncSubscription != null) {
                syncSubscription.dispose();
            }
            if (session != null) {
                sessionManager.removeSession(session.sessionId());
            }
        }
    }

    private void handleDevToolsWebSocket(Socket socket, InputStream in, OutputStream out, HttpRequest request, String query)
            throws IOException {
        String key = request.headers.get("sec-websocket-key");
        if (key == null || key.isBlank()) {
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

        logInfo("DevTools WS upgraded -> 101 (remote=" + socket.getRemoteSocketAddress() + ")");

        final Object writeLock = new Object();
        final Object attachLock = new Object();
        final String[] targetSessionId = new String[] { extractQueryParam(query, "sessionId") };
        final String[] attachedSessionId = new String[] { null };
        final Disposable[] frameSub = new Disposable[] { null };
        final Disposable[] syncSub = new Disposable[] { null };

        Runnable sendCurrentSnapshot = () -> {
            String sid;
            synchronized (attachLock) {
                sid = attachedSessionId[0] != null ? attachedSessionId[0] : targetSessionId[0];
            }
            try {
                String json = sessionManager.inspectSessionSnapshotJson(sid);
                sendWebSocketFrame(out, writeLock, 0x1, json.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // Socket closed
            }
        };

        Runnable sendSessionsList = () -> {
            List<String> ids = sessionManager.listSessionIds();
            String selected;
            synchronized (attachLock) {
                selected = attachedSessionId[0] != null ? attachedSessionId[0] : "";
            }
            StringBuilder sb = new StringBuilder("{\"type\":\"devtoolsSessions\",\"selectedSessionId\":");
            appendJsonString(sb, selected);
            sb.append(",\"sessions\":[");
            for (int i = 0; i < ids.size(); i++) {
                if (i > 0) sb.append(',');
                appendJsonString(sb, ids.get(i));
            }
            sb.append("]}");
            try {
                sendWebSocketFrame(out, writeLock, 0x1, sb.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // Socket closed
            }
        };

        Runnable rebindTarget = () -> {
            synchronized (attachLock) {
                WebSessionManager.Session desired = (targetSessionId[0] != null && !targetSessionId[0].isBlank())
                        ? sessionManager.getSession(targetSessionId[0])
                        : sessionManager.latestSession();
                String desiredId = desired != null ? desired.sessionId() : null;
                if (!java.util.Objects.equals(attachedSessionId[0], desiredId)) {
                    if (frameSub[0] != null) {
                        frameSub[0].dispose();
                        frameSub[0] = null;
                    }
                    if (syncSub[0] != null) {
                        syncSub[0].dispose();
                        syncSub[0] = null;
                    }
                    attachedSessionId[0] = desiredId;
                    if (desired != null) {
                        frameSub[0] = desired.runtime().addFrameListener(sendCurrentSnapshot);
                        syncSub[0] = desired.runtime().offlineQueue().addListener(ignoredSnap -> sendCurrentSnapshot.run());
                    }
                }
            }
            sendSessionsList.run();
            sendCurrentSnapshot.run();
        };

        Disposable sessionSub = sessionManager.addSessionListener(rebindTarget);
        try {
            rebindTarget.run();

            while (!socket.isClosed()) {
                WsFrame frame = readWebSocketFrame(in);
                if (frame == null) {
                    break;
                }
                if (frame.opcode == 0x8) {
                    sendWebSocketFrame(out, writeLock, 0x8, new byte[0]);
                    break;
                }
                if (frame.opcode == 0x9) {
                    sendWebSocketFrame(out, writeLock, 0xA, frame.payload);
                    continue;
                }
                if (frame.opcode == 0xA) {
                    continue;
                }

                String text = new String(frame.payload, StandardCharsets.UTF_8);
                String msgType = WebServerProtocol.extractJsonField(text, "type");
                if ("inspectSnapshot".equals(msgType)) {
                    rebindTarget.run();
                } else if ("selectSession".equals(msgType)) {
                    String nextSid = WebServerProtocol.extractJsonField(text, "sessionId");
                    synchronized (attachLock) {
                        targetSessionId[0] = nextSid;
                    }
                    rebindTarget.run();
                } else if ("inspectStyleTrace".equals(msgType)) {
                    String sid = WebServerProtocol.extractJsonField(text, "sessionId");
                    if (sid == null || sid.isBlank()) {
                        synchronized (attachLock) {
                            sid = attachedSessionId[0];
                        }
                    }
                    String logicalId = WebServerProtocol.extractJsonField(text, "logicalId");
                    String traceJson = sessionManager.inspectStyleTraceJson(sid, logicalId);
                    sendWebSocketFrame(out, writeLock, 0x1, traceJson.getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable ex) {
            logError("DevTools WS connection error", ex);
        } finally {
            sessionSub.dispose();
            synchronized (attachLock) {
                if (frameSub[0] != null) frameSub[0].dispose();
                if (syncSub[0] != null) syncSub[0].dispose();
            }
        }
    }

    private record WsFrame(int opcode, byte[] payload) {}

    private static WsFrame readWebSocketFrame(InputStream in) throws IOException {
        int b1 = in.read();
        if (b1 == -1) return null;
        int b2 = in.read();
        if (b2 == -1) return null;

        int opcode = b1 & 0x0F;
        boolean masked = (b2 & 0x80) != 0;
        long payloadLength = b2 & 0x7F;
        if (payloadLength == 126) {
            int hi = in.read();
            int lo = in.read();
            if (hi == -1 || lo == -1) return null;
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
            return null;
        }

        byte[] masks = new byte[4];
        if (masked) {
            for (int i = 0; i < 4; i++) {
                int m = in.read();
                if (m == -1) return null;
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
            return null;
        }

        if (masked) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] = (byte) (payload[i] ^ masks[i % 4]);
            }
        }
        return new WsFrame(opcode, payload);
    }

    private static String extractQueryParam(String query, String key) {
        if (query == null || query.isBlank() || key == null) return null;
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq > 0 && key.equals(pair.substring(0, eq))) {
                return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static void appendJsonString(StringBuilder sb, String value) {
        if (value == null) {
            sb.append("\"\"");
            return;
        }
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        sb.append('"');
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
