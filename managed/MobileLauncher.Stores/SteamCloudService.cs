using System.IO.Compression;
using System.Net;
using System.Security.Cryptography;
using System.Text.Json.Nodes;
using SteamKit2;
using SteamKit2.Internal;

namespace MobileLauncher.Stores;

internal static class SteamCloudService
{
    private static readonly uint[] CloudApps = [105600, 1281930]; // Terraria + tModLoader
    private static readonly string[] WorldExts = [".wld", ".twld"];
    private static readonly string[] PlayerExts = [".plr", ".tplr"];

    internal static async Task<JsonObject> ListCloudAsync(SteamClient client, CancellationToken ct)
    {
        var steamId = client.SteamID?.ConvertToUInt64()
            ?? throw new InvalidOperationException("需要先登录 Steam 账户");
        var unified = client.GetHandler<SteamUnifiedMessages>()
            ?? throw new IOException("Steam Unified 服务不可用");
        var cloud = unified.CreateService<Cloud>();

        var worlds = new JsonArray();
        var players = new JsonArray();
        var diagnostics = new JsonArray();

        foreach (var appId in CloudApps)
        {
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var appName = appId == 1281930 ? "tModLoader" : "Terraria";

            void TryAddFile(string filename, long size, ulong timestamp, string sha, string url)
            {
                if (string.IsNullOrWhiteSpace(filename)) return;
                var normalized = filename.Replace('\\', '/').TrimStart('/');
                var lower = normalized.ToLowerInvariant();
                var isWorld = WorldExts.Any(ext => lower.EndsWith(ext, StringComparison.Ordinal));
                var isPlayer = PlayerExts.Any(ext => lower.EndsWith(ext, StringComparison.Ordinal));
                if (!isWorld && !isPlayer) return;
                if (!seen.Add(normalized)) return;

                var entry = new JsonObject
                {
                    ["appId"] = appId,
                    ["appName"] = appName,
                    ["filename"] = filename,
                    ["fileSize"] = size,
                    ["timestamp"] = timestamp,
                    ["sha"] = sha,
                    ["url"] = url,
                    ["kind"] = isWorld ? "world" : "player",
                };
                if (isWorld) worlds.Add(entry); else players.Add(entry);
            }

            // 1) Official Steam client CM RPC: GetAppFileChangelist (works reliably over CM sessions)
            var changelistOk = false;
            try
            {
                var clResp = await cloud.GetAppFileChangelist(new CCloud_GetAppFileChangelist_Request
                {
                    appid = appId,
                    synced_change_number = 0,
                }).ToTask().WaitAsync(ct);

                if (clResp.Result == EResult.OK)
                {
                    changelistOk = true;
                    var prefixes = clResp.Body.path_prefixes ?? [];
                    foreach (var file in clResp.Body.files ?? [])
                    {
                        if (file.persist_state != ECloudStoragePersistState.k_ECloudStoragePersistStatePersisted)
                            continue;
                        var rawName = file.file_name ?? "";
                        var prefix = file.path_prefix_index < prefixes.Count ? prefixes[(int)file.path_prefix_index] : "";
                        var fullName = string.IsNullOrEmpty(prefix) || rawName.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)
                            ? rawName
                            : $"{prefix.TrimEnd('/', '\\')}/{rawName.TrimStart('/', '\\')}";
                        var sha = file.sha_file is { Length: > 0 } ? Convert.ToHexString(file.sha_file).ToLowerInvariant() : "";
                        TryAddFile(fullName, file.raw_file_size, file.time_stamp, sha, "");
                    }
                }
                else
                {
                    diagnostics.Add($"{appName} Cloud Changelist: {clResp.Result}");
                }
            }
            catch (OperationCanceledException) { throw; }
            catch (Exception ex)
            {
                diagnostics.Add($"{appName} Cloud Changelist: {ex.Message}");
            }

            // 2) Fallback / enrichment via EnumerateUserFiles (also supplies direct CDN URLs when allowed)
            try
            {
                uint startIndex = 0;
                for (var page = 0; page < 4; page++)
                {
                    ct.ThrowIfCancellationRequested();
                    var req = new CCloud_EnumerateUserFiles_Request
                    {
                        appid = appId,
                        extended_details = true,
                        count = 500,
                        start_index = startIndex,
                    };
                    var resp = await cloud.EnumerateUserFiles(req).ToTask().WaitAsync(ct);
                    if (resp.Result != EResult.OK)
                    {
                        if (!changelistOk) diagnostics.Add($"{appName} Cloud Enumerate: {resp.Result}");
                        break;
                    }
                    var files = resp.Body.files;
                    if (files == null || files.Count == 0) break;

                    foreach (var file in files)
                    {
                        TryAddFile(
                            file.filename ?? "",
                            file.file_size,
                            file.timestamp,
                            file.file_sha ?? "",
                            file.url ?? "");
                    }

                    startIndex += (uint)files.Count;
                    if (startIndex >= resp.Body.total_files) break;
                }
            }
            catch (OperationCanceledException) { throw; }
            catch (Exception ex)
            {
                if (!changelistOk) diagnostics.Add($"{appName} Cloud Enumerate: {ex.Message}");
            }
        }

