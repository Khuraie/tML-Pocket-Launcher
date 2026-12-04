import { Button } from '../../components/ui';
import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { useTranslation } from '../../i18n';
import { nativeMode, nativeRequest } from '../../native/bridge';
import { useLauncher } from '../../state/launcher';

export type DownloadMethod =
  | 'download'
  | 'store.steam.download'
  | 'store.gog.download'
  | 'workshop.download';

export function translateDownloadProgress(
  message: string,
  t: ReturnType<typeof useTranslation>['t'],
) {
  const steam = /^Steam：已处理 (?<done>[\d.]+)\/(?<total>[\d.]+) MiB · 已校验 (?<files>\d+)\/(?<count>\d+) 个文件$/.exec(message);
  if (steam?.groups) return t('Steam：已处理 {done}/{total} MiB · 已校验 {files}/{count} 个文件', steam.groups);

  const store = /^(?<store>Steam|GOG)：下载资源 (?<done>\d+)\/(?<total>\d+) MB$/.exec(message);
  if (store?.groups) return t('{store}：下载资源 {done}/{total} MB', store.groups);

  const manifest = /^Steam：读取资源清单 (?<id>\d+)$/.exec(message);
  if (manifest?.groups) return t('Steam：读取资源清单 {id}', manifest.groups);

  const workshop = /^正在下载工坊内容 · (?<size>\d+(?:\.\d+)?(?:\/\d+(?:\.\d+)?)? MB)$/.exec(message);
  if (workshop?.groups) return t('正在下载工坊内容 · {size}', workshop.groups);

  const source = /^正在从 (?<provider>Gitee|GitHub) 下载 (?<version>.+)…$/.exec(message);
  if (source?.groups) return t('正在从 {provider} 下载 {version}…', source.groups);

  const release = /^正在下载 (?<version>.+) · (?<size>\d+ MB)$/.exec(message);
  if (release?.groups) return t('正在下载 {version} · {size}', release.groups);

  const extracting = /^正在解压：(?<filename>.+)$/.exec(message);
  if (extracting?.groups) return t('正在解压：{filename}', extracting.groups);

  return t(message);
}

export interface DownloadRequest {
  method: DownloadMethod;
  params?: object;
  name: string;
  source: string;
}
export interface DownloadTask extends DownloadRequest {
  id: number;
  status: 'queued' | 'running' | 'paused' | 'completed' | 'failed' | 'cancelled';
  message: string;
  progress: number;
  error?: string;
  cancelling: boolean;
  installedModId?: string;
  downloadedBytes?: number;
  instance?: string;
}
interface DownloadsContextValue {
  tasks: DownloadTask[];
  activeCount: number;
  focusedTask: DownloadTask | undefined;
  start: (request: DownloadRequest) => void;
  cancel: (id: number) => void;
  retry: (id: number) => void;
  show: (id: number) => void;
  minimize: () => void;
  removeRecord: (id: number) => void;
  clearRecords: () => void;
}
const DownloadsContext = createContext<DownloadsContextValue | null>(null);
const STORAGE_KEY = 'tml-pocket-downloads-v1';
const TASK_LIMIT = 200;
const statuses = ['queued', 'running', 'paused', 'completed', 'failed', 'cancelled'];
const methods = ['download', 'store.steam.download', 'store.gog.download', 'workshop.download'];

function sameDownload(a: DownloadRequest, b: DownloadRequest) {
  if (a.method !== b.method) return false;
  const left = (a.params ?? {}) as Record<string, unknown>;
  const right = (b.params ?? {}) as Record<string, unknown>;
  if (a.method === 'store.steam.download') return true;
  if (a.method !== 'workshop.download') return left.id === right.id;
  if (left.appId !== right.appId) return false;
  if (left.id && right.id) return String(left.id) === String(right.id);
  return Boolean(left.expectedMod) && left.expectedMod === right.expectedMod &&
    left.minimumVersion === right.minimumVersion && left.expectedVersion === right.expectedVersion;
}

