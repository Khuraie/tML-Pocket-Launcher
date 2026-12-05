import { useEffect, useState, type CSSProperties, type ReactNode } from 'react';
import { hexToRgb, tintGradient } from '../domain/background-tint';
import { useLauncher } from '../state/launcher';
import type { GlassShape, GlassVariant } from '../vendor/liquidglass/element.mjs';

function readDomScheme(): 'dark' | 'light' {
  if (typeof document === 'undefined') return 'dark';
  return document.documentElement.dataset.theme === 'light' ? 'light' : 'dark';
}

export function useResolvedScheme(): 'dark' | 'light' {
  const { state } = useLauncher();
  const [scheme, setScheme] = useState<'dark' | 'light'>(readDomScheme);
  useEffect(() => {
    setScheme(readDomScheme());
    const observer = new MutationObserver(() => setScheme(readDomScheme()));
    observer.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ['data-theme'],
    });
    return () => observer.disconnect();
  }, [state.preferences.theme]);
  return scheme;
}

export function useLiquidGlassConfig() {
  const { state, motionEnabled } = useLauncher();
  const scheme = useResolvedScheme();
  const prefs = state.preferences;
  const active = prefs.themeStyle === 'liquid';
  const variant: GlassVariant = prefs.liquidVariant || 'clear';
  const lensing = prefs.liquidLensing ? 'auto' : 'off';

  let customTint: string | undefined;
  if (prefs.liquidTint) {
    const [r, g, b] = hexToRgb(prefs.liquidTint);
    const alpha = Math.max(0.18, Math.min(0.76, 1 - prefs.liquidTransparency / 100));
    customTint = `rgb(${r} ${g} ${b} / ${alpha.toFixed(3)})`;
  } else if (Math.abs(prefs.liquidTransparency - 48) > 8 && variant === 'regular') {
    // Allow users who explicitly drag the transparency slider away from default to modulate tint alpha.
    const alpha = Math.max(0.14, Math.min(0.82, 1 - prefs.liquidTransparency / 100));
    customTint =
      scheme === 'dark'
        ? `rgb(18 22 30 / ${alpha.toFixed(3)})`
        : `rgb(241 241 244 / ${alpha.toFixed(3)})`;
  }

  const prominentTint = prefs.liquidTint
    ? (() => {
        const [r, g, b] = hexToRgb(prefs.liquidTint);
        return `rgb(${r} ${g} ${b} / ${scheme === 'dark' ? '0.62' : '0.58'})`;
      })()
    : scheme === 'dark'
      ? 'rgb(56 142 255 / 0.56)'
      : 'rgb(10 132 255 / 0.62)';

  return {
    active,
    scheme,
    variant,
    lensing: lensing as 'auto' | 'off',
    customTint,
    prominentTint,
    motionEnabled,
  };
}

export interface LiquidGlassProps {
  children?: ReactNode;
  shape?: GlassShape;
  radius?: number;
  variant?: GlassVariant;
  prominent?: boolean;
  tint?: string;
  interactive?: boolean;
  className?: string;
  style?: CSSProperties;
  id?: string;
  role?: string;
  'aria-label'?: string;
  'data-glass-role'?: string;
}

export function LiquidGlass({
  children,
  shape = 'rect',
  radius = 24,
  variant,
  prominent = false,
  tint,
  interactive = false,
  className = '',
  style,
  id,
  role,
  'aria-label': ariaLabel,
  'data-glass-role': glassRole,
}: LiquidGlassProps) {
  const config = useLiquidGlassConfig();
  if (!config.active) {
    return (
      <div id={id} role={role} aria-label={ariaLabel} className={className} style={style}>
        {children}
      </div>
    );
  }
  const resolvedVariant = variant ?? (prominent ? 'regular' : config.variant);
  const resolvedTint = tint ?? (prominent ? config.prominentTint : config.customTint);
  return (
    <liquid-glass
      id={id}
      role={role}
      aria-label={ariaLabel}
      data-glass-role={glassRole}
      className={`lg-surface ${prominent ? 'lg-prominent' : ''} ${className}`.trim()}
      shape={shape}
      radius={shape === 'rect' ? radius : undefined}
      variant={resolvedVariant}
      scheme={config.scheme}
      tint={resolvedTint}
      lensing={config.lensing}
      interactive={interactive ? '' : undefined}
      style={style}
    >
      {children}
    </liquid-glass>
  );
}

/**
 * Ambient backdrop beneath all <liquid-glass> surfaces.
 * Provides organic light and colour fields in default mode (inspired by shayann07/liquidglass
 * Material 3 showcase and Atlas Studio) or renders the user's custom tint/image wallpaper so
 * every glass panel and floating capsule refracts real depth.
 */
export function LiquidBackdrop() {
  const { state } = useLauncher();
  const prefs = state.preferences;
  if (prefs.themeStyle !== 'liquid' || prefs.background === 'video') return null;

  if (prefs.background === 'custom' && prefs.customImage) {
    return (
      <div
        className="liquid-backdrop liquid-backdrop-custom"
        aria-hidden="true"
        style={{ backgroundImage: `url("${prefs.customImage}")` }}
      />
    );
  }

  if (prefs.background === 'diy') {
    return (
      <div
        className="liquid-backdrop liquid-backdrop-diy"
        aria-hidden="true"
        style={{ background: tintGradient(prefs.backgroundTint) }}
      />
    );
  }

  return (
    <div className="liquid-backdrop liquid-backdrop-ambient" aria-hidden="true">
      <div className="liquid-orb liquid-orb-a" />
      <div className="liquid-orb liquid-orb-b" />
      <div className="liquid-orb liquid-orb-c" />
    </div>
  );
}
