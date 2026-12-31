import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright';

function parseArgs(argv) {
  let url = process.env.KAIRO_WEB_URL || 'http://127.0.0.1:3030';
  let screenshotsDir = process.env.KAIRO_E2E_SCREENSHOTS || '';
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--url' && argv[i + 1]) {
      url = argv[++i];
    } else if (argv[i] === '--screenshots-dir' && argv[i + 1]) {
      screenshotsDir = argv[++i];
    }
  }
  return { url: url.replace(/\/+$/, ''), screenshotsDir };
}

async function waitForServer(baseUrl, timeoutMs = 30_000) {
  const deadline = Date.now() + timeoutMs;
  let lastError = null;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(baseUrl + '/');
      if (res.ok) {
        return;
      }
      lastError = new Error(`HTTP ${res.status}`);
    } catch (err) {
      lastError = err;
    }
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error(`Kairo Web server at ${baseUrl} did not become ready within ${timeoutMs}ms: ${lastError}`);
}

async function saveShot(page, screenshotsDir, name) {
  if (!screenshotsDir) return;
  await fs.mkdir(screenshotsDir, { recursive: true });
  await page.screenshot({ path: path.join(screenshotsDir, `${name}.png`), fullPage: false });
}

function attachErrorCollectors(page, label) {
  const pageErrors = [];
  const consoleErrors = [];
  page.on('pageerror', (err) => pageErrors.push(`[${label}] pageerror: ${err.message}`));
  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      const text = msg.text();
      if (!text.includes('favicon.ico')) {
        consoleErrors.push(`[${label}] console.error: ${text}`);
      }
    }
  });
  return {
    assertClean() {
      assert.deepEqual(pageErrors, [], `Unexpected page errors (${label}): ${pageErrors.join('; ')}`);
      assert.deepEqual(consoleErrors, [], `Unexpected console errors (${label}): ${consoleErrors.join('; ')}`);
    },
  };
}

