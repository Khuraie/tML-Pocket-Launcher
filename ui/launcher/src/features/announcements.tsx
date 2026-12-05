import { ItemGrid } from '../components/item-grid';
import { useEffect, useState } from 'react';
import { Button } from '../components/ui';
import { useTranslation, type LauncherLocale } from '../i18n';
import './announcements.css';

interface Announcement {
  date: string;
  category: string;
  title: string;
  body: string;
  links: { label: string; url: string }[];
}

const site = 'https://fireworksky.github.io/tML-Pocket-Launcher/';
const refreshInterval = 60_000;

function isFeed(value: unknown): value is Announcement[] {
  return (
    Array.isArray(value) &&
    value.every(
      (item) =>
        item &&
        typeof item.date === 'string' &&
        /^\d{4}-\d{2}-\d{2}$/.test(item.date) &&
        typeof item.title === 'string' &&
        typeof item.category === 'string' &&
        typeof item.body === 'string' &&
        Array.isArray(item.links) &&
        item.links.every(
          (link: Announcement['links'][number]) =>
            link &&
            typeof link.label === 'string' &&
            typeof link.url === 'string' &&
            /^https:\/\//i.test(link.url),
        ),
    )
  );
}

function readCache(key: string) {
  try {
    const cached: unknown = JSON.parse(localStorage.getItem(key) ?? 'null');
    if (isFeed(cached)) return cached;
  } catch {
    /* Storage may be unavailable. */
  }
  return null;
}

export function Announcements() {
  const { locale } = useTranslation();
  const feedLocale = locale === 'zh-CN' ? locale : 'en';
  return <NewsPanel key={feedLocale} locale={feedLocale} />;
}

function NewsPanel({ locale }: { locale: LauncherLocale }) {
  const { t } = useTranslation();
  const cacheKey = 'launcher.news.v1.' + locale;
  const [items, setItems] = useState(() => readCache(cacheKey));
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const retry = () => setAttempt((value) => value + 1);

  useEffect(() => {
    let disposed = false;
    let active: AbortController | undefined;
    async function sync() {
      if (document.hidden || active || disposed) return;
      active = new AbortController();
      const timeout = window.setTimeout(() => active?.abort(), 12000);
      try {
        // A minute-specific URL also refreshes the GitHub Pages CDN entry.
        const url = site + 'news-' + locale + '.json?v=' + Math.floor(Date.now() / refreshInterval);
        const response = await fetch(url, {
          signal: active.signal,
          cache: 'no-store',
          credentials: 'omit',
          redirect: 'error',
        });
        if (!response.ok) throw new Error('News unavailable');
        const data: unknown = await response.json();
        if (!isFeed(data)) throw new Error('Invalid news feed');
        if (disposed) return;
        setItems(data);
        setFailed(false);
        try {
          localStorage.setItem(cacheKey, JSON.stringify(data));
        } catch {
          /* Optional offline cache. */
        }
      } catch {
        if (!disposed) setFailed(true);
      } finally {
        window.clearTimeout(timeout);
        active = undefined;
      }
    }
    void sync();
    const timer = window.setInterval(sync, refreshInterval);
    document.addEventListener('visibilitychange', sync);
    window.addEventListener('online', sync);
    return () => {
      disposed = true;
      active?.abort();
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', sync);
      window.removeEventListener('online', sync);
    };
  }, [locale, cacheKey, attempt]);

  return (
    <section className="panel launcher-news">
      <div className="launcher-news-body">
        <article className="local-update-note">
          <h3>{t('轻磨砂控件更新')}</h3>
          <p>{t('更新日期')} · <time dateTime="2026-12-03">2026-12-03</time></p>
          <h4>{t('更新内容')}</h4>
          <ul>
            <li>{t('普通控件使用轻磨砂底色，默认透明度为 10%。')}</li>
            <li>{t('控件模糊跟随背景模糊滑杆，取其数值的 35%，上限为 8px。')}</li>
            <li>{t('侧栏保留玻璃选中效果，开关采用纯色轨道和滑块。')}</li>
          </ul>
        </article>
        <Button className="quiet-action" onClick={retry}>
          {t('刷新公告')}
        </Button>
        {failed && (
          <p role="status">
            {items
              ? t('同步失败，正在显示上次保存的公告。')
              : t('无法获取公告，请检查网络后重试。')}
          </p>
        )}
        {!failed && !items && <p role="status">{t('正在获取公告…')}</p>}
        {items?.length === 0 && <p>{t('暂无更新公告。')}</p>}
        {items && (
          <ItemGrid items={items} minWidth={360}>
            {(item, index) => (
              <article key={item.date + '-' + index}>
                <small>
                  <time dateTime={item.date}>{item.date}</time> · {item.category}
                </small>
                <h3>{item.title}</h3>
                {item.body && <p>{item.body}</p>}
                {item.links.map((link) => (
                  <a key={link.url} href={link.url}>
                    {link.label}
                  </a>
                ))}
              </article>
            )}
          </ItemGrid>
        )}
      </div>
    </section>
  );
}
