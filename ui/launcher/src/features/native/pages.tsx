import { useEffect, useState } from 'react';
import { PatchEditor } from './patch-editor';
import { Badge, Button, EmptyState, Icon, Switch, WorkspaceTabs } from '../../components/ui';
import { useTranslation } from '../../i18n';
import { useWorkspaceActions, tools } from '../home';
import { nativeRequest } from '../../native/bridge';
import { HomeDashboard, GameCover } from '../home-dashboard';
import { useLauncher } from '../../state/launcher';
import { useDownloads } from './download-state';

export function NativeHomePage() {
  const { t } = useTranslation();
  const { activeCount } = useDownloads();
  const { notify, openWorkspace } = useLauncher();
  const {
    state,
    nativeState: status,
    navigate,
    versions,
    getTerraria,
    environment,
    customize,
    openTool,
    tasks,
  } = useWorkspaceActions();
  const setup = [
    {
      title: 'Terraria',
      detail: status?.terraria
        ? `${status.terraria} · ${status.terrariaSource === 'android' ? t('Android 版') : status.terrariaSource === 'gog' ? 'GOG' : 'Steam'}`
        : t('添加 Steam、GOG 或 Android 版资源'),
      ready: !!status?.terraria,
      icon: <img src="/terraria.png" alt="" />,
      action: getTerraria,
    },
    {
      title: 'tModLoader',
      detail: status?.peContentMismatch
        ? t('{version} 无法提供转换后的 PE 资源所需文件，请选择其他 tModLoader 版本。', { version: status.tml })
        : status?.tml || t('下载官方版本，或导入发行 ZIP'),
      ready: !!status?.tml && !status.peContentMismatch,
      icon: <img src="/tmodloader.png" alt="" />,
      action: versions,
    },
    {
      title: '运行环境',
      detail: status?.runtime ? `.NET ${status.effectiveRuntime}` :
        t(!status?.effectiveRuntime || status.net11DownloadSupported === undefined ? '正在检查运行时…' : '运行时资产缺失'),
      ready: !!status?.runtime,
      icon: <Icon name="patch" />,
      action: environment,
    },
  ];
  return (
    <>
      {status?.storageGranted === false && (
        <div className="info-strip">
          <Icon name="folder" />
          <span>{t('授予文件访问权限后，将自动创建共享游戏目录和模组文件夹。')}</span>
          <Button
            onClick={() =>
              void nativeRequest('files.permission').catch((error: Error) => notify(t(error.message)))
            }
          >
            {t('授予文件访问权限')}
          </Button>
        </div>
      )}
      <HomeDashboard
        overview={
          <>
            <section className="panel workspace-overview">
              <div className="workspace-section">
                <div>
                  <h2>{t('配置概览')}</h2>
                  <p>{status?.tml || t('尚未安装游戏版本')}</p>
                </div>
                <Button className="quiet-action" onClick={() => navigate('games')}>
                  {t('管理')} <Icon name="chevron" />
                </Button>
              </div>
              <div className="overview-stats">
                <Button onClick={() => navigate('mods')}>
                  <strong>
                    {status?.mods.filter((mod) => mod.enabled).length || 0}
                    <small> / {status?.mods.length || 0}</small>
                  </strong>
                  <span>{t('启用模组')}</span>
                </Button>
                <Button onClick={() => openWorkspace('control-packs')}>
                  <Icon name="sliders" />
                  <span>{t('控制管理')}</span>
                </Button>
                <Button onClick={tasks}>
                  <strong>{activeCount}</strong>
                  <span>{t('下载任务')}</span>
                </Button>
              </div>
            </section>
          </>
        }
      >
        <div className="home-workspace">
          <section
            className="panel game-overview setup-panel"
            aria-label={t('tModLoader 游戏状态')}
          >
            <GameCover ready={setup.filter((item) => item.ready).length} />
            {setup.map((item) => (
              <Button className="setup-row" key={item.title} onClick={item.action}>
                <span className="setup-icon">{item.icon}</span>
                <span className="setup-copy">
                  <strong>{t(item.title)}</strong>
                  <small>{item.detail}</small>
                </span>
                <span className={`setup-state ${item.ready ? 'complete' : ''}`}>
                  <Icon name={item.ready ? 'check' : 'chevron'} />
                </span>
              </Button>
            ))}
          </section>
          <section className="home-tools">
            <div className="workspace-section tools-heading">
              <h2>{t('常用工具')}</h2>
              <Button className="quiet-action" onClick={customize}>
                {t('自定义')} <Icon name="sliders" />
              </Button>
            </div>
            <div className="workspace-tools">
              {state.preferences.quickTools.map((id) => {
                const tool = tools.find((item) => item.id === id)!;
                return (
                  <Button key={id} onClick={() => openTool(id)}>
                    <Icon name={tool.symbol} />
                    <span>
                      <strong>{t(id === 'controls' ? '控制管理' : tool.title)}</strong>
                      <small>{t(tool.detail)}</small>
                    </span>
                    <Icon name="chevron" />
                  </Button>
                );
              })}
            </div>
          </section>
        </div>
      </HomeDashboard>
      {status?.error && (
        <div className="info-strip">
          <Icon name="info" />
          <span>{t(status.error)}</span>
          <Button onClick={tasks}>{t('查看任务')}</Button>
        </div>
      )}
    </>
  );
}

