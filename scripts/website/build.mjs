import { copyFile, cp, mkdir, readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const [outputDirectory, releaseFile] = process.argv.slice(2);
if (!outputDirectory) {
    throw new Error('Usage: node scripts/website/build.mjs <output-directory> [releases.json]');
}

const repository = process.env.GITHUB_REPOSITORY
    ? `https://github.com/${process.env.GITHUB_REPOSITORY}`
    : 'https://github.com/FireworkSky/tML-Pocket-Launcher';
const site = new URL('../../website/', import.meta.url);
const output = resolve(outputDirectory);
const dateFormat = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
});
const htmlEntities = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

function escapeHtml(value) {
    return value.replace(/[&<>"']/g, character => htmlEntities[character]);
}

function releaseUrl(release) {
    return `${repository}/releases/tag/${encodeURIComponent(release.tag_name)}`;
}

const editions = [
    {
        locale: 'zh-CN', language: '简体中文', file: 'index.html', stable: '正式版', preview: '预览版', notes: '查看发行说明',
        download: '下载 APK', choose: '选择 APK', date: iso => iso.replaceAll('-', '.'),
    },
    {
        locale: 'en', language: 'English', file: 'en.html', stable: 'Stable release', preview: 'Prerelease', notes: 'Release notes',
        download: 'Download APK', choose: 'Choose an APK',
        date: iso => new Intl.DateTimeFormat('en-US', { dateStyle: 'medium', timeZone: 'UTC' }).format(new Date(iso)),
    },
];

function releaseAnnouncement(release, edition) {
    const sections = (release.body ?? '').replace(/\r\n/g, '\n').split(/^## /m).slice(1);
    const localized = sections.find(section => section.startsWith(edition.language + '\n'));
    return {
        date: dateFormat.format(new Date(release.published_at)),
        category: release.prerelease ? edition.preview : edition.stable,
        title: release.name?.trim() || release.tag_name,
        body: localized?.slice(edition.language.length).trim() ?? '',
        links: [{ label: edition.notes, url: releaseUrl(release) }],
    };
}

function renderReleaseBlock(block) {
    const inline = text => escapeHtml(text).replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>').replace(/`([^`]+)`/g, '<code>$1</code>');
    if (block.startsWith('### ')) return `<h4>${inline(block.slice(4))}</h4>`;
    const lines = block.split('\n');
    if (lines.every(line => line.startsWith('- '))) {
        return `<ul>${lines.map(line => `<li>${inline(line.slice(2))}</li>`).join('')}</ul>`;
    }
    return `<p>${inline(block)}</p>`;
}

function renderAnnouncement(item, edition, first) {
    const isRelease = item.category === edition.stable || item.category === edition.preview;
    const blocks = (item.body ?? '').split(/\n\s*\n/).filter(Boolean);
    const links = item.links.map(({ label, url }) => {
        if (new URL(url).protocol !== 'https:') throw new Error('Announcement links must use HTTPS');
        return `<a class="text-link" href="${escapeHtml(url)}">${escapeHtml(label)} <span aria-hidden="true">↗</span></a>`;
    });
    if (!/^\d{4}-\d{2}-\d{2}$/.test(item.date)) throw new Error('Invalid announcement date');
    return `
                    <details class="news-item" data-kind="${isRelease ? 'release' : 'development'}"${first ? ' open' : ''}>
                      <summary>
                        <span class="news-meta">
                            <time datetime="${item.date}">${edition.date(item.date)}</time>
                            <span>${escapeHtml(item.category)}</span>
                        </span>
                        <h3>${escapeHtml(item.title)}</h3>
                      </summary>
                        <div class="news-body">
                            ${blocks.map(block => isRelease ? renderReleaseBlock(block) : `<p>${escapeHtml(block)}</p>`).join('')}
                            ${links.join(' ')}
                        </div>
                    </details>`;
}

function replaceSection(html, section, content) {
    const start = `<!-- ${section}:start -->`;
    const end = `<!-- ${section}:end -->`;
    const from = html.indexOf(start);
    const to = html.indexOf(end, from + start.length);
    if (from === -1 || to === -1) {
        throw new Error(`Missing HTML markers for ${section}`);
    }
    return html.slice(0, from) + content + html.slice(to + end.length);
}

const rawReleases = releaseFile
    ? JSON.parse((await readFile(releaseFile, 'utf8')).replace(/^\uFEFF/, '')).flat()
    : [];
const releases = rawReleases
    .filter(release => !release.draft && release.published_at)
    .sort((first, second) => Date.parse(second.published_at) - Date.parse(first.published_at));

const downloadable = releases
    .map(release => ({
        release,
        apks: release.assets.filter(asset => asset.state === 'uploaded' && /\.apk$/i.test(asset.name)),
    }))
    .filter(({ apks }) => apks.length > 0);
const preferred = downloadable.find(({ release }) => !release.prerelease) ?? downloadable[0];

function addDownload(html, edition) {
    const { release, apks } = preferred;
    const arm64 = apks.filter(asset => /arm64|aarch64/i.test(asset.name));
    const apk = apks.length === 1 ? apks[0] : arm64.length === 1 ? arm64[0] : undefined;
    const url = apk
        ? `${repository}/releases/download/${encodeURIComponent(release.tag_name)}/${encodeURIComponent(apk.name)}`
        : releaseUrl(release);
    const label = apk ? edition.download : edition.choose;
    const button = `<a class="button primary" href="${url}">${label} <span aria-hidden="true">${apk ? '↓' : '↗'}</span></a>`;
    const version = `${release.prerelease ? edition.preview : edition.stable} · ${escapeHtml(release.tag_name)}`;
    html = replaceSection(html, 'download', button);
    return replaceSection(html, 'install', `<p>${version}</p>\n                ${button}`);
}

await mkdir(output, { recursive: true });
await cp(new URL('assets/', site), resolve(output, 'assets'), { recursive: true });
await copyFile(new URL('styles.css', site), resolve(output, 'styles.css'));
await copyFile(new URL('language.js', site), resolve(output, 'language.js'));
await copyFile(new URL('liquid-glass.js', site), resolve(output, 'liquid-glass.js'));
await writeFile(resolve(output, '.nojekyll'), '');
const editorial = JSON.parse(await readFile(new URL('announcements.json', site), 'utf8'));
for (const edition of editions) {
    const template = await readFile(new URL(edition.file, site), 'utf8');
    const items = [...releases.slice(0, 8).map(release => releaseAnnouncement(release, edition)), ...editorial[edition.locale]]
        .sort((a, b) => b.date.localeCompare(a.date));
    const html = replaceSection(template, 'announcements', items.map((item, index) => renderAnnouncement(item, edition, index === 0)).join(''));
    const feed = items.map(item => item.category === edition.stable || item.category === edition.preview
        ? { ...item, body: item.body.replace(/^### /gm, '').replace(/^- /gm, '• ').replace(/\*\*|`/g, '') }
        : item);
    await writeFile(resolve(output, `news-${edition.locale}.json`), JSON.stringify(feed));
    await writeFile(resolve(output, edition.file), preferred ? addDownload(html, edition) : html);
}
