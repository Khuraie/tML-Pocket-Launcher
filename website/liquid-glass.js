/**
 * <liquid-glass> — Self-contained Liquid Glass web component implementing the
 * measured optical rules, geometry, and accessibility contract of
 * shayann07/liquidglass (Apache-2.0 inspired optical model).
 *
 * Key rules enforced:
 *  - Distance-field (SDF) geometry & central-difference normals (no corner pops)
 *  - Inward-only rim refraction band (W = 0.6 * cornerRadius; never samples outside)
 *  - Two-kernel backdrop blur (fine sigma 0.875px + wide sigma 10px, fine share 0.336)
 *  - Measured Regular (in-app) and Clear (Snell IOR 1.5) materials for light & dark schemes
 *  - Directional rim specular + counter-light (-0.35, -0.94) + Schlick Fresnel
 *  - Calm interactive press (scale 1.03, gentle pull, Gaussian pointer glow +0.06)
 *  - Unclipped host shadows & full prefers-reduced-motion / transparency / contrast support
 */

const LIGHT_DIR = (() => {
    const x = -0.35;
    const y = -0.94;
    const len = Math.hypot(x, y);
    return { x: x / len, y: y / len };
})();

const BEVEL_RATIO = 0.6;
const FINE_SIGMA = 0.875;
const WIDE_SIGMA = 10;
const FINE_SHARE = 0.336; // 0.95 * (1 - 0.5)^1.5
const CLEAR_IOR = 1.5;
const CLEAR_BAND = 28;
const CLEAR_DEPTH = 16;
const CLEAR_SIGMA = 2.4;

const mapCache = new Map();
let filterCounter = 0;

function detectChromiumLensing() {
    if (typeof window === 'undefined' || typeof CSS === 'undefined') return false;
    if (!CSS.supports('backdrop-filter', 'url(#lg-probe)')) return false;
    const uaData = navigator.userAgentData;
    if (uaData && Array.isArray(uaData.brands)) {
        return uaData.brands.some(b => /Chrom|Edge|Opera|Brave/i.test(b.brand));
    }
    const ua = navigator.userAgent || '';
    return /Chrome|Chromium|Edg|OPR/i.test(ua) && !/Firefox|FxiOS/i.test(ua);
}

const LENSING_SUPPORTED = detectChromiumLensing();

function clamp(v, min, max) {
    return v < min ? min : v > max ? max : v;
}

function sdRoundedRect(px, py, hx, hy, r) {
    const qx = Math.abs(px) - (hx - r);
    const qy = Math.abs(py) - (hy - r);
    const ox = Math.max(qx, 0);
    const oy = Math.max(qy, 0);
    return Math.hypot(ox, oy) + Math.min(Math.max(qx, qy), 0) - r;
}

function elementSizeFactor(w, h) {
    return clamp((Math.min(w, h) - 56) / 264, 0, 1);
}

