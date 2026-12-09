import { releaseInfo, releaseChannel } from '../../domain/tml-release';
import './terraria-library.css';
import { LabeledSelect, Select } from '../../components/form-controls';
import { useEffect, useRef, useState } from 'react';
import { Badge, Button } from '../../components/ui';
import { useTranslation } from '../../i18n';
import { nativeRequest } from '../../native/bridge';
import type { TerrariaSource } from '../../native/models';
import { useLauncher } from '../../state/launcher';
import { useGameActions } from '../game-actions';
import { NativeReleaseCatalog } from './release-catalog';
import { useNativeActions } from './actions';

const editions = [
  { source: 'steam', label: 'Steam' },
  { source: 'gog', label: 'GOG' },
  { source: 'android', label: 'Android 版' },
] as const;

function EditionIcon({ name }: { name: 'login' | 'folder' | 'lock' | 'unlock' }) {
  const mask = `url('./edition-icons/${name}.svg') center / contain no-repeat`;
  return <span aria-hidden="true" className="edition-action-icon" style={{ mask, WebkitMask: mask }} />;
}

export function NativeGamesPage() {
  const { t } = useTranslation();
  const { nativeState, accounts } = useGameActions();
  const launcher = useLauncher();
  const { openDialog, closeDialog, notify } = launcher;
  const { importFile, installedVersions } = useNativeActions(launcher);
  const [library, setLibrary] = useState<'terraria' | 'tml'>('terraria');
  const [gogAccount, setGogAccount] = useState<{ phase: string; owned: boolean } | null>(null);
  const gogOwned = gogAccount?.phase === 'ready' && gogAccount.owned;
  const openingGog = useRef(false);
  const [gogPending, setGogPending] = useState(false);
  const openStoreAccount = async (source: 'steam' | 'gog') => {
    if (source === 'steam' || gogAccount?.phase === 'ready') {
      accounts(source);
      return;
    }
    if (openingGog.current) return;
    openingGog.current = true;
    setGogPending(true);
    try {
      const authorized = await nativeRequest('store.gog.authorize');
      if (authorized !== false) accounts('gog');
    } catch (failure) {
      notify(t(failure instanceof Error ? failure.message : 'GOG 登录失败'));
    } finally {
      openingGog.current = false;
      setGogPending(false);
    }
  };
  useEffect(() => {
    type Status = { phase: string; owned: boolean };
    let initial = true;
    const update = (account: Status) => setGogAccount(account);
    const changed = (event: Event) => { initial = false; update((event as CustomEvent<Status>).detail); };
    window.addEventListener('launcher:gog-account', changed);
    void nativeRequest<{ gog: Status }>('store.status').then(({ gog }) => { if (initial) update(gog); }).catch(() => {});
    return () => { initial = false; window.removeEventListener('launcher:gog-account', changed); };
  }, []);
  const [inspection, setInspection] = useState<MobileTerrariaResult>();
  const [inspectFailed, setInspectFailed] = useState(false);
  const useInFlight = useRef(false);
  const [starting, setStarting] = useState(false);
  const compatible = inspection?.targetTml ? inspection.packages.filter(pkg => pkg.status === 'unity') : [];
  const detected = compatible.find(pkg => pkg.packageName === nativeState?.androidPackage) ?? compatible[0] ?? inspection?.packages[0];
  useEffect(() => {
    if (library !== 'terraria') return;
    let generation = 0;
    const inspect = async () => {
      if (document.hidden) return;
      const request = ++generation;
      try {
        const result = await nativeRequest<MobileTerrariaResult>('terraria.mobile.inspect');
        if (request !== generation) return;
        setInspection(result);
        setInspectFailed(false);
      } catch {
        if (request === generation) {
          setInspection(undefined);
          setInspectFailed(true);
        }
      }
    };
    void inspect();
    window.addEventListener('focus', inspect);
    document.addEventListener('visibilitychange', inspect);
    return () => {
      generation++;
      window.removeEventListener('focus', inspect);
      document.removeEventListener('visibilitychange', inspect);
    };
  }, [library, nativeState?.packageRevision]);
  const availableVersions = nativeState?.installedVersions?.filter((version) => version.available) ?? [];
  const selectedVersion = availableVersions.find((version) => version.active);
  const [switchingVersion, setSwitchingVersion] = useState(false);
  const currentTml = selectedVersion?.version
    ?? (nativeState?.installedVersions ? undefined : nativeState?.tml);
  const currentRelease = releaseInfo(currentTml);
  const hasInstalledTml = availableVersions.length > 0 || Boolean(currentTml);
  const versionStatus = !nativeState ? '正在读取已安装版本…'
    : hasInstalledTml ? '尚未选择启动版本' : '尚未安装 tModLoader';
  const installedEditions = nativeState?.installedTerraria ?? [];
  const install = (source: TerrariaSource) => {
    if (source === 'android') {
      openDialog({
        title: t('Android 版'),
        description: t('本机 Terraria 资源'),
        body: <MobileTerrariaInspection />,
      });
      return;
    }
    openDialog({
      title: t('安装 {source} 版 Terraria', { source: source === 'steam' ? 'Steam' : 'GOG' }),
      description: t(source === 'steam' ? 'Steam ZIP' : 'GOG Linux .sh'),
      actions: (
        <>
          <Button
            onClick={() => {
              closeDialog(false);
              importFile(source === 'steam' ? 'terraria-steam' : 'terraria-gog');
            }}
          >
            {t('导入资源')}
          </Button>
          <Button
            variant="primary"
            onClick={() => {
              closeDialog(false);
              void openStoreAccount(source);
            }}
          >
            {t('登录并下载')}
          </Button>
        </>
      ),
    });
  };
  const useDetectedEdition = async () => {
    if (compatible.length > 1) {
      install('android');
      return;
    }
    if (!detected || !compatible.length || nativeState?.busy || useInFlight.current) return;
    useInFlight.current = true;
    setStarting(true);
    try {
      await nativeRequest('terraria.mobile.use', { packageName: detected.packageName });
      notify(t('首次启动游戏时初始化资源'));
    } catch (error) {
      notify(t(error instanceof Error ? error.message : String(error)));
    } finally {
      setStarting(false);
      useInFlight.current = false;
    }
  };
  const changeEdition = (
    method: 'terraria.select' | 'terraria.uninstall',
    source: TerrariaSource,
  ) => void nativeRequest(method, { source }).catch((error: Error) => notify(t(error.message)));

  return (
    <div className="native-games-workspace">
      <div className="native-game-library" data-library={library}>
        <div className="library-picker" role="group" aria-label={t('游戏资源')}>
          <Button
            aria-pressed={library === 'terraria'}
            onClick={() => setLibrary('terraria')}
          >
            Terraria
          </Button>
          <Button aria-pressed={library === 'tml'} onClick={() => setLibrary('tml')}>
            tModLoader
          </Button>
        </div>
        <section
          className="panel native-version-panel"
          aria-labelledby="terraria-library-title"
        >
          <div className="panel-header">
            <h2 id="terraria-library-title">{t('Terraria 游戏管理')}</h2>
          </div>
          <div className="native-versions version-list">
            <div className="terraria-editions">
              {editions.map(({ source, label }) => {
                const installed = installedEditions.find(
                  (edition) => edition.source === source,
                );
                const disabled = !nativeState || nativeState.busy;
                const android = source === 'android';
                const activeAndroid = !!detected && detected.packageName === nativeState?.androidPackage;
                const statusVersion = android ? detected?.version : installed?.version;
                return (
                  <article className="terraria-edition" data-edition={source} data-glass-opt-out="" key={source}>
                    <header className="edition-heading">
                      <h3><img className="edition-brand" src={source === 'android' ? './edition-icons/terraria-mobile-store.jpg' : `./edition-icons/${source}-brand.svg`} alt="" />{t(label)}</h3>
                      <div className="edition-status">
                        <span>{statusVersion || t(android && !inspection ? '未知版本' : '未安装')}</span>
                        <Button disabled={disabled} onClick={() => {
                          if (!installed) { install(source); return; }
                          openDialog({ title: t(label), description: installed.version,
                            body: <div className="native-stack">
                              {installed.active && <Badge>{t('当前使用')}</Badge>}
                              {installed.hasPeTextures && <Badge>{t('带 PE 纹理')}</Badge>}
                              {!android && !installed.active && <Button onClick={() => { closeDialog(false); changeEdition('terraria.select', source); }}>{t('使用此版本')}</Button>}
                              <Button onClick={() => { closeDialog(false); install(source); }}>{t(android ? '切换 Terraria 版本' : '重新安装')}</Button>
                              <Button onClick={() => openDialog({title: t('卸载 {source} 版 Terraria', {source: t(label)}), description: t('删除此版本的游戏资源。存档和模组会保留。'), actions: <><Button onClick={() => closeDialog()}>{t('取消')}</Button><Button onClick={() => { closeDialog(false); changeEdition('terraria.uninstall', source); }}>{t('卸载')}</Button></>})}>{t('卸载')}</Button>
                            </div> });
                        }}>{t(installed || android ? '管理' : '安装游戏')}</Button>
                      </div>
                    </header>
                    {source === 'android' ? (
                      <>
                        <Button className="edition-action edition-convert" disabled={disabled || starting || !compatible.length || (compatible.length === 1 && activeAndroid)} onClick={useDetectedEdition}>
                          <EditionIcon name={compatible.length ? 'unlock' : 'lock'} />
                          {t(compatible.length > 1 ? '切换 Terraria 版本' : activeAndroid ? '当前使用' : '使用 Android 版')}
                        </Button>
                        <small className="edition-hint" role="status">{t(inspectFailed ? '安装包检查失败，请重新检测' : !inspection ? '正在检查本机安装包…' : compatible.length ? (detected?.prepared ? 'Android 版资源已就绪' : '首次启动游戏时初始化资源') : inspection.status === 'not-installed' ? '本机未检测到支持的 Terraria 手机版。' : '此 APK 未包含 Terraria PE 转换配置。')}</small>
                      </>
                    ) : (
                      <>
                        <Button className="edition-action" disabled={disabled || (source === 'gog' && gogPending)} onClick={() => void openStoreAccount(source)}>
                          <EditionIcon name="login" />{source === 'gog' && gogOwned ? t('下载游戏资源') : `${t('登录')} ${label}`}
                        </Button>
                        <Button className="edition-action" disabled={disabled} onClick={() => importFile(source === 'steam' ? 'terraria-steam' : 'terraria-gog')}>
                          <EditionIcon name="folder" />{t('本地导入')}
                        </Button>
                      </>
                    )}
                  </article>
                );
              })}
            </div>
          </div>
        </section>
        <section
          className="panel native-version-panel"
          aria-labelledby="installed-versions-title"
        >
          <div className="panel-header">
            <h2 id="installed-versions-title">{t('tModLoader 版本')}</h2>
          </div>
          <div className="current-tml-version" aria-live="polite">
            <img src="./tml-official-large.png" alt="" width="72" height="72" />
            <div>
              <strong>{currentTml ? `tModLoader ${currentTml}` : t(versionStatus)}</strong>
              <div className="current-tml-meta">
                {currentTml && <><Badge tone="green">{t('当前版本')}</Badge><Badge>{t(releaseChannel(currentTml))}</Badge></>}
                {currentRelease && <span>{t('发布日期')} <time dateTime={currentRelease.published}>{currentRelease.published}</time></span>}
              </div>
            </div>
            <div className="current-tml-switch">
              {availableVersions.length > 0 && <Select
                label={t('切换 tModLoader 启动版本')}
                value={selectedVersion?.id ?? ''}
                options={[
                  ...(!selectedVersion ? [['', t('选择版本'), true] as const] : []),
                  ...availableVersions.map((version) => [version.id, version.version] as const),
                ]}
                disabled={switchingVersion || nativeState?.busy}
                onChange={async (id) => {
                  if (id === selectedVersion?.id || switchingVersion) return;
                  setSwitchingVersion(true);
                  try {
                    await nativeRequest('versions.select', { id });
                    notify(t('当前启动版本已切换。'));
                  } catch (error) {
                    notify(t(error instanceof Error ? error.message : '操作失败，请刷新后重试。'));
                  } finally {
                    setSwitchingVersion(false);
                  }
                }}
              />}
              {hasInstalledTml ? (
                <Button onClick={installedVersions}>{t('版本管理')}</Button>
              ) : nativeState && (
                <Button disabled={nativeState.busy} onClick={() => importFile('tml')}>{t('导入')}</Button>
              )}
            </div>
          </div>
        </section>
        {library === 'tml' && <NativeReleaseCatalog embedded />}
      </div>
    </div>
  );
}

