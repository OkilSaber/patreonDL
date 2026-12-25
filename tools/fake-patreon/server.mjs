// Faux Patreon pour tester l'app sur l'émulateur sans compte réel.
// Usage : node tools/fake-patreon/server.mjs [dossier contenant hls/ et sample.mp4]
// Build : gradlew :app:installDebug -PpatreonBaseUrl=http://10.0.2.2:8787
import { createServer } from 'node:http';
import { readFileSync, existsSync } from 'node:fs';
import { join, normalize } from 'node:path';
import { createHash } from 'node:crypto';
import { deflateSync, crc32 } from 'node:zlib';

// PNG plein d'une couleur dérivée du chemin, pour distinguer les médias à l'œil.
function colorPng(path, size) {
  let hash = 0;
  for (const c of path) hash = (hash * 31 + c.charCodeAt(0)) >>> 0;
  const rgb = [hash & 255, (hash >> 8) & 255, (hash >> 16) & 255];
  const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type), data]);
    const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
    const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(body));
    return Buffer.concat([len, body, crc]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(size, 0); header.writeUInt32BE(size, 4); header[8] = 8; header[9] = 2;
  const row = Buffer.concat([Buffer.from([0]), Buffer.alloc(size * 3).map((_, i) => rgb[i % 3])]);
  const raw = Buffer.concat(Array.from({ length: size }, () => row));
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', header), chunk('IDAT', deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

// ZIP sans compression ; les noms sont donnés en octets pour simuler un encodage japonais.
function zip(entries) {
  const parts = [], central = [];
  let offset = 0;
  for (const [name, data] of entries) {
    const head = Buffer.alloc(30);
    head.writeUInt32LE(0x04034b50, 0); head.writeUInt16LE(20, 4);
    head.writeUInt32LE(crc32(data), 14); head.writeUInt32LE(data.length, 18); head.writeUInt32LE(data.length, 22);
    head.writeUInt16LE(name.length, 26);
    const dir = Buffer.alloc(46);
    dir.writeUInt32LE(0x02014b50, 0); dir.writeUInt16LE(20, 4); dir.writeUInt16LE(20, 6);
    dir.writeUInt32LE(crc32(data), 16); dir.writeUInt32LE(data.length, 20); dir.writeUInt32LE(data.length, 24);
    dir.writeUInt16LE(name.length, 28); dir.writeUInt32LE(offset, 42);
    parts.push(head, name, data); central.push(dir, name);
    offset += 30 + name.length + data.length;
  }
  const directory = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0); end.writeUInt16LE(entries.length, 8); end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(directory.length, 12); end.writeUInt32LE(offset, 16);
  return Buffer.concat([...parts, directory, end]);
}

const MEDIA = process.argv[2] ?? '';
const SLOW_MS = Number(process.env.SLOW_MS ?? 700);
const BASE = 'http://10.0.2.2:8787';
const log = [];
let expired = false;

const campaigns = [
  { id: 'c1', name: 'Atelier Mira', free: false, posts: 3 },
  { id: 'c2', name: 'Noctua Games', free: false, posts: 45 },
  { id: 'c3', name: 'Le très long nom de créateur qui ne tient jamais sur une seule ligne de téléphone', free: true, posts: 2 },
];

const media = (id, url, name, extra = {}) => ({ id, type: 'media', attributes: { download_url: url, file_name: name, ...extra } });