function getEffectiveScheme(schemeAttr) {
    if (schemeAttr === 'light' || schemeAttr === 'dark') return schemeAttr;
    const docTheme = document.documentElement.getAttribute('data-theme');
    if (docTheme === 'dark' || docTheme === 'light') return docTheme;
    return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

/**
 * Generates (and caches) both the SVG feDisplacementMap data URL and the
 * directional specular + Fresnel rim overlay data URL from the exact SDF.
 */
function buildOpticalMaps({ width, height, radius, variant, dark }) {
    const w = Math.max(24, Math.round(width));
    const h = Math.max(24, Math.round(height));
    const r = clamp(Math.round(radius), 0, Math.floor(Math.min(w, h) / 2));

    // Quantize dimensions slightly for cache reuse across identical cards
    const qw = Math.round(w / 4) * 4 || w;
    const qh = Math.round(h / 4) * 4 || h;
    const key = `${variant}:${dark ? 'd' : 'l'}:${qw}x${qh}:r${r}`;
    const cached = mapCache.get(key);
    if (cached) return cached;

    // Limit offscreen raster resolution for snappy resize performance
    const maxDim = 220;
    const scaleDown = Math.min(1, maxDim / Math.max(qw, qh));
    const cw = Math.max(32, Math.round(qw * scaleDown));
    const ch = Math.max(32, Math.round(qh * scaleDown));
    const cr = r * scaleDown;
    const hx = cw * 0.5;
    const hy = ch * 0.5;
    const sf = elementSizeFactor(qw, qh);

    const isClear = variant === 'clear';
    const bandPx = isClear
        ? Math.min(CLEAR_BAND, Math.min(qw, qh) * 0.45)
        : Math.max(r > 2 ? r * BEVEL_RATIO : 0, 0);
    const bandScaled = bandPx * scaleDown;
    const peakShiftPx = isClear
        ? CLEAR_DEPTH * (0.85 + 0.4 * sf)
        : Math.max(bandPx * 0.22, 4);

    // 1. Displacement Map (R = dx, G = dy; 128 = 0)
    const dispCanvas = document.createElement('canvas');
    dispCanvas.width = cw;
    dispCanvas.height = ch;
    const dispCtx = dispCanvas.getContext('2d');
    const dispImg = dispCtx.createImageData(cw, ch);
    const dd = dispImg.data;

    // 2. Rim Specular & Counter-Light Map
    const rimCanvas = document.createElement('canvas');
    rimCanvas.width = cw;
    rimCanvas.height = ch;
    const rimCtx = rimCanvas.getContext('2d');
    const rimImg = rimCtx.createImageData(cw, ch);
    const rd = rimImg.data;

    const eps = Math.max(1.25, 1.5 * scaleDown);
    const rimBevelScaled = (isClear ? 4.0 : 1.5) * scaleDown;
    const rimPeak = isClear ? 0.68 : (dark ? 0.34 : 0.48);
    const rimSpec = isClear ? 0.70 : (dark ? 0.32 : 0.44);
    const counterMul = isClear ? 0.35 : 0.72;
    const rimGlow = isClear ? 0.14 : (dark ? 0.08 : 0.12);

    for (let y = 0; y < ch; y++) {
        const py = y + 0.5 - hy;
        for (let x = 0; x < cw; x++) {
            const px = x + 0.5 - hx;
            const idx = (y * cw + x) * 4;
            const d = sdRoundedRect(px, py, hx, hy, cr);

            // Neutral displacement default
            let dx = 0;
            let dy = 0;
            let rimR = 255;
            let rimG = 255;
            let rimB = 255;
            let rimA = 0;

            if (d <= 0) {
                const depth = -d;

                // Wide-epsilon central difference gradient (outward normal)
                const gx = sdRoundedRect(px + eps, py, hx, hy, cr) - sdRoundedRect(px - eps, py, hx, hy, cr);
                const gy = sdRoundedRect(px, py + eps, hx, hy, cr) - sdRoundedRect(px, py - eps, hx, hy, cr);
                const glen = Math.hypot(gx, gy) || 1;
                const nx = gx / glen;
                const ny = gy / glen;

                // Inward refraction within bevel band W = 0.6 * R (never samples exterior)
                if (bandScaled > 0.5 && depth < bandScaled) {
                    const u = depth / bandScaled; // 0 at rim, 1 at inner edge
                    let shift = 0;
                    if (isClear) {
                        // Snell's law through superellipse bevel profile
                        const slope = Math.pow(1 - u, 1.65);
                        const sinI = clamp(slope * 0.85, 0, 0.95);
                        const sinT = sinI / CLEAR_IOR;
                        const cosI = Math.sqrt(Math.max(1e-4, 1 - sinI * sinI));
                        const cosT = Math.sqrt(Math.max(1e-4, 1 - sinT * sinT));
                        const snellDev = Math.max(0, (sinI * cosT - cosI * sinT) / cosT);
                        shift = snellDev * peakShiftPx;
                    } else {
                        // Measured resting map: smooth inward pull along rim & corners
                        const restPull = (1 - u) * (1 - u);
                        shift = restPull * peakShiftPx;
                    }
                    // Strictly inward (-nx, -ny), bounded so we never cross outside
                    const normShift = clamp(shift / Math.max(peakShiftPx, 1), 0, 1);
                    dx = -nx * normShift;
                    dy = -ny * normShift;
                }

                // Directional rim light + counter-light + Schlick Fresnel
                const edgeBand = Math.max(rimBevelScaled, 1.4);
                if (depth < edgeBand * 2.6) {
                    const t = clamp(depth / edgeBand, 0, 1);
                    const edgeEnvelope = Math.exp(-t * t * 2.8);
                    const ndl = Math.max(0, nx * LIGHT_DIR.x + ny * LIGHT_DIR.y);
                    const counter = Math.max(0, -(nx * LIGHT_DIR.x + ny * LIGHT_DIR.y));
                    const spec = Math.pow(ndl, 6) * rimSpec + Math.pow(counter, 4) * (rimSpec * counterMul * 0.55);
                    const baseRim = (ndl * 0.72 + counter * 0.28) * rimPeak;
                    const fresnel = Math.pow(1 - clamp(depth / (edgeBand * 2.6), 0, 1), 3.2) * rimGlow;
                    rimA = clamp(edgeEnvelope * (baseRim + spec) + fresnel, 0, 0.92);

                    // Subtle chromatic warmth/coolness on Clear grazing edge
                    if (isClear && rimA > 0.04) {
                        const tintShift = nx * 14;
                        rimR = clamp(Math.round(255 + tintShift), 220, 255);
                        rimG = 252;
                        rimB = clamp(Math.round(255 - tintShift), 225, 255);
                    }
                }
            }

            dd[idx] = clamp(Math.round(128 + dx * 127), 0, 255);
            dd[idx + 1] = clamp(Math.round(128 + dy * 127), 0, 255);
            dd[idx + 2] = 128;
            dd[idx + 3] = 255;

            rd[idx] = rimR;
            rd[idx + 1] = rimG;
            rd[idx + 2] = rimB;
            rd[idx + 3] = Math.round(rimA * 255);
        }
    }

    dispCtx.putImageData(dispImg, 0, 0);
    rimCtx.putImageData(rimImg, 0, 0);

    const entry = {
        dispUrl: dispCanvas.toDataURL('image/png'),
        rimUrl: rimCanvas.toDataURL('image/png'),
        scale: peakShiftPx,
    };

    if (mapCache.size > 48) {
        const firstKey = mapCache.keys().next().value;
        mapCache.delete(firstKey);
    }
    mapCache.set(key, entry);
    return entry;
}

const SHEET = new CSSStyleSheet();
SHEET.replaceSync(`
:host {
    --lg-radius: 16px;
    --lg-tint: rgb(241 241 241 / 0.565);
    --lg-blur: 14px;
    --lg-scale: 1;
    --lg-tx: 0px;
    --lg-ty: 0px;
    --lg-gx: 50%;
    --lg-gy: 50%;
    --lg-glow: 0;
    --lg-glow-size: 140px;
    display: block;
    position: relative;
    overflow: visible;
    isolation: isolate;
    box-sizing: border-box;
    border-radius: var(--lg-radius);
}

:host([shape="capsule"]) {
    --lg-radius: 9999px;
}

.lg-svg {
    position: absolute;
    width: 0;
    height: 0;
    pointer-events: none;
    overflow: hidden;
}

[part="material"] {
    position: relative;
    display: inherit;
    width: 100%;
    height: 100%;
    border-radius: inherit;
    overflow: visible;
    transform: translate3d(var(--lg-tx), var(--lg-ty), 0) scale(var(--lg-scale));
    transition: transform 340ms cubic-bezier(0.22, 1.28, 0.36, 1);
    will-change: transform;
}

[part="glass"],
[part="tint"],
[part="rim"],
[part="highlight"] {
    position: absolute;
    inset: 0;
    border-radius: inherit;
    pointer-events: none;
}

[part="glass"] {
    z-index: 0;
    overflow: hidden;
    -webkit-backdrop-filter: blur(var(--lg-blur)) saturate(1.12);
    backdrop-filter: blur(var(--lg-blur)) saturate(1.12);
}

[part="tint"] {
    z-index: 1;
    background: var(--lg-tint);
    transition: background-color 220ms ease;
}

[part="rim"] {
    z-index: 3;
    background-size: 100% 100%;
    background-repeat: no-repeat;
    box-shadow:
        inset 0 1px 0 0 rgba(255, 255, 255, 0.32),
        inset 0 -1px 0 0 rgba(255, 255, 255, 0.08);
}

:host([data-scheme="dark"]) [part="rim"] {
    box-shadow:
        inset 0 1px 0 0 rgba(255, 255, 255, 0.22),
        inset 0 -1px 0 0 rgba(255, 255, 255, 0.06);
}

[part="highlight"] {
    z-index: 2;
    opacity: var(--lg-glow);
    background: radial-gradient(
        circle var(--lg-glow-size) at var(--lg-gx) var(--lg-gy),
        rgba(255, 255, 255, 0.24) 0%,
        rgba(255, 255, 255, 0.08) 42%,
        rgba(255, 255, 255, 0) 75%
    );
    transition: opacity 220ms ease;
}

:host([data-scheme="dark"]) [part="highlight"] {
    background: radial-gradient(
        circle var(--lg-glow-size) at var(--lg-gx) var(--lg-gy),
        rgba(255, 255, 255, 0.16) 0%,
        rgba(120, 210, 255, 0.06) 44%,
        rgba(255, 255, 255, 0) 75%
    );
}

[part="content"] {
    position: relative;
    z-index: 4;
    display: inherit;
    width: 100%;
    height: 100%;
    box-sizing: border-box;
    border-radius: inherit;
}

/* Accessibility rules from shayann07/liquidglass */
@media (prefers-reduced-motion: reduce) {
    [part="material"] {
        transform: none !important;
        transition: none !important;
    }
    [part="highlight"] {
        transition: none !important;
    }
}

@media (prefers-reduced-transparency: reduce), (prefers-contrast: more) {
    [part="glass"] {
        -webkit-backdrop-filter: none !important;
        backdrop-filter: none !important;
    }
    :host([data-scheme="light"]) [part="tint"] {
        background: rgba(248, 248, 250, 0.97) !important;
    }
    :host([data-scheme="dark"]) [part="tint"] {
        background: rgba(18, 20, 26, 0.97) !important;
    }
}
`);

export class LiquidGlassElement extends HTMLElement {
    static lensingSupported = LENSING_SUPPORTED;

    static get observedAttributes() {
        return ['variant', 'shape', 'radius', 'tint', 'scheme', 'interactive', 'lensing'];
    }

    constructor() {
        super();
        this._filterId = `lg-f-${++filterCounter}`;
        this._shadow = this.attachShadow({ mode: 'open' });
        this._shadow.adoptedStyleSheets = [SHEET];
        this._shadow.innerHTML = `
            <svg class="lg-svg" aria-hidden="true" focusable="false">
                <defs>
                    <filter id="${this._filterId}" color-interpolation-filters="sRGB" x="0%" y="0%" width="100%" height="100%">
                        <feGaussianBlur in="SourceGraphic" stdDeviation="${WIDE_SIGMA}" edgeMode="duplicate" result="wide"/>
                        <feGaussianBlur in="SourceGraphic" stdDeviation="${FINE_SIGMA}" edgeMode="duplicate" result="fine"/>
                        <feComposite in="fine" in2="wide" operator="arithmetic" k1="0" k2="${FINE_SHARE}" k3="${1 - FINE_SHARE}" k4="0" result="blurred"/>
                        <feImage x="0%" y="0%" width="100%" height="100%" preserveAspectRatio="none" result="dispMap"/>
                        <feDisplacementMap in="blurred" in2="dispMap" scale="8" xChannelSelector="R" yChannelSelector="G"/>
                    </filter>
                </defs>
            </svg>
            <div part="material">
                <div part="glass"></div>
                <div part="tint"></div>
                <div part="highlight"></div>
                <div part="rim"></div>
                <div part="content"><slot></slot></div>
            </div>
        `;

        this._material = this._shadow.querySelector('[part="material"]');
        this._glass = this._shadow.querySelector('[part="glass"]');
        this._rim = this._shadow.querySelector('[part="rim"]');
        this._feImage = this._shadow.querySelector('feImage');
        this._feDisp = this._shadow.querySelector('feDisplacementMap');
        this._blurs = this._shadow.querySelectorAll('feGaussianBlur');
        this._comp = this._shadow.querySelector('feComposite');

        this._raf = 0;
        this._pressed = false;
        this._ro = null;
        this._mo = null;
        this._mqlScheme = null;
        this._mqlMotion = null;
        this._mqlContrast = null;

        this._onPointerMove = this._onPointerMove.bind(this);
        this._onPointerDown = this._onPointerDown.bind(this);
        this._onPointerUp = this._onPointerUp.bind(this);
        this._onPointerLeave = this._onPointerLeave.bind(this);
        this._onKeyDown = this._onKeyDown.bind(this);
        this._onKeyUp = this._onKeyUp.bind(this);
        this._scheduleUpdate = this._scheduleUpdate.bind(this);
    }

    connectedCallback() {
        this._ro = new ResizeObserver(this._scheduleUpdate);
        this._ro.observe(this);

        this._mo = new MutationObserver(this._scheduleUpdate);
        this._mo.observe(document.documentElement, {
            attributes: true,
            attributeFilter: ['data-theme'],
        });

        this._mqlScheme = window.matchMedia('(prefers-color-scheme: dark)');
        this._mqlMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
        this._mqlContrast = window.matchMedia('(prefers-contrast: more), (prefers-reduced-transparency: reduce)');
        this._mqlScheme.addEventListener?.('change', this._scheduleUpdate);
        this._mqlMotion.addEventListener?.('change', this._scheduleUpdate);
        this._mqlContrast.addEventListener?.('change', this._scheduleUpdate);

        this.addEventListener('pointermove', this._onPointerMove, { passive: true });
        this.addEventListener('pointerdown', this._onPointerDown, { passive: true });
        this.addEventListener('pointerup', this._onPointerUp, { passive: true });
        this.addEventListener('pointercancel', this._onPointerUp, { passive: true });
        this.addEventListener('pointerleave', this._onPointerLeave, { passive: true });
        this.addEventListener('keydown', this._onKeyDown);
        this.addEventListener('keyup', this._onKeyUp);

        this._scheduleUpdate();
    }

    disconnectedCallback() {
        this._ro?.disconnect();
        this._mo?.disconnect();
        this._mqlScheme?.removeEventListener?.('change', this._scheduleUpdate);
        this._mqlMotion?.removeEventListener?.('change', this._scheduleUpdate);
        this._mqlContrast?.removeEventListener?.('change', this._scheduleUpdate);
        this.removeEventListener('pointermove', this._onPointerMove);
        this.removeEventListener('pointerdown', this._onPointerDown);
        this.removeEventListener('pointerup', this._onPointerUp);
        this.removeEventListener('pointercancel', this._onPointerUp);
        this.removeEventListener('pointerleave', this._onPointerLeave);
        this.removeEventListener('keydown', this._onKeyDown);
        this.removeEventListener('keyup', this._onKeyUp);
        cancelAnimationFrame(this._raf);
    }

    attributeChangedCallback() {
        this._scheduleUpdate();
    }

    get variant() {
        return this.getAttribute('variant') === 'clear' ? 'clear' : 'regular';
    }
    set variant(v) {
        this.setAttribute('variant', v);
    }

    get shape() {
        return this.getAttribute('shape') === 'capsule' ? 'capsule' : 'rect';
    }
    set shape(v) {
        this.setAttribute('shape', v);
    }

    get radius() {
        const raw = Number(this.getAttribute('radius'));
        return Number.isFinite(raw) ? raw : 20;
    }
    set radius(v) {
        this.setAttribute('radius', String(v));
    }

    get interactive() {
        return this.hasAttribute('interactive');
    }
    set interactive(v) {
        this.toggleAttribute('interactive', Boolean(v));
    }

    _scheduleUpdate() {
        if (this._raf) return;
        this._raf = requestAnimationFrame(() => {
            this._raf = 0;
            this._render();
        });
    }

    _render() {
        const rect = this.getBoundingClientRect();
        const width = rect.width || 120;
        const height = rect.height || 48;
        const shortSide = Math.min(width, height);
        const variant = this.variant;
        const shape = this.shape;
        const effectiveRadius = shape === 'capsule'
            ? shortSide / 2
            : clamp(this.radius, 0, shortSide / 2);

        const scheme = getEffectiveScheme(this.getAttribute('scheme') || 'auto');
        const dark = scheme === 'dark';
        this.dataset.scheme = scheme;
        this.dataset.engine = 'html';

        this.style.setProperty('--lg-radius', shape === 'capsule' ? '9999px' : `${effectiveRadius}px`);
        this.style.setProperty('--lg-glow-size', `${Math.max(96, Math.round(shortSide * 1.35))}px`);

        // Compute measured tint
        const customTint = this.getAttribute('tint');
        let tintCss;
        if (customTint) {
            tintCss = customTint;
        } else if (variant === 'clear') {
            const sf = elementSizeFactor(width, height);
            const alpha = (dark ? 0.055 : 0.10) * (0.9 + 0.35 * sf);
            tintCss = dark
                ? `rgba(255, 255, 255, ${alpha.toFixed(3)})`
                : `rgba(255, 255, 255, ${(alpha * 1.8).toFixed(3)})`;
        } else {
            // Measured Glass.Regular: light 241/255 @ 0.565; dark black@0.451 + 35/255 lift
            tintCss = dark
                ? 'rgba(28, 32, 42, 0.52)'
                : 'rgba(241, 243, 247, 0.565)';
        }
        this.style.setProperty('--lg-tint', tintCss);

        const highContrast = this._mqlContrast?.matches;
        const lensingOff = this.getAttribute('lensing') === 'off';
        const useLensing = LENSING_SUPPORTED && !lensingOff && !highContrast && width >= 24 && height >= 24;

        // Build SDF optical maps (cached across identically sized cards)
        const maps = buildOpticalMaps({
            width,
            height,
            radius: effectiveRadius,
            variant,
            dark,
        });

        this._rim.style.backgroundImage = highContrast ? 'none' : `url("${maps.rimUrl}")`;

        if (highContrast) {
            this.dataset.optics = 'flat';
            this._glass.style.backdropFilter = '';
            this._glass.style.webkitBackdropFilter = '';
            return;
        }

        if (useLensing) {
            this.dataset.optics = 'lens';
            if (variant === 'clear') {
                this._blurs[0].setAttribute('stdDeviation', String(CLEAR_SIGMA));
                this._blurs[1].setAttribute('stdDeviation', '0.4');
                this._comp.setAttribute('k2', '0.55');
                this._comp.setAttribute('k3', '0.45');
            } else {
                this._blurs[0].setAttribute('stdDeviation', String(WIDE_SIGMA));
                this._blurs[1].setAttribute('stdDeviation', String(FINE_SIGMA));
                this._comp.setAttribute('k2', String(FINE_SHARE));
                this._comp.setAttribute('k3', String(1 - FINE_SHARE));
            }
            this._feImage.setAttribute('href', maps.dispUrl);
            this._feDisp.setAttribute('scale', String(maps.scale.toFixed(2)));
            this._glass.style.backdropFilter = `url(#${this._filterId})`;
            this._glass.style.webkitBackdropFilter = `blur(${variant === 'clear' ? 5 : 14}px) saturate(1.12)`;
        } else {
            this.dataset.optics = 'frost';
            this.style.setProperty('--lg-blur', variant === 'clear' ? '5px' : '14px');
            this._glass.style.backdropFilter = '';
            this._glass.style.webkitBackdropFilter = '';
        }
    }

    _onPointerMove(e) {
        if (!this.interactive || this._mqlMotion?.matches) return;
        const rect = this.getBoundingClientRect();
        if (!rect.width || !rect.height) return;
        const x = e.clientX - rect.left;
        const y = e.clientY - rect.top;
        this.style.setProperty('--lg-gx', `${x.toFixed(1)}px`);
        this.style.setProperty('--lg-gy', `${y.toFixed(1)}px`);
        this.style.setProperty('--lg-glow', this._pressed ? '1' : '0.68');

        if (this._pressed) {
            const dx = clamp(((x / rect.width) - 0.5) * 4, -2, 2);
            const dy = clamp(((y / rect.height) - 0.5) * 4, -2, 2);
            this.style.setProperty('--lg-tx', `${dx.toFixed(2)}px`);
            this.style.setProperty('--lg-ty', `${dy.toFixed(2)}px`);
        }
    }

    _onPointerDown(e) {
        if (!this.interactive || this._mqlMotion?.matches) return;
        this._pressed = true;
        this._onPointerMove(e);
        this.style.setProperty('--lg-scale', '1.028');
        this.style.setProperty('--lg-glow', '1');
    }

    _onPointerUp() {
        if (!this._pressed) return;
        this._pressed = false;
        this.style.setProperty('--lg-scale', '1');
        this.style.setProperty('--lg-tx', '0px');
        this.style.setProperty('--lg-ty', '0px');
        this.style.setProperty('--lg-glow', '0.5');
    }

    _onPointerLeave() {
        this._pressed = false;
        this.style.setProperty('--lg-scale', '1');
        this.style.setProperty('--lg-tx', '0px');
        this.style.setProperty('--lg-ty', '0px');
        this.style.setProperty('--lg-glow', '0');
    }

    _onKeyDown(e) {
        if (!this.interactive || this._mqlMotion?.matches) return;
        if (e.key === ' ' || e.key === 'Enter') {
            this.style.setProperty('--lg-scale', '1.028');
            this.style.setProperty('--lg-glow', '0.9');
        }
    }

    _onKeyUp(e) {
        if (!this.interactive) return;
        if (e.key === ' ' || e.key === 'Enter') {
            this.style.setProperty('--lg-scale', '1');
            this.style.setProperty('--lg-glow', '0');
        }
    }
}

if (!customElements.get('liquid-glass')) {
    customElements.define('liquid-glass', LiquidGlassElement);
}