type MobileTerrariaCandidate = {
  status: 'unity' | 'unsupported';
  packageName: string;
  channel: 'google-play' | 'google-play-jp';
  version: string;
  prepared: boolean;
  apkCount: number;
};
type MobileTerrariaResult = {
  status: 'not-installed' | MobileTerrariaCandidate['status'];
  packageName?: string;
  packages: MobileTerrariaCandidate[];
  targetTml: string | null;
};

function MobileTerrariaInspection() {
  const { t, locale } = useTranslation();
  const { nativeState, closeDialog, navigate, notify } = useLauncher();
  const [result, setResult] = useState<MobileTerrariaResult>();
  const [selectedPackage, setSelectedPackage] = useState<string>();
  const [error, setError] = useState('');
  const [conversionError, setConversionError] = useState('');
  const [inspectionAttempt, setInspectionAttempt] = useState(0);
  useEffect(() => {
    let active = true;
    void nativeRequest<MobileTerrariaResult>('terraria.mobile.inspect').then(
      (value) => {
        if (active) setResult(value);
      },
      (failure: Error) => {
        if (active) setError(failure.message);
      },
    );
    return () => {
      active = false;
    };
  }, [inspectionAttempt]);
  if (error) return <p role="alert">{t('安装包检查失败。{error}', { error: t(error) })}</p>;
  if (!result) return <p role="status">{t('正在检查本机安装包…')}</p>;
  if (result.status === 'not-installed') {
    return (
      <div className="native-stack">
        <p role="status">{t('本机未检测到支持的 Terraria 手机版。')}</p>
        <div className="dialog-actions">
          <Button
            onClick={() => {
              setResult(undefined);
              setInspectionAttempt((attempt) => attempt + 1);
            }}
          >
            {t('重新检测')}
          </Button>
          <Button
            variant="primary"
            onClick={() =>
              void nativeRequest('terraria.mobile.openStore').catch(() =>
                notify(t('无法打开 Google Play。')),
              )
            }
          >
            {t('前往 Google Play')}
          </Button>
        </div>
      </div>
    );
  }

  const selected = result.packages.find(
    (candidate) => candidate.packageName === (selectedPackage ?? result.packageName),
  );
  if (!selected) return <p role="alert">{t('请重新检测 Terraria PE 安装包。')}</p>;

  return (
    <div className="native-stack">
      {result.packages.length > 1 && (
        <LabeledSelect
          label={t('切换 Terraria 版本')}
          value={selected.packageName}
          options={result.packages.map((candidate) => [
            candidate.packageName,
            t(candidate.channel === 'google-play-jp' ? '日版' : '国际版') + ' · ' + candidate.version,
          ])}
          disabled={nativeState?.busy}
          onChange={(name) => {
            setSelectedPackage(name);
            setConversionError('');
          }}
        />
      )}
      <p>
        {t('已检测到 Terraria {version}，共 {count} 个 APK。', {
          version: selected.version || t('未知版本'),
          count: selected.apkCount.toLocaleString(locale),
        })}
      </p>
      {selected.status === 'unsupported' ? (
        <p>{t('请选择受支持的 Android 版 Terraria')}</p>
      ) : !result.targetTml ? (
        <p>{t('此 APK 未包含 Terraria PE 转换配置。')}</p>
      ) : (
        <Button
          variant="primary"
          disabled={!nativeState || nativeState.busy || (selected.packageName === nativeState.androidPackage)}
          onClick={() => {
            setConversionError('');
            void nativeRequest('terraria.mobile.use', {
              packageName: selected.packageName,
            }).then(
              () => {
                closeDialog(false);
                navigate('home');
                notify(t('首次启动游戏时初始化资源'));
              },
              (failure: Error) => setConversionError(failure.message),
            );
          }}
        >
          {t('使用 Android 版')}
        </Button>
      )}
      {conversionError && <p role="alert">{t(conversionError)}</p>}
    </div>
  );
}