async function runDesktopSuite(browser, baseUrl, screenshotsDir) {
  console.log('[E2E] Running Desktop (1280x800) suite...');
  const context = await browser.newContext({
    viewport: { width: 1280, height: 800 },
  });
  const page = await context.newPage();
  const errors = attachErrorCollectors(page, 'desktop');

  try {
    await page.goto(baseUrl + '/', { waitUntil: 'domcontentloaded' });
    await page.getByText('Real-time Kairo Enterprise telemetry').waitFor({ timeout: 15_000 });
    await page.getByText('1,482').waitFor({ timeout: 10_000 });

    const viewportMeta = await page.locator('meta[name="viewport"]').getAttribute('content');
    assert.ok(viewportMeta && viewportMeta.includes('viewport-fit=cover'), `Expected viewport-fit=cover in ${viewportMeta}`);

    // Dashboard SVG line chart check
    const dashChart = page.locator('svg.k-chart-svg').first();
    await dashChart.waitFor({ timeout: 10_000 });
    const dashBox = await dashChart.boundingBox();
    assert.ok(dashBox && dashBox.width >= 180 && dashBox.height >= 120, `Dashboard SVG box invalid: ${JSON.stringify(dashBox)}`);
    assert.equal(await dashChart.locator('polyline').count(), 1, 'Dashboard chart must be a line chart with polyline');
    assert.ok((await dashChart.locator('circle').count()) >= 5, 'Dashboard line chart should render data dots');

    // Interactive buttons over WebSocket
    await page.getByRole('button', { name: 'Trigger Alert' }).click();
    await page.getByText('WARNING: Simulated enterprise alert dispatched successfully.').waitFor({ timeout: 10_000 });

    await page.getByRole('button', { name: 'Refresh Telemetry' }).click();
    await page.getByText('1,504').waitFor({ timeout: 10_000 });
    await saveShot(page, screenshotsDir, 'desktop-dashboard');

    // Navigate to Analytics & assert distinct Line, Bar, Pie SVGs
    await page.getByRole('button', { name: 'Analytics' }).click();
    await page.getByText('Advanced Analytics & Metrics').waitFor({ timeout: 10_000 });

    const charts = page.locator('svg.k-chart-svg');
    await charts.nth(2).waitFor({ timeout: 10_000 });
    assert.equal(await charts.count(), 3, 'Analytics screen must render 3 distinct SVG charts');

    const chartInspect = await charts.evaluateAll((svgs) =>
      svgs.map((svg) => ({
        w: Number(svg.getAttribute('width') || 0),
        h: Number(svg.getAttribute('height') || 0),
        polylines: svg.querySelectorAll('polyline').length,
        circles: svg.querySelectorAll('circle').length,
        paths: svg.querySelectorAll('path').length,
        bars: Array.from(svg.querySelectorAll('rect'))
          .filter((r) => !r.closest('.k-chart-tooltip'))
          .map((r) => Number(r.getAttribute('height') || 0)),
        text: svg.textContent || '',
      }))
    );

    // 1) Revenue Growth (Line)
    assert.equal(chartInspect[0].polylines, 1, 'revenueChart should render polyline');
    assert.ok(chartInspect[0].circles >= 5, 'revenueChart should render 5 point markers');
    assert.equal(chartInspect[0].bars.length, 0, 'revenueChart should not render bar rects');

    // 2) Regional Traffic (Bar)
    assert.equal(chartInspect[1].polylines, 0, 'trafficChart (bar) should not render polyline');
    assert.ok(chartInspect[1].bars.length >= 5, 'trafficChart (bar) should render 5 bar columns');
    assert.ok(new Set(chartInspect[1].bars).size > 1, 'trafficChart bars should have distinct heights');

    // 3) Channel Mix (Pie)
    assert.equal(chartInspect[2].polylines, 0, 'shareChart (pie) should not render polyline');
    assert.equal(chartInspect[2].bars.length, 0, 'shareChart (pie) should not render bar rects');
    assert.ok(chartInspect[2].paths >= 5, 'shareChart (pie) should render 5 donut slice paths');
    assert.ok(chartInspect[2].text.includes('TOTAL'), 'shareChart (pie) should render center TOTAL label');

    // Randomize Metrics button updates live chart state
    const beforeMetrics = await page.getByText(/^Series MRR:/).textContent();
    await page.getByRole('button', { name: 'Randomize Metrics' }).click();
    await page.waitForFunction(
      (prev) => {
        const el = Array.from(document.querySelectorAll('#kairo-root *')).find(
          (n) => n.children.length === 0 && (n.textContent || '').startsWith('Series MRR:')
        );
        return el && el.textContent !== prev;
      },
      beforeMetrics,
      { timeout: 10_000 }
    );
    await saveShot(page, screenshotsDir, 'desktop-analytics');

    // Users & Settings navigation
    await page.getByRole('button', { name: 'Users' }).click();
    await page.getByText('Public API User Directory').waitFor({ timeout: 10_000 });

    await page.getByRole('button', { name: 'Settings' }).click();
    await page.getByText('System Settings & Preferences').waitFor({ timeout: 10_000 });
    await page.getByText('Dark (Default)').waitFor({ timeout: 10_000 });
    const initialThemeState = await page.evaluate(() => ({
      isDark: document.documentElement.classList.contains('dark'),
      rootBg: getComputedStyle(document.getElementById('kairo-root')).backgroundColor,
    }));
    assert.equal(initialThemeState.isDark, true, 'Initial browser theme should be dark');

    await page.getByRole('button', { name: 'Toggle Dark/Light' }).click();
    await page.waitForFunction(
      () =>
        document.documentElement.classList.contains('light') &&
        document.documentElement.dataset.theme === 'light' &&
        getComputedStyle(document.getElementById('kairo-root')).backgroundColor === 'rgb(248, 250, 252)',
      null,
      { timeout: 10_000 }
    );
    await page.getByText('Light', { exact: true }).waitFor({ timeout: 10_000 });

    await page.getByRole('button', { name: 'Dashboard' }).click();
    await page.getByText('Real-time Kairo Enterprise telemetry').waitFor({ timeout: 10_000 });
    const lightDashChartInfo = await page.evaluate(() => {
      const svg = document.querySelector('svg.k-chart-svg');
      const labels = svg ? Array.from(svg.querySelectorAll('text')).map((t) => t.getAttribute('fill')) : [];
      return {
        isLight: document.documentElement.classList.contains('light'),
        screenBg: getComputedStyle(document.querySelector('#kairo-root > .k-node')).backgroundColor,
        chartLabelFills: labels,
      };
    });
    assert.equal(lightDashChartInfo.isLight, true, 'Light theme should persist across navigation');
    assert.equal(lightDashChartInfo.screenBg, 'rgb(248, 250, 252)', 'Dashboard screen surface must switch to light palette');
    assert.ok(lightDashChartInfo.chartLabelFills.includes('#1E293B'), 'Dashboard SVG chart labels must adapt for light mode');

    // DevTools endpoints verification in real browser
    const snapRes = await page.request.get(baseUrl + '/devtools/snapshot.json');
    assert.equal(snapRes.status(), 200, '/devtools/snapshot.json must return 200');
    const snapJson = await snapRes.json();
    assert.equal(snapJson.type, 'inspectorSnapshot');
    assert.ok(snapJson.active === true, 'DevTools snapshot should report active session');
    assert.equal(snapJson.theme, 'light', 'DevTools snapshot should reflect switched runtime theme');

    const devRes = await page.request.get(baseUrl + '/devtools');
    assert.equal(devRes.status(), 200);
    assert.ok((await devRes.text()).includes('Kairo DevTools'));

    errors.assertClean();
    console.log('[E2E] Desktop suite PASSED.');
  } catch (err) {
    await saveShot(page, screenshotsDir, 'desktop-failure').catch(() => {});
    throw err;
  } finally {
    await context.close();
  }
}