function loadTasks(): DownloadTask[] {
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if (!saved || saved.length > 512_000) return [];
    const entries: unknown = JSON.parse(saved);
    if (!Array.isArray(entries)) return [];
    const ids = new Set<number>();
    return entries.slice(0, TASK_LIMIT).flatMap((entry: DownloadTask) => {
      if (
        !entry ||
        !Number.isSafeInteger(entry.id) ||
        entry.id <= 0 ||
        ids.has(entry.id) ||
        !methods.includes(entry.method) ||
        !statuses.includes(entry.status) ||
        typeof entry.name !== 'string' ||
        typeof entry.source !== 'string' ||
        typeof entry.message !== 'string' ||
        !Number.isFinite(entry.progress) ||
        (entry.params !== undefined &&
          (!entry.params || typeof entry.params !== 'object' || Array.isArray(entry.params))) ||
        (entry.method === 'download' &&
          !/^(?:gitee-)?\d{1,19}$/.test(String((entry.params as { id?: string })?.id)))
      )
        return [];
      ids.add(entry.id);
      // A new WebView cannot receive the previous operation's reply.
      if (entry.status === 'running')
        return [
          {
            ...entry,
            status: entry.method === 'download' ? 'paused' : 'cancelled',
            cancelling: false,
          },
        ];
      return [{ ...entry, cancelling: false }];
    });
  } catch {
    return [];
  }
}

