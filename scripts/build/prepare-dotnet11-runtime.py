"""Stage the pinned .NET 11 CoreCLR runtime pack for an Android ABI."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import tarfile
import tempfile
import urllib.request
import zipfile

VERSION = "11.0.0"
DIGESTS = {
    "android-arm64": "9fc85212e1f348bb73dd05986be09436dcf8e610db37648e25cc6e96aae69683",
    "android-arm": "2c3f846beaabbc2bf2540a5feb8b6647fe638e59e9427268183e2264fd266625",
}


def stage(output, package, rid):
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as temp:
        temp = Path(temp)
        if package is None:
            package = temp / "runtime.nupkg"
            package_id = f"microsoft.netcore.app.runtime.{rid}"
            url = f"https://api.nuget.org/v3-flatcontainer/{package_id}/{VERSION}/{package_id}.{VERSION}.nupkg"
            urllib.request.urlretrieve(url, package)
        if hashlib.sha256(package.read_bytes()).hexdigest() != DIGESTS[rid]:
            raise ValueError(f"Unexpected runtime package digest for {rid}")
        hashes = {}
        with zipfile.ZipFile(package) as source, tarfile.open(temp / "dotnet.tar.xz", "w:xz", preset=7) as archive:
            for entry in source.namelist():
                path = Path(entry)
                if entry in ("LICENSE.TXT", "THIRD-PARTY-NOTICES.TXT"):
                    relative = path.name
                elif (entry.startswith(f"runtimes/{rid}/lib/net11.0/") and path.suffix in (".dll", ".json")
                      or entry.startswith(f"runtimes/{rid}/native/") and path.suffix == ".so"):
                    relative = f"shared/Microsoft.NETCore.App/{VERSION}/{path.name}"
                else:
                    continue
                data = source.read(entry)
                header = tarfile.TarInfo(relative)
                header.size = len(data)
                archive.addfile(header, io.BytesIO(data))
                hashes[relative] = hashlib.sha256(data).hexdigest()
        (temp / "file-sha256.json").write_text(json.dumps(hashes, sort_keys=True), encoding="utf-8")
        for name in ("dotnet.tar.xz", "file-sha256.json"):
            (temp / name).replace(output / name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--package", type=Path)
    parser.add_argument("--rid", required=True, choices=DIGESTS)
    args = parser.parse_args()
    stage(args.output, args.package, args.rid)
