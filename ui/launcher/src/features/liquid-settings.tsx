import { useId, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Slider } from '../components/form-controls';
import { Button, Icon, Switch } from '../components/ui';
import { useTranslation } from '../i18n';
import { useWorkspaceActions } from './home';
import { TintPalette } from './tint-palette';
import './liquid-settings.css';

export function LiquidSettings() {
  const { t } = useTranslation();
  const { state: { preferences: prefs }, setPreferences, openDialog, closeDialog } = useWorkspaceActions();
  const [open, setOpen] = useState(false);
  const [closing, setClosing] = useState(false);
  const afterClose = useRef<(() => void) | undefined>(undefined);
  const trigger = useRef<HTMLButtonElement>(null);
  const panelId = useId();
  const title = t('调整液态玻璃');
  const finishClose = () => {
    setClosing(false);
    setOpen(false);
    const next = afterClose.current;
    afterClose.current = undefined;
    next?.();
  };
  const close = (restoreFocus = true, next?: () => void) => {
    if (closing) return;
    afterClose.current = next;
    if (restoreFocus) trigger.current?.focus({ preventScroll: true });
    if (document.documentElement.dataset.motion === 'full' && !matchMedia('(prefers-reduced-motion: reduce)').matches) setClosing(true);
    else finishClose();
  };
  useLayoutEffect(() => {
    if (!closing) return;
    const timer = window.setTimeout(finishClose, 420);
    return () => window.clearTimeout(timer);
  }, [closing]);

  const panel = useRef<HTMLElement>(null);
  useLayoutEffect(() => {
    if (!open || closing || !trigger.current || !panel.current) return;
    const anchor = trigger.current;
    const popup = panel.current;
    const position = () => {
      const rect = anchor.getBoundingClientRect();
      const gap = 8;
      const padding = 10;
      const below = window.innerHeight - rect.bottom - gap - padding;
      const above = rect.top - gap - padding;
      const placeAbove = below < popup.scrollHeight && above > below;
      popup.style.maxHeight = `${Math.max(48, placeAbove ? above : below)}px`;
      const left = Math.max(padding, Math.min(rect.right - popup.offsetWidth, window.innerWidth - popup.offsetWidth - padding));
      const top = placeAbove ? Math.max(padding, rect.top - gap - popup.offsetHeight) : rect.bottom + gap;
      popup.style.left = `${left}px`;
      popup.style.top = `${top}px`;
      popup.style.transformOrigin = `${rect.left + rect.width / 2 - left}px ${rect.top + rect.height / 2 - top}px`;
    };
    const outside = (event: PointerEvent) => {
      if (event.target instanceof Node && !anchor.contains(event.target) && !popup.contains(event.target)) close(false);
    };
    position();
    popup.focus({ preventScroll: true });
    const resize = new ResizeObserver(position);
    resize.observe(anchor);
    window.addEventListener('resize', position);
    window.addEventListener('scroll', position, true);
    document.addEventListener('pointerdown', outside, true);
    return () => {
      resize.disconnect();
      window.removeEventListener('resize', position);
      window.removeEventListener('scroll', position, true);
      document.removeEventListener('pointerdown', outside, true);
    };
  }, [open, closing]);

  return (
    <>
      <button
        ref={trigger}
        type="button"
        className="icon-button liquid-settings-trigger"
        aria-label={title}
        title={title}
        aria-haspopup="dialog"
        aria-expanded={open && !closing}
        aria-controls={open ? panelId : undefined}
        onClick={() => { if (closing) { afterClose.current = undefined; setClosing(false); } else if (open) close(); else setOpen(true); }}
        onKeyDown={(event) => {
          if (open && event.key === 'Escape') {
            event.stopPropagation();
            close();
          }
        }}
      >
        <Icon name="sliders" />
      </button>
      {open && createPortal(
        <section
          ref={panel}
          role="dialog"
          tabIndex={-1}
          inert={closing}
          data-exiting={closing || undefined}
          onAnimationEnd={event => { if (closing && event.target === event.currentTarget && event.animationName === 'liquid-settings-exit') finishClose(); }}
          id={panelId}
          className="liquid-settings-panel"
          aria-label={title}
          onKeyDown={(event) => {
            if (event.key === 'Escape') {
              event.stopPropagation();
              close();
            }
          }}
        >
          <strong>{title}</strong>
          <div className="liquid-variant-group" role="group" aria-label={t('玻璃材质')}>
            {(
              [
                ['clear', '晶透玻璃'],
                ['regular', '标准玻璃'],
              ] as const
            ).map(([variant, label]) => (
              <Button
                key={variant}
                className={`liquid-variant-choice ${prefs.liquidVariant === variant ? 'active' : ''}`}
                aria-pressed={prefs.liquidVariant === variant}
                onClick={() => setPreferences({ liquidVariant: variant })}
              >
                {t(label)}
              </Button>
            ))}
          </div>
          <div className="liquid-toggle-row">
            <span>{t('光学折射')}</span>
            <Switch
              label={t('启用光学折射')}
              checked={prefs.liquidLensing}
              onChange={(liquidLensing) => setPreferences({ liquidLensing })}
            />
          </div>
          <Button className="glass-tint-field" onClick={() => {
            close(true, () => openDialog({
              surface: 'glass-tint',
              title: t('玻璃色调'),
              description: t('调整红、绿、蓝通道，确认后应用到液态玻璃主题。'),
              body: <TintPalette value={prefs.liquidTint || '#0a84ff'} onCancel={closeDialog} onApply={(tint) => {
                setPreferences({ liquidTint: tint });
                closeDialog();
              }} />,
            }));
          }}>
            {t('玻璃色调')} <span aria-hidden="true" className="glass-tint-swatch" style={{ backgroundColor: prefs.liquidTint || '#0a84ff' }} />
          </Button>
          <Button variant="ghost" disabled={!prefs.liquidTint} onClick={() => setPreferences({ liquidTint: '' })}>{t('恢复主题配色')}</Button>
          <span>{t('背景模糊')}</span>
          <Slider label={t('背景模糊')} min={0} max={32} unit=" px" value={prefs.liquidBlur}
            onChange={(liquidBlur) => setPreferences({ liquidBlur })} />
          <span>{t('透明度')}</span>
          <Slider label={t('透明度')} min={0} max={100} value={prefs.liquidTransparency}
            onChange={(liquidTransparency) => setPreferences({ liquidTransparency })} />
          <Button variant="ghost" onClick={() => close()}>{t('关闭')}</Button>
        </section>,
        document.body,
      )}
    </>
  );
}