        // Subscribed Workshop mods for tModLoader (AppID 1281930)
        // Steam's GetUserFiles expects type="mysubscriptions" (NOT "subscriptions").
        var subscribedMods = new JsonArray();
        var seenModIds = new HashSet<ulong>();
        var published = unified.CreateService<PublishedFile>();
        for (uint page = 1; page <= 6; page++)
        {
            ct.ThrowIfCancellationRequested();
            var subReq = new CPublishedFile_GetUserFiles_Request
            {
                steamid = steamId,
                appid = 1281930,
                creator_appid = 1281930,
                page = page,
                numperpage = 50,
                type = "mysubscriptions",
                sortmethod = "subscriptiondate",
                filetype = 0,
                return_short_description = true,
                return_tags = true,
                return_kv_tags = true,
                return_previews = true,
                return_metadata = true,
                return_vote_data = true,
            };
            var subResp = await published.GetUserFiles(subReq).ToTask().WaitAsync(ct);
            if (subResp.Result != EResult.OK)
            {
                diagnostics.Add($"Workshop Subscriptions: {subResp.Result}");
                break;
            }
            var details = subResp.Body.publishedfiledetails;
            if (details == null || details.Count == 0) break;

            foreach (var item in details)
            {
                if (item.publishedfileid == 0 || item.banned) continue;
                if (!seenModIds.Add(item.publishedfileid)) continue;
                subscribedMods.Add(WorkshopService.MapItem(1281930, item));
            }
            if (seenModIds.Count >= subResp.Body.total || details.Count < 50) break;
        }

