import { useEffect, useState } from 'react';
import { Button } from '../../components/ui';
import { useTranslation } from '../../i18n';
import { nativeRequest } from '../../native/bridge';
import { useLauncher } from '../../state/launcher';
import { diagnoseCrashReport, type CrashAdvice } from './crash-advisor';
import './crash-report.css';

interface CrashReport {
  session: string;
  text: string;
}

function CrashAdviceCard({
  advice,
  onApply,
}: {
  advice: CrashAdvice;
  onApply: (advice: CrashAdvice) => Promise<void>;
}) {
  const { t } = useTranslation();
  const [busy, setBusy] = useState(false);
  const [applied, setApplied] = useState(false);

  return (
    <div className="crash-advice" role="status">
      <div className="crash-advice__title">{t(advice.titleKey)}</div>
      <p className="crash-advice__summary">{t(advice.summaryKey, advice.summaryVars)}</p>
      {advice.action && (
        <div className="crash-advice__actions">
          <Button
            variant="primary"
            disabled={busy || applied}
            onClick={async () => {
              setBusy(true);
              try {
                await onApply(advice);
                setApplied(true);
              } catch {
                // Failure toast is handled by onApply; keep button retryable.
              } finally {
                setBusy(false);
              }
            }}
          >
            {applied ? t('已应用建议修复') : t(advice.action.labelKey)}
          </Button>
        </div>
      )}
    </div>
  );
}

export function CrashReportHost() {
  const { nativeMode, nativeState, dialog, openDialog, closeDialog, notify, navigate } = useLauncher();
  const { t } = useTranslation();
  const [pending, setPending] = useState<CrashReport | null>(null);

  useEffect(() => {
    if (!nativeMode) return;
    const receive = (event: Event) => {
      const report = (event as CustomEvent<CrashReport>).detail;
      if (typeof report?.session === 'string' && typeof report.text === 'string')
        setPending(report);
    };
    window.addEventListener('launcher:crash-report', receive);
    void nativeRequest('crashReport.ready').catch(console.error);
    return () => window.removeEventListener('launcher:crash-report', receive);
  }, [nativeMode]);

  useEffect(() => {
    if (!pending || dialog?.open) return;
    const { session, text } = pending;
    const advice = diagnoseCrashReport(text, nativeState?.preferences);
    setPending(null);

    const applyAdvice = async (item: CrashAdvice) => {
      if (!item.action) return;
      try {
        if (item.action.kind === 'enable-low-ram') {
          const currentRenderer = nativeState?.preferences?.rendererPlugin || 'native';
          const preferencesPatch: Record<string, unknown> = {
            textureMemorySaving: true,
            managedMemoryMode: 'aggressive',
          };
          if (currentRenderer !== 'native' && currentRenderer !== 'vulkan') {
            preferencesPatch.rendererPlugin = 'native';
          }
          await nativeRequest('settings.save', {
            preferences: preferencesPatch,
          });
        } else if (item.action.kind === 'switch-gles') {
          await nativeRequest('settings.save', {
            preferences: { rendererPlugin: 'native' },
          });
        } else if (item.action.kind === 'open-mods') {
          closeDialog();
          navigate('mods');
        }
        notify(t(item.action.doneToastKey));
      } catch (error) {
        notify(t('无法应用建议修复'));
        throw error;
      }
    };

    openDialog({
      title: t('游戏异常退出'),
      description: t('游戏崩溃报告'),
      body: (
        <div className="crash-report-wrap">
          {advice && <CrashAdviceCard advice={advice} onApply={applyAdvice} />}
          <pre className="crash-report" tabIndex={0} aria-label={t('游戏崩溃报告')}>
            {text}
          </pre>
        </div>
      ),
      actions: (
        <>
          <Button
            onClick={async () => {
              try {
                await nativeRequest('crashReport.copy', { session });
                closeDialog();
              } catch {
                notify(t('无法复制报告'));
              }
            }}
          >
            {t('复制报告')}
          </Button>
          <Button onClick={() => void nativeRequest('crashReport.share', { session })
            .catch(() => notify(t('无法分享诊断包')))}>
            {t('分享诊断包')}
          </Button>
          <Button variant="primary" onClick={() => closeDialog()}>
            {t('关闭')}
          </Button>
        </>
      ),
      onDismiss: () => {
        void nativeRequest('crashReport.dismiss', { session }).catch(console.error);
      },
    });
  }, [pending, dialog?.open, nativeState?.preferences, openDialog, closeDialog, notify, navigate, t]);
  return null;
}
