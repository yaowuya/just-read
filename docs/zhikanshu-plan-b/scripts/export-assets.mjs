import { readFile, writeFile, mkdir } from 'node:fs/promises';
import { join } from 'node:path';
import vm from 'node:vm';
import { projectRoot } from './build.mjs';

const escape = value => String(value).replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
const iconSource = await readFile(join(projectRoot, 'src/icons.js'), 'utf8');
const sandbox = { window: {} };
// Only the authored geometry registry is evaluated; no book-source rules run.
vm.runInNewContext(iconSource, sandbox, { timeout: 1000 });
const icons = Object.entries(sandbox.window.READING_ICONS);
await mkdir(join(projectRoot, 'assets/icons'), { recursive: true });
for (const [name, icon] of icons) {
  if (!/^[a-zA-Z0-9_-]+$/.test(name)) throw new Error('Invalid icon ID.');
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" role="img"><title>${escape(icon.label)}</title>${icon.markup}</svg>\n`;
  await writeFile(join(projectRoot, 'assets/icons', `${name}.svg`), svg, 'utf8');
}
await writeFile(join(projectRoot, 'assets/icons/index.json'), JSON.stringify(icons.map(([id, { label, category }]) => ({ id, label, category, file: `${id}.svg` })), null, 2) + '\n', 'utf8');
const gallery = `<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>只看书 · 清爽蓝图标资源</title><style>body{margin:32px;background:#f3f6fb;color:#19243a;font:16px/1.6 system-ui,sans-serif}h1{font-size:24px}p{color:#606e84}.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(135px,1fr));gap:12px}.item{display:flex;min-height:135px;flex-direction:column;align-items:center;justify-content:center;gap:7px;background:#ffffff;border:1px solid #e5ebf3;border-radius:14px}svg{width:26px;height:26px;color:#1769db;fill:none;stroke:currentColor;stroke-width:1.7;stroke-linecap:round;stroke-linejoin:round}small{font:12px monospace;color:#606e84}</style><h1>只看书 · 清爽蓝 · ${icons.length} 个功能图标</h1><p>修改源文件 src/icons.js 后，运行 npm run export:assets 重新导出。本页与 SVG 为开发参考资源。</p><div class="grid">${icons.map(([id, icon]) => `<div class="item"><svg viewBox="0 0 24 24" aria-hidden="true">${icon.markup}</svg><span>${escape(icon.label)}</span><small>${escape(id)}</small></div>`).join('')}</div></html>`;
await writeFile(join(projectRoot, 'assets/icons/preview.html'), gallery, 'utf8');

const dataSource = await readFile(join(projectRoot, 'src/data.js'), 'utf8');
const dataMatch = dataSource.match(/window\.FULL_DATA\s*=\s*([\s\S]+);\s*$/);
if (!dataMatch) throw new Error('Expected a JSON literal in src/data.js.');
const data = JSON.parse(dataMatch[1]);
await mkdir(join(projectRoot, 'data'), { recursive: true });
await writeFile(join(projectRoot, 'data/demo-data.json'), JSON.stringify(data, null, 2) + '\n', 'utf8');

const baseCss = await readFile(join(projectRoot, 'src/base.css'), 'utf8');
const readerCss = await readFile(join(projectRoot, 'src/reader.css'), 'utf8');
function variables(css, marker) {
  const start = css.indexOf(marker);
  if (start < 0) throw new Error(`Missing selector: ${marker}`);
  const block = css.slice(start + marker.length, css.indexOf('}', start));
  return Object.fromEntries([...block.matchAll(/--([a-z0-9-]+)\s*:\s*([^;}]+)/g)].map(m => [m[1], m[2].trim()]));
}
const tokens = {
  note: 'Generated reference snapshot. Runtime sources of truth: src/base.css, src/reader.css and App.defaultState().',
  app: { light: variables(baseCss, '.phone{'), darkOverrides: variables(baseCss, 'html[data-theme=dark] .phone{') },
  reader: { paper: variables(readerCss, '.reader-page{'), white: variables(readerCss, '.reader-theme-white{'), mint: variables(readerCss, '.reader-theme-mint{'), night: variables(readerCss, '.reader-theme-night{') },
  initialAppearance: 'system',
  initialReadingSettings: { fontSize: 22, lineHeight: 1.95, font: 'serif', readerTheme: 'paper', readingMode: 'page', margin: 26, paragraphGap: 22, autoHide: true },
  layout: { shelfColumns: 3, desktopPhoneWidth: 390, desktopPhoneHeight: 804, iconViewBox: '0 0 24 24', iconStrokeWidth: 1.7 }
};
await writeFile(join(projectRoot, 'assets/design-tokens.json'), JSON.stringify(tokens, null, 2) + '\n', 'utf8');
console.log(`Exported ${icons.length} SVG icons, design tokens and archived demo data.`);
