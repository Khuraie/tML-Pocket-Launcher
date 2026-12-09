"""Build importable DLL patches against local game, SDK and audited mod assemblies."""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile


def integer(key, label, default, minimum, maximum):
    return dict(key=key, label=label, type="integer", default=default, min=minimum, max=maximum)


workers = integer("workers", "粒子计算最大并行数（1 为串行）", 2, 1, 4)
targets = [
    ("Calamity", "CalamityMod", "2.2.4", "灾厄战斗特效",
     "多 Boss 或密集弹幕时减少普通烟雾。大批量灾厄与神吞扭曲粒子可并行更新。",
     [workers, integer("smokePercent", "拥挤场景普通烟雾保留率（%）", 50, 10, 100)]),
    ("Fargo", "FargowiltasSouls", "1.7.3.9", "法狗魂弹幕拖尾",
     "多 Boss 或密集弹幕时省略远处突变体环形弹和小球的光晕与拖尾。弹体单独绘制。",
     [integer("nearRadius", "保留完整拖尾的近身范围（像素）", 320, 160, 800)]),
    ("Wrath", "NoxusBoss", "1.2.31", "众神之怒粒子顶点",
     "为大型基础快速粒子系统分块生成顶点，在渲染线程上传。可与内置索引缓存同时使用。",
     [workers]),
]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("csc", "framework", "game", "sdk", "detour", "calamity", "fargo", "wrath"):
        parser.add_argument("--" + name, required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    for name, mod, version, title, description, settings in targets:
        entry = "PocketBossEffects." + name
        refs = [*args.framework.glob("*.dll"), args.game / "tModLoader.dll", args.game / "FNA.dll",
                args.game / "ReLogic.dll", args.sdk, args.detour, getattr(args, name.lower())]
        sources = [root / (name + ".cs")]
        if name != "Wrath":
            sources.append(root / "CombatLoad.cs")
        with tempfile.TemporaryDirectory() as temp:
            dll = Path(temp) / (name + "BossEffects.dll")
            subprocess.run(["dotnet", str(args.csc), "-nologo", "-target:library", "-optimize+",
                            "-deterministic+", "-out:" + str(dll), *("-r:" + str(r) for r in refs),
                            *map(str, sources)], check=True)
            manifest = dict(format=2, apiVersion=1, id="pocket.bosseffects." + name.lower(),
                            name=title, version="1.0.0", scope="mod", targetMod=mod,
                            description=description, assembly=dll.name,
                            patches=[dict(id="main", entryPoint=entry, targetModVersions=[version],
                                          settings=settings)])
            archive = root / (name + ".tmlpatch")
            with ZipFile(archive, "w", ZIP_DEFLATED) as out:
                out.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2))
                out.write(dll, dll.name)
            print(archive)


if __name__ == "__main__":
    main()
