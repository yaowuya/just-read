import { readFile, writeFile, mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { resolve, join } from 'node:path';

export const projectRoot = fileURLToPath(new URL('../', import.meta.url));
const cssFiles = ['base.css', 'sources.css', 'reader.css'];
const jsFiles = ['icons.js', 'brand.js', 'data.js', 'app.js', 'sources.js', 'reader.js'];

export async function build() {
  const readSource = (name) => readFile(join(projectRoot, 'src', name), 'utf8');
  const css = (await Promise.all(cssFiles.map(readSource))).join('\n');
  const js = (await Promise.all(jsFiles.map(readSource))).join('\n') + '\nApp.start();';
  if (/<\/script/i.test(js)) throw new Error('Inline script contains an unsafe closing script tag.');
  const template = await readFile(join(projectRoot, 'template.html'), 'utf8');
  for (const marker of ['/*__CSS__*/', '/*__JS__*/']) {
    if (template.split(marker).length !== 2) throw new Error(`Expected one template marker: ${marker}`);
  }
  const html = template.replace('/*__CSS__*/', () => css).replace('/*__JS__*/', () => js);
  const output = join(projectRoot, 'dist', 'index.html');
  await mkdir(join(projectRoot, 'dist'), { recursive: true });
  await writeFile(output, html, 'utf8');
  return { output, bytes: Buffer.byteLength(html, 'utf8') };
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const result = await build();
    console.log(`Built dist/index.html (${result.bytes} bytes)`);
  } catch (error) {
    console.error(`Build failed: ${error.message}`);
    process.exitCode = 1;
  }
}
