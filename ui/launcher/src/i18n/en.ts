import shell from './en-shell';
import updates from './en-updates';
import controlPacks from './en-control-packs';
import demo from './en-demo';
import editors from './en-editors';
import library from './en-library';
import settings from './en-settings';
import stores from './en-stores';
import nativeMessages from './en-native';

const english: Record<string, string> = {
  ...updates,
  '轻磨砂控件更新': 'Frosted control changes',
  '更新日期': 'Update date',
  '更新内容': 'What changed',
  '普通控件使用轻磨砂底色，默认透明度为 10%。': 'Standard controls use a lightly frosted background with 10% transparency by default.',
  '控件模糊跟随背景模糊滑杆，取其数值的 35%，上限为 8px。': 'Control blur uses 35% of the background blur setting, up to 8 px.',
  '侧栏保留玻璃选中效果，开关采用纯色轨道和滑块。': 'The sidebar uses glass to highlight the selection. Switches use solid tracks and thumbs.',
  ...nativeMessages,
  ...controlPacks,
  ...demo,
  ...editors,
  ...library,
  ...settings,
  ...stores,
  ...shell,
  界面语言: 'Language',
  '选择启动器的显示语言。': 'Choose the launcher’s display language.',
  跟随系统: 'Follow system',
  刷新公告: 'Refresh',
  '同步失败，正在显示上次保存的公告。': 'Offline · showing saved updates.',
  '无法获取公告，请检查网络后重试。': 'Could not load updates. Check your connection and retry.',
  '正在获取公告…': 'Loading updates…',
  '暂无更新公告。': 'No updates yet.',
  首页: 'Home',
  游戏: 'Games',
  模组: 'Mods',
  补丁: 'Patches',
  设置: 'Settings',
  资源: 'Resources',
  模组包: 'Mod packs',
  下载: 'Downloads',
  下载进度: 'Download progress',
  '下载 - 游戏': 'Downloads · Games',
  '下载 - 模组': 'Downloads · Mods',
  '下载 - 资源': 'Downloads · Resources',
  '下载 - 模组包': 'Downloads · Mod packs',
  任务仍在进行: 'A task is still running',
  '正在检查安装状态…': 'Checking installation status…',
  '正在取消…': 'Canceling…',
  '正在处理…': 'Working…',
  操作完成: 'Done',
  游戏异常退出: 'The game closed unexpectedly',
  游戏崩溃报告: 'Game crash report',
  复制报告: 'Copy report',
  分享诊断包: 'Share diagnostic ZIP',
  分享最近一次崩溃诊断包: 'Share latest crash diagnostic ZIP',
  没有已保存的崩溃报告: 'No saved crash report',
  无法分享诊断包: 'Could not share the diagnostic ZIP',
  无法复制报告: 'Could not copy the report',
  '检测到内存不足（OOM）': 'Out of memory (OOM) detected',
  '游戏进程在占用约 {peakMib} MiB 时被系统回收。已开启低内存优化，建议关闭部分大型模组或后台应用。':
    'Android closed the game at ~{peakMib} MiB RAM. Low-RAM options are already on — try disabling heavy mods or closing background apps.',
  '游戏进程在占用约 {peakMib} MiB 时被系统回收。开启纹理压缩（ASTC）和激进内存回收可大幅降低闪退。':
    'Android closed the game at ~{peakMib} MiB RAM. Turning on ASTC texture compression and aggressive GC greatly reduces memory crashes.',
  '游戏进程在占用约 {peakMib} MiB 时被系统回收。当前渲染器不支持 ASTC，切回 OpenGL ES 3 并开启纹理压缩与激进内存回收可大幅降低闪退。':
    'Android closed the game at ~{peakMib} MiB RAM. The current renderer does not support ASTC — switching back to OpenGL ES 3 with texture compression and aggressive GC greatly reduces memory crashes.',
  '游戏进程因系统内存不足退出。已开启低内存优化，建议关闭部分大型模组或后台应用。':
    'Android closed the game due to low memory. Low-RAM options are already on — try disabling heavy mods or closing background apps.',
  '游戏进程因系统内存不足退出。开启纹理压缩（ASTC）和激进内存回收可大幅降低闪退。':
    'Android closed the game due to low memory. Turning on ASTC texture compression and aggressive GC greatly reduces memory crashes.',
  '游戏进程因系统内存不足退出。当前渲染器不支持 ASTC，切回 OpenGL ES 3 并开启纹理压缩与激进内存回收可大幅降低闪退。':
    'Android closed the game due to low memory. The current renderer does not support ASTC — switching back to OpenGL ES 3 with texture compression and aggressive GC greatly reduces memory crashes.',
  '一键开启低内存优化（ASTC + 激进回收）': 'Enable Low-RAM Fix (ASTC + Aggressive GC)',
  '已开启 ASTC 纹理压缩与激进内存回收': 'Enabled ASTC texture compression and aggressive GC',
  检测到存储空间或运行时解压异常: 'Storage or runtime extraction error detected',
  '请确保手机内部存储至少有 2 GB 可用空间，然后重启启动器重试。':
    'Make sure you have at least 2 GB of free internal storage, then restart the launcher and try again.',
  '检测到 Vulkan 图形驱动崩溃': 'Vulkan graphics driver crash detected',
  '当前设备的 Vulkan 驱动可能不兼容，建议切回更稳定的 OpenGL ES 3 渲染器。':
    'Your device Vulkan driver may be incompatible. Switch back to the OpenGL ES 3 renderer for stability.',
  检测到外部渲染器插件崩溃: 'External renderer plugin crash detected',
  '所选渲染器插件（{renderer}）在当前设备发生原生崩溃，建议切回系统 OpenGL ES 3。':
    'The selected renderer plugin ({renderer}) crashed natively on this device. Switch back to system OpenGL ES 3.',
  '一键切换为 OpenGL ES 3': 'Switch to OpenGL ES 3',
  '已切换渲染器为 OpenGL ES 3': 'Switched renderer to OpenGL ES 3',
  检测到缺少模组前置依赖: 'Missing mod dependency detected',
  '缺少前置模组 {modName}，请前往模组页下载依赖或关闭相关模组。':
    'Missing required dependency {modName}. Open Mods to install it or disable the dependent mod.',
  '某个已启用模组缺少前置依赖，请前往模组页检查依赖或关闭最近启用的模组。':
    'An enabled mod is missing a dependency. Open Mods to install dependencies or disable your newest mod.',
  打开模组列表: 'Open Mods',
  已跳转到模组列表: 'Opened Mods page',
  '检测到不受支持的 tModLoader 版本': 'Unsupported tModLoader version detected',
  '请在「游戏」页切换到稳定版（Stable）已适配的 tModLoader 版本后重试。':
    'Open Games and switch to a supported Stable tModLoader version.',
  已应用建议修复: 'Fix applied',
  无法应用建议修复: 'Could not apply the suggested fix',
  'Android 操作失败': 'Android operation failed',
  '此功能需要 Android 启动器': 'This feature requires the Android launcher',
  '操作等待超时，请查看任务或重试':
    'The operation timed out. Check Downloads and tasks or try again.',
  '正在通过 Steam 验证 Terraria 所有权…': 'Verifying Terraria ownership with Steam…',
  '正在准备触控布局与启动参数…': 'Preparing touch controls and launch arguments…',
  'Steam 未能确认 Terraria 所有权，请登录拥有游戏的账户后重试':
    'Steam could not verify Terraria ownership. Sign in with an account that owns the game and try again.',
  '关闭启动器会取消当前操作，请在下载与任务中先完成或取消。':
    'Closing the launcher will cancel the current operation. Let it finish or cancel it in Downloads and tasks.',
  低内存设备启动提醒: 'Low-RAM Launch Warning',
  '检测到约 {ramGb} GB 内存并启用了大型模组':
    'Detected ~{ramGb} GB RAM with heavy mods enabled',
  '当前设备内存约 {ramGb} GB，且已启用 {mods} 等大型模组，但尚未开启 ASTC 纹理压缩，加载过程容易被系统因内存不足终止。':
    'This device has ~{ramGb} GB RAM with heavy mods ({mods}) enabled while ASTC texture compression is OFF. Android may close the game mid-load due to low memory.',
  '当前设备内存约 {ramGb} GB，且已启用 {count} 个模组，但尚未开启 ASTC 纹理压缩，加载过程容易被系统因内存不足终止。':
    'This device has ~{ramGb} GB RAM with {count} mods enabled while ASTC texture compression is OFF. Android may close the game mid-load due to low memory.',
  一键优化并启动: 'Optimize & Launch',
  仍然直接启动: 'Launch Anyway',
  '已开启低内存优化，正在启动…': 'Low-RAM optimization enabled, launching…',
  '低内存设置保存失败，将继续启动': 'Could not save low-RAM settings; launching anyway',
};

export default english;
