// Rend les visuels décrits par _jobs.json (page HTML → PNG à la taille exacte), copie les captures TV.
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
(async () => {
  const jobs = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
  const b = await chromium.launch();
  const p = await b.newPage({ deviceScaleFactor: 1 });
  for (const j of jobs) {
    fs.mkdirSync(path.dirname(j.png), { recursive: true });
    if (j.copy) { fs.copyFileSync(j.copy, j.png); continue; }
    await p.setViewportSize({ width: j.w, height: j.h });
    await p.goto('file://' + j.html);
    await p.evaluate(() => document.fonts.ready);
    await p.waitForTimeout(50);
    await p.screenshot({ path: j.png, clip: { x: 0, y: 0, width: j.w, height: j.h } });
  }
  await b.close();
})();