async function runMobileSuite(browser, baseUrl, screenshotsDir) {
  console.log('[E2E] Running Mobile (390x844, touch) suite...');
  const context = await browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    deviceScaleFactor: 2,
  });
  const page = await context.newPage();
  const errors = attachErrorCollectors(page, 'mobile');

  try {
    await page.goto(baseUrl + '/', { waitUntil: 'domcontentloaded' });
    await page.getByText('Real-time Kairo Enterprise telemetry').waitFor({ timeout: 15_000 });

    const dashChart = page.locator('svg.k-chart-svg').first();
    await dashChart.waitFor({ timeout: 10_000 });

    // Verify tap/click interactivity works on mobile (pointer-events not blocked)
    await page.getByRole('button', { name: 'Trigger Alert' }).tap();
    await page.getByText('WARNING: Simulated enterprise alert dispatched successfully.').waitFor({ timeout: 10_000 });

    // Verify buttons and chart stay within mobile 390px viewport
    const overflowViolations = await page.evaluate(() => {
      const violations = [];
      for (const btn of document.querySelectorAll('button.k-node')) {
        const r = btn.getBoundingClientRect();
        if (r.width > 0 && r.right > 392) {
          violations.push(`${btn.textContent}:${Math.round(r.right)}`);
        }
      }
      return violations;
    });
    assert.deepEqual(overflowViolations, [], `Mobile buttons overflow viewport: ${overflowViolations.join(', ')}`);

    // Verify scrollable container actually scrolls on mobile
    const scrollInfo = await page.evaluate(() => {
      const scroller = document.querySelector('div.k-scrollable') || document.querySelector('#kairo-root');
      if (!scroller) return { found: false, before: 0, after: 0, scrollHeight: 0, clientHeight: 0 };
      const before = scroller.scrollTop;
      scroller.scrollTop = 180;
      scroller.dispatchEvent(new Event('scroll'));
      return {
        found: true,
        before,
        after: scroller.scrollTop,
        scrollHeight: scroller.scrollHeight,
        clientHeight: scroller.clientHeight,
      };
    });
    assert.ok(scrollInfo.found, 'Mobile scrollable container must exist');
    if (scrollInfo.scrollHeight > scrollInfo.clientHeight + 5) {
      assert.ok(scrollInfo.after > scrollInfo.before, `Expected scrollTop to advance: ${JSON.stringify(scrollInfo)}`);
    }
    await saveShot(page, screenshotsDir, 'mobile-dashboard');

    // Navigate to Analytics and verify all 3 charts render inside mobile viewport
    await page.getByRole('button', { name: 'Analytics' }).tap();
    await page.getByText('Advanced Analytics & Metrics').waitFor({ timeout: 10_000 });
    const charts = page.locator('svg.k-chart-svg');
    await charts.nth(2).waitFor({ timeout: 10_000 });
    assert.equal(await charts.count(), 3, 'Mobile Analytics screen must render all 3 charts');

    const chartBoxes = await charts.evaluateAll((svgs) =>
      svgs.map((s) => {
        const r = s.getBoundingClientRect();
        return { width: r.width, height: r.height, right: r.right };
      })
    );
    for (const box of chartBoxes) {
      assert.ok(box.width >= 180 && box.height >= 120, `Mobile chart box too small: ${JSON.stringify(box)}`);
      assert.ok(box.right <= 395, `Mobile chart overflows viewport width: ${JSON.stringify(box)}`);
    }
    await saveShot(page, screenshotsDir, 'mobile-analytics');

    errors.assertClean();
    console.log('[E2E] Mobile suite PASSED.');
  } catch (err) {
    await saveShot(page, screenshotsDir, 'mobile-failure').catch(() => {});
    throw err;
  } finally {
    await context.close();
  }
}

async function main() {
  const { url, screenshotsDir } = parseArgs(process.argv.slice(2));
  await waitForServer(url);

  const browser = await chromium.launch({ headless: true });
  try {
    await runDesktopSuite(browser, url, screenshotsDir);
    await runMobileSuite(browser, url, screenshotsDir);
  } finally {
    await browser.close();
  }
  console.log('[E2E] All real-browser desktop + mobile end-to-end assertions PASSED.');
}

main().catch((err) => {
  console.error('[E2E] FAILED:', err);
  process.exit(1);
});