export function NativePatchesPage() {
  const { t } = useTranslation();
  const { state, update, nativeState, notify, openDialog, closeDialog } = useLauncher();
  const run = (method: string, params: object) =>
    void nativeRequest(method, params).catch((error: Error) => notify(t(error.message)));
  const patches = nativeState?.patches || [];
  const game = patches.filter((patch) => patch.scope !== 'mod');
  const mod = patches.filter((patch) => patch.scope === 'mod');
  const previews = new Map(mod.filter((patch) => patch.builtin && patch.workshopPreview)
    .map((patch) => [patch.targetMod, patch.workshopPreview!]));
  const targets = new Set(mod.map((patch) => patch.targetMod));
  const iconKey = JSON.stringify([nativeState?.activeInstance, (nativeState?.mods || [])
    .filter((item) => !item.error && targets.has(item.id)).map((item) => [item.id, item.version, item.size, item.changed])]);
  const [art, setArt] = useState<{ key: string; icons: Record<string, string> }>({ key: '', icons: {} });
  useEffect(() => {
    if (state.patchTab !== 'optional') return;
    let active = true;
    const [, entries] = JSON.parse(iconKey) as [string, Array<[string, string, number, number]>];
    const icons: Record<string, string> = {};
    async function readIcons() {
      for (let i = 0; active && i < entries.length; i += 24) {
        const ids = entries.slice(i, i + 24).map(([id]) => id);
        Object.assign(icons, await nativeRequest<Record<string, string>>('mods.icons', { ids }).catch(() => ({})));
      }
      if (active) setArt({ key: iconKey, icons });
    }
    void readIcons();
    return () => { active = false; };
  }, [iconKey, state.patchTab]);
  const list = (items: typeof patches) => (
    <section className="panel patch-list settings-glass-group">
      {items.map((patch) => {
        const name = patch.builtin ? t(patch.name) : patch.name;
        const description = patch.builtin ? t(patch.description) : patch.description;
        const icon = patch.scope === 'mod' ? (art.key === iconKey && (art.icons[patch.targetMod || ''] || previews.get(patch.targetMod))) : '/tmodloader.png';
        return (
          <div className="patch-row" key={patch.id}>
            <span className="patch-icon">
              <span hidden={!!icon}><Icon name="mod" /></span>
              {icon && <img src={icon} key={icon} width="40" height="40" alt="" onError={(event) => { event.currentTarget.hidden = true; event.currentTarget.previousElementSibling?.removeAttribute("hidden"); }} />}
            </span>
            <div className="row-main">
              <h3>
                {name} {patch.version && <Badge>{patch.version}</Badge>}
              </h3>
              <p>
                {description ||
                  t('目标版本：{version}', { version: patch.targetVersion || t('全部') })}
              </p>
              {patch.scope === 'mod' && <p>{patch.targetMod} {patch.targetModVersion} · {t(
                nativeState?.mods.some((mod) => mod.id === patch.targetMod && mod.enabled &&
                  (!patch.targetModVersion || patch.targetModVersion.split(' / ').includes(mod.version)))
                  ? '目标模组已匹配' : '等待匹配的模组启用'
              )}</p>}
              {patch.codePatch && <p>{t('外部代码补丁')} · {patch.author || t('作者未声明')}</p>}
              {patch.lastRun && <p>{t('上次运行')} · {patch.lastRun.state} {patch.lastRun.message}</p>}
              {patch.configFile && <p>{patch.configFile}</p>}
              {patch.targetVersion && (
                <p>{t('适配 tML {version}', { version: patch.targetVersion })}</p>
              )}
            </div>
            <Button onClick={() => openDialog({
              title: name, description, body: <PatchEditor patch={patch} instance={nativeState?.activeInstance || ''} />
            })}>{t('设置')}</Button>
            {patch.required ? (
              <span className="lock-badge">
                <Icon name="lock" /> {t(patch.scope === 'mod' ? '自动适配' : '必需')}
              </span>
            ) : (
              <Switch
                label={t('启用{name}', { name })}
                checked={patch.enabled}
                disabled={nativeState?.busy}
                onChange={(enabled) => {
                  const toggle = () => run('patches.toggle', { id: patch.id, enabled, revision: patch.revision });
                  if (!patch.codePatch || !enabled) return toggle();
                  openDialog({ title: name, description: t('此补丁将在游戏进程内运行，可访问游戏文件和存档。确认信任此来源？'),
                    actions: <><Button onClick={() => closeDialog()}>{t('取消')}</Button><Button onClick={() => { closeDialog(); toggle(); }}>{t('启用')}</Button></> });
                }}
              />
            )}
            {!patch.builtin && (
              <Button
                onClick={() =>
                  openDialog({
                    title: t('移除 {name}', { name }),
                    description: t(patch.codePatch ? '移除此实例的补丁功能？' : '删除此补丁的启动参数清单；游戏文件与存档保留。'),
                    actions: (
                      <>
                        <Button onClick={() => closeDialog()}>{t('取消')}</Button>
                        <Button
                          onClick={() => {
                            closeDialog();
                            run('patches.delete', { id: patch.id });
                          }}
                        >
                          {t('移除')}
                        </Button>
                      </>
                    ),
                  })
                }
              >
                {t('移除')}
              </Button>
            )}
          </div>
        );
      })}
      {!items.length && (
        <EmptyState
          symbol="patch"
          title={t(patches.length ? '此分类暂无补丁' : '正在读取补丁')}
          description={t('内置适配随启动器更新。')}
        />
      )}
    </section>
  );
  return (
    <WorkspaceTabs
      inline
      value={state.patchTab}
      onChange={(patchTab) => update((current) => ({ ...current, patchTab }))}
      label={t('补丁分类')}
      items={[
        {
          value: 'builtin',
          label: t('游戏本体'),
          count: game.length,
          content: (
            <>
              {list(game)}
              <p className="list-caption">{t('更改在下次启动生效')}</p>
            </>
          ),
        },
        {
          value: 'optional',
          label: t('模组适配'),
          count: mod.length,
          content: (
            <>
              {list(mod)}
              <p className="list-caption">{t('更改在下次启动生效')}</p>
            </>
          ),
        },
      ]}
    />
  );
}
