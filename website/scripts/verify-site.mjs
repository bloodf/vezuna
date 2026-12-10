import assert from 'node:assert/strict';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, relative } from 'node:path';

const root = process.cwd();
const dist = join(root, 'dist');
const routes = [
  '/', '/pt-br', '/es', '/support', '/pt-br/support', '/es/support', '/privacy', '/notices',
  '/docs', '/docs/getting-started', '/docs/lab-records', '/docs/medications-reminders-exports',
  '/docs/privacy-and-data', '/docs/offline-models', '/docs/developers',
  '/pt-br/docs', '/pt-br/docs/getting-started', '/es/docs', '/es/docs/getting-started',
  '/open-source', '/screens', '/how-it-works', '/local-data',
  '/pt-br/open-source', '/pt-br/screens', '/pt-br/how-it-works', '/pt-br/local-data',
  '/es/open-source', '/es/screens', '/es/how-it-works', '/es/local-data',
];
const expectedLang = (route) => route.startsWith('/pt-br') ? 'pt-BR' : route.startsWith('/es') ? 'es' : 'en';
const htmlFile = (route) => join(dist, route === '/' ? 'index.html' : `${route.replace(/^\//, '')}/index.html`);
const fileForUrl = (url) => {
  const path = url.replace(/^\//, '');
  if (!path) return join(dist, 'index.html');
  if (/\.[a-z0-9]+$/i.test(path)) return join(dist, path);
  return join(dist, path.replace(/\/$/, ''), 'index.html');
};
const requiredText = {
  '/': ['Keep your household’s health records on your phone.', 'Completely free', 'No ads', 'No stable release has been published', 'Android 8.0', 'iOS 18.5', 'does not diagnose', 'never depend on AI', 'screen-en-today-800.webp', 'screen-en-ai-800.webp'],
  '/pt-br': ['Guarde os registros de saúde da família no seu celular.', 'Totalmente gratuito', 'Sem anúncios', 'Nenhuma versão estável foi publicada', 'Não diagnostica', 'screen-pt-today-800.webp', 'screen-pt-ai-800.webp'],
  '/es': ['Guarda los registros de salud de tu familia en tu teléfono.', 'Totalmente gratis', 'Sin anuncios', 'No se ha publicado una versión estable', 'No diagnostica'],
  '/docs/developers': ['JDK 17', 'Android SDK API 37', 'iOS 26 SDK', 'EAS Submit', 'app.vezuna'],
  '/docs/privacy-and-data': ['same device key', 'passphrase', 'App lock', 'Denying health permissions', 'Vercel'],
  '/privacy': ['Vezuna privacy policy', 'Publisher and contact', 'Vercel hosts the website'],
  '/support': ['GitHub private vulnerability reporting', 'Never attach actual medical documents'],
  '/open-source': [
    'The app source is MIT licensed',
    'MIT license covers',
    'does not cover',
    'SIL Open Font License 1.1',
    'ML Kit Terms of Service',
    'Llamatik',
    'github.com/bloodf/vezuna',
    'No stable release has been published',
  ],
  '/pt-br/open-source': ['O código do app é MIT', 'Nenhuma versão estável foi publicada'],
  '/es/open-source': ['El código de la app es MIT', 'No se ha publicado ninguna versión estable'],
  '/screens': ['Every capture on this page came from the real app', 'screen-en-today-800.webp', 'screen-en-records-800.webp', 'screen-en-care-800.webp', 'screen-en-trends-800.webp', 'screen-en-ai-800.webp', 'screen-en-dark-800.webp'],
  '/pt-br/screens': ['Todas as capturas desta página saíram do app real', 'screen-pt-today-800.webp', 'screen-pt-records-800.webp', 'screen-pt-care-800.webp', 'screen-pt-trends-800.webp', 'screen-pt-ai-800.webp', 'screen-pt-dark-800.webp'],
  '/how-it-works': ['A report becomes a record only after you check it', 'twelve characters', '24 MB'],
  '/local-data': ['AES-256', 'Android Keystore', 'CryptoKit', 'INTERNET permission', 'No independent security audit'],
};

assert(existsSync(dist), 'dist is missing; run pnpm run build first');
const documents = new Map();
for (const route of routes) {
  const file = htmlFile(route);
  assert(existsSync(file), `Missing route: ${route}`);
  const html = readFileSync(file, 'utf8');
  documents.set(route, html);
  assert(html.includes(`<html lang="${expectedLang(route)}"`), `Wrong language metadata: ${route}`);
  assert(html.includes('<main'), `Missing main landmark: ${route}`);
  assert(html.includes('rel="canonical"'), `Missing canonical: ${route}`);
  assert(html.includes('property="og:image"'), `Missing social preview: ${route}`);
  assert(html.includes('/fonts/NotoSans-Regular-latin.woff2'), `Missing local font preload: ${route}`);
  assert(!/TODO:|PLACEHOLDER|lorem ipsum|example\.com|US\$\s?9[.,]99/i.test(html), `Placeholder or stale price content: ${route}`);
  for (const text of requiredText[route] ?? []) assert(html.includes(text), `Missing required claim on ${route}: ${text}`);
  for (const image of html.matchAll(/<img\b[^>]*>/g)) assert(/\balt="[^"]*"/.test(image[0]), `Missing image alt on ${route}`);
}

let checkedLinks = 0;
for (const [route, html] of documents) {
  for (const match of html.matchAll(/\b(?:href|src)="([^"]+)"/g)) {
    const original = match[1];
    if (/^(?:mailto:|tel:|data:|javascript:)/.test(original)) continue;
    if (/^https?:\/\//.test(original) && !original.startsWith('https://vezuna.app')) continue;
    const local = original.startsWith('https://vezuna.app') ? original.slice('https://vezuna.app'.length) : original;
    const [withoutHash, hash] = local.split('#');
    const path = withoutHash.split('?')[0];
    if (!path && hash) {
      assert(html.includes(`id="${hash}"`), `Missing same-page anchor ${hash} on ${route}`);
      checkedLinks++;
      continue;
    }
    if (!path || !path.startsWith('/')) continue;
    const file = fileForUrl(path);
    assert(existsSync(file), `Broken internal link on ${route}: ${original} -> ${relative(root, file)}`);
    if (hash && file.endsWith('.html')) {
      const target = readFileSync(file, 'utf8');
      assert(target.includes(`id="${hash}"`), `Missing target anchor ${hash} in ${path}`);
    }
    checkedLinks++;
  }
}

for (const fileName of ['sitemap-index.xml', 'sitemap-0.xml', 'robots.txt', 'site.webmanifest']) {
  assert(existsSync(join(dist, fileName)), `Missing ${fileName}`);
}
assert(existsSync(join(dist, 'pagefind/pagefind-component-ui.js')), 'Missing Pagefind UI');
assert(existsSync(join(dist, 'pagefind/pagefind-component-ui.css')), 'Missing Pagefind styles');
assert(existsSync(join(dist, '404.html')), 'Missing custom 404');
const sitemap = readFileSync(join(dist, 'sitemap-0.xml'), 'utf8');
for (const route of routes) {
  const canonical = `https://vezuna.app${route === '/' ? '/' : route}`;
  assert(sitemap.includes(`<loc>${canonical}</loc>`), `Missing sitemap route: ${canonical}`);
}
const allHtml = [...documents.values()].join('\n');
assert(!/apps\.apple\.com|play\.google\.com\/store|googletagmanager|google-analytics/.test(allHtml), 'Unverified store or analytics action found');
console.log(`SITE_CONTENT_VERIFIED routes=${routes.length} internalLinks=${checkedLinks} languages=3`);
