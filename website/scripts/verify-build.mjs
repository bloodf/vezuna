import assert from 'node:assert/strict';
import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';

const dist = join(process.cwd(), 'dist');
const htmlFiles = [];
const walk = (directory) => {
  for (const name of readdirSync(directory)) {
    const path = join(directory, name);
    if (statSync(path).isDirectory()) walk(path);
    else if (path.endsWith('.html')) htmlFiles.push(path);
  }
};
walk(dist);
assert.equal(htmlFiles.length, 32, `Expected 32 HTML routes, found ${htmlFiles.length}`);
for (const path of ['pagefind/pagefind-component-ui.js', 'pagefind/pagefind-component-ui.css', 'pagefind/pagefind.js', 'assets/android-home.png', 'assets/android-labs.png', 'assets/android-settings.png', 'assets/screen-en-today-800.webp', 'assets/screen-pt-today-800.webp', 'assets/screen-en-ai-800.webp', 'assets/screen-pt-ai-800.webp', 'assets/og-1200x630.png', 'fonts/PlusJakartaSans-Bold.ttf', 'fonts/PlusJakartaSans-SemiBold.ttf', 'fonts/NotoSans-Regular.ttf', 'fonts/NotoSans-Bold.ttf', 'fonts/NotoSans-Regular-latin.woff2', 'fonts/NotoSans-Bold-latin.woff2', 'assets/android-home-800.webp', 'assets/android-labs-800.webp', 'assets/android-settings-800.webp', 'fonts/NOTO-LICENSE.txt', 'fonts/PLUS-JAKARTA-SANS-LICENSE.txt', 'icons/favicon.ico']) {
  assert(existsSync(join(dist, path)), `Missing production asset: ${path}`);
}
const cssFiles = readdirSync(join(dist, '_astro')).filter((name) => name.endsWith('.css'));
assert(cssFiles.length > 0, 'Missing compiled CSS');
assert(cssFiles.some((name) => readFileSync(join(dist, '_astro', name), 'utf8').includes('Noto Sans')), 'Compiled CSS does not contain Noto Sans');
assert(cssFiles.some((name) => readFileSync(join(dist, '_astro', name), 'utf8').includes('Plus Jakarta Sans')), 'Compiled CSS does not contain Plus Jakarta Sans');
console.log(`PRODUCTION_BUILD_VERIFIED html=${htmlFiles.length} searchIndex=3-languages assets=local`);

// Inspect rendered guidance in every locale, not just source strings or route existence.
for (const [route, term, recovery] of [
  ['local-data', 'Inside the app', 'previous encrypted generation'],
  ['pt-br/local-data', 'Dentro do app', 'geração anterior criptografada'],
  ['es/local-data', 'Dentro de la app', 'generación anterior cifrada'],
]) {
  const html = readFileSync(join(dist, route, 'index.html'), 'utf8');
  assert(!html.includes('[object Object]'), `${route}: object rendered as text`);
  assert(html.includes(term) && html.includes(recovery), `${route}: deletion guidance missing`);
}