function postsFor(campaign) {
  return Array.from({ length: campaign.posts }, (_, i) => {
    const id = `${campaign.id}p${i + 1}`;
    const date = new Date(Date.UTC(2026, 9, 28) - i * 86400000).toISOString();
    const attrs = {
      title: `${i === 0 ? 'Carnet / route' : 'Post'} n°${i + 1}`,
      published_at: date,
      url: `${BASE}/posts/${id}`,
      content: `<p>Texte du post <strong>${i + 1}</strong>.</p><figure><img src="${BASE}/cdn/${id}/inline.png?token=${Date.now()}"></figure>`,
      current_user_can_view: !(campaign.id === 'c1' && i === 1),
    };
    const rel = {
      images: { data: [{ id: `${id}i`, type: 'media' }] },
      attachments_media: { data: [{ id: `${id}a`, type: 'media' }] },
    };
    const included = [
      media(`${id}i`, `${BASE}/cdn/${id}/image.png?token=${Date.now()}`, 'image.png', { image_urls: { thumbnail_large: `${BASE}/cdn/${id}/thumb.png`, default: `${BASE}/cdn/${id}/image.png?preview=1` } }),
      media(`${id}a`, `${BASE}/cdn/${id}/notes.pdf?token=${Date.now()}`, 'notes.pdf'),
    ];
    if (campaign.id === 'c1' && i === 0) {
      attrs.post_file = { url: `${BASE}/hls/master.m3u8`, name: 'film.mp4', media_id: 901 };
      attrs.embed = { url: 'https://youtu.be/exemple' };
    }
    if (campaign.id === 'c1' && i === 2) {
      attrs.post_file = { url: `${BASE}/drm/master.m3u8`, name: 'protege.mp4', media_id: 902 };
      rel.audio = { data: { id: `${id}s`, type: 'media' } };
      included.push(media(`${id}s`, `${BASE}/cdn/${id}/piste.mp3`, 'piste.mp3'));
    }
    if (campaign.id === 'c3' && i === 0) {
      rel.attachments_media.data.push({ id: `${id}v`, type: 'media' });
      included.push(media(`${id}v`, `${BASE}/video/sample.mp4`, '216a2ff0576526343abef34c7d1e12c5.mp4'));
    }
    if (campaign.id === 'c3' && i === 1) {
      rel.attachments_media.data.push({ id: `${id}z`, type: 'media' });
      included.push(media(`${id}z`, `${BASE}/cdn/${id}/pack.zip`, 'pack illustrations.zip', { mimetype: 'application/zip' }));
    }
    if (campaign.id === 'c2' && i === 0) {
      attrs.post_file = { url: `${BASE}/video/sample.mp4`, name: 'direct.mp4', media_id: 903 };
    }
    return { post: { id, type: 'post', attributes: attrs, relationships: rel }, included };
  });
}

function json(res, value, status = 200) {
  res.writeHead(status, { 'Content-Type': 'application/vnd.api+json' });
  res.end(JSON.stringify(value));
}

function sendFile(res, path, type) {
  if (!MEDIA || !existsSync(path)) {
    res.writeHead(404);
    res.end();
    return;
  }
  res.writeHead(200, { 'Content-Type': type });
  res.end(readFileSync(path));
}

