import type { NativePreferences } from '../../native/models';

export type CrashAdviceAction = 'enable-low-ram' | 'switch-gles' | 'open-mods';

export interface CrashAdvice {
  kind: 'oom' | 'vulkan' | 'renderer-plugin' | 'storage' | 'missing-mod' | 'unsupported-tml';
  titleKey: string;
  summaryKey: string;
  summaryVars?: Readonly<Record<string, string | number>>;
  action?: {
    kind: CrashAdviceAction;
    labelKey: string;
    doneToastKey: string;
  };
}

export function diagnoseCrashReport(
  reportText: string,
  preferences?: Pick<
    NativePreferences,
    'rendererPlugin' | 'textureMemorySaving' | 'managedMemoryMode'
  > | null,
): CrashAdvice | null {
  if (!reportText) return null;

  const rendererMatch = reportText.match(/渲染器:\s*([^\s；;\r\n]+)/);
  const renderer = rendererMatch?.[1] ?? preferences?.rendererPlugin ?? 'native';
  const rssMib = Number(reportText.match(/进程 RSS:\s*(\d+)\s*MiB/)?.[1] ?? 0);
  const pssMib = Number(reportText.match(/进程 PSS:\s*(\d+)\s*MiB/)?.[1] ?? 0);
  const peakMib = Math.max(rssMib, pssMib);

  const isOom =
    /系统内存不足|REASON_LOW_MEMORY|OutOfMemoryException|OutOfMemoryError/i.test(reportText) ||
    (/信号:\s*SIGKILL/.test(reportText) && peakMib >= 1800);

  if (isOom) {
    const activeRenderer = preferences?.rendererPlugin || 'native';
    const astcSupported = activeRenderer === 'native' || activeRenderer === 'vulkan';
    const alreadyOptimized =
      astcSupported &&
      preferences?.textureMemorySaving === true &&
      preferences?.managedMemoryMode === 'aggressive';
    const needsRendererSwitch = !astcSupported;
    return {
      kind: 'oom',
      titleKey: '检测到内存不足（OOM）',
      summaryKey: peakMib > 0
        ? alreadyOptimized
          ? '游戏进程在占用约 {peakMib} MiB 时被系统回收。已开启低内存优化，建议关闭部分大型模组或后台应用。'
          : needsRendererSwitch
            ? '游戏进程在占用约 {peakMib} MiB 时被系统回收。当前渲染器不支持 ASTC，切回 OpenGL ES 3 并开启纹理压缩与激进内存回收可大幅降低闪退。'
            : '游戏进程在占用约 {peakMib} MiB 时被系统回收。开启纹理压缩（ASTC）和激进内存回收可大幅降低闪退。'
        : alreadyOptimized
          ? '游戏进程因系统内存不足退出。已开启低内存优化，建议关闭部分大型模组或后台应用。'
          : needsRendererSwitch
            ? '游戏进程因系统内存不足退出。当前渲染器不支持 ASTC，切回 OpenGL ES 3 并开启纹理压缩与激进内存回收可大幅降低闪退。'
            : '游戏进程因系统内存不足退出。开启纹理压缩（ASTC）和激进内存回收可大幅降低闪退。',
      summaryVars: peakMib > 0 ? { peakMib } : undefined,
      action: alreadyOptimized
        ? {
            kind: 'open-mods',
            labelKey: '打开模组列表',
            doneToastKey: '已跳转到模组列表',
          }
        : {
            kind: 'enable-low-ram',
            labelKey: '一键开启低内存优化（ASTC + 激进回收）',
            doneToastKey: '已开启 ASTC 纹理压缩与激进内存回收',
          },
    };
  }

  if (
    /无法创建运行时暂存目录|无法创建启动器暂存目录|ENOSPC|No space left on device/i.test(reportText)
  ) {
    return {
      kind: 'storage',
      titleKey: '检测到存储空间或运行时解压异常',
      summaryKey: '请确保手机内部存储至少有 2 GB 可用空间，然后重启启动器重试。',
    };
  }

  const isNativeCrash =
    /Native 崩溃|REASON_CRASH_NATIVE|信号:\s*(?:SIGSEGV|SIGABRT|SIGBUS|SIGILL)/i.test(reportText);
  if (
    isNativeCrash &&
    (renderer === 'vulkan' || /vkCreate|libvk|SDL_gpu_vulkan|Vulkan/i.test(reportText))
  ) {
    return {
      kind: 'vulkan',
      titleKey: '检测到 Vulkan 图形驱动崩溃',
      summaryKey: '当前设备的 Vulkan 驱动可能不兼容，建议切回更稳定的 OpenGL ES 3 渲染器。',
      action:
        preferences?.rendererPlugin === 'native'
          ? undefined
          : {
              kind: 'switch-gles',
              labelKey: '一键切换为 OpenGL ES 3',
              doneToastKey: '已切换渲染器为 OpenGL ES 3',
            },
    };
  }

  if (isNativeCrash && renderer !== 'native' && renderer !== 'vulkan') {
    return {
      kind: 'renderer-plugin',
      titleKey: '检测到外部渲染器插件崩溃',
      summaryKey: '所选渲染器插件（{renderer}）在当前设备发生原生崩溃，建议切回系统 OpenGL ES 3。',
      summaryVars: { renderer },
      action:
        preferences?.rendererPlugin === 'native'
          ? undefined
          : {
              kind: 'switch-gles',
              labelKey: '一键切换为 OpenGL ES 3',
              doneToastKey: '已切换渲染器为 OpenGL ES 3',
            },
    };
  }

  const missingModMatch = reportText.match(
    /(?:MissingModException|depends on|requires mod)[^\r\n:]*[:\s]+([A-Za-z][A-Za-z0-9_]{1,40})/i,
  );
  if (missingModMatch || /MissingModException/i.test(reportText)) {
    const modName = missingModMatch?.[1];
    return {
      kind: 'missing-mod',
      titleKey: '检测到缺少模组前置依赖',
      summaryKey: modName
        ? '缺少前置模组 {modName}，请前往模组页下载依赖或关闭相关模组。'
        : '某个已启用模组缺少前置依赖，请前往模组页检查依赖或关闭最近启用的模组。',
      summaryVars: modName ? { modName } : undefined,
      action: {
        kind: 'open-mods',
        labelKey: '打开模组列表',
        doneToastKey: '已跳转到模组列表',
      },
    };
  }

  if (/此 tModLoader 版本未经适配|tModLoader.*not supported/i.test(reportText)) {
    return {
      kind: 'unsupported-tml',
      titleKey: '检测到不受支持的 tModLoader 版本',
      summaryKey: '请在「游戏」页切换到稳定版（Stable）已适配的 tModLoader 版本后重试。',
    };
  }

  return null;
}
