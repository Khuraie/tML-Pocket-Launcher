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

        foreach (var appId in CloudApps)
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
                if (resp.Result != EResult.OK) break;
                var files = resp.Body.files;
                if (files == null || files.Count == 0) break;

                foreach (var file in files)
                {
                    var name = file.filename ?? "";
                    var lower = name.ToLowerInvariant();
                    var isWorld = WorldExts.Any(ext => lower.EndsWith(ext, StringComparison.Ordinal));
                    var isPlayer = PlayerExts.Any(ext => lower.EndsWith(ext, StringComparison.Ordinal));
                    if (!isWorld && !isPlayer) continue;

                    var entry = new JsonObject
                    {
                        ["appId"] = appId,
                        ["appName"] = appId == 1281930 ? "tModLoader" : "Terraria",
                        ["filename"] = name,
                        ["fileSize"] = file.file_size,
                        ["timestamp"] = file.timestamp,
                        ["sha"] = file.file_sha ?? "",
                        ["kind"] = isWorld ? "world" : "player",
                    };
                    if (isWorld) worlds.Add(entry); else players.Add(entry);
                }

                startIndex += (uint)files.Count;
                if (startIndex >= resp.Body.total_files) break;
            }
        }

        // Subscribed Workshop mods for tModLoader (AppID 1281930)
        var subscribedMods = new JsonArray();
        var published = unified.CreateService<PublishedFile>();
        for (uint page = 1; page <= 3; page++)
        {
            ct.ThrowIfCancellationRequested();
            var subReq = new CPublishedFile_GetUserFiles_Request
            {
                steamid = steamId,
                appid = 1281930,
                page = page,
                numperpage = 100,
                type = "subscriptions",
                sortmethod = "lastupdated",
                return_short_description = true,
                return_tags = true,
                return_kv_tags = true,
                return_vote_data = true,
            };
            var subResp = await published.GetUserFiles(subReq).ToTask().WaitAsync(ct);
            if (subResp.Result != EResult.OK) break;
            var details = subResp.Body.publishedfiledetails;
            if (details == null || details.Count == 0) break;

            foreach (var item in details)
            {
                if (item.publishedfileid == 0 || item.banned) continue;
                subscribedMods.Add(WorkshopService.MapItem(1281930, item));
            }
            if (subscribedMods.Count >= subResp.Body.total || details.Count < 100) break;
        }

        return new JsonObject
        {
            ["worlds"] = worlds,
            ["players"] = players,
            ["subscribedMods"] = subscribedMods,
        };
    }

    internal static async Task<JsonObject> DownloadCloudFileAsync(
        SteamClient client,
        uint appId,
        string filename,
        string destination,
        CancellationToken ct)
    {
        if (appId is not (105600 or 1281930))
            throw new ArgumentOutOfRangeException(nameof(appId), "不支持的 Steam Cloud 应用");
        if (string.IsNullOrWhiteSpace(filename) || filename.Length > 512)
            throw new ArgumentException("无效的云存档文件名", nameof(filename));

        var unified = client.GetHandler<SteamUnifiedMessages>()
            ?? throw new IOException("Steam Unified 服务不可用");
        var cloud = unified.CreateService<Cloud>();
        var resp = await cloud.ClientFileDownload(new CCloud_ClientFileDownload_Request
        {
            appid = appId,
            filename = filename,
        }).ToTask().WaitAsync(ct);

        if (resp.Result != EResult.OK)
            throw new IOException($"Steam Cloud 文件请求失败：{resp.Result}");
        var body = resp.Body;
        if (string.IsNullOrWhiteSpace(body.url_host) || string.IsNullOrWhiteSpace(body.url_path))
            throw new IOException("Steam Cloud 未返回有效下载地址");

        var scheme = body.use_https ? "https" : "http";
        var urlPath = body.url_path.StartsWith('/') ? body.url_path : "/" + body.url_path;
        var uri = new Uri($"{scheme}://{body.url_host}{urlPath}");

        using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(3) };
        using var request = new HttpRequestMessage(HttpMethod.Get, uri);
        foreach (var header in body.request_headers ?? [])
        {
            if (string.IsNullOrWhiteSpace(header.name)) continue;
            request.Headers.TryAddWithoutValidation(header.name, header.value ?? "");
        }

        using var response = await http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct);
        response.EnsureSuccessStatusCode();

        Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
        var tmp = destination + ".tmp";
        long written = 0;
        await using (var input = await response.Content.ReadAsStreamAsync(ct))
        await using (var output = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None, 64 * 1024, true))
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
        File.Move(tmp, destination, true);

        return new JsonObject
        {
            ["appId"] = appId,
            ["filename"] = filename,
            ["path"] = destination,
            ["bytes"] = written,
        };
    }
}