export function DownloadsProvider({ children }: { children: ReactNode }) {
  const { t } = useTranslation();
  const { nativeState, dialog, openDialog, closeDialog, notify } = useLauncher();
  const [tasks, setTasks] = useState<DownloadTask[]>(loadTasks);
  const taskList = useRef(tasks);
  const [inspectAfterInstall, setInspectAfterInstall] = useState<{ modId: string; instance?: string }[]>([]);
  const latestSnapshot = useRef(nativeState);
  latestSnapshot.current = nativeState;
  const [focusedId, setFocusedId] = useState<number>();
  const activeId = useRef<number | undefined>(undefined);
  const cancelRequested = useRef(false);
  const sequence = useRef(Math.max(0, ...tasks.map((task) => task.id)));
  const show = (id: number) => {
    setFocusedId(id);
    openDialog({
      title: t('下载与安装'),
      description: t('最小化后可在下载任务中查看进度。'),
      surface: 'download',
    });
  };
  // Keep dispatch and user commands on one synchronous snapshot, even for two taps before React renders.
  const saveTask = (task: DownloadTask, enqueue = false) => {
    const current = taskList.current;
    const next = enqueue ? [task, ...current.filter((entry) => entry.id !== task.id)]
      : current.map((entry) => entry.id === task.id ? task : entry);
    if (next.length > TASK_LIMIT) {
      const oldestFinished = next.findLastIndex((entry) => ['completed', 'failed', 'cancelled'].includes(entry.status));
      if (oldestFinished >= 0) next.splice(oldestFinished, 1);
    }
    taskList.current = next;
    setTasks(next);
  };
  const start = (request: DownloadRequest, quiet = false) => {
    const current = taskList.current;
    const existing = current.find((task) =>
      sameDownload(task, request) && (!task.instance || task.instance === nativeState?.activeInstance) &&
      (task.status === 'queued' || task.status === 'running' || request.method === 'download' && task.status === 'paused'),
    );
    if (existing) {
      if (!quiet) show(existing.id);
      return;
    }
    if (
      current.length >= TASK_LIMIT &&
      !current.some((entry) => ['completed', 'failed', 'cancelled'].includes(entry.status))
    ) {
      notify(t('下载任务列表已满，请先完成或取消任务。'));
      return;
    }
    const id = ++sequence.current;
    saveTask({
      ...request,
      instance: nativeState?.activeInstance,
      id,
      status: 'queued',
      cancelling: false,
      progress: -1,
      message: '等待下载',
    }, true);
    if (request.method !== 'workshop.download' || (request.params as { appId?: number })?.appId !== 1281930) show(id);
  };
  useEffect(() => {
    const entry = inspectAfterInstall[0];
    if (!entry || !nativeState || (dialog?.open && dialog.surface !== 'download')) return;
    if (entry.instance && entry.instance !== nativeState.activeInstance) {
      setInspectAfterInstall(entries => entries.slice(1));
      return;
    }
    const mod = nativeState.mods?.find(item => item.id === entry.modId);
    if (!mod) return; // Wait for the updated Android installation snapshot.
    setInspectAfterInstall(entries => entries.slice(1));
    const required = (mod.dependencies ?? []).filter(dep => !dep.optional && (dep.status === 'missing' || dep.status === 'outdated'));
    if (!required.length) return;
    openDialog({
      title: t('下载必需前置模组'),
      description: t('{name} 需要以下前置模组。是否加入下载队列？', { name: mod.title || mod.id }),
      body: <ul className="mod-dependency-list">{required.map(dep => <li key={dep.name}>
        <strong>{dep.title || dep.name}</strong>
        <small>{[t(dep.status === 'missing' ? '缺失' : '版本不足'),
          dep.requiredVersion && t('至少 {version}', { version: dep.requiredVersion }),
          dep.installedVersion && t('已安装 {version}', { version: dep.installedVersion })].filter(Boolean).join(' · ')}</small>
      </li>)}</ul>,
      actions: <><Button onClick={() => closeDialog()}>{t('暂不下载')}</Button>
        <Button variant="primary" onClick={() => {
          closeDialog(false);
          const snapshot = latestSnapshot.current;
          if (!snapshot || snapshot.activeInstance !== nativeState.activeInstance) return;
          const current = snapshot.mods?.find(item => item.id === entry.modId)?.dependencies ?? [];
          for (const dep of current) {
            if (dep.optional || !required.some(shown => shown.name === dep.name) || (dep.status !== 'missing' && dep.status !== 'outdated')) continue;
            start({ method: 'workshop.download', params: { appId: 1281930, expectedMod: dep.name, minimumVersion: dep.requiredVersion || undefined },
              name: dep.title || dep.name, source: t('tModLoader 创意工坊') }, true);
          }
        }}>{t('一键下载')}</Button></>,
    });
  }, [inspectAfterInstall, nativeState, dialog]);
  useEffect(() => {
    if (!nativeMode) return;
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(tasks));
    } catch {
      // The current session and native download checkpoints still work without WebView storage.
    }
  }, [tasks]);
  useEffect(() => {
    if (!nativeState || nativeState.busy || activeId.current !== undefined) return;
    const request = taskList.current.findLast((task) => task.status === 'queued');
    if (!request) return;
    if (request.instance && nativeState.activeInstance !== request.instance) {
      const message = '请切回原游戏实例后重试。';
      saveTask({ ...request, status: 'failed', error: message, message });
      return;
    }
    const { id } = request;
    activeId.current = id;
    cancelRequested.current = false;
    saveTask({ ...request, status: 'running', cancelling: false, message: '正在准备下载…' });
    void nativeRequest<{ modId?: string | null; downloadedBytes?: number } | boolean>(request.method, {
      ...request.params,
      taskId: id,
    })
      .then((result) => {
        activeId.current = undefined;
        saveTask({
          ...request,
          id,
          status: 'completed',
          cancelling: false,
          progress: 100,
          message: '下载、校验与安装已完成。',
          downloadedBytes: typeof result === 'object' && (result?.downloadedBytes ?? -1) > 0 ? result?.downloadedBytes : undefined,
          installedModId: typeof result === 'object' ? (result?.modId ?? undefined) : undefined,
        });
        if (request.method === 'workshop.download' && typeof result === 'object' && result?.modId) {
          const modId = result.modId;
          setInspectAfterInstall(entries => [...entries, { modId, instance: request.instance }]);
        }
        notify(t('{name} 已下载、校验并安装。', { name: request.name }), '任务');
      })
      .catch((failure: unknown) => {
        const error =
          failure instanceof Error && failure.message.trim()
            ? failure.message
            : '下载未完成，请重试。';
        const cancelled = cancelRequested.current && /取消|cancel/i.test(error);
        activeId.current = undefined;
        saveTask({
          ...request,
          id,
          status: cancelled ? (request.method === 'download' ? 'paused' : 'cancelled') : 'failed',
          cancelling: false,
          progress: -1,
          message: error,
          error,
        });
        if (!cancelled)
          notify(t('{name} 下载未完成，可在下载任务中查看原因。', { name: request.name }), '任务');
      });
  }, [nativeState, tasks]);
  const cancel = (id: number) => {
    const task = taskList.current.find((entry) => entry.id === id);
    if (!task) return;
    if (task.status === 'queued') {
      saveTask({ ...task, status: task.method === 'download' ? 'paused' : 'cancelled' });
      return;
    }
    if (task.status !== 'running' || id !== activeId.current || cancelRequested.current) return;
    const setCancelling = (cancelling: boolean) => {
      const current = taskList.current.find(entry => entry.id === id);
      if (current?.status === 'running') saveTask({ ...current, cancelling });
    };
    cancelRequested.current = true;
    setCancelling(true);
    void nativeRequest('cancel', { operation: task.method, taskId: id }).catch((failure: Error) => {
      if (activeId.current !== id) return;
      cancelRequested.current = false;
      setCancelling(false);
      notify(t(failure.message));
    });
  };
  const removeHistory = (id?: number) => {
    const next = taskList.current.filter(task =>
      task.status === 'running' || task.status === 'queued' || (id !== undefined && task.id !== id),
    );
    taskList.current = next;
    setTasks(next);
    if (focusedId !== undefined && !next.some(task => task.id === focusedId)) {
      setFocusedId(undefined);
      if (dialog?.surface === 'download') closeDialog();
    }
  };
  const currentTasks = tasks.map((task) =>
    task.status === 'running' && nativeState?.busy && nativeState.operation === task.method
      ? {
          ...task,
          message: translateDownloadProgress(nativeState.message, t),
          progress: nativeState.progress,
        }
      : {
          ...task,
          message: task.status === 'completed' && task.downloadedBytes
            ? `${t(task.message)} · ${(task.downloadedBytes / 1_000_000).toLocaleString('en-US', { useGrouping: false, minimumFractionDigits: 2, maximumFractionDigits: task.downloadedBytes < 10000 ? 6 : 2 })} MB`
            : t(task.message),
          error: task.error && t(task.error),
        },
  );
  return (
    <DownloadsContext.Provider
      value={{
        tasks: currentTasks,
        activeCount: tasks.filter((task) => task.status === 'queued' || task.status === 'running')
          .length,
        focusedTask: currentTasks.find((task) => task.id === focusedId),
        start,
        cancel,
        retry: (id) => {
          const task = taskList.current.find((entry) => entry.id === id);
          if (
            task &&
            (task.status === 'failed' || task.status === 'cancelled' || task.status === 'paused')
          ) {
            const duplicate = taskList.current.find(other => other.id !== id &&
              (other.status === 'running' || other.status === 'queued') && other.instance === task.instance && sameDownload(task, other));
            if (duplicate) { show(duplicate.id); return; }
            saveTask({ ...task, status: 'queued', progress: -1, message: '等待下载', cancelling: false, error: undefined }, true);
            show(id);
          }
        },
        show,
        removeRecord: id => removeHistory(id),
        clearRecords: () => removeHistory(),
        minimize: () => {
          if (dialog?.surface === 'download') closeDialog();
        },
      }}
    >
      {children}
    </DownloadsContext.Provider>
  );
}
export function useDownloads() {
  const context = useContext(DownloadsContext);
  if (!context) throw new Error('DownloadsProvider is required');
  return context;
}