        return new JsonObject
        {
            ["worlds"] = worlds,
            ["players"] = players,
            ["subscribedMods"] = subscribedMods,
            ["diagnostics"] = diagnostics,
        };
    }

    internal static async Task<JsonObject> DownloadCloudFileAsync(
        SteamClient client,
        uint appId,
        string filename,
        string destination,
        string? fallbackUrl,
        CancellationToken ct)
    {
        if (appId is not (105600 or 1281930))
            throw new ArgumentOutOfRangeException(nameof(appId), "不支持的 Steam Cloud 应用");
        if (string.IsNullOrWhiteSpace(filename) || filename.Length > 512)
            throw new ArgumentException("无效的云存档文件名", nameof(filename));

        var unified = client.GetHandler<SteamUnifiedMessages>()
            ?? throw new IOException("Steam Unified 服务不可用");
        var cloud = unified.CreateService<Cloud>();

        Uri? uri = null;
        var headers = new List<(string Name, string Value)>();
        uint expectedFileSize = 0;
        uint expectedRawSize = 0;
        byte[]? expectedSha = null;
        string? primaryError = null;

        var resp = await cloud.ClientFileDownload(new CCloud_ClientFileDownload_Request
        {
            appid = appId,
            filename = filename,
            realm = 1, // k_ESteamRealmGlobal
        }).ToTask().WaitAsync(ct);

        if (resp.Result == EResult.OK)
        {
            var body = resp.Body;
            if (body.is_explicit_delete)
                throw new FileNotFoundException("该 Steam Cloud 文件已被删除");
            if (body.encrypted)
                throw new IOException("该 Steam Cloud 文件已启用客户端加密，暂不支持直接导入");
            if (!string.IsNullOrWhiteSpace(body.url_host) && !string.IsNullOrWhiteSpace(body.url_path))
            {
                var scheme = body.use_https ? "https" : "http";
                var urlPath = body.url_path.StartsWith('/') ? body.url_path : "/" + body.url_path;
                uri = new Uri($"{scheme}://{body.url_host}{urlPath}");
                expectedFileSize = body.file_size;
                expectedRawSize = body.raw_file_size;
                expectedSha = body.sha_file is { Length: 20 } ? body.sha_file : null;
                foreach (var h in body.request_headers ?? [])
                {
                    if (!string.IsNullOrWhiteSpace(h.name))
                        headers.Add((h.name, h.value ?? ""));
                }
            }
            else
            {
                primaryError = "Steam Cloud 未返回有效下载地址";
            }
        }
        else
        {
            primaryError = $"Steam Cloud 文件请求失败：{resp.Result}";
        }

        if (uri == null && !string.IsNullOrWhiteSpace(fallbackUrl) && Uri.TryCreate(fallbackUrl, UriKind.Absolute, out var fb))
            uri = fb;
        if (uri == null)
            throw new IOException(primaryError ?? "Steam Cloud 未返回有效下载地址");

        using var handler = new SocketsHttpHandler
        {
            AutomaticDecompression = DecompressionMethods.All,
            ConnectTimeout = TimeSpan.FromSeconds(20),
        };
        using var http = new HttpClient(handler) { Timeout = TimeSpan.FromMinutes(3) };
        using var request = new HttpRequestMessage(HttpMethod.Get, uri);
        foreach (var (name, value) in headers)
            request.Headers.TryAddWithoutValidation(name, value);

        using var response = await http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct);
        response.EnsureSuccessStatusCode();

        Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
        var tmpRaw = destination + ".raw.tmp";
        var tmpOut = destination + ".tmp";
        long written = 0;
        try
        {
            await using (var input = await response.Content.ReadAsStreamAsync(ct))
            await using (var output = new FileStream(tmpRaw, FileMode.Create, FileAccess.Write, FileShare.None, 64 * 1024, true))
            {
                var buf = new byte[64 * 1024];
                while (true)
                {
                    var n = await input.ReadAsync(buf, ct);
                    if (n == 0) break;
                    written += n;
                    if (written > 256L * 1024 * 1024)
                        throw new InvalidDataException("云存档文件超过 256 MB 限制");
                    await output.WriteAsync(buf.AsMemory(0, n), ct);
                }
                await output.FlushAsync(ct);
            }

            // Steam Cloud often stores saves in a single-entry ZIP or GZip wrapper when file_size != raw_file_size.
            // Verify against expectedRawSize / SHA-1 before unwrapping so native GZip files (.twld/.tplr) are never double-decompressed.
            var finalSource = tmpRaw;
            var finalBytes = written;
            var rawMatchesSha = expectedSha != null && FileMatchesSha1(tmpRaw, expectedSha);
            var needsUnwrap = !rawMatchesSha &&
                ((expectedRawSize > 0 && expectedFileSize != expectedRawSize && written != expectedRawSize) ||
                 (expectedSha != null && written > 4));

            if (needsUnwrap && TryUnwrapSteamCloudArchive(tmpRaw, tmpOut, expectedRawSize, expectedSha, out var unwrappedBytes))
            {
                finalSource = tmpOut;
                finalBytes = unwrappedBytes;
            }

            File.Move(finalSource, destination, true);
            return new JsonObject
            {
                ["appId"] = appId,
                ["filename"] = filename,
                ["path"] = destination,
                ["bytes"] = finalBytes,
            };
        }
        finally
        {
            try { if (File.Exists(tmpRaw)) File.Delete(tmpRaw); } catch { }
            try { if (File.Exists(tmpOut)) File.Delete(tmpOut); } catch { }
        }
    }

    private static bool FileMatchesSha1(string path, byte[] expectedSha)
    {
        using var fs = File.OpenRead(path);
        var actual = SHA1.HashData(fs);
        return CryptographicOperations.FixedTimeEquals(actual, expectedSha);
    }

    private static bool TryUnwrapSteamCloudArchive(
        string inputPath,
        string outputPath,
        uint expectedRawSize,
        byte[]? expectedSha,
        out long outBytes)
    {
        outBytes = 0;
        byte[] magic = new byte[4];
        using (var probe = File.OpenRead(inputPath))
        {
            if (probe.Read(magic, 0, 4) < 4) return false;
        }

        // Case 1: Single-entry ZIP (PK\x03\x04) — Steam Cloud's standard Auto-Cloud wrapper
        if (magic[0] == 0x50 && magic[1] == 0x4B && magic[2] == 0x03 && magic[3] == 0x04)
        {
            try
            {
                using var zip = ZipFile.OpenRead(inputPath);
                if (zip.Entries.Count == 1)
                {
                    var entry = zip.Entries[0];
                    if (entry.Length <= 256L * 1024 * 1024)
                    {
                        using var es = entry.Open();
                        using var dst = File.Create(outputPath);
                        es.CopyTo(dst);
                        dst.Flush();
                        var len = dst.Length;
                        if ((expectedSha != null && FileMatchesSha1(outputPath, expectedSha)) ||
                            (expectedRawSize > 0 && len == expectedRawSize))
                        {
                            outBytes = len;
                            return true;
                        }
                    }
                }
            }
            catch { }
        }

        // Case 2: GZip (\x1F\x8B) — only accept if uncompressed output matches expected SHA-1 or expectedRawSize
        if (magic[0] == 0x1F && magic[1] == 0x8B)
        {
            try
            {
                using var src = File.OpenRead(inputPath);
                using var gz = new GZipStream(src, CompressionMode.Decompress);
                using var dst = File.Create(outputPath);
                var buf = new byte[64 * 1024];
                long total = 0;
                int n;
                while ((n = gz.Read(buf, 0, buf.Length)) > 0)
                {
                    total += n;
                    if (total > 256L * 1024 * 1024) return false;
                    dst.Write(buf, 0, n);
                }
                dst.Flush();
                if ((expectedSha != null && FileMatchesSha1(outputPath, expectedSha)) ||
                    (expectedRawSize > 0 && total == expectedRawSize))
                {
                    outBytes = total;
                    return true;
                }
            }
            catch { }
        }

        return false;
    }
}