createServer((req, res) => {
  const url = new URL(req.url, BASE);
  const path = url.pathname;
  if (url.pathname === '/__expire') { expired = url.searchParams.get('on') !== '0'; res.end('ok'); return; }
  const hasSession = !expired && (req.headers.cookie ?? '').includes('session_id=fake-session');
  log.push(`${req.method} ${path} cookie=${hasSession}`);
  console.log(log.at(-1));

  if (path === '/login' && req.method === 'POST') {
    res.writeHead(302, { 'Set-Cookie': 'session_id=fake-session; Path=/; HttpOnly', Location: '/home' });
    res.end();
    return;
  }
  if (path === '/login' || path === '/home') {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
    res.end(`<!doctype html><meta name=viewport content="width=device-width"><h1>Faux Patreon</h1>
      <form method=post action=/login><button style="font-size:28px;padding:40px;width:100%">Connexion</button></form>`);
    return;
  }
  if (path === '/api/current_user') {
    if (!hasSession) return json(res, { errors: [{ code: 401 }] }, 401);
    return json(res, {
      data: {
        id: 'u1', type: 'user',
        relationships: { active_memberships: { data: campaigns.map((c) => ({ id: `m${c.id}`, type: 'member' })) } },
      },
      included: campaigns.flatMap((c) => [
        { id: `m${c.id}`, type: 'member', attributes: { is_free_member: c.free }, relationships: { campaign: { data: { id: c.id, type: 'campaign' } } } },
        { id: c.id, type: 'campaign', attributes: { name: c.name, url: `${BASE}/${c.id}` } },
      ]),
    });
  }
  if (path === '/api/posts') {
    if (!hasSession) return json(res, {}, 401);
    const campaign = campaigns.find((c) => c.id === url.searchParams.get('filter[campaign_id]'));
    const all = postsFor(campaign);
    if (url.searchParams.get('sort') === 'published_at') all.reverse();
    const offset = Number(url.searchParams.get('page[cursor]') ?? 0);
    const slice = all.slice(offset, offset + 20);
    const next = offset + 20 < all.length ? url.pathname + '?' + (() => {
      const q = new URLSearchParams(url.searchParams); q.set('page[cursor]', String(offset + 20)); return q;
    })() : null;
    return json(res, {
      data: slice.map((p) => p.post),
      included: slice.flatMap((p) => p.included),
      meta: { pagination: { total: all.length } },
      ...(next ? { links: { next: BASE + next } } : {}),
    });
  }
  const shop = path.match(/^\/api\/campaigns\/(\w+)\/products$/);
  if (shop) {
    if (shop[1] !== 'c1') return json(res, {}, 404);
    return json(res, {
      data: [
        { id: 's1', type: 'product-variant', attributes: { name: 'Pack de brosses', description: '<p>Pack</p>', access_metadata: [{ access_created_at: '2026-01-01' }] }, relationships: { content_media: { data: [{ id: 'sm1', type: 'media' }] } } },
        { id: 's2', type: 'product-variant', attributes: { name: 'Non acheté', access_metadata: [] }, relationships: { content_media: { data: [{ id: 'sm2', type: 'media' }] } } },
      ],
      included: [
        media('sm1', `${BASE}/cdn/shop/brosses.zip`, 'brosses.zip', { mimetype: 'application/zip' }),
        media('sm2', `${BASE}/cdn/shop/interdit.zip`, 'interdit.zip', { mimetype: 'application/zip' }),
      ],
    });
  }
  if (path === '/drm/master.m3u8') {
    res.writeHead(200, { 'Content-Type': 'application/x-mpegURL' });
    res.end('#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI="skd://k",KEYFORMAT="com.apple.streamingkeydelivery"\n');
    return;
  }
  if (path.startsWith('/hls/')) {
    if (req.headers.referer !== `${BASE}/`) console.log(`REFERER MANQUANT sur ${path} : ${req.headers.referer}`);
    const file = normalize(path.slice(5)).replace(/^(\.\.[/\\])+/, '');
    return sendFile(res, join(MEDIA, 'hls', file), file.endsWith('.m3u8') ? 'application/x-mpegURL' : 'video/mp2t');
  }
  if (path === '/repos/OkilSaber/patreonDL/releases/latest') {
    // Fausse release : update.apk dans le dossier des médias, annoncée en 9.9.9.
    const apk = join(MEDIA, 'update.apk');
    if (!existsSync(apk)) return json(res, {}, 404);
    const data = readFileSync(apk);
    return json(res, {
      tag_name: 'v9.9.9',
      assets: [{ name: 'PatreonDL-9.9.9.apk', size: data.length, digest: `sha256:${createHash('sha256').update(data).digest('hex')}`, browser_download_url: `${BASE}/update.apk` }],
    });
  }
  if (path === '/update.apk') return sendFile(res, join(MEDIA, 'update.apk'), 'application/vnd.android.package-archive');
  if (path === '/video/sample.mp4') return sendFile(res, join(MEDIA, 'sample.mp4'), 'video/mp4');
  if (path.startsWith('/cdn/')) {
    setTimeout(() => {
      if (path.endsWith('/pack.zip')) {
        const dir = Buffer.from([0x89, 0xe6, 0x91, 0x9c, 0x2f, 0x8a, 0x47]); // « 画像/絵 » en Shift-JIS
        const entries = Array.from({ length: 11 }, (_, n) => [Buffer.concat([dir, Buffer.from(`${n + 1}.png`)]), colorPng(`zip${n * 7919}`, 400)]);
        if (existsSync(join(MEDIA, 'sample.mp4'))) entries.push([Buffer.from('film.mp4'), readFileSync(join(MEDIA, 'sample.mp4'))]);
        res.writeHead(200, { 'Content-Type': 'application/zip' });
        return res.end(zip(entries));
      }
      if (path.endsWith('.mp3') && MEDIA) return sendFile(res, join(MEDIA, 'sample.mp3'), 'audio/mpeg');
      res.writeHead(200, { 'Content-Type': path.endsWith('.png') ? 'image/png' : 'application/octet-stream' });
      res.end(path.endsWith('.png') ? colorPng(path, path.includes('thumb') ? 120 : 600) : `contenu de ${path}\n`);
    }, SLOW_MS);
    return;
  }
  res.writeHead(404);
  res.end();
}).listen(8787, () => console.log('Faux Patreon sur :8787'));
