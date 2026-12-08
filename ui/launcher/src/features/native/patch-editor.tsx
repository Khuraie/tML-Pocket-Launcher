import { useState } from 'react';
import { Button, Switch } from '../../components/ui';
import { Select } from '../../components/form-controls';
import { useTranslation } from '../../i18n';
import { nativeRequest } from '../../native/bridge';
import type { NativePatch } from '../../native/models';
import { useLauncher } from '../../state/launcher';
import { NativeControlToggles } from './settings';

export function PatchEditor({ patch, instance }: { patch: NativePatch; instance: string }) {
  const { t } = useTranslation();
  const { nativeState, closeDialog, notify } = useLauncher();
  const fields = patch.settings || [];
  const defaults = Object.fromEntries(fields.map((field) => [field.key, field.default]));
  const [values, setValues] = useState(patch.values || defaults);
  const [args, setArgs] = useState((patch.launchArguments || []).join('\n'));
  const [saving, setSaving] = useState(false);
  const [confirmEnable, setConfirmEnable] = useState(false);
  const legacy = !patch.builtin && !patch.codePatch;
  const current = nativeState?.patches.find((item) => item.id === patch.id);
  const ready = !saving && !nativeState?.busy && instance === nativeState?.activeInstance && current?.revision === patch.revision && !!current;
  const set = (key: string, value: boolean | number | string) => setValues((old) => ({ ...old, [key]: value }));
  const valid = fields.every(({ key, type, min, max }) => type !== 'integer' ||
    (String(values[key]).trim() !== '' && Number.isInteger(Number(values[key])) &&
      Number(values[key]) >= min! && Number(values[key]) <= max!));
  async function run(method: string, params: object, close = false) {
    setSaving(true);
    try { await nativeRequest(method, params); if (close) closeDialog(); }
    catch (error) { notify(t((error as Error).message)); }
    finally { setSaving(false); }
  }
  return <div className="patch-settings">
    {!patch.required && <Switch label={t('启用')} checked={!!current?.enabled} disabled={!ready} onChange={(enabled) => {
      if (enabled && patch.codePatch) { setConfirmEnable(true); return; }
      void run('patches.toggle', { id: patch.id, revision: patch.revision, enabled });
    }} />}
    {confirmEnable && <div role="group">
      <p>{t('此补丁将在游戏进程内运行，可访问游戏文件和存档。确认信任此来源？')}</p>
      <Button onClick={() => setConfirmEnable(false)}>{t('取消')}</Button>
      <Button disabled={!ready} onClick={() => {
        setConfirmEnable(false);
        void run('patches.toggle', { id: patch.id, revision: patch.revision, enabled: true });
      }}>{t('启用')}</Button>
    </div>}
    {patch.id === 'mobile-touch' && <NativeControlToggles />}
    {patch.id === 'mobile-framerate' && <Select label={t('游戏帧率上限')} value={String(nativeState?.preferences.gameFrameRateCap ?? 60)}
      disabled={!ready} options={[['60','60 FPS'],['120','120 FPS'],['0',t('无限制')]]}
      onChange={(value) => void run('settings.save', { preferences: { gameFrameRateCap: Number(value) } })} />}
    {patch.id === 'mobile-perf' && <Select label={t('性能优化套件')} value={nativeState?.engineEffects?.tier || 'mid'}
      disabled={!ready} options={[['low',t('低')],['mid',t('中')],['high',t('高')],['flagship',t('旗舰')],['custom',t('自定义'),true]]}
      onChange={(tier) => void run('engineEffects.save',{ tier })} />}
    {patch.required && !fields.length && !['mobile-framerate','mobile-touch'].includes(patch.id) && <p>{t('此补丁随游戏自动应用。')}</p>}
    {fields.map((field) => {
      const label = patch.builtin ? t(field.label) : field.label;
      const key = field.key;
      return <label key={key}>{label}
        {field.type === 'boolean' ? <Switch label={label} checked={values[key] === true} disabled={!ready} onChange={(v) => set(key,v)} /> :
          field.type === 'choice' ? <Select label={label} value={String(values[key])} disabled={!ready}
            options={(field.choices || []).map((choice) => [choice, choice])} onChange={(v) => set(key,v)} /> :
          <input type="number" min={field.min} max={field.max} step={1} value={String(values[key])} disabled={!ready} onChange={(e) => set(key,e.target.value)} />}
      </label>;
    })}
    {legacy && <label>{t('启动参数（每行一项）')}<textarea value={args} disabled={!ready} onChange={(e) => setArgs(e.target.value)} /></label>}
    {(legacy || fields.length > 0) && <div>
      <Button disabled={!ready} onClick={() => { setValues(defaults); if (legacy) setArgs((patch.defaultArguments || []).join('\n')); }}>{t('恢复默认')}</Button>
      <Button disabled={!ready || !valid} onClick={() => {
        const typed = Object.fromEntries(fields.map((field) => [field.key, field.type === 'integer' ? Number(values[field.key]) : values[field.key]]));
        void run('patches.configure', { instance, id: patch.id, revision: patch.revision,
          ...(legacy ? { arguments: args === '' ? [] : args.split('\n') } : { values: typed }) }, true);
      }}>{t('保存')}</Button>
    </div>}
    <p>{t('更改在下次启动生效')}</p>
  </div>;
}
