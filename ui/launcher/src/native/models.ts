import type { Preferences } from '../domain/types';

export interface NativeModDependency {
  name: string;
  title: string;
  requiredVersion: string;
  installedVersion: string;
  optional: boolean;
  status: 'missing' | 'outdated' | 'disabled' | 'enabled';
}

export interface NativeMod {
  id: string;
  title: string;
  version: string;
  loaderVersion: string;
  author: string;
  description: string;
  deps: string[];
  dependencies?: NativeModDependency[];
  side: number;
  size: number;
  enabled: boolean;
  error?: string;
  builtin?: boolean;
  changed?: number;
}
export interface NativePack {
  name: string;
  mods: string[];
}
export interface NativePatch {
  builtin?: boolean;
  required?: boolean;
  version?: string;
  id: string;
  name: string;
  description: string;
  targetVersion: string;
  launchArguments: string[];
  enabled: boolean;
}
export type PerformanceProfile = 'power-saving' | 'balanced' | 'high' | 'max';

export interface NativePreferences extends Partial<Preferences> {
  controlTextureSource?: 'drawn' | 'pe';
  autoBackup?: boolean;
  wifiOnly?: boolean;
  launchArguments?: string[];
  rendererPlugin?: string;
  fna3dSdl?: 'sdl2' | 'sdl3';
  supportsSdl2?: boolean;
  dotnetRuntime?: '10' | '11';
  cpuScheduling?: 'system' | 'performance';
  performanceProfile?: PerformanceProfile;
  renderResolutionPercent?: number;
  fixed1080p?: boolean;
  customResolutionEnabled?: boolean;
  customResolutionWidth?: number;
  customResolutionHeight?: number;
  highRefreshRate?: boolean;
  gameFrameRateCap?: 0 | 60 | 120;
  vulkanDiagnostics?: boolean;
  glesDiscardTargets?: boolean;
  textureMemorySaving?: boolean;
  textureOriginalsOnDisk?: boolean;
  managedMemoryMode?: 'default' | 'balanced' | 'aggressive';
  managedHeapLimitMiB?: number;
  discordPresence?: boolean;
}
export interface NativeRenderer {
  identity: string;
  packageName: string;
  packageVersion: string;
  rendererId: string;
  displayName: string;
  description: string;
  backend: string;
}
export interface NativeInstalledVersion {
  id: string;
  version: string;
  active: boolean;
  available: boolean;
}
export type TerrariaSource = 'steam' | 'gog' | 'android';
export interface NativeInstalledTerraria {
  source: TerrariaSource;
  version: string;
  active: boolean;
  hasPeTextures: boolean;
}
export interface NativeInstance {
  id: string;
  name: string;
  active: boolean;
  archived?: boolean;
  deleting?: boolean;
  versionId?: string;
}
export interface NativeSnapshot {
  protocol: 1;
  systemLocale?: string;
  releaseSource?: 'GitHub' | 'Gitee';
  busy: boolean;
  launchBlocked?: boolean;
  launchMessage?: string;
  message: string;
  progress: number;
  error: string | null;
  retry: boolean;
  operation: string;
  downloadCanPause?: boolean;
  launchStage?: 'resources' | 'ownership' | 'controls' | 'handoff' | null;
  ready: boolean;
  peContentMismatch?: boolean;
  storageGranted?: boolean;
  runtime: boolean;
  dotnetRuntimes?: ('10' | '11')[];
  net11DownloadSupported?: boolean;
  net11Installed?: boolean;
  modDevelopmentInstalled?: boolean;
  terraria: string | null;
  packageRevision?: number;
  terrariaSource?: TerrariaSource | null;
  installedTerraria?: NativeInstalledTerraria[];
  tml: string | null;
  installedVersions?: NativeInstalledVersion[];
  instances?: NativeInstance[];
  activeInstance?: string;
  mods: NativeMod[];
  packs: NativePack[];
  patches: NativePatch[];
  renderers?: NativeRenderer[];
  deviceInfo?: {
    model: string;
    soc: string;
    cpuCores: number;
    androidVersion: string;
    sdkInt: number;
    is64Bit: boolean;
    totalRamMiB: number;
    availableRamMiB: number;
    autoHeapLimitMiB: number;
    safeMaxHeapLimitMiB: number;
  };
  systemMemory?: NativeSystemMemory;
  deviceTotalRamMiB?: number;
  preferences: NativePreferences;
  appVersion: string;
  discordPresenceAvailable?: boolean;
}
export interface NativeSystemMemory {
  totalMiB: number;
  availableMiB: number;
  usedMiB: number;
  defaultLimitMiB: number;
  maxLimitMiB: number;
}
export interface NativeRelease {
  id: string;
  tag: string;
  name: string;
  preview: boolean;
  size: number;
}
export interface ReleasePage {
  source: 'gitee' | 'github';
  pinnedOnly: boolean;
  releases: NativeRelease[];
  hasMore: boolean;
}
