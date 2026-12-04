import { useState } from 'react';
import type { PerformanceProfile } from '../native/models';
import { useTranslation } from '../i18n';

interface ProfileMeta {
  id: PerformanceProfile;
  name: string;
  tag: string;
  summary: string;
  fps: number;
  battery: number;
  heat: number;
  cpu: string;
  adpf: string;
  thermal: string;
  gc: string;
  warning?: string;
}

export const PERFORMANCE_PROFILE_LIST: readonly ProfileMeta[] = [
  {
    id: 'power-saving',
    name: '省电模式',
    tag: '低温',
    summary: '更长续航，机身更凉爽',
    fps: 2,
    battery: 4,
    heat: 1,
    cpu: '系统默认调度（优先能效）',
    adpf: '宽松目标（115% 帧预算）',
    thermal: '较早降负载（轻度升温即触发）',
    gc: '温和压缩托管堆，降低功耗',
  },
  {
    id: 'balanced',
    name: '均衡模式',
    tag: '推荐',
    summary: '流畅游玩与温控兼顾',
    fps: 3,
    battery: 3,
    heat: 2,
    cpu: '系统默认调度',
    adpf: '标准目标（100% 帧预算）',
    thermal: '常规温控步进（过热时降负载）',
    gc: '持续低延迟 GC',
  },
  {
    id: 'high',
    name: '高性能',
    tag: '强劲',
    summary: '性能核绑定，适合 Boss 战与大型模组',
    fps: 4,
    battery: 2,
    heat: 3,
    cpu: '主线程绑定大核与超大核',
    adpf: '主动目标（92% 帧预算）',
    thermal: '延后降负载（重度升温时触发）',
    gc: '低延迟 GC + 更大 Gen0 预算',
  },
  {
    id: 'max',
    name: '极致性能',
    tag: '满血',
    summary: '最高帧率，发热与耗电更快',
    fps: 4,
    battery: 1,
    heat: 4,
    cpu: '性能核绑定 + 主线程优先级提升',
    adpf: '激进目标（85% 帧预算）',
    thermal: '关闭启动器侧降负载（仅保留系统保护）',
    gc: '最大 Gen0 裕量，减少 GC 停顿',
    warning: '极致性能会持续拉高 CPU 与 ADPF 目标以换取最高帧率，设备会更快发热并增加耗电。',
  },
];

export function resolvePerformanceProfile(
  profile?: string,
  legacyCpuScheduling?: string,
): PerformanceProfile {
  if (
    profile === 'power-saving' ||
    profile === 'balanced' ||
    profile === 'high' ||
    profile === 'max'
  ) {
    return profile;
  }
  return legacyCpuScheduling === 'performance' ? 'high' : 'balanced';
}

function MeterPips({ value, warnFrom }: { value: number; warnFrom?: number }) {
  return (
    <span className="perf-meter-pips" aria-hidden="true">
      {[1, 2, 3, 4].map((index) => {
        const active = index <= value;
        const warn = active && warnFrom !== undefined && index >= warnFrom;
        return (
          <span
            key={index}
            className={`perf-meter-pip${active ? (warn ? ' warn' : ' on') : ''}`}
          />
        );
      })}
    </span>
  );
}

export function PerformanceProfilePicker({
  value,
  onChange,
  disabled = false,
}: {
  value: PerformanceProfile;
  onChange: (next: PerformanceProfile) => void;
  disabled?: boolean;
}) {
  const { t } = useTranslation();
  const [showDetails, setShowDetails] = useState(false);
  const current =
    PERFORMANCE_PROFILE_LIST.find((item) => item.id === value) ?? PERFORMANCE_PROFILE_LIST[1];

  return (
    <div className="perf-profile-block">
      <div className="perf-profile-grid" role="radiogroup" aria-label={t('性能模式')}>
        {PERFORMANCE_PROFILE_LIST.map((item) => {
          const active = item.id === value;
          return (
            <button
              key={item.id}
              type="button"
              role="radio"
              aria-checked={active}
              disabled={disabled}
              className={`perf-profile-card${active ? ' active' : ''}`}
              onClick={() => onChange(item.id)}
            >
              <span className="perf-profile-top">
                <span className="perf-profile-name">{t(item.name)}</span>
                <span className="perf-profile-tag">{t(item.tag)}</span>
              </span>
              <span className="perf-profile-sub">{t(item.summary)}</span>
            </button>
          );
        })}
      </div>

      <div className="perf-profile-summary">
        <div className="perf-meters">
          <span className="perf-meter">
            <span>{t('帧率')}</span>
            <MeterPips value={current.fps} />
          </span>
          <span className="perf-meter">
            <span>{t('续航')}</span>
            <MeterPips value={current.battery} />
          </span>
          <span className="perf-meter">
            <span>{t('发热')}</span>
            <MeterPips value={current.heat} warnFrom={3} />
          </span>
        </div>
        <button
          type="button"
          className="perf-details-toggle"
          aria-expanded={showDetails}
          onClick={() => setShowDetails((open) => !open)}
        >
          {t(showDetails ? '收起策略详情' : '查看策略详情')}
        </button>
      </div>

      {showDetails && (
        <div className="perf-details-grid">
          <div className="perf-detail-row">
            <span>{t('CPU 调度')}</span>
            <strong>{t(current.cpu)}</strong>
          </div>
          <div className="perf-detail-row">
            <span>{t('ADPF 帧目标')}</span>
            <strong>{t(current.adpf)}</strong>
          </div>
          <div className="perf-detail-row">
            <span>{t('温控策略')}</span>
            <strong>{t(current.thermal)}</strong>
          </div>
          <div className="perf-detail-row">
            <span>{t('.NET 垃圾回收')}</span>
            <strong>{t(current.gc)}</strong>
          </div>
        </div>
      )}

      {current.warning && <p className="perf-warning-strip">{t(current.warning)}</p>}

      <p className="perf-boundary-note">
        {t('性能模式仅调整 CPU 调度、ADPF 帧目标、温控策略与 GC 预算，不会改动分辨率、刷新率、ASTC 或渲染器（CPU 调度、基础 GC 预算与 ADPF 帧目标始终生效；温控降负载步进与低延迟 GC 调优需同时启用可选补丁「性能优化套件」）。按实例保存，下次启动游戏生效。')}
      </p>
    </div>
  );
}
